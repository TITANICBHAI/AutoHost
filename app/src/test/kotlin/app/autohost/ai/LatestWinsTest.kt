package app.autohost.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** INT-L0: the start-up read of the saved AI settings and a refresh from the AI settings screen must never put an old answer back. */
class LatestWinsTest {

    @Test fun `before anything is published the starting value shows`() {
        val holder = LatestWins("blank")
        assertEquals("blank", holder.value)
    }

    @Test fun `reads that finish in the order they started keep the newest answer`() {
        val holder = LatestWins("blank")
        val first = holder.start()
        assertTrue(holder.publish(first, "one"))
        val second = holder.start()
        assertTrue(holder.publish(second, "two"))
        assertEquals("two", holder.value)
    }

    @Test fun `a slower older read cannot put its old answer back`() {
        val holder = LatestWins("blank")
        val older = holder.start() // the start-up read begins, and is slow
        val newer = holder.start() // the person opens AI settings: a refresh begins and finishes first
        assertTrue(holder.publish(newer, "from the screen"))
        assertFalse("the older read finished last, so it is dropped", holder.publish(older, "from the start-up read"))
        assertEquals("from the screen", holder.value)
    }

    @Test fun `a read that started later wins even when it finishes first and the older one finishes after`() {
        val holder = LatestWins(0)
        val tickets = List(3) { holder.start() }
        assertTrue(holder.publish(tickets[2], 3))
        assertFalse(holder.publish(tickets[0], 1))
        assertFalse(holder.publish(tickets[1], 2))
        assertEquals(3, holder.value)
    }
}
