package app.autohost.ui

import app.autohost.R
import app.autohost.core.engine.orchestrator.InMemoryRunStore
import app.autohost.core.model.BrokerEvent
import app.autohost.runtime.flow.StepNote
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.File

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

    @Test fun `given a step that failed then the line carries plain words and no code`() {
        val row = RunLog.row(step("inputText", "failed", "TEXT_INPUT_REJECTED")) as RunLog.Row.Step

        assertEquals("The field did not accept the text.", row.why)
        assertEquals("ERROR", row.level)
    }

    @Test fun `given a code nobody has words for then the line still says it did not work`() {
        val row = RunLog.row(step("tapOn", "failed", "SOMETHING_NEW")) as RunLog.Row.Step

        assertEquals("The step did not work.", row.why)
    }

    @Test fun `given a new try then the line says which one`() {
        val row = RunLog.row(
            BrokerEvent(
                type = "step",
                data = buildJsonObject {
                    put("command", "retry")
                    put("state", "again")
                    put("attempt", 2)
                    put("of", 3)
                },
            ),
        ) as RunLog.Row.Step

        assertEquals(2 to 3, row.attempt to row.of)
        assertEquals("WARN", row.level)
    }

    @Test fun `given the run failed then the last line is marked as an error`() {
        val row = RunLog.row(
            BrokerEvent(type = "finished", data = buildJsonObject { put("status", "FAILED") }),
        ) as RunLog.Row.Ended

        assertEquals("ERROR", row.level)
        assertNull(row.why)
    }

    @Test fun `given something only the app uses then there is no line`() {
        assertNull(RunLog.row(BrokerEvent(type = "progress")))
    }

    @Test fun `given the flow's own skipped line then it is left to the step's note`() {
        val raw = BrokerEvent(
            type = "log", level = "warn", message = "step 'tapOn' failed and was skipped: NOT_FOUND (no element)",
        )

        assertNull(RunLog.row(raw))
        assertEquals("hello", (RunLog.row(BrokerEvent(type = "log", message = "hello")) as RunLog.Row.Said).text)
    }

    @Test fun `every flow command that is noted has a name of its own`() {
        val unnamed = flowCommands().filterNot { it in StepNote.QUIET }.filter { RunLog.nameOf(it) == R.string.step_name_other }

        assertEquals(emptyList<String>(), unnamed)
    }

    private fun step(command: String, state: String, code: String) = BrokerEvent(
        type = "step",
        data = buildJsonObject {
            put("command", command)
            put("state", state)
            put("code", code)
        },
    )

    private fun flowCommands(): List<String> {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "schemas/flow.schema.json").exists()) dir = dir.parentFile
        val schema = Json.parseToJsonElement(File(dir, "schemas/flow.schema.json").readText())

        fun find(element: JsonElement): List<String>? = when (element) {
            is JsonObject -> {
                val here = (element["enum"] as? JsonArray)?.map { it.jsonPrimitive.content }
                if (here != null && "tapOn" in here) here else element.values.firstNotNullOfOrNull { find(it) }
            }
            is JsonArray -> element.firstNotNullOfOrNull { find(it) }
            else -> null
        }
        return checkNotNull(find(schema)) { "the schema lists the commands" }
    }
}
