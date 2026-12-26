package app.autohost.ui2.macro

import app.autohost.core.common.FakeClock
import app.autohost.core.model.Bounds
import app.autohost.core.model.UiNode
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INT-N2: the watcher that keeps the newest screen of one other app so a person can pick an element from it. Everything the
 * phone provides is a fake here, and the clock is controlled, so the rules (only the chosen app, only while it is in front,
 * memory only, ten minutes at most) are checked without a phone.
 */
class ScreenPeekTest {

    private val chosen = "com.example.video"

    /** What the fake phone shows. Fields are volatile because the polling test reads them from another thread. */
    private class Phone {
        @Volatile var accessibilityOn = true
        @Volatile var front = ""
        @Volatile var screen: List<UiNode> = emptyList()
        @Volatile var canOpen = true
        val opened = mutableListOf<String>()
        val reads = AtomicInteger()
    }

    private val phone = Phone()
    private val clock = FakeClock()
    private val scopes = mutableListOf<CoroutineScope>()
    private val announced = mutableListOf<Int>()

    @After fun stopLooking() {
        scopes.forEach { it.cancel() }
    }

    /**
     * Unconfined means the first look happens inside start(), and the hour between looks means no other look ever happens by
     * itself: the tests ask for each further look with sample().
     */
    private fun watcher(pollMs: Long = 3_600_000L, dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined): ScreenPeek {
        val scope = CoroutineScope(Job() + dispatcher)
        scopes += scope
        return ScreenPeek(
            clock = clock,
            scope = scope,
            ready = { phone.accessibilityOn },
            foreground = { phone.front },
            read = { _ ->
                phone.reads.incrementAndGet()
                phone.screen
            },
            openApp = { pkg ->
                phone.opened += pkg
                phone.canOpen
            },
            pollMs = pollMs,
            onCaptured = { announced += it },
        )
    }

    private fun screenOf(vararg labels: String): List<UiNode> = labels.mapIndexed { i, label ->
        UiNode(i, -1, 0, chosen, "android.widget.TextView", "", label, "", Bounds(0, i * 10, 100, i * 10 + 9), setOf("visible"))
    }

    @Test fun `no app chosen starts nothing`() {
        val peek = watcher()
        assertEquals(PeekStart.NO_APP, peek.start(""))
        assertEquals(PeekStart.NO_APP, peek.start("   "))
        assertEquals("", peek.watching)
        assertTrue(phone.opened.isEmpty())
    }

    @Test fun `accessibility off starts nothing and opens nothing`() {
        phone.accessibilityOn = false
        val peek = watcher()
        assertEquals(PeekStart.NEEDS_ACCESSIBILITY, peek.start(chosen))
        assertEquals("", peek.watching)
        assertTrue("the app is not opened when nothing could be seen in it", phone.opened.isEmpty())
        assertEquals(0, phone.reads.get())
    }

    @Test fun `starting opens the app and watches it`() {
        val peek = watcher()
        assertEquals(PeekStart.OPENED, peek.start(chosen))
        assertEquals(listOf(chosen), phone.opened)
        assertEquals(chosen, peek.watching)
        assertTrue("nothing is seen before the app is in front", peek.latest().isEmpty())
        assertEquals("and nothing is read before then either", 0, phone.reads.get())
    }

    @Test fun `an app that cannot be opened from here is still watched`() {
        phone.canOpen = false
        val peek = watcher()
        assertEquals(PeekStart.OPEN_IT_YOURSELF, peek.start(chosen))
        assertEquals(chosen, peek.watching)
    }

    @Test fun `the newest screen of the app is kept while it is in front`() {
        val peek = watcher()
        peek.start(chosen)
        phone.front = chosen
        phone.screen = screenOf("first")
        assertTrue(peek.sample())
        assertEquals(listOf("first"), peek.latest().map { it.text })
        phone.screen = screenOf("second", "third")
        assertTrue(peek.sample())
        assertEquals(listOf("second", "third"), peek.latest().map { it.text })
    }

    @Test fun `a screen of another app is never read`() {
        val peek = watcher()
        peek.start(chosen)
        phone.front = "com.other.app"
        phone.screen = screenOf("someone else's messages")
        assertTrue(peek.sample())
        assertEquals(0, phone.reads.get())
        assertTrue(peek.latest().isEmpty())
    }

    @Test fun `leaving the app keeps the last screen it showed`() {
        val peek = watcher()
        peek.start(chosen)
        phone.front = chosen
        phone.screen = screenOf("the screen I mean")
        peek.sample()
        phone.front = "app.autohost"
        phone.screen = screenOf("AutoHost itself")
        assertTrue(peek.sample())
        assertEquals(listOf("the screen I mean"), peek.latest().map { it.text })
        assertEquals("AutoHost's own screen was not read", 1, phone.reads.get())
    }

    @Test fun `an empty reading does not replace what was seen`() {
        val peek = watcher()
        peek.start(chosen)
        phone.front = chosen
        phone.screen = screenOf("kept")
        peek.sample()
        phone.screen = emptyList()
        assertTrue(peek.sample())
        assertEquals(listOf("kept"), peek.latest().map { it.text })
    }

    @Test fun `a huge screen is cut to the node limit`() {
        val peek = watcher()
        peek.start(chosen)
        phone.front = chosen
        phone.screen = screenOf(*Array(ScreenPeek.MAX_NODES + 100) { "item $it" })
        peek.sample()
        assertEquals(ScreenPeek.MAX_NODES, peek.latest().size)
    }

