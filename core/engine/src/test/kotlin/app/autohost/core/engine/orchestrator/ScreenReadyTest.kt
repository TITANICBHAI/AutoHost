package app.autohost.core.engine.orchestrator

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenReadyTest {

    private class FakeScreen(
        var on: Boolean = false,
        var isLocked: Boolean = false,
        private val isSecure: Boolean = false,
        private val wakes: Boolean = true,
        private val swipeOpens: Boolean = false,
        private val keypad: Boolean = true,
        private val rightPin: String = "2468",
        private val wakesAgain: Boolean = false,
    ) : ScreenPort {
        val done = mutableListOf<String>()

        override fun wakeAgain() {
            if (wakesAgain) {
                done += "wake again"
                on = true
            }
        }

        override fun screenOn() = on

        override fun locked() = isLocked

        override fun secure() = isSecure

        override fun wake() {
            done += "wake"
            if (wakes) on = true
        }

        override fun swipeUp() {
            done += "swipe"
            if (swipeOpens) isLocked = false
        }

        override fun typePin(pin: String): Boolean {
            if (!keypad) return false
            done += "type"
            if (pin == rightPin) isLocked = false
            return true
        }

        override fun rest(lockAgain: Boolean) {
            done += if (lockAgain) "rest+lock" else "rest"
        }
    }

    private class FakePin(private val value: String? = null) : UnlockPin {
        var marked = false

        override fun pin() = value.takeUnless { marked }

        override fun trying() {
            marked = true
        }

        override fun settled() {
            marked = false
        }
    }

    private fun ready(screen: FakeScreen, pin: FakePin = FakePin()) = ScreenReady(screen, pin)

    @Test
    fun `a phone that is off and not locked is woken and let go afterwards without locking`() = runTest {
        val screen = FakeScreen()
        val ready = ready(screen)

        assertEquals(ScreenReady.Result.Ready, ready.open())
        ready.close()

        assertEquals(listOf("wake", "rest"), screen.done)
    }

    @Test
    fun `a screen the first way leaves off is woken the second way`() = runTest {
        val screen = FakeScreen(wakes = false, wakesAgain = true)

        assertEquals(ScreenReady.Result.Ready, ready(screen).open())
        assertEquals(listOf("wake", "wake again"), screen.done)
    }

    @Test
    fun `a swipe lock is swiped away and put back after the run`() = runTest {
        val screen = FakeScreen(isLocked = true, swipeOpens = true)
        val ready = ready(screen)

        assertEquals(ScreenReady.Result.Ready, ready.open())
        ready.close()

        assertEquals(listOf("wake", "swipe", "rest+lock"), screen.done)
    }

    @Test
    fun `a secure lock with no saved PIN blocks the run and the screen is let go`() = runTest {
        val screen = FakeScreen(isLocked = true, isSecure = true)

        assertEquals(ScreenReady.Result.Blocked("SECURE_LOCK"), ready(screen).open())
        assertEquals(listOf("wake", "swipe", "rest"), screen.done)
    }

    @Test
    fun `the saved PIN opens a secure lock and the phone is locked again afterwards`() = runTest {
        val screen = FakeScreen(isLocked = true, isSecure = true)
        val pin = FakePin("2468")
        val ready = ready(screen, pin)

        assertEquals(ScreenReady.Result.Ready, ready.open())
        ready.close()

        assertEquals(listOf("wake", "swipe", "type", "rest+lock"), screen.done)
        assertEquals("2468", pin.pin())
    }

    @Test
    fun `a wrong PIN is typed once and never again`() = runTest {
        val screen = FakeScreen(isLocked = true, isSecure = true)
        val pin = FakePin("1111")
        val ready = ready(screen, pin)

        assertEquals(ScreenReady.Result.Blocked("UNLOCK_PIN_REFUSED"), ready.open())
        assertEquals(ScreenReady.Result.Blocked("SECURE_LOCK"), ready.open())

        assertEquals(1, screen.done.count { it == "type" })
        assertEquals(null, pin.pin())
    }

    @Test
    fun `with no keypad nothing is typed and the saved PIN is kept`() = runTest {
        val screen = FakeScreen(isLocked = true, isSecure = true, keypad = false)
        val pin = FakePin("2468")

        assertEquals(ScreenReady.Result.Blocked("SECURE_LOCK"), ready(screen, pin).open())
        assertEquals("2468", pin.pin())
    }

    @Test
    fun `a phone that opens on a swipe despite its lock is not sent the PIN`() = runTest {
        val screen = FakeScreen(isLocked = true, isSecure = true, swipeOpens = true)

        assertEquals(ScreenReady.Result.Ready, ready(screen, FakePin("2468")).open())
        assertEquals(listOf("wake", "swipe"), screen.done)
    }

    @Test
    fun `a screen that does not come on blocks the run`() = runTest {
        val screen = FakeScreen(wakes = false)

        assertEquals(ScreenReady.Result.Blocked("SCREEN_LOCKED"), ready(screen).open())
    }

    @Test
    fun `a phone the person asked to keep open is not locked when the run ends`() = runTest {
        val screen = FakeScreen(isLocked = true, swipeOpens = true)
        val ready = ready(screen)
        ready.open()

        ready.keepUnlocked()
        ready.close()

        assertEquals(listOf("wake", "swipe", "rest"), screen.done)
    }

    @Test
    fun `the phone is locked again only when the last run that needed it has ended`() = runTest {
        val screen = FakeScreen(isLocked = true, swipeOpens = true)
        val ready = ready(screen)
        ready.open()
        ready.open()

        ready.close()
        assertEquals(listOf("wake", "swipe", "wake"), screen.done)
        ready.close()
        assertEquals(listOf("wake", "swipe", "wake", "rest+lock"), screen.done)
    }
}
