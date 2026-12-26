package app.autohost.ui2.macro

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeEntryTest {

    @Test
    fun `given a picked hour and minute then it is written with two digits`() {
        assertEquals("07:05", TimeEntry.format(7, 5))
        assertEquals("23:59", TimeEntry.format(23, 59))
    }

    @Test
    fun `given what the box holds then the clock opens on its last time`() {
        assertEquals(7 to 30, TimeEntry.start("07:30"))
        assertEquals(18 to 0, TimeEntry.start("09:00, 18:00"))
        assertEquals(TimeEntry.DEFAULT, TimeEntry.start(""))
        assertEquals(TimeEntry.DEFAULT, TimeEntry.start("half past seven"))
        assertEquals(TimeEntry.DEFAULT, TimeEntry.start("25:00"))
    }

    @Test
    fun `given several times when one is added then the list grows and never repeats`() {
        assertEquals("09:00", TimeEntry.added("", "09:00"))
        assertEquals("09:00, 18:00", TimeEntry.added("09:00", "18:00"))
        assertEquals("09:00, 18:00", TimeEntry.added("09:00, 18:00", "09:00"))
    }
}
