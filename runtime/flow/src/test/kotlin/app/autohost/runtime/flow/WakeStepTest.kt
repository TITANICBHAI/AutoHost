package app.autohost.runtime.flow

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

/** S09-11: asking is not waking; a screen still off fails the step. */
class WakeStepTest {

    private class Phone(private val on: Boolean) : FlowBroker {
        override suspend fun call(capability: String, method: String, args: JsonObject): JsonObject =
            buildJsonObject { put("on", on) }
    }

    private fun wake(on: Boolean): Pair<String, List<String>> = runBlocking {
        val failed = mutableListOf<String>()
        val flow = FlowParser.parse("""{"schema": 1, "steps": [{"wakeScreen": {}}]}""")
        val outcome = FlowInterpreter.runFlow(
            flow,
            FlowExec(Phone(on), onStep = { note -> if (note.state == StepNote.FAILED) failed.add(note.code.orEmpty()) }),
        )
        outcome.status to failed
    }

    @Test fun `given a screen that stayed off then the step fails and says why`() {
        assertEquals("FAILED" to listOf("SCREEN_STAYED_OFF"), wake(on = false))
    }

    @Test fun `given a screen that came on then the step passes`() {
        assertEquals("SUCCEEDED" to emptyList<String>(), wake(on = true))
    }
}
