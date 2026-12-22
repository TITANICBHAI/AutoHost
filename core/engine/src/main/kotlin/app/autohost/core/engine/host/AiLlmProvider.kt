package app.autohost.core.engine.host

import app.autohost.core.broker.CallContext
import app.autohost.core.broker.CapabilityProvider
import app.autohost.core.broker.DeviceEnv
import app.autohost.core.model.Availability
import app.autohost.core.model.Envelope
import app.autohost.core.model.ErrorCode
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * INT-L1 (ADR-113): the `ai.llm` capability. A Python script asks the AI model the person chose for scripts ONE question and
 * gets the answer back as text (`llm.chat`).
 *
 * What it is not: no tools, no pictures, no history, no streaming, no choice of provider, model or address, and no way to see a
 * key. The app wires [ModelAsker] onto the model client; this class is the policy in front of it. core/engine does not depend on
 * core/llm, so the seam speaks in plain types.
 *
 * Every call, in this order:
 *  1. the run holds the `ai.llm` grant, else PERMISSION_DENIED;
 *  2. the arguments are well formed and small enough, else INVALID_ARGS;
 *  3. the quota has room (per run, and per task per hour), else RATE_LIMITED;
 *  4. the asker checks that AI features are on and that a model lets scripts use it, else NEEDS_SETUP (the place held in the
 *     quota is given back: a question that never went out does not count);
 *  5. the question goes out.
 *
 * Failure text is fixed in this file. The model's own error text, the prompt and the answer never go into a message, a log or
 * an event, and nothing is stored. The answer is untrusted text: the script decides what to do with it.
 */
