package app.autohost.ui2.macro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Without these grants the trigger runtime records DROPPED_NO_GRANT and the macro never starts. */
class MacroTriggerGrantsTest {

    private fun permissions(vararg sources: String) =
        MacroTriggerGrants.records(sources.toList()) { "print" }.map { it.permission }

    @Test
    fun `given a phone event when saved then the event permission is granted`() {
        assertEquals(listOf("device.events"), permissions("power.connected"))
        assertEquals(listOf("device.events"), permissions("app.entered"))
    }

    @Test
    fun `given a notification trigger when saved then the notification permission is granted`() {
        assertEquals(listOf("device.notifications"), permissions("notification.posted"))
    }

    @Test
    fun `given a timed or host trigger when saved then nothing is granted`() {
        assertTrue(permissions("time.daily", "time.daily", "time.delay", "external").isEmpty())
    }
}
