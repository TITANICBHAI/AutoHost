package app.autohost.runtime.flow

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

/** A screen with video or animation never settles; a tap that asked to wait for it must still happen. */
class SettleBeforeTapTest {

    private class Phone(private val settleError: String) : FlowBroker {
        val methods = mutableListOf<String>()

        override suspend fun call(capability: String, method: String, args: JsonObject): JsonObject {
            methods += method
            if (method == "wait_for_settle") throw BrokerCallException(settleError, "never still", retryable = true)
            return buildJsonObject { put("verified", true) }
        }
    }

    private fun run(phone: Phone, command: String) = runBlocking {
        val flow = FlowParser.parse("""{"schema": 1, "steps": [{"$command": {"text": ["Skip"], "waitToSettle": true}}]}""")
        FlowInterpreter.runFlow(flow, FlowExec(phone))
    }

    @Test
    fun `given a screen that never settles when tapping then the tap still happens`() {
        val phone = Phone("TIMEOUT")

        assertEquals("SUCCEEDED", run(phone, "tapOn").status)
        assertEquals(listOf("wait_for_settle", "click"), phone.methods)
    }

    @Test
    fun `given a screen that never settles when pressing and holding then the press still happens`() {
        val phone = Phone("TIMEOUT")

        assertEquals("SUCCEEDED", run(phone, "longPressOn").status)
        assertEquals(listOf("wait_for_settle", "long_click"), phone.methods)
    }

    @Test
    fun `given the screen cannot be read when tapping then the step fails`() {
        val phone = Phone("PERMISSION_DENIED")

        assertEquals("FAILED", run(phone, "tapOn").status)
        assertEquals(listOf("wait_for_settle"), phone.methods)
    }
}
