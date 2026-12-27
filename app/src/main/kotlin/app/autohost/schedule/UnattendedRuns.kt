package app.autohost.schedule

import app.autohost.core.engine.orchestrator.RunRecord

/** A run nobody pressed Start for: a schedule or a trigger rule began it, so nobody may be looking at the phone. */
object UnattendedRuns {

    fun isOne(run: RunRecord): Boolean =
        run.triggerType == ScheduleController.TRIGGER_SCHEDULE || run.triggerType == TriggerController.TRIGGER_EVENT
}
