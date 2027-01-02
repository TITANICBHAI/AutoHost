package app.autohost.schedule

import app.autohost.core.common.FakeClock
import app.autohost.core.data.db.TriggerRuleEntity
import app.autohost.core.engine.schedule.ScheduleEngine
import app.autohost.core.model.TriggerRule
import java.time.Instant
import java.util.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    // "Repeat every" with a start time: every 5 hours from 05:00, on a UTC phone.

    private fun at(text: String) = Instant.parse("2026-03-$text:00Z").toEpochMilli()

    private fun fromFive(daily: Boolean, savedAt: Long, nowMs: Long, n: Int): List<Long> = ScheduleEngine(FakeClock()).nextFires(
        TimedTriggers.repeatFrom("trig-r4", "t", 300, "05:00", daily, startedAtMs = savedAt, nowMs = nowMs, zone = "UTC"),
        nowMs,
        n = n,
    )

    @Test
    fun `given a repeat that starts again each day then nothing runs at 1am and the next day begins at the start time`() {
        assertEquals(
            listOf(at("01T05:00"), at("01T10:00"), at("01T15:00"), at("01T20:00"), at("02T05:00"), at("02T10:00")),
            fromFive(daily = true, savedAt = at("01T00:00"), nowMs = at("01T00:00"), n = 6),
        )
    }

    @Test
    fun `given a repeat that keeps counting then 1am is followed by 6am`() {
        assertEquals(
            listOf(at("01T10:00"), at("01T15:00"), at("01T20:00"), at("02T01:00"), at("02T06:00")),
            fromFive(daily = false, savedAt = at("01T00:00"), nowMs = at("01T05:00"), n = 5),
        )
    }

    @Test
    fun `given a repeat that keeps counting when saved before its start then the first run is the start time`() {
        assertEquals(listOf(at("01T05:00")), fromFive(daily = false, savedAt = at("01T03:00"), nowMs = at("01T03:00"), n = 1))
    }

    @Test
    fun `given a repeat saved after its start then it joins at the next time of the sequence`() {
        val saved = at("01T15:30")
        assertEquals(listOf(at("01T20:00"), at("02T05:00")), fromFive(daily = true, savedAt = saved, nowMs = saved, n = 2))
        assertEquals(listOf(at("01T20:00"), at("02T01:00")), fromFive(daily = false, savedAt = saved, nowMs = saved, n = 2))
    }

    private fun stored(params: String) = TimedTriggers.intervalOf(
        "trig-r5", "t", Json.parseToJsonElement(params).jsonObject, startedAtMs = 1_000_000, nowMs = 1_000_000, zone = "UTC",
    )

    @Test
    fun `given a stored repeat then its start and mode are read and an old one without a start is unchanged`() {
        assertEquals(TimedTriggers.repeatOf("trig-r5", "t", 5, startedAtMs = 1_000_000), stored("""{"minutes":5}"""))
        assertEquals(listOf("05:00", "17:00"), stored("""{"minutes":720,"start":"05:00","mode":"daily"}""")!!.times)
        assertEquals("interval", stored("""{"minutes":720,"start":"00:00","mode":"nonstop"}""")!!.type)
        assertNull(stored("""{"minutes":0,"start":"05:00"}"""))
        assertNull(stored("{}"))
    }

    @Test
    fun `given what is typed then the editor names the times that will run`() {
        assertEquals(
            "Runs at 05:00, 10:00, 15:00, 20:00, then 05:00 again the next day.",
            RepeatTimes.preview("05:00", 300, daily = true),
        )
        assertEquals(
            "Runs at 05:00, 10:00, 15:00, 20:00, 01:00, 06:00, and keeps counting.",
            RepeatTimes.preview("05:00", 300, daily = false),
        )
        assertEquals(
            "Runs at 00:00, 01:00, 02:00, 03:00, 04:00, 05:00 ... 23:00, then 00:00 again the next day.",
            RepeatTimes.preview("00:00", 60, daily = true),
        )
        assertEquals("", RepeatTimes.preview("5", 300, daily = true))
        assertEquals("", RepeatTimes.preview("05:00", 0, daily = false))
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
