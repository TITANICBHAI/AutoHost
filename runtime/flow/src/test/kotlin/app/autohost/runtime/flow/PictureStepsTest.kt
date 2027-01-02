package app.autohost.runtime.flow

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** S10-03: `tapPicture` and `waitPicture` look for a small picture until it shows; the Python reference has the same cases. */
class PictureStepsTest {

    private class Phone(looks: List<String>) : FlowBroker {
        private val looks = looks.toMutableList()
        val calls = mutableListOf<Pair<String, JsonObject>>()

        override suspend fun call(capability: String, method: String, args: JsonObject): JsonObject {
            calls.add("$capability.$method" to args)
            if (method != "template_match") return buildJsonObject { }
            val look = if (looks.size > 1) looks.removeAt(0) else looks.first()
            return Json.parseToJsonElement(look).jsonObject
        }

        fun taps() = calls.filter { it.first == "device.ui.tap" }.map { it.second.toString() }

        fun asked() = calls.filter { it.first == "vision.template_match" }.map { it.second.toString() }
    }

    private val sleeps = mutableListOf<Long>()

    private fun looked(vararg corners: Pair<Int, Int>, width: Int = 1080, height: Int = 2400): String {
        val matches = corners.joinToString(",") { (left, top) ->
            """{"score": 0.99, "box": {"left": $left, "top": $top, "width": 80, "height": 60}}"""
        }
        return """{"width": $width, "height": $height, "duration_ms": 100, "matches": [$matches]}"""
    }

    private fun run(phone: Phone, step: String) = runBlocking {
        val flow = FlowParser.parse("""{"schema": 1, "steps": [$step]}""")
        FlowInterpreter.runFlow(flow, FlowExec(phone, sleep = { sleeps.add(it) }, viewport = { 1080 to 2400 }))
    }

    @Test
    fun `given the picture on the screen when tapping then its middle is tapped`() {
        val phone = Phone(listOf(looked(100 to 500)))

        assertEquals("SUCCEEDED", run(phone, """{"tapPicture": {"image": "AAAA"}}""").status)
        assertEquals(listOf("""{"x":140,"y":530}"""), phone.taps())
        assertEquals(listOf("""{"needle_png":"AAAA","threshold":0.9}"""), phone.asked())
    }

    @Test
    fun `given a smaller screenshot when tapping then the point is scaled to the screen`() {
        val phone = Phone(listOf(looked(100 to 200, width = 540, height = 1200)))

        run(phone, """{"tapPicture": {"image": "AAAA"}}""")

        assertEquals(listOf("""{"x":280,"y":460}"""), phone.taps())
    }

    @Test
    fun `given how close it must be when looking then that is asked for`() {
        listOf("exact" to "0.95", "close" to "0.9", "loose" to "0.8").forEach { (name, threshold) ->
            val phone = Phone(listOf(looked(1 to 1)))

            run(phone, """{"waitPicture": {"image": "AAAA", "match": "$name"}}""")

            assertEquals(listOf("""{"needle_png":"AAAA","threshold":$threshold}"""), phone.asked())
        }
    }

    @Test
    fun `given two places when the second is wanted then the second is tapped`() {
        val phone = Phone(listOf(looked(100 to 300, 100 to 900)))

        run(phone, """{"tapPicture": {"image": "AAAA", "nth": 2}}""")

        assertEquals(listOf("""{"x":140,"y":930}"""), phone.taps())
    }

    @Test
    fun `given the picture shows later when waiting then it looks again after a pause and taps nothing`() {
        val phone = Phone(listOf(looked(), looked(), looked(1 to 1)))

        assertEquals("SUCCEEDED", run(phone, """{"waitPicture": {"image": "AAAA"}}""").status)
        assertEquals(3, phone.asked().size)
        assertEquals(listOf(1_100L, 1_100L), sleeps)
        assertEquals(emptyList<String>(), phone.taps())
    }

    @Test
    fun `given the picture never shows when the time is up then the step fails as a timeout`() {
        val phone = Phone(listOf(looked()))

        val outcome = run(phone, """{"tapPicture": {"image": "AAAA", "timeout": 3}}""")

        assertEquals("FAILED", outcome.status)
        assertEquals("TIMEOUT", outcome.reason)
        assertEquals(3, phone.asked().size)
    }

    @Test
    fun `given a picture when the step fails then the picture is not in the outcome`() {
        val outcome = run(Phone(listOf(looked())), """{"tapPicture": {"image": "c2VjcmV0cGljdHVyZQ", "timeout": 0}}""")

        assertFalse(outcome.toString().contains("c2VjcmV0cGljdHVyZQ"))
    }

    @Test
    fun `given a wrong shape when parsed then it is refused`() {
        val bodies = listOf(
            "{}", """{"image": ""}""", """{"image": 3}""", """{"image": "A", "match": "near"}""",
            """{"image": "A", "nth": 0}""", """{"image": "A", "text": "x"}""",
        )
        for (command in listOf("tapPicture", "waitPicture")) {
            for (body in bodies) {
                val parsed = runCatching { FlowParser.parse("""{"schema": 1, "steps": [{"$command": $body}]}""") }
                assertEquals("$command $body", true, parsed.isFailure)
            }
        }
    }
}
