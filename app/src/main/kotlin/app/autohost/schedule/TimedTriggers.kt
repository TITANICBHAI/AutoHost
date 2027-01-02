package app.autohost.schedule

import app.autohost.core.data.db.TriggerRuleEntity
import app.autohost.core.engine.schedule.ScheduleEngine
import app.autohost.core.model.ScheduleRule
import app.autohost.core.model.TriggerRule
import app.autohost.core.model.isHhMm
import app.autohost.core.model.toMinutes
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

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

    /**
     * The schedule of a stored "Repeat every" rule: with a start time in [params] it is [repeatFrom]; a rule saved before
     * start times existed keeps counting from when it was saved ([repeatOf]). Null when the gap is missing or under a minute.
     */
    fun intervalOf(
        scheduleId: String,
        task: String,
        params: JsonObject,
        startedAtMs: Long,
        nowMs: Long,
        zone: String = ZoneId.systemDefault().id,
    ): ScheduleRule? {
        fun text(key: String) = (params[key] as? JsonPrimitive)?.content
        val minutes = text("minutes")?.toIntOrNull()
        if (minutes == null || minutes < 1) return null
        val start = text("start")
        if (start == null || !isHhMm(start)) return repeatOf(scheduleId, task, minutes, startedAtMs)
        return repeatFrom(scheduleId, task, minutes, start, text("mode") != RepeatTimes.NONSTOP, startedAtMs, nowMs, zone)
    }

    /**
     * "Repeat every" with a start time ([start], "05:00", on the phone's clock).
     *
     * [daily]: start, start + gap, ... until midnight, and from [start] again the next day: a daily rule with those times.
     * Otherwise the gap is counted on through the night from [start] on the day the rule was saved or switched on
     * ([startedAtMs]). Nothing runs before that first start, so until then the schedule is that one moment.
     */
    fun repeatFrom(
        scheduleId: String,
        task: String,
        minutes: Int,
        start: String,
        daily: Boolean,
        startedAtMs: Long,
        nowMs: Long,
        zone: String = ZoneId.systemDefault().id,
    ): ScheduleRule {
        if (daily) {
            return ScheduleRule(
                id = scheduleId, task = task, type = "daily", times = RepeatTimes.ofDay(start, minutes), timezone = zone,
            )
        }
        val zoneId = ScheduleEngine.zoneOf(zone)
        val minute = toMinutes(start)
        val first = Instant.ofEpochMilli(startedAtMs).atZone(zoneId).toLocalDate()
            .atTime(minute / 60, minute % 60).atZone(zoneId).toInstant()
        return if (nowMs < first.toEpochMilli()) {
            ScheduleRule(id = scheduleId, task = task, type = "once", at = first.toString(), timezone = "UTC")
        } else {
            ScheduleRule(
                id = scheduleId, task = task, type = "interval", everyMinutes = minutes,
                anchor = first.toString(), timezone = "UTC",
            )
        }
    }

    /** The rule as an on/off switch stores it. Switching a delay or a repeat back on starts its countdown again. */
    fun switched(rule: TriggerRuleEntity, on: Boolean, nowMs: Long): TriggerRuleEntity = rule.copy(
        enabled = on,
        armed = false,
        updatedAt = nowMs,
        createdAt = if (on && (rule.source == "time.delay" || rule.source == "time.interval")) nowMs else rule.createdAt,
    )
}
