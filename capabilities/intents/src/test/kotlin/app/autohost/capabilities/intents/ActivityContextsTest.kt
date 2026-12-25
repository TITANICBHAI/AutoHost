package app.autohost.capabilities.intents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INT-N4c: which context an activity start tries first. Plain strings stand in for contexts, so no Android class is
 * needed. Whether Android lets the accessibility service's context start an activity in the background is not tested
 * here (it cannot be); only that the order and the fallback are right.
 */
class ActivityContextsTest {

    @Test fun `the preferred context comes first and the application context after it`() {
        assertEquals(listOf("service", "app"), ActivityContexts.inOrder({ "service" }, "app"))
    }

    @Test fun `the application context alone is used when the preferred one is not there yet`() {
        assertEquals(listOf("app"), ActivityContexts.inOrder({ null }, "app"))
        assertEquals(listOf("app"), ActivityContexts.inOrder(null, "app"))
    }

    @Test fun `no context before init gives an empty list`() {
        assertEquals(emptyList<String>(), ActivityContexts.inOrder<String>(null, null))
        assertEquals(emptyList<String>(), ActivityContexts.inOrder({ null }, null))
    }

    @Test fun `the preferred supplier is asked every time so a service that connects later is used from then on`() {
        var service: String? = null
        assertEquals(listOf("app"), ActivityContexts.inOrder({ service }, "app"))
        service = "service"
        assertEquals(listOf("service", "app"), ActivityContexts.inOrder({ service }, "app"))
        service = null
        assertEquals(listOf("app"), ActivityContexts.inOrder({ service }, "app"))
    }

    @Test fun `the first context that works starts it and the others are not tried`() {
        val tried = mutableListOf<String>()
        assertTrue(startFromFirstThatWorks(listOf("service", "app")) { tried += it })
        assertEquals(listOf("service"), tried)
    }

    @Test fun `a context that throws is skipped and the next one starts it once`() {
        val tried = mutableListOf<String>()
        val started = mutableListOf<String>()
        val ok = startFromFirstThatWorks(listOf("service", "app")) { context ->
            tried += context
            if (context == "service") throw IllegalStateException("the service is going away")
            started += context
        }
        assertTrue(ok)
        assertEquals(listOf("service", "app"), tried)
        assertEquals(listOf("app"), started)
    }

    @Test fun `when every context throws or there is none the start is reported as not made`() {
        assertFalse(startFromFirstThatWorks(listOf("service", "app")) { throw SecurityException("no") })
        assertFalse(startFromFirstThatWorks(emptyList<String>()) { })
    }
}
