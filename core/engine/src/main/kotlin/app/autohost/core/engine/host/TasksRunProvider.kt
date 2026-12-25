package app.autohost.core.engine.host

import app.autohost.core.broker.CallContext
import app.autohost.core.broker.CapabilityProvider
import app.autohost.core.broker.DeviceEnv
import app.autohost.core.model.Availability
import app.autohost.core.model.Envelope
import app.autohost.core.model.ErrorCode
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * P8-11: the `tasks.run` capability (plan §6.1 W2: "Start another task/profile and await its
 * result (chaining). Depth/cycle limits; counts toward locks").
 *
 * The provider is pure policy + limits; starting/awaiting happens through [ChainRunner] (the app
 * wires it onto the orchestrator + run store). Depth: the runner embeds the current depth in the
 * child's trigger payload; the provider refuses a call that would exceed [MAX_CHAIN_DEPTH] —
 * which also terminates every cycle (a→b→a depth grows each hop). Cycles therefore cannot spin.
 *
 * Scope: `tasks.run` grant `{ "tasks": ["id", …] }` — the grant must exist (fail closed for a
 * DANGEROUS-ish capability) and name the target task; a missing/empty list denies everything.
 *
 * INT-G3: the same grant also lets a script ask which tasks it may run (`list`) and what one of them looks like from
 * outside (`read`: name, description and, for a flow, the inputs it accepts). Both answer only for tasks the grant
 * names, and neither ever shows a task's steps.
 */
class TasksRunProvider(
    private val runner: ChainRunner,
    private val catalog: TaskCatalog? = null,
) : CapabilityProvider {

    /** INT-G3: what the app can tell about an installed task. */
    interface TaskCatalog {
        /** The installed task's outside face, or null when it is not installed. */
        suspend fun describe(taskId: String): TaskInfo?
    }

    /** INT-G3: a task as a script may see it. [inputs] is the names a flow accepts through `args` with their defaults; null when unknown or not a flow. */
    data class TaskInfo(val id: String, val name: String, val description: String, val inputs: JsonObject?)

    /** The app-side run chain: start + await terminal status. */
    interface ChainRunner {
        /**
         * Starts the child run; null = task unknown or refused. `depth` rides the payload. [parentRunId] is the run that
         * asks (INT-E3: stopping that run stops this one).
         */
        fun start(taskId: String, profileId: String?, args: JsonObject?, depth: Int, parentRunId: String): String?

        /** Waits until the run reaches a terminal status or the deadline; gives up at once when the caller is cancelled. */
        suspend fun await(runId: String, timeoutMs: Long): Outcome

        sealed class Outcome {
            data class Terminal(val status: String, val result: String?) : Outcome()
            data object Timeout : Outcome()
            data object UnknownRun : Outcome()
        }
    }

    override val capabilityId: String = "tasks.run"
    override val providerId: String = "host.tasks.run"
    override val tier: String = "host"

    override fun availability(env: DeviceEnv): Availability = Availability.Available

    override fun permissionFor(method: String, args: JsonObject): String? =
        if (method == "run" || method == "list" || method == "read") "tasks.run" else null

    override suspend fun invoke(ctx: CallContext, method: String, args: JsonObject): Envelope {
        if (method != "run" && method != "list" && method != "read") {
            return Envelope.err(ErrorCode.INVALID_ARGS, "unknown tasks.run method '$method'")
        }
        val grant = ctx.grants[PERMISSION]
            ?: return Envelope.err(
                ErrorCode.PERMISSION_DENIED,
                "the run has no tasks.run grant (chain targets are declared in Permission Review)",
                fixAction = "OPEN_PERMISSION_REVIEW",
            )
        val allowed = (grant["tasks"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
        if (method == "list") return list(allowed)
        val task = (args["task"] as? JsonPrimitive)?.content
            ?: return Envelope.err(ErrorCode.INVALID_ARGS, "\"task\" is required")
        if (task !in allowed) {
            return Envelope.err(
                ErrorCode.SCOPE_VIOLATION,
                "task \"$task\" is not in this run's tasks.run scope",
                fixAction = "OPEN_PERMISSION_REVIEW",
            )
        }
        if (method == "read") return read(task)
        val depth = ctx.runChainDepth()
        if (depth >= MAX_CHAIN_DEPTH) {
            return Envelope.err(
                ErrorCode.INTERNAL,
                "task chain would exceed the depth limit of $MAX_CHAIN_DEPTH (cycle or runaway chain)",
                reason = "CHAIN_DEPTH",
            )
        }
        val profile = (args["profile"] as? JsonPrimitive)?.content
        val callArgs = args["args"] as? JsonObject
        val runId = runner.start(task, profile, callArgs, depth + 1, ctx.runId)
            ?: return Envelope.err(ErrorCode.NOT_FOUND, "task \"$task\" is not installed or refused")
        val timeout = ((args["timeout_ms"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 600_000L)
            .coerceIn(1_000L, MAX_AWAIT_MS)
        return when (val outcome = runner.await(runId, timeout)) {
            is ChainRunner.Outcome.Terminal -> Envelope.ok(buildJsonObject {
                put("run_id", runId)
                put("status", outcome.status)
                outcome.result?.let { put("result", it) }
            })
            is ChainRunner.Outcome.Timeout -> Envelope.ok(buildJsonObject {
                put("run_id", runId)
                put("status", "RUNNING")
                put("await", "timeout")
            })
            is ChainRunner.Outcome.UnknownRun -> Envelope.err(ErrorCode.NOT_FOUND, "run $runId vanished (crash or cleanup)")
        }
    }

    /** INT-G3: the installed tasks [allowed] names, in the grant's order, at most [MAX_LISTED]; no steps, no inputs. */
    private suspend fun list(allowed: List<String>): Envelope {
        val catalog = catalog ?: return noCatalog()
        val rows = ArrayList<TaskInfo>()
        for (id in allowed.distinct()) {
            if (rows.size >= MAX_LISTED) break
            catalog.describe(id)?.let { rows.add(it) }
        }
        return Envelope.ok(buildJsonObject {
            put("tasks", buildJsonArray { rows.forEach { add(it.toJson(withInputs = false)) } })
        })
    }

    /** INT-G3: one task the grant names, with the inputs a flow accepts. */
    private suspend fun read(task: String): Envelope {
        val catalog = catalog ?: return noCatalog()
        val info = catalog.describe(task)
            ?: return Envelope.err(ErrorCode.NOT_FOUND, "task \"$task\" is not installed")
        return Envelope.ok(info.toJson(withInputs = true))
    }

    private fun noCatalog(): Envelope =
        Envelope.err(ErrorCode.CAPABILITY_UNAVAILABLE, "this build cannot describe tasks")

    private fun TaskInfo.toJson(withInputs: Boolean): JsonObject = buildJsonObject {
        put("id", id)
        put("name", name)
        if (description.isNotEmpty()) put("description", description)
        if (withInputs && inputs != null) put("inputs", inputs)
    }

    /** Chain depth of the current run, embedded by the runner at start time. */
    private fun CallContext.runChainDepth(): Int = grants[PERMISSION]?.get("__chain_depth")?.let {
        (it as? JsonPrimitive)?.content?.toIntOrNull()
    } ?: 0

    companion object {
        const val PERMISSION = "tasks.run"
        const val MAX_CHAIN_DEPTH = 3
        const val MAX_AWAIT_MS = 10L * 60 * 1000

        /** INT-G3: most tasks `list` hands back. */
        const val MAX_LISTED = 100

        /**
         * INT-R: the text handed back to the caller as `result`. A child that finished with `{code, data}` (every
         * Python task and every flow does) gives that object as JSON text, so the caller can read what the child set;
         * an older plain `result` string still comes through as it is. No result at all gives null.
         */
        fun resultText(result: JsonObject?): String? {
            if (result == null) return null
            val plain = result["result"] as? JsonPrimitive
            if (plain != null && plain.isString) return plain.content
            return result.toString()
        }
    }
}
