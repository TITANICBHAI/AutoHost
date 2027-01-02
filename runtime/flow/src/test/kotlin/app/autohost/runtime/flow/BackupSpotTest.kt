package app.autohost.runtime.flow

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

/** `orAt`: the saved spot reaches the phone as pixels, and using it shows in the run log. */
class BackupSpotTest {

    private class Phone(private val usedSpot: Boolean) : FlowBroker {
        val sent = mutableListOf<JsonObject>()

        override suspend fun call(capability: String, method: String, args: JsonObject): JsonObject {
            sent += args
            return buildJsonObject {
                put("verified", true)
                if (usedSpot) put("fallback_used", true)
            }
        }
    }

    private val events = mutableListOf<JsonObject>()

    private fun run(phone: Phone, command: String) = runBlocking {
        val flow = FlowParser.parse(
            """{"schema": 1, "steps": [{"$command": {"text": ["Skip"], "orAt": {"x": "50%", "y": 300}}}]}""",
        )
        FlowInterpreter.runFlow(flow, FlowExec(phone, emit = { events += it }, viewport = { 1000 to 2000 }))
    }

    @Test
    fun `given a saved spot when tapping then it is sent in pixels`() {
        for (command in listOf("tapOn", "longPressOn")) {
            val phone = Phone(usedSpot = false)

            assertEquals("SUCCEEDED", run(phone, command).status)
            assertEquals("""{"x":500,"y":300}""", phone.sent.single()["fallback"].toString())
        }
    }

    @Test
    fun `given the phone used the saved spot then the run log says so`() {
        run(Phone(usedSpot = true), "tapOn")

        assertEquals(1, events.count { it.toString().contains("saved spot was tapped") })
    }

    @Test(expected = Exception::class)
    fun `given a spot without y when parsed then it is refused`() {
        FlowParser.parse("""{"schema": 1, "steps": [{"tapOn": {"text": ["Skip"], "orAt": {"x": 5}}}]}""")
    }
}
