package app.autohost.service

import app.autohost.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusCardTest {

    @Test fun `a running task can be stopped from the card, also without accessibility`() {
        for (canTouch in listOf(true, false)) {
            val card = StatusCard.of(running = true, canTouch = canTouch)
            assertEquals(R.string.run_notification_title, card.title)
            assertTrue(card.stop)
        }
    }

    @Test fun `at rest the card says ready, or that accessibility is off`() {
        val ready = StatusCard.of(running = false, canTouch = true)
        assertEquals(R.string.status_ready_title, ready.title)
        assertFalse(ready.stop)
        val off = StatusCard.of(running = false, canTouch = false)
        assertEquals(R.string.status_no_access_title, off.title)
        assertFalse(off.stop)
    }
}
