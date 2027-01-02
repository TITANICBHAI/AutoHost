package app.autohost.agent

import app.autohost.runtime.agent.AgentConfig
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** INT-E4b: what the agent's starter writes into a run's config is what the agent runtime reads back. */
class AgentRunStarterConfigTest {

    private val none = JsonObject(emptyMap())

    private fun written(tasks: List<AgentRunStarter.AllowedTask>): JsonObject =
        AgentRunStarter.configFor("Make a video", listOf("com.example.video"), "work", none, tasks)

    private fun agentPart(config: JsonObject): JsonObject = config["agent"] as JsonObject

    @Test fun `the value names ride with the run, per task`() {
        val read = AgentConfig.from(
            written(
                listOf(
                    AgentRunStarter.AllowedTask("daily.upload", "Daily upload", listOf("title", "description")),
                    AgentRunStarter.AllowedTask("plain.one", "Plain one"),
                ),
            ),
        )
        assertEquals(listOf("daily.upload", "plain.one"), read.tasks)
        assertEquals(mapOf("daily.upload" to "Daily upload", "plain.one" to "Plain one"), read.taskNames)
        assertEquals(mapOf("daily.upload" to listOf("title", "description")), read.taskInputs)
    }

    @Test fun `tasks that take no values write no value list`() {
        val config = written(listOf(AgentRunStarter.AllowedTask("plain.one", "Plain one")))
        assertFalse(agentPart(config).containsKey("task_inputs"))
        assertTrue(AgentConfig.from(config).taskInputs.isEmpty())
    }

    @Test fun `with no task nothing about tasks is written`() {
        val agent = agentPart(written(emptyList()))
        assertFalse(agent.containsKey("tasks"))
        assertFalse(agent.containsKey("task_names"))
        assertFalse(agent.containsKey("task_inputs"))
    }

    @Test fun `the goal, the apps and the model are written as before`() {
        val read = AgentConfig.from(written(emptyList()))
        assertEquals("Make a video", read.goal)
        assertEquals(listOf("com.example.video"), read.packages)
        assertEquals("work", read.provider)
    }

    @Test fun `a run whose apps nobody picked says so, and a run with picked apps does not`() {
        val picked = written(emptyList())
        assertFalse(agentPart(picked).containsKey("picks_apps"))
        assertFalse(AgentConfig.from(picked).picksApps)
        val config = AgentRunStarter.configFor(
            "Go", listOf("com.example.video"), "work", none, emptyList(), picksApps = true,
        )
        assertTrue(AgentConfig.from(config).picksApps)
        assertEquals(listOf("com.example.video"), AgentConfig.from(config).packages)
    }

    // --- INT-AK1: Home / Recents / Enter, only when the person allowed them for this one request ---

    @Test fun `system keys are off in what the starter writes unless the person allowed them`() {
        val config = written(emptyList())
        assertFalse(agentPart(config).containsKey("system_keys"))
        assertFalse(AgentConfig.from(config).systemKeys)
    }

    @Test fun `system keys the person allowed are written and read back as on`() {
        val config = AgentRunStarter.configFor(
            "Search for it", listOf("com.example.video"), "work", none, emptyList(), systemKeys = true,
        )
        assertTrue(agentPart(config).containsKey("system_keys"))
        assertTrue(AgentConfig.from(config).systemKeys)
        // and nothing else about the run changed
        val read = AgentConfig.from(config)
        assertEquals("Search for it", read.goal)
        assertEquals(listOf("com.example.video"), read.packages)
        assertEquals("work", read.provider)
    }

    // --- INT-V3 (ADR-106): pictures of the screen, only when the person allowed them for this one request ---

    @Test fun `pictures are off in what the starter writes unless the person allowed them`() {
        val config = written(emptyList())
        assertFalse(agentPart(config).containsKey("screenshots"))
        assertFalse(AgentConfig.from(config).screenshots)
    }

    @Test fun `pictures the person allowed are written and read back as on, and nothing else about the run changes`() {
        val config = AgentRunStarter.configFor(
            "Look at the video", listOf("com.example.video"), "work", none, emptyList(), screenshots = true,
        )
        assertTrue(agentPart(config).containsKey("screenshots"))
        val read = AgentConfig.from(config)
        assertTrue(read.screenshots)
        assertFalse(read.systemKeys)
        assertEquals("Look at the video", read.goal)
        assertEquals(listOf("com.example.video"), read.packages)
        assertEquals("work", read.provider)
    }

    @Test fun `pictures and system keys are two separate allowances`() {
        val both = AgentConfig.from(
            AgentRunStarter.configFor(
                "Go", listOf("com.example.video"), "work", none, emptyList(), systemKeys = true, screenshots = true,
            ),
        )
        assertTrue(both.systemKeys)
        assertTrue(both.screenshots)
        val keysOnly = AgentConfig.from(
            AgentRunStarter.configFor("Go", listOf("com.example.video"), "work", none, emptyList(), systemKeys = true),
        )
        assertTrue(keysOnly.systemKeys)
        assertFalse(keysOnly.screenshots)
    }
}
