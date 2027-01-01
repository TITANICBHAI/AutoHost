package app.autohost.notify

import app.autohost.core.engine.orchestrator.RunRecord
import app.autohost.core.model.RunStatus
import app.autohost.schedule.UnattendedRuns

/** How a run nobody was watching ended. [reason] is a catalog code, never an exception message. */
data class RunOutcome(val failed: Boolean, val reason: String?)

/** Whether the person has to be told how a run ended, and what (S04-05). */
object RunOutcomes {

    fun of(run: RunRecord): RunOutcome? {
        if (!UnattendedRuns.isOne(run)) return null
        return when (run.status) {
            RunStatus.SUCCEEDED -> RunOutcome(failed = false, reason = null)
            RunStatus.FAILED, RunStatus.INTERRUPTED, RunStatus.SKIPPED -> RunOutcome(failed = true, reason = run.reason)
            // A cancel the person asked for is not news, also when the worker was slow and had to be killed.
            RunStatus.CANCELLED ->
                if (run.reason == null || run.reason in ASKED_FOR) null else RunOutcome(failed = true, reason = run.reason)
            else -> null
        }
    }

    private val ASKED_FOR = setOf("USER_CANCELLED", "CANCEL_KILLED")
}
