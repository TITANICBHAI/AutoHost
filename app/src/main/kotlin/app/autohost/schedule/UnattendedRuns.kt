package app.autohost.schedule

import app.autohost.core.engine.orchestrator.RunRecord
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A run nobody pressed Start for: a schedule or a trigger rule began it, so nobody may be looking at the phone. */
object UnattendedRuns {

    fun isOne(run: RunRecord): Boolean =
        run.triggerType == ScheduleController.TRIGGER_SCHEDULE || run.triggerType == TriggerController.TRIGGER_EVENT

    /**
     * Whether the person set a time for this start: a schedule, or a `time.` trigger rule. Only these may wake the phone; a
     * notification or another outside event never does. The rule's source in [payload] is written by the host.
     */
    fun isTimed(triggerType: String, payload: JsonObject): Boolean =
        triggerType == ScheduleController.TRIGGER_SCHEDULE ||
            (triggerType == TriggerController.TRIGGER_EVENT &&
                (payload["source"] as? JsonPrimitive)?.content?.startsWith("time.") == true)
}
