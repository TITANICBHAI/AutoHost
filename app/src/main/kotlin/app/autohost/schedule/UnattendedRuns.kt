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

    /**
     * S06-03: whether a run started like this may ask for the lock to be opened with the saved PIN. Only a start by hand in
     * AutoHost or by a time may; a run another run started may only if that one could ([parentMay]), so a notification
     * cannot reach the PIN through a second macro. Anything not listed here is refused, including widgets and tiles.
     */
    fun mayUnlock(triggerType: String, payload: JsonObject, parentMay: (runId: String) -> Boolean): Boolean = when (triggerType) {
        "manual" -> true
        "chain" -> (payload["parent_run"] as? JsonPrimitive)?.content?.let(parentMay) == true
        else -> isTimed(triggerType, payload)
    }
}
