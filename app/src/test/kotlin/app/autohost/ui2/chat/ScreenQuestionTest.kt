package app.autohost.ui2.chat

import app.autohost.core.common.FakeClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * INT-B5: the one request that goes from the floating ball to the agent chat. It is taken once, only while fresh, and a newer
 * one replaces an older one, so a request nobody picked up cannot switch anything on later.
 */
class ScreenQuestionTest {

    private val clock = FakeClock()
    private val question = ScreenQuestion(clock)

    @Test fun `with nothing offered nothing is taken`() {
        assertNull(question.request.value)
        assertNull(question.take())
    }

    @Test fun `a fresh request is taken once and then it is gone`() {
        question.offer("com.example.video")
        assertEquals("com.example.video", question.request.value?.pkg)
        assertEquals("com.example.video", question.take()?.pkg)
        assertNull("it cannot apply twice", question.take())
        assertNull("and the chat is told it is gone", question.request.value)
    }

    @Test fun `a request that waited longer than a minute is dropped and forgotten`() {
        question.offer("com.example.video")
        clock.advance(ScreenQuestion.FRESH_MS + 1)
        assertNull(question.take())
        assertNull(question.request.value)
    }

    @Test fun `a newer request replaces an older one, and an unknown app is still a request`() {
        question.offer("com.example.video")
        question.offer("")
        assertEquals("", question.take()?.pkg)
    }
}
