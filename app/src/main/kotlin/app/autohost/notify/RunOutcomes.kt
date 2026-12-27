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
            // A cancel the person asked for is not news.
            RunStatus.CANCELLED ->
                if (run.reason == null || run.reason == USER_CANCELLED) null else RunOutcome(failed = true, reason = run.reason)
            else -> null
        }
    }

    private const val USER_CANCELLED = "USER_CANCELLED"
}
