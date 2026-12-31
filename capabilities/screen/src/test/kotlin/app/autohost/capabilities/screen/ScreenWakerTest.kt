package app.autohost.capabilities.screen

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** S09-11: a wake counts only once the screen is on. */
class ScreenWakerTest {

    private var on = false
    private val tried = mutableListOf<String>()

    private fun way(name: String, works: Boolean = false, refused: Boolean = false): () -> Unit = {
        tried += name
        if (refused) throw SecurityException("no")
        if (works) on = true
    }

    private fun wake(vararg ways: () -> Unit) = runBlocking { ScreenWaker.wake({ on }, ways.toList(), pause = {}) }

    @Test fun `given a screen already on then nothing is tried`() {
        on = true

        assertEquals(true to emptyList<String>(), wake(way("first")) to tried)
    }

    @Test fun `given the first way works then the second is left alone`() {
        assertEquals(true to listOf("first"), wake(way("first", works = true), way("second")) to tried)
    }

    @Test fun `given the first way does nothing then the second is tried`() {
        assertEquals(true to listOf("first", "second"), wake(way("first"), way("second", works = true)) to tried)
    }

    @Test fun `given the first way is refused then the second is still tried`() {
        val woke = wake(way("first", refused = true), way("second", works = true))

        assertEquals(true to listOf("first", "second"), woke to tried)
    }

    @Test fun `given no way works then it says so`() {
        assertEquals(false to listOf("first", "second"), wake(way("first"), way("second")) to tried)
    }
}
