package app.autohost.ui

import app.autohost.core.model.BrokerEvent

/** S09-09: the events the run screen shows. */
object RunLog {
    const val MAX = 500

    /**
     * [events] with [event] at the end. The same report handed over twice (once from the stored log, once from the live
     * stream's replay) is shown once, and then [events] itself comes back. Two reports that only read the same are both kept.
     */
    fun add(events: List<BrokerEvent>, event: BrokerEvent): List<BrokerEvent> =
        if (events.any { it === event }) events else (events + event).takeLast(MAX)
}
