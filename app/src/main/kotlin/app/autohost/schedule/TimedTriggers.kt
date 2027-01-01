package app.autohost.schedule

import app.autohost.core.data.db.TriggerRuleEntity
import app.autohost.core.model.ScheduleRule
import app.autohost.core.model.TriggerRule
import java.time.Instant
import java.time.ZoneId

/**
 * The schedule behind a timed trigger rule. A person who writes "07:30" means 07:30 on their phone's clock, so the times
 * are read in the phone's time zone, asked for each time a rule is armed (a zone change re-arms through BootReceiver).
 */
object TimedTriggers {

    fun scheduleOf(rule: TriggerRule, zone: String = ZoneId.systemDefault().id): ScheduleRule? = rule.toScheduleRule(zone)

    /**
     * "After a delay" runs once, [seconds] after the rule was saved or last switched on ([startedAtMs]). Arming it again
     * (app start, another rule changing) must give the same moment, never a later one.
     */
    fun delayOf(scheduleId: String, task: String, seconds: Long, startedAtMs: Long): ScheduleRule = ScheduleRule(
        id = scheduleId, task = task, type = "once",
        at = Instant.ofEpochMilli(startedAtMs + seconds * 1000).toString(),
        timezone = "UTC",
    )

    /**
     * "Repeat every" counts from the moment the rule was saved or last switched on ([startedAtMs]). Without that fixed
     * point each arming would count from now, and a phone that keeps re-arming would never reach the first run.
     */
    fun repeatOf(scheduleId: String, task: String, minutes: Int, startedAtMs: Long): ScheduleRule = ScheduleRule(
        id = scheduleId, task = task, type = "interval", everyMinutes = minutes,
        anchor = Instant.ofEpochMilli(startedAtMs).toString(),
        timezone = "UTC",
    )

    /** The rule as an on/off switch stores it. Switching a delay or a repeat back on starts its countdown again. */
    fun switched(rule: TriggerRuleEntity, on: Boolean, nowMs: Long): TriggerRuleEntity = rule.copy(
        enabled = on,
        armed = false,
        updatedAt = nowMs,
        createdAt = if (on && (rule.source == "time.delay" || rule.source == "time.interval")) nowMs else rule.createdAt,
    )
}
