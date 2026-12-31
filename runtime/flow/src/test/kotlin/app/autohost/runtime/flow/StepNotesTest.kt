package app.autohost.runtime.flow

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** S09-10: the interpreter says which step it is on, how it went, and when it tries again. */
class StepNotesTest {

    /** A phone whose vibrate calls fail [failures] times with [code] before they work. */
    private class Phone(private var failures: Int, private val code: String = "NOT_FOUND") : FlowBroker {
        override suspend fun call(capability: String, method: String, args: JsonObject): JsonObject {
            if (failures > 0) {
                failures -= 1
                throw BrokerCallException(code, "details nobody is shown", retryable = true)
            }
            return buildJsonObject { }
        }
    }

    private fun notes(phone: Phone, vararg steps: String): Pair<String, List<String>> = runBlocking {
        val seen = mutableListOf<String>()
        val flow = FlowParser.parse("""{"schema": 1, "steps": [${steps.joinToString(",")}]}""")
        val outcome = FlowInterpreter.runFlow(
            flow,
            FlowExec(
                phone,
                onStep = { note ->
                    seen.add(
                        listOfNotNull(
                            note.command, note.state, note.code, note.attempt.takeIf { it > 0 }?.let { "$it/${note.of}" },
                        ).joinToString(" "),
                    )
                },
            ),
        )
        outcome.status to seen
    }

    private val buzz = """{"vibrate": {"ms": 100}}"""

    @Test fun `given a step that works then it is noted as it starts and as it ends`() {
        assertEquals("SUCCEEDED" to listOf("vibrate started", "vibrate done"), notes(Phone(0), buzz))
    }

    @Test fun `given a step that fails then the failure and its code are noted`() {
        assertEquals("FAILED" to listOf("vibrate started", "vibrate failed NOT_FOUND"), notes(Phone(9), buzz))
    }

    @Test fun `given an optional step that fails then it is noted as passed over`() {
        val optional = """{"vibrate": {"ms": 100, "optional": true}}"""

        assertEquals(
            "SUCCEEDED" to listOf("vibrate started", "vibrate failed NOT_FOUND", "vibrate skipped NOT_FOUND"),
            notes(Phone(9), optional),
        )
    }

    @Test fun `given a retried step then each new try is announced and the wrapper stays quiet`() {
        val retried = """{"retry": {"times": 2, "backoff_ms": 0, "steps": [$buzz]}}"""

        assertEquals(
            "SUCCEEDED" to listOf(
                "vibrate started", "vibrate failed NOT_FOUND", "retry again NOT_FOUND 2/3", "vibrate started", "vibrate done",
            ),
            notes(Phone(1), retried),
        )
    }

    @Test fun `given a log step then no note repeats its line`() {
        assertEquals("SUCCEEDED" to emptyList<String>(), notes(Phone(0), """{"log": {"message": "hi"}}"""))
    }
}
