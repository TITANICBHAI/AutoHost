package app.autohost.ai

import app.autohost.core.engine.host.AiLlmProvider
import app.autohost.core.llm.ChatMessage
import app.autohost.core.llm.ChatRequest
import app.autohost.core.llm.ChatResponse
import app.autohost.core.llm.FinishReason
import app.autohost.core.llm.LlmError
import app.autohost.core.llm.LlmResult
import app.autohost.core.llm.ProviderProfile

/**
 * INT-L1 (ADR-113): which model a Python script gets when it asks a question (`llm.chat`).
 *
 * The person switches "Let scripts use this model" on for ONE model in the AI settings. A script never picks a model, a
 * provider or an address, so the answer here is the only choice there is. Pure, so a JVM test pins it.
 */
object ScriptModelRules {
    /**
     * The model scripts use: the one with the scripts switch on that also has the text consent (without it the model client
     * refuses to send anything). The settings screen keeps at most one switch on; if a hand-edited file ever had two, the lowest
     * id wins, so the choice never flips from one question to the next. Null when there is none.
     */
    fun pick(profiles: List<ProviderProfile>): ProviderProfile? =
        profiles.filter { it.allowScripts && it.egressAcceptedAtMs != null }.minByOrNull { it.id }
}

/**
 * INT-L1 (ADR-113): the app's end of the `ai.llm` capability. [AiLlmProvider] holds the policy (grant, argument checks, quota,
 * fixed failure text); this puts one plain question to the chosen model through the model client and turns the outcome into the
 * provider's [AiLlmProvider.Answer].
 *
 * The three seams are functions so the whole thing runs on the JVM with fakes: the master switch for AI features, the saved
 * profiles (read afresh on every question, so a switch the person just turned off takes effect on the next one), and the model
 * client's `chat`. The key never comes near this class: the model client reads it at call time and no profile holds it.
 *
 * One turn only: an optional system line and one user message, no tools, no pictures, no earlier messages. Nothing of the
 * provider's error text (`detail`, `cause`) is passed on: the provider's [AiLlmProvider.Answer] has fixed failure wording.
 */
class ScriptModelAsker(
    private val aiEnabled: suspend () -> Boolean,
    private val profiles: suspend () -> List<ProviderProfile>,
    private val chat: suspend (profileId: String, request: ChatRequest, budgetMs: Long) -> LlmResult<ChatResponse>,
) : AiLlmProvider.ModelAsker {

    override suspend fun ask(request: AiLlmProvider.Request): AiLlmProvider.Answer {
        if (!aiEnabled()) return AiLlmProvider.Answer.AiOff
        val model = ScriptModelRules.pick(profiles()) ?: return AiLlmProvider.Answer.NoModel
        val messages = buildList<ChatMessage> {
            request.system?.let { add(ChatMessage.System(it)) }
            add(ChatMessage.User(request.prompt))
        }
        val asked = ChatRequest(
            model = model.model,
            messages = messages,
            maxOutputTokens = request.maxTokens,
            temperature = request.temperature,
        )
        return when (val result = chat(model.id, asked, BUDGET_MS)) {
            is LlmResult.Ok -> answerOf(result.value)
            is LlmResult.Err -> answerFor(result.error)
        }
    }

    /** A reply that is not a plain answer (a tool call, or a refusal) is not passed on as text. */
    private fun answerOf(response: ChatResponse): AiLlmProvider.Answer {
        if (response.finishReason == FinishReason.CONTENT_FILTER) return AiLlmProvider.Answer.Filtered
        if (response.finishReason == FinishReason.TOOL_CALLS || response.toolCalls.isNotEmpty()) return AiLlmProvider.Answer.BadResponse
        // Token counts only when the provider reported them: an estimate is not a number to hand to a script.
        val usage = response.usage?.takeIf { !it.estimated }
        return AiLlmProvider.Answer.Ok(
            text = response.text.orEmpty(),
            truncated = response.finishReason == FinishReason.LENGTH,
            promptTokens = usage?.promptTokens,
            completionTokens = usage?.completionTokens,
        )
    }

    private fun answerFor(error: LlmError): AiLlmProvider.Answer = when (error) {
        LlmError.NotConfigured -> AiLlmProvider.Answer.NoModel
        LlmError.Auth -> AiLlmProvider.Answer.Auth
        is LlmError.RateLimited -> AiLlmProvider.Answer.RateLimited
        is LlmError.Transient -> AiLlmProvider.Answer.Unreachable
        is LlmError.Unreachable -> AiLlmProvider.Answer.Unreachable
        LlmError.ContextOverflow -> AiLlmProvider.Answer.ContextOverflow
        is LlmError.InvalidRequest -> AiLlmProvider.Answer.BadResponse
        LlmError.ContentFiltered -> AiLlmProvider.Answer.Filtered
        is LlmError.MalformedResponse -> AiLlmProvider.Answer.BadResponse
    }

    companion object {
        /** How long one question may take in all, retries included. The capability's own timeout (120 s) is longer, so this ends first. */
        const val BUDGET_MS: Long = 90_000L
    }
}
