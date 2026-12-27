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
    ) : ScreenPort {
        val done = mutableListOf<String>()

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

        override fun rest(lockAgain: Boolean) {
            done += if (lockAgain) "rest+lock" else "rest"
        }
    }

    @Test
    fun `a phone that is off and not locked is woken and let go afterwards without locking`() = runTest {
        val screen = FakeScreen()
        val ready = ScreenReady(screen)

        assertEquals(ScreenReady.Result.Ready, ready.open())
        ready.close()

        assertEquals(listOf("wake", "rest"), screen.done)
    }

    @Test
    fun `a swipe lock is swiped away and put back after the run`() = runTest {
        val screen = FakeScreen(isLocked = true, swipeOpens = true)
        val ready = ScreenReady(screen)

        assertEquals(ScreenReady.Result.Ready, ready.open())
        ready.close()

        assertEquals(listOf("wake", "swipe", "rest+lock"), screen.done)
    }

    @Test
    fun `a secure lock blocks the run and the screen is let go`() = runTest {
        val screen = FakeScreen(isLocked = true, isSecure = true)

        assertEquals(ScreenReady.Result.Blocked("SECURE_LOCK"), ScreenReady(screen).open())
        assertEquals(listOf("wake", "swipe", "rest"), screen.done)
    }

    @Test
    fun `a screen that does not come on blocks the run`() = runTest {
        val screen = FakeScreen(wakes = false)

        assertEquals(ScreenReady.Result.Blocked("SCREEN_LOCKED"), ScreenReady(screen).open())
    }

    @Test
    fun `the phone is locked again only when the last run that needed it has ended`() = runTest {
        val screen = FakeScreen(isLocked = true, swipeOpens = true)
        val ready = ScreenReady(screen)
        ready.open()
        ready.open()

        ready.close()
        assertEquals(listOf("wake", "swipe", "wake"), screen.done)
        ready.close()
        assertEquals(listOf("wake", "swipe", "wake", "rest+lock"), screen.done)
    }
}