class AiLlmProvider(
    private val asker: ModelAsker,
    private val quota: ScriptAiQuota = ScriptAiQuota(),
) : CapabilityProvider {

    /** The seam to the person's chosen model. The app wires it over the model client and the saved AI settings. */
    fun interface ModelAsker {
        suspend fun ask(request: Request): Answer
    }

    /** One question: an optional system line, the prompt, and how long an answer may be. */
    data class Request(val system: String?, val prompt: String, val maxTokens: Int, val temperature: Double?)

    sealed interface Answer {
        data class Ok(val text: String, val truncated: Boolean, val promptTokens: Int?, val completionTokens: Int?) : Answer

        /** The master switch for AI features is off. */
        data object AiOff : Answer

        /** No model lets scripts use it, or the one that does has no consent, no key or an address the rules refuse. */
        data object NoModel : Answer

        /** The model's provider refused the saved key. */
        data object Auth : Answer

        /** The model's provider asked us to slow down. */
        data object RateLimited : Answer

        /** The model's provider could not be reached, or failed in a way that may pass. */
        data object Unreachable : Answer

        /** The question does not fit in the model's context window. */
        data object ContextOverflow : Answer

        /** The model declined to answer. */
        data object Filtered : Answer

        /** The provider's answer could not be read, or it was not an answer to a plain question. */
        data object BadResponse : Answer
    }

    override val capabilityId: String = "ai.llm"
    override val providerId: String = "host.ai.llm"
    override val tier: String = "host"

    override fun availability(env: DeviceEnv): Availability = Availability.Available

    override fun permissionFor(method: String, args: JsonObject): String? = if (method == "chat") PERMISSION else null

    override suspend fun invoke(ctx: CallContext, method: String, args: JsonObject): Envelope {
        if (method != "chat") return Envelope.err(ErrorCode.INVALID_ARGS, "unknown ai.llm method '$method'")
        if (ctx.grants[PERMISSION] == null) {
            return Envelope.err(
                ErrorCode.PERMISSION_DENIED,
                "the run has no ai.llm grant (ask for it in the script's permissions)",
                fixAction = "OPEN_PERMISSION_REVIEW",
            )
        }
        val prompt = args.text("prompt")?.takeIf { it.isNotBlank() }
            ?: return invalid("\"prompt\" is required and must be text")
        if (args.present("system") && args.text("system") == null) return invalid("\"system\" must be text")
        val system = args.text("system")?.takeIf { it.isNotBlank() }
        if (prompt.length + (system?.length ?: 0) > MAX_CHARS) {
            return invalid("\"prompt\" and \"system\" together are limited to $MAX_CHARS characters")
        }
        val maxTokens = if (args.present("max_tokens")) {
            args.number("max_tokens")?.toIntOrNull()?.coerceIn(MIN_TOKENS, MAX_TOKENS)
                ?: return invalid("\"max_tokens\" must be a whole number")
        } else {
            DEFAULT_TOKENS
        }
        val temperature = if (args.present("temperature")) {
            args.number("temperature")?.toDoubleOrNull()?.takeIf { it in 0.0..2.0 }
                ?: return invalid("\"temperature\" must be a number from 0 to 2")
        } else {
            null
        }

        val slot = quota.reserve(ctx.runId, ctx.taskId, ctx.nowMs)
            ?: return Envelope.err(
                ErrorCode.RATE_LIMITED,
                "too many questions to the AI model (at most ${quota.perRun} in one run and ${quota.perTaskPerHour} per task in an hour)",
            )

        val answer = try {
            asker.ask(Request(system = system, prompt = prompt, maxTokens = maxTokens, temperature = temperature))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The question may or may not have gone out, so its place stays used. Nothing of the exception is passed on.
            return Envelope.err(ErrorCode.INTERNAL, "the AI model call failed", reason = "MODEL_BAD_RESPONSE")
        }

        return when (answer) {
            is Answer.Ok -> Envelope.ok(
                buildJsonObject {
                    put("text", answer.text)
                    put("truncated", answer.truncated)
                    answer.promptTokens?.let { put("prompt_tokens", it) }
                    answer.completionTokens?.let { put("completion_tokens", it) }
                },
            )
            Answer.AiOff -> {
                quota.release(slot)
                needsSetup("AI features are turned off (Settings > AI features)", "AI_DISABLED")
            }
            Answer.NoModel -> {
                quota.release(slot)
                needsSetup(
                    "no AI model is set up for scripts (turn on \"Let scripts use this model\" for one model in AI features)",
                    "AI_NOT_CONFIGURED",
                )
            }
            Answer.Auth -> needsSetup("the AI model refused the saved key", "MODEL_AUTH")
            Answer.RateLimited -> Envelope.err(
                ErrorCode.RATE_LIMITED,
                "the AI model is busy; try again later",
                reason = "MODEL_RATE_LIMITED",
            )
            Answer.Unreachable -> Envelope.err(
                ErrorCode.CAPABILITY_UNAVAILABLE,
                "the AI model could not be reached",
                reason = "MODEL_UNREACHABLE",
            )
            Answer.ContextOverflow -> Envelope.err(
                ErrorCode.INVALID_ARGS,
                "the question is too long for this AI model",
                reason = "MODEL_CONTEXT_OVERFLOW",
            )
            Answer.Filtered -> Envelope.err(
                ErrorCode.INVALID_ARGS,
                "the AI model declined to answer",
                reason = "MODEL_FILTERED",
            )
            Answer.BadResponse -> Envelope.err(
                ErrorCode.INTERNAL,
                "the AI model's answer could not be read",
                reason = "MODEL_BAD_RESPONSE",
            )
        }
    }

    private fun invalid(message: String): Envelope = Envelope.err(ErrorCode.INVALID_ARGS, message)

    private fun needsSetup(message: String, reason: String): Envelope =
        Envelope.err(ErrorCode.NEEDS_SETUP, message, reason = reason, fixAction = "OPEN_AI_SETTINGS")

    /** True when the key is there and is not a JSON null. */
    private fun JsonObject.present(key: String): Boolean = this[key].let { it != null && it !is JsonNull }

    /** The key's value when it is a JSON string, else null. */
    private fun JsonObject.text(key: String): String? {
        val value = this[key] as? JsonPrimitive ?: return null
        return if (value is JsonNull || !value.isString) null else value.content
    }

    /** The key's value as text of a JSON number (never a string, a boolean or null), else null. */
    private fun JsonObject.number(key: String): String? {
        val value = this[key] as? JsonPrimitive ?: return null
        return if (value is JsonNull || value.isString) null else value.content
    }

    companion object {
        const val PERMISSION: String = "ai.llm"

        /** The prompt and the system line together. */
        const val MAX_CHARS: Int = 20_000
        const val DEFAULT_TOKENS: Int = 512
        const val MIN_TOKENS: Int = 1
        const val MAX_TOKENS: Int = 2_048
    }
}
