package app.autohost.runtime.flow

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** INT-G3: what a flow shows to a script that may run it: its inputs, never its steps. */
class FlowInterfaceTest {

    @Test fun `a flow shows the inputs it accepts with their defaults and nothing of its steps`() {
        val inputs = FlowInterface.inputsOf(
            """{"schema": 1, "env": {"prompt": "Make a video", "times": 2, "loud": false},
                "steps": [{"log": {"message": "private step text"}}]}""",
        )!!
        assertEquals(listOf("prompt", "times", "loud"), inputs.keys.toList())
        assertEquals("Make a video", inputs.getValue("prompt").jsonPrimitive.content)
        assertEquals("2", inputs.getValue("times").jsonPrimitive.content)
        assertEquals("false", inputs.getValue("loud").jsonPrimitive.content)
        assertTrue(!inputs.toString().contains("private step text"))
    }

    @Test fun `a flow with no env block accepts nothing`() {
        val inputs = FlowInterface.inputsOf("""{"schema": 1, "steps": [{"log": {"message": "hi"}}]}""")
        assertEquals(emptyMap<String, Any>(), inputs)
    }

    @Test fun `a file the parser does not accept shows no inputs at all`() {
        assertNull(FlowInterface.inputsOf("""{"schema": 1, "env": {"a": 1}, "steps": []}"""))
        assertNull(FlowInterface.inputsOf("not a flow"))
        assertNull(FlowInterface.inputsOf("[1, 2]"))
    }
}