    @Test fun `watching another app drops what the first one showed`() {
        val peek = watcher()
        peek.start(chosen)
        phone.front = chosen
        phone.screen = screenOf("old")
        peek.sample()
        assertEquals(PeekStart.OPENED, peek.start("com.example.other"))
        assertEquals("com.example.other", peek.watching)
        assertTrue(peek.latest().isEmpty())
    }

    @Test fun `stopping forgets everything and ends the watch`() {
        val peek = watcher()
        peek.start(chosen)
        phone.front = chosen
        phone.screen = screenOf("private")
        peek.sample()
        peek.stop()
        assertEquals("", peek.watching)
        assertTrue(peek.latest().isEmpty())
        val reads = phone.reads.get()
        assertFalse("a stopped watch does not look again", peek.sample())
        assertEquals(reads, phone.reads.get())
    }

    @Test fun `a watch ends after ten minutes and forgets what it saw`() {
        val peek = watcher()
        peek.start(chosen)
        phone.front = chosen
        phone.screen = screenOf("seen")
        peek.sample()
        clock.advance(ScreenPeek.MAX_WATCH_MS - 1)
        assertTrue("still within the ten minutes", peek.sample())
        clock.advance(1)
        assertFalse("ten minutes are up", peek.sample())
        assertEquals("", peek.watching)
        assertTrue(peek.latest().isEmpty())
    }

    @Test fun `given a timer when it runs out then that screen is kept and announced once`() {
        val peek = watcher()
        peek.start(chosen, 8_000)
        phone.front = chosen
        phone.screen = screenOf("too early")
        peek.sample()
        clock.advance(7_999)
        peek.sample()
        assertEquals(0, peek.captureCount.value)
        phone.screen = screenOf("the screen I mean", "a second thing")
        clock.advance(1)
        assertTrue(peek.sample())
        assertEquals(1, peek.captureCount.value)
        assertEquals(listOf(2), announced)
        phone.screen = screenOf("later")
        val reads = phone.reads.get()
        assertTrue(peek.sample())
        assertEquals("a kept screen is not read over", reads, phone.reads.get())
        assertEquals(listOf("the screen I mean", "a second thing"), peek.latest().map { it.text })
        assertEquals(listOf(2), announced)
    }

    @Test fun `given nothing seen at the deadline when the app shows later then that first screen is kept`() {
        val peek = watcher()
        peek.start(chosen, 5_000)
        clock.advance(6_000)
        peek.sample()
        assertEquals(0, peek.captureCount.value)
        phone.front = chosen
        phone.screen = screenOf("late")
        peek.sample()
        assertEquals(1, peek.captureCount.value)
        assertEquals(listOf(1), announced)
    }

    @Test fun `given the list was already asked for when the timer runs out then nothing is announced`() {
        val peek = watcher()
        peek.start(chosen, 5_000)
        phone.front = chosen
        phone.screen = screenOf("seen")
        peek.sample()
        peek.returned()
        clock.advance(6_000)
        peek.sample()
        assertEquals(0, peek.captureCount.value)
        assertTrue(announced.isEmpty())
    }

    @Test fun `given no timer when time passes then nothing is captured`() {
        val peek = watcher()
        peek.start(chosen)
        phone.front = chosen
        phone.screen = screenOf("seen")
        clock.advance(60_000)
        peek.sample()
        assertEquals(0, peek.captureCount.value)
        assertTrue(announced.isEmpty())
    }

    @Test fun `the polling loop keeps looking until it is stopped`() {
        phone.front = chosen
        phone.screen = screenOf("on screen")
        val peek = watcher(pollMs = 5L, dispatcher = Dispatchers.Default)
        peek.start(chosen)
        waitUntil("three looks") { phone.reads.get() >= 3 }
        assertEquals(listOf("on screen"), peek.latest().map { it.text })
        peek.stop()
        val after = phone.reads.get()
        Thread.sleep(60)
        assertTrue("at most the look that was already under way finishes", phone.reads.get() <= after + 1)
        assertTrue(peek.latest().isEmpty())
    }

    @Test fun `the person is awaited from the moment the watch starts`() {
        val peek = watcher()
        assertFalse("nothing is awaited before a watch", peek.awaitingReturn.value)
        peek.start(chosen)
        assertTrue(peek.awaitingReturn.value)
    }

    @Test fun `an app that cannot be opened from here is awaited too, but a refused start awaits nothing`() {
        phone.canOpen = false
        val peek = watcher()
        peek.start(chosen)
        assertTrue(peek.awaitingReturn.value)
        peek.stop()
        phone.accessibilityOn = false
        assertEquals(PeekStart.NEEDS_ACCESSIBILITY, peek.start(chosen))
        assertEquals(PeekStart.NO_APP, peek.start(""))
        assertFalse(peek.awaitingReturn.value)
    }

    @Test fun `coming back keeps the watch and what it saw but ends the wait`() {
        val peek = watcher()
        peek.start(chosen)
        phone.front = chosen
        phone.screen = screenOf("seen")
        peek.sample()
        peek.returned()
        assertFalse(peek.awaitingReturn.value)
        assertEquals(chosen, peek.watching)
        assertEquals(listOf("seen"), peek.latest().map { it.text })
    }

    @Test fun `stopping, the ten minute limit and a new watch each settle the wait`() {
        val peek = watcher()
        peek.start(chosen)
        peek.stop()
        assertFalse("stopped", peek.awaitingReturn.value)
        peek.start(chosen)
        clock.advance(ScreenPeek.MAX_WATCH_MS)
        peek.sample()
        assertFalse("ten minutes up", peek.awaitingReturn.value)
        peek.start(chosen)
        peek.returned()
        peek.start(chosen)
        assertTrue("a new watch awaits again", peek.awaitingReturn.value)
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("timed out waiting for $what")
            Thread.sleep(5)
        }
    }
}
