package app.autohost.schedule

import app.autohost.core.common.FakeClock
import app.autohost.core.engine.schedule.ScheduleEngine
import app.autohost.core.model.TriggerRule
import java.time.Instant
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class TimedTriggersTest {

    private val halfPastSeven = TriggerRule.fromJson(
        """{"id":"r1","task":"t","source":"time.daily","params":{"time":"07:30"}}""",
    )!!

    private fun nextFire(zoneOfPhone: String): Instant {
        val before = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zoneOfPhone))
        try {
            val schedule = TimedTriggers.scheduleOf(halfPastSeven)!!
            val midnightUtc = Instant.parse("2026-03-01T00:00:00Z").toEpochMilli()
            return Instant.ofEpochMilli(ScheduleEngine(FakeClock()).nextFires(schedule, midnightUtc, n = 1).single())
        } finally {
            TimeZone.setDefault(before)
        }
    }

    @Test
    fun `given a phone in India when a daily time is armed then it fires at that time there`() {
        assertEquals(Instant.parse("2026-03-01T02:00:00Z"), nextFire("Asia/Kolkata"))
    }

    @Test
    fun `given a phone on UTC when a daily time is armed then it fires at that time`() {
        assertEquals(Instant.parse("2026-03-01T07:30:00Z"), nextFire("UTC"))
    }
}
