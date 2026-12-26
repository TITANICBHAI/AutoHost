package app.autohost.schedule

import app.autohost.core.model.ScheduleRule
import app.autohost.core.model.TriggerRule
import java.time.ZoneId

/**
 * The schedule behind a timed trigger rule. A person who writes "07:30" means 07:30 on their phone's clock, so the times
 * are read in the phone's time zone, asked for each time a rule is armed (a zone change re-arms through BootReceiver).
 */
object TimedTriggers {

    fun scheduleOf(rule: TriggerRule, zone: String = ZoneId.systemDefault().id): ScheduleRule? = rule.toScheduleRule(zone)
}
