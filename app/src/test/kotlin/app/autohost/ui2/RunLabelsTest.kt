package app.autohost.ui2

import app.autohost.core.model.RunStatus
import app.autohost.runtime.agent.AgentManifests
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunLabelsTest {

    @Test fun `the agent task id here is the one the agent runs under`() {
        assertEquals(AgentManifests.ADHOC_ID, RunLabels.AGENT_TASK_ID)
    }

    @Test fun `a known name wins, the agent job and a vanished task get plain words and no id is ever shown`() {
        assertEquals("Alpha", RunLabels.taskName("a", "Alpha"))
        assertEquals("Agent job", RunLabels.taskName(RunLabels.AGENT_TASK_ID, null))
        assertEquals("Agent job", RunLabels.taskName(RunLabels.AGENT_TASK_ID, "  "))
        assertEquals("A task", RunLabels.taskName("com.example.shop.buy", null))
        assertEquals("A task", RunLabels.taskName("com.example.shop.buy", ""))
        for (id in listOf(RunLabels.AGENT_TASK_ID, "com.example.shop.buy", "x")) {
            assertFalse(RunLabels.taskName(id, null).contains(id))
        }
    }

    @Test fun `the three agent stage words are translated and a script's own stage name passes through`() {
        assertEquals("Looking at the screen", RunLabels.stage("observe"))
        assertEquals("Thinking", RunLabels.stage("think"))
        assertEquals("Doing the next step", RunLabels.stage("act"))
        assertEquals("Uploading the video", RunLabels.stage("Uploading the video"))
        assertEquals("login", RunLabels.stage(" login "))
        assertNull(RunLabels.stage(null))
        assertNull(RunLabels.stage(""))
        assertNull(RunLabels.stage("   "))
    }

    @Test fun `every status has its own plain word and none shows an enum name`() {
        val words = RunStatus.entries.map { RunLabels.status(it) }
        assertEquals("every status needs a different word", words.size, words.toSet().size)
        for (word in words) {
            assertTrue(word, word.isNotBlank())
            assertFalse(word, word.contains('_'))
            assertFalse(word, word == word.uppercase())
        }
        assertEquals("Needs you", RunLabels.status(RunStatus.WAITING_USER))
    }

    @Test fun `a stored status name maps back and an unknown one does not`() {
        assertEquals(RunStatus.FAILED, RunLabels.statusOf("FAILED"))
        assertNull(RunLabels.statusOf("WEIRD"))
    }
}
