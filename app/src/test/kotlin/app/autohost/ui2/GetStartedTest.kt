package app.autohost.ui2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GetStartedTest {

    @Test fun `a fresh install has exactly one required step and it comes first`() {
        val steps = GetStarted.steps(LiveAccess(), SetupFacts())
        assertEquals(StepId.ACCESSIBILITY, steps.first().id)
        assertEquals(1, steps.count { it.level == Level.REQUIRED })
        assertEquals(1, GetStarted.requiredLeft(steps))
        assertEquals(StepId.ACCESSIBILITY, GetStarted.next(steps)!!.id)
        assertTrue(GetStarted.needsAttention(steps, SetupFacts()))
    }

    @Test fun `no step asks for a computer or cable`() {
        GetStarted.steps(LiveAccess(), SetupFacts()).forEach {
            val text = (it.title + it.why + it.button).lowercase()
            // "No computer needed" is allowed; asking for one (adb, usb, plug in, from a computer, pc) is not.
            assertFalse(it.id.name, listOf("adb", "usb", "plug", "from a computer", "your pc", "connect to a computer").any { bad -> text.contains(bad) })
        }
    }

    @Test fun `accessibility on moves the highlight to the recommended steps`() {
        val steps = GetStarted.steps(LiveAccess(accessibilityOn = true), SetupFacts())
        assertEquals(0, GetStarted.requiredLeft(steps))
        assertEquals(StepId.KEEP_ALIVE, GetStarted.next(steps)!!.id)
    }

    @Test fun `once required and recommended steps are done nothing is highlighted`() {
        val live = LiveAccess(accessibilityOn = true, batteryExempt = true)
        val steps = GetStarted.steps(live, SetupFacts(hasTasks = true, onboarded = true))
        assertNull(GetStarted.next(steps))
        assertFalse(GetStarted.needsAttention(steps, SetupFacts(hasTasks = true, onboarded = true)))
    }

    @Test fun `not having finished the checklist still nudges even when the switch is on`() {
        val steps = GetStarted.steps(LiveAccess(accessibilityOn = true), SetupFacts(onboarded = false))
        assertTrue(GetStarted.needsAttention(steps, SetupFacts(onboarded = false)))
    }

    @Test fun `optional steps never block and counts add up`() {
        val steps = GetStarted.steps(LiveAccess(accessibilityOn = true, notificationAccessOn = true), SetupFacts(aiConfigured = true))
        assertTrue(steps.filter { it.level == Level.OPTIONAL }.none { it.id == StepId.ACCESSIBILITY })
        val (done, total) = GetStarted.counts(steps)
        assertEquals(steps.size, total)
        assertEquals(steps.count { it.done }, done)
        assertEquals(setOf("OPEN_ACCESSIBILITY_SETTINGS", "BATTERY_EXEMPTION", "OPEN_NOTIFICATION_LISTENER_SETTINGS", "SELECT_IME", "OPEN_AI_SETTINGS", "ADD_TASK"), steps.map { it.action }.toSet())
    }

    @Test fun `the keyboard step asks to turn it on first and to choose it second`() {
        val off = GetStarted.steps(LiveAccess(), SetupFacts()).single { it.id == StepId.KEYBOARD }
        assertEquals("Turn on", off.button)
        assertTrue(off.title.startsWith("Turn on"))
        assertFalse(off.done)
        val on = GetStarted.steps(LiveAccess(keyboardEnabled = true), SetupFacts()).single { it.id == StepId.KEYBOARD }
        assertEquals("Choose", on.button)
        assertTrue(on.title.startsWith("Choose"))
        assertFalse(on.done)
        assertEquals("SELECT_IME", off.action)
        assertEquals("SELECT_IME", on.action)
    }

    @Test fun `where AutoHost can borrow the keyboard, switching it on finishes the step`() {
        val off = GetStarted.steps(LiveAccess(keyboardBorrowable = true), SetupFacts()).single { it.id == StepId.KEYBOARD }
        assertEquals("Turn on", off.button)
        assertFalse(off.done)
        val on = GetStarted.steps(LiveAccess(keyboardEnabled = true, keyboardBorrowable = true), SetupFacts()).single { it.id == StepId.KEYBOARD }
        assertTrue(on.title.startsWith("Turn on"))
        assertTrue(on.done)
    }

    @Test fun `choosing the keyboard finishes its step`() {
        val chosen = GetStarted.steps(LiveAccess(keyboardSelected = true), SetupFacts()).single { it.id == StepId.KEYBOARD }
        assertTrue(chosen.done)
        assertEquals("Choose", chosen.button)
    }
}
