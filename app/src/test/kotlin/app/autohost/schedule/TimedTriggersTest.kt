package app.autohost.schedule

import app.autohost.core.common.FakeClock
import app.autohost.core.data.db.TriggerRuleEntity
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

    private val delayRule = TriggerRuleEntity(
        ruleId = "r2", taskId = "t", source = "time.delay", paramsJson = """{"seconds":60}""", cooldownSeconds = 0,
        debounceMs = 0, busyPolicy = "drop", queueMax = 1, enabled = true, armed = false, createdAt = 1_000_000, updatedAt = 1_000_000,
    )

    private fun delayFires(startedAtMs: Long, nowMs: Long): List<Long> =
        ScheduleEngine(FakeClock()).nextFires(TimedTriggers.delayOf("trig-r2", "t", 60, startedAtMs), nowMs, n = 2)

    @Test
    fun `given a delay when it is armed again later then the moment does not move`() {
        assertEquals(listOf(1_060_000L), delayFires(startedAtMs = 1_000_000, nowMs = 1_000_000))
        assertEquals(listOf(1_060_000L), delayFires(startedAtMs = 1_000_000, nowMs = 1_045_000))
    }

    @Test
    fun `given a delay that has fired when it is armed again then nothing is left to run`() {
        assertEquals(emptyList<Long>(), delayFires(startedAtMs = 1_000_000, nowMs = 1_060_000))
    }

    @Test
    fun `given a delay when it is switched back on then the countdown starts again`() {
        val off = TimedTriggers.switched(delayRule, on = false, nowMs = 2_000_000)
        assertEquals(1_000_000L, off.createdAt)
        val on = TimedTriggers.switched(off, on = true, nowMs = 3_000_000)
        assertEquals(3_000_000L, on.createdAt)
        assertEquals(true, on.enabled)
    }

    @Test
    fun `given a daily rule when it is switched on then its creation time is kept`() {
        val daily = delayRule.copy(source = "time.daily", enabled = false)
        assertEquals(1_000_000L, TimedTriggers.switched(daily, on = true, nowMs = 3_000_000).createdAt)
    }

    private fun repeatFires(nowMs: Long): List<Long> =
        ScheduleEngine(FakeClock()).nextFires(TimedTriggers.repeatOf("trig-r3", "t", 5, startedAtMs = 1_000_000), nowMs, n = 2)

    @Test
    fun `given a repeating rule when it is armed again later then the moments do not move`() {
        assertEquals(listOf(1_300_000L, 1_600_000L), repeatFires(nowMs = 1_000_000))
        assertEquals(listOf(1_300_000L, 1_600_000L), repeatFires(nowMs = 1_250_000))
        assertEquals(listOf(1_600_000L, 1_900_000L), repeatFires(nowMs = 1_300_000))
    }

    @Test
    fun `given a repeating rule when it is switched back on then it counts from that moment`() {
        val repeat = delayRule.copy(source = "time.interval", paramsJson = """{"minutes":5}""", enabled = false)
        assertEquals(3_000_000L, TimedTriggers.switched(repeat, on = true, nowMs = 3_000_000).createdAt)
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
