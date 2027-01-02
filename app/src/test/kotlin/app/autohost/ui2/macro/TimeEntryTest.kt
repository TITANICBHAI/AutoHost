package app.autohost.ui2.macro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    /** What the box holds after [keys] are typed one at a time at the end. */
    private fun type(keys: String, many: Boolean = true, into: String = ""): String = keys.fold(into) { box, key ->
        TimeEntry.typed(box, box + key, box.length + 1, many).text
    }

    @Test
    fun `given only digits then the colons and commas are put in`() {
        assertEquals("09:00", type("0900"))
        assertEquals("09:00, 18:00", type("09001800"))
        assertEquals("09:30", type("930"))
        assertEquals("20:00, 05:07", type("200057"))
    }

    @Test
    fun `given a colon, comma or space typed by hand then it is not doubled`() {
        assertEquals("09:30", type("9:30"))
        assertEquals("01:30", type("1:30"))
        assertEquals("09:00, 18:00", type("09:00, 18:00"))
        assertEquals("07:00, 08:00, ", type("7,8,"))
        assertEquals("02:00, ", type("2 "))
    }

    @Test
    fun `given digits that cannot be a time together then they are split into hour and minute`() {
        assertEquals("02:5", type("25"))
        assertEquals("02:09", type("29"))
    }

    @Test
    fun `given a box for one time then no second time is started`() {
        assertEquals("09:00", type("09005,", many = false))
    }

    @Test
    fun `given the colon was deleted then the next digit brings it back`() {
        assertEquals("09:3", type("3", into = "09"))
        assertEquals("09:00, 1", type("1", into = "09:00,"))
    }

    @Test
    fun `given deleting, pasting or typing in the middle then nothing is reshaped`() {
        assertEquals(TimeText("09:0", 4), TimeEntry.typed("09:00", "09:0", 4, many = true))
        assertEquals(TimeText("9000", 4), TimeEntry.typed("", "9000", 4, many = true))
        assertEquals(TimeText("109:00", 1), TimeEntry.typed("09:00", "109:00", 1, many = true))
    }

    @Test
    fun `given the cursor on a time then that is the one the clock changes`() {
        val box = "09:00, 18:00"
        assertEquals("09:00", TimeEntry.timeAt(box, 0))
        assertEquals("09:00", TimeEntry.timeAt(box, 5))
        assertNull(TimeEntry.timeAt(box, 6))
        assertEquals("18:00", TimeEntry.timeAt(box, 9))
        assertNull(TimeEntry.timeAt("", 0))
        assertNull(TimeEntry.timeAt("09:00, 18", 9))
        assertEquals(TimeText("07:15, 18:00", 5), TimeEntry.changed(box, 2, "07:15"))
        assertEquals(TimeText("09:00, 21:45", 12), TimeEntry.changed(box, 12, "21:45"))
        assertEquals(TimeText("18:00", 5), TimeEntry.changed(box, 0, "18:00"))
    }

    @Test
    fun `given a one digit hour then it counts as the same time with two`() {
        assertEquals("05:00", TimeEntry.padded("5:00"))
        assertEquals("7:5", TimeEntry.padded("7:5"))
        assertEquals(listOf("05:00", "18:00"), MacroCompiler.times("5:00, 18:00"))
    }
}
