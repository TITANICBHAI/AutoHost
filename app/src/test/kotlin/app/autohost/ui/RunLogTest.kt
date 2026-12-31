package app.autohost.ui

import app.autohost.core.engine.orchestrator.InMemoryRunStore
import app.autohost.core.model.BrokerEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** The run screen reads the stored log and is then sent its tail again, so it has to know what it already shows. */
class RunLogTest {

    @Test fun `given the stored log when the same events arrive again then each is shown once`() {
        val store = InMemoryRunStore()
        store.appendEvent("r", BrokerEvent(type = "log", message = "one", ts = 1))
        store.appendEvent("r", BrokerEvent(type = "log", message = "two", ts = 2))

        val shown = store.events("r").replayCache.fold(store.snapshot("r"), RunLog::add)

        assertEquals(listOf("one", "two"), shown.map { it.message })
    }

    @Test fun `given two reports that read the same then both are shown`() {
        val first = BrokerEvent(type = "log", message = "again", ts = 1)
        val second = BrokerEvent(type = "log", message = "again", ts = 1)

        val shown = RunLog.add(RunLog.add(emptyList(), first), second)

        assertEquals(2, shown.size)
    }

    @Test fun `given a repeat then the list is handed back untouched`() {
        val event = BrokerEvent(type = "log", message = "one", ts = 1)
        val shown = RunLog.add(emptyList(), event)

        assertSame(shown, RunLog.add(shown, event))
    }

    @Test fun `given a long run then only the latest are kept`() {
        val shown = (1..RunLog.MAX + 3).fold(emptyList<BrokerEvent>()) { list, i ->
            RunLog.add(list, BrokerEvent(type = "log", message = "$i", ts = i.toLong()))
        }

        assertEquals(RunLog.MAX, shown.size)
        assertEquals("4", shown.first().message)
    }
}
