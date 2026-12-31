package app.autohost.runtime.flow

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** S09-06: `tapSeen` and `waitSeen` read the screen until the words show; the Python reference has the same cases. */
class SeenStepsTest {

    private class Phone(screens: List<String>) : FlowBroker {
        private val screens = screens.toMutableList()
        val calls = mutableListOf<Pair<String, JsonObject>>()

        override suspend fun call(capability: String, method: String, args: JsonObject): JsonObject {
            calls.add("$capability.$method" to args)
            if (method != "ocr") return buildJsonObject { }
            val screen = if (screens.size > 1) screens.removeAt(0) else screens.first()
            return Json.parseToJsonElement(screen).jsonObject
        }

        fun taps() = calls.filter { it.first == "device.ui.tap" }.map { it.second.toString() }

        fun looks() = calls.count { it.first == "vision.ocr" }
    }

    private val sleeps = mutableListOf<Long>()

    private fun word(text: String, left: Int, top: Int) =
        """{"text": "$text", "box": {"left": $left, "top": $top, "width": 100, "height": 40}}"""

    private fun screen(vararg lines: String, width: Int = 1080, height: Int = 2400) =
        """{"width": $width, "height": $height, "duration_ms": 100, "lines": [${lines.joinToString(",")}]}"""

    private fun line(vararg words: String) = """{"text": "", "words": [${words.joinToString(",")}]}"""

    private fun run(phone: Phone, step: String) = runBlocking {
        val flow = FlowParser.parse("""{"schema": 1, "steps": [$step]}""")
        FlowInterpreter.runFlow(flow, FlowExec(phone, sleep = { sleeps.add(it) }, viewport = { 1080 to 2400 }))
    }

    @Test
    fun `given two words on a line when tapping one then the middle of that word is tapped`() {
        val phone = Phone(listOf(screen(line(word("Cancel", 100, 500), word("Send", 800, 500)))))

        assertEquals("SUCCEEDED", run(phone, """{"tapSeen": {"text": "send"}}""").status)
        assertEquals(listOf("""{"x":850,"y":520}"""), phone.taps())
    }

    @Test
    fun `given a smaller picture when tapping then the point is scaled to the screen`() {
        val phone = Phone(listOf(screen(line(word("Send", 100, 200)), width = 540, height = 1200)))

        run(phone, """{"tapSeen": {"text": "Send"}}""")

        assertEquals(listOf("""{"x":300,"y":440}"""), phone.taps())
    }

    @Test
    fun `given a longer word when whole words are wanted then it is not a match`() {
        val screens = listOf(screen(line(word("Sender", 100, 500))))

        assertEquals("FAILED", run(Phone(screens), """{"tapSeen": {"text": "Send", "timeout": 0}}""").status)
        assertEquals("SUCCEEDED", run(Phone(screens), """{"tapSeen": {"text": "Send", "part": true}}""").status)
    }

    @Test
    fun `given brackets around a word when looking then it is still found`() {
        val phone = Phone(listOf(screen(line(word("(Send)", 100, 500)))))

        assertEquals("SUCCEEDED", run(phone, """{"waitSeen": {"text": "Send"}}""").status)
        assertEquals(emptyList<String>(), phone.taps())
    }

    @Test
    fun `given the same word twice when the second is wanted then the second is tapped`() {
        val phone = Phone(listOf(screen(line(word("Add", 100, 300)), line(word("Add", 100, 900)))))

        run(phone, """{"tapSeen": {"text": "Add", "nth": 2}}""")

        assertEquals(listOf("""{"x":150,"y":920}"""), phone.taps())
    }

    @Test
    fun `given the words show later when waiting then it looks again after a pause`() {
        val phone = Phone(listOf(screen(), screen(), screen(line(word("Done", 100, 500)))))

        assertEquals("SUCCEEDED", run(phone, """{"waitSeen": {"text": "Done"}}""").status)
        assertEquals(3, phone.looks())
        assertEquals(listOf(1_100L, 1_100L), sleeps)
    }

    @Test
    fun `given the words never show when the time is up then the step fails as a timeout`() {
        val phone = Phone(listOf(screen()))

        val outcome = run(phone, """{"waitSeen": {"text": "Done", "timeout": 3}}""")

        assertEquals("FAILED", outcome.status)
        assertEquals("TIMEOUT", outcome.reason)
        assertEquals(3, phone.looks())
    }

    @Test
    fun `given blank words when run then it fails without a look`() {
        val phone = Phone(listOf(screen()))

        assertEquals("INVALID_ARGS", run(phone, """{"tapSeen": {"text": "  "}}""").reason)
        assertEquals(0, phone.looks())
    }

    @Test(expected = Exception::class)
    fun `given no words when parsed then it is refused`() {
        FlowParser.parse("""{"schema": 1, "steps": [{"tapSeen": {}}]}""")
    }
}
