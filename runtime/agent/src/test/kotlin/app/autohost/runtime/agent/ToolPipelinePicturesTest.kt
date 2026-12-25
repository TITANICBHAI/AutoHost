package app.autohost.runtime.agent

import app.autohost.core.llm.ChatImage
import app.autohost.core.llm.ToolCall
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INT-V2 (ADR-106): a picture of the screen through the real pipeline. The tool reaches the phone only for a request the
 * person allowed screenshots for, only while one of the run's apps is in front, and only after the person said yes to that
 * app's first picture. The picture never goes into the tool result: it is parked for the loop, and the file is always deleted.
 */
class ToolPipelinePicturesTest {

    private val catalog = ToolCatalog.load()
    private val sensitivity = AppSensitivity(
        userAdded = mapOf("com.normal.test" to AppTier.NORMAL, "com.bank.test" to AppTier.BLOCKED),
    )
    private val packages = setOf("com.normal.test", "com.bank.test", "com.unknown.test")
    private val picture = ChatImage("image/jpeg", "QUJD")

    /** The app in front; a test changes it to move the screen. */
    private var foreground: String? = "com.normal.test"

    /** What the phone answers. [afterCapture] runs when a picture is taken (a test moves the screen to another app there). */
    private class FakeTransport(
        var choice: String = "Allow once",
        var captureAnswer: JsonObject = buildJsonObject {
            put("ok", true)
            put("path", "/evidence/shot-1.png")
            put("width", 1080)
            put("height", 2400)
            put("provider", "a11y")
        },
        var afterCapture: () -> Unit = {},
    ) : BrokerTransport {
        val calls = mutableListOf<Triple<String, String, JsonObject>>()

        override suspend fun call(permission: String, method: String, args: JsonObject): JsonObject {
            calls.add(Triple(permission, method, args))
            return when (permission) {
                "ui.prompt" -> buildJsonObject {
                    put("answered", true)
                    put("choice", choice)
                }
                "device.screenshot" -> {
                    afterCapture()
                    captureAnswer
                }
                else -> buildJsonObject { put("ok", true) }
            }
        }

        fun captures() = calls.filter { it.first == "device.screenshot" && it.second == "capture" }
        fun asks() = calls.filter { it.first == "ui.prompt" && it.second == "ask" }
    }

    /** Hands back [image] and remembers every file it was asked to take (and so to delete). */
    private class FakeReader(var image: ChatImage?) : ToolPipeline.PictureReader {
        val taken = mutableListOf<String>()

        override suspend fun take(path: String): ChatImage? {
            taken.add(path)
            return image
        }
    }

    private fun pipeline(
        transport: FakeTransport,
        reader: ToolPipeline.PictureReader?,
        screenshots: Boolean = true,
        shown: ToolCatalog = catalog,
        target: String = "Gemini",
    ) = ToolPipeline(
        catalog = shown,
        transport = transport,
        budget = RunBudget(RunBudget.Limits(50, 600_000, 100, 10_000_000, 10, maxOutputTokens = 256)) { 0 },
        packages = packages,
        sensitivity = sensitivity,
        foregroundSource = { foreground },
        revalidator = { _, _ -> ToolPipeline.Revalidator.Revalidation(foreground, null, true) },
        screenshots = screenshots,
        pictureReader = reader,
        pictureTarget = target,
    )

    private val ctx = AgentLoop.TurnContext(1, AgentView.ViewIndex(1, emptyMap()), null)

    private fun call(name: String, argsJson: String = "{}") =
        ToolCall("c1", name, argsJson, Json.parseToJsonElement(argsJson) as? JsonObject)

    private fun errOf(result: JsonObject): Pair<String?, String?> =
        (result["error"] as? JsonObject)?.let {
            (it["code"] as? JsonPrimitive)?.content to (it["reason"] as? JsonPrimitive)?.content
        } ?: (null to null)

    private fun text(obj: JsonObject, key: String): String? = (obj[key] as? JsonPrimitive)?.content

    private fun question(transport: FakeTransport): String = (transport.asks().last().third["message"] as JsonPrimitive).content

    @Test
    fun `a request that was not allowed screenshots cannot take a picture even though the full catalog has the tool`() = runBlocking {
        val transport = FakeTransport()
        val reader = FakeReader(picture)
        val result = pipeline(transport, reader, screenshots = false).execute(call("ui_screenshot"), ctx)
        assertEquals("CAPABILITY_NOT_GRANTED", errOf(result).second)
        assertEquals(0, transport.calls.size)
        assertTrue(reader.taken.isEmpty())
    }

    @Test
    fun `a request whose tool list hides the tool answers unknown tool and nothing reaches the phone`() = runBlocking {
        val transport = FakeTransport()
        val hidden = catalog.forRun(savedTasks = false, systemKeys = false)
        val result = pipeline(transport, FakeReader(picture), shown = hidden).execute(call("ui_screenshot"), ctx)
        assertEquals("INVALID_ARGS", errOf(result).first)
        assertEquals(0, transport.calls.size)
    }

    @Test
    fun `a picture asks first in plain words, then reaches the phone with no arguments and comes back as the picture, not as text`() = runBlocking {
        val transport = FakeTransport(choice = "Allow once")
        val reader = FakeReader(picture)
        val pipe = pipeline(transport, reader)
        val result = pipe.execute(call("ui_screenshot"), ctx)
        // the question names where the picture goes, in plain words
        val asked = question(transport)
        assertTrue(asked, asked.contains("Gemini"))
        assertFalse("no tool name for ordinary people: $asked", asked.contains("ui_screenshot"))
        assertFalse("no package name for ordinary people: $asked", asked.contains("com.normal.test"))
        // the phone is asked for a picture with nothing the model chose
        assertTrue(transport.captures().single().third.isEmpty())
        // the model's result carries the size and a note, never the file and never the picture
        assertEquals("true", text(result, "ok"))
        assertEquals("1080", text(result, "width"))
        assertEquals("2400", text(result, "height"))
        assertFalse(result.toString(), result.toString().contains("/evidence/"))
        assertFalse(result.toString(), result.toString().contains(picture.base64))
        // the loop gets the picture once, and the file went to the reader (which deletes it)
        assertEquals(listOf("/evidence/shot-1.png"), reader.taken)
        assertEquals(picture, pipe.takeImage())
        assertNull(pipe.takeImage())
    }

    @Test
    fun `a picture the person denies is not taken, and nothing is kept`() = runBlocking {
        val transport = FakeTransport(choice = "Deny")
        val reader = FakeReader(picture)
        val pipe = pipeline(transport, reader)
        val result = pipe.execute(call("ui_screenshot"), ctx)
        assertEquals("APPROVAL_DENIED", errOf(result).second)
        assertEquals(1, transport.asks().size)
        assertEquals(0, transport.captures().size)
        assertTrue(reader.taken.isEmpty())
        assertNull(pipe.takeImage())
    }

    @Test
    fun `allowing one app's pictures for the run skips the question for that app only`() = runBlocking {
        val transport = FakeTransport(choice = "Allow for this run")
        val pipe = pipeline(transport, FakeReader(picture))
        pipe.execute(call("ui_screenshot"), ctx)
        assertEquals(1, transport.asks().size)
        pipe.execute(call("ui_screenshot"), ctx)
        assertEquals("the same app is not asked again", 1, transport.asks().size)
        assertEquals(2, transport.captures().size)
        foreground = "com.unknown.test"
        pipe.execute(call("ui_screenshot"), ctx)
        assertEquals("another app of the run is asked for itself", 2, transport.asks().size)
        assertEquals(3, transport.captures().size)
    }

    @Test
    fun `allowing an app's pictures for the run does not skip that app's click question`() = runBlocking {
        val transport = FakeTransport(choice = "Allow for this run")
        foreground = "com.unknown.test"
        val pipe = pipeline(transport, FakeReader(picture))
        pipe.execute(call("ui_screenshot"), ctx)
        assertEquals(1, transport.asks().size)
        // a tap in the same unknown app still asks: only its pictures were allowed
        pipe.execute(call("ui_click", """{"selector":"Play"}"""), ctx)
        assertEquals(2, transport.asks().size)
    }

    @Test
    fun `a picture over a blocked app, the launcher or an app outside the run is refused before anything is asked`() = runBlocking {
        for (app in listOf("com.bank.test", "com.android.launcher", "com.other.app")) {
            foreground = app
            val transport = FakeTransport()
            val reader = FakeReader(picture)
            val result = pipeline(transport, reader).execute(call("ui_screenshot"), ctx)
            assertEquals(app, "PERMISSION_DENIED", errOf(result).first)
            assertEquals(app, 0, transport.calls.size)
            assertTrue(app, reader.taken.isEmpty())
        }
    }

    @Test
    fun `a picture taken while the screen moved to another app is thrown away, and its file is still deleted`() = runBlocking {
        val transport = FakeTransport(choice = "Allow once")
        // the person's banking app came up while the phone took the picture
        transport.afterCapture = { foreground = "com.bank.test" }
        val reader = FakeReader(picture)
        val pipe = pipeline(transport, reader)
        val result = pipe.execute(call("ui_screenshot"), ctx)
        assertEquals("CAPABILITY_NOT_GRANTED", errOf(result).second)
        assertEquals(listOf("/evidence/shot-1.png"), reader.taken)
        assertNull(pipe.takeImage())
        assertFalse(result.toString(), result.toString().contains(picture.base64))
    }

    @Test
    fun `a screen that hides itself from screenshots answers with the phone's own error and no picture`() = runBlocking {
        val transport = FakeTransport(choice = "Allow once")
        transport.captureAnswer = buildJsonObject {
            put("ok", false)
            put("error", buildJsonObject {
                put("code", "SCREENSHOT_BLOCKED")
                put("message", "this screen does not allow screenshots")
            })
        }
        val reader = FakeReader(picture)
        val pipe = pipeline(transport, reader)
        val result = pipe.execute(call("ui_screenshot"), ctx)
        assertEquals("SCREENSHOT_BLOCKED", errOf(result).first)
        assertTrue(reader.taken.isEmpty())
        assertNull(pipe.takeImage())
    }

    @Test
    fun `a picture that cannot be read or is too big says so and keeps nothing`() = runBlocking {
        val transport = FakeTransport(choice = "Allow once")
        val reader = FakeReader(null)
        val pipe = pipeline(transport, reader)
        val result = pipe.execute(call("ui_screenshot"), ctx)
        assertEquals("CAPABILITY_UNAVAILABLE", errOf(result).first)
        assertEquals(1, reader.taken.size)
        assertNull(pipe.takeImage())
    }

    @Test
    fun `a run with no way to read the picture says so before it asks the person anything`() = runBlocking {
        val transport = FakeTransport()
        val result = pipeline(transport, reader = null).execute(call("ui_screenshot"), ctx)
        assertEquals("CAPABILITY_UNAVAILABLE", errOf(result).first)
        assertEquals(0, transport.calls.size)
    }

    @Test
    fun `a picture belongs to the call that made it, so a later call never inherits one`() = runBlocking {
        val transport = FakeTransport(choice = "Allow once")
        val pipe = pipeline(transport, FakeReader(picture))
        pipe.execute(call("ui_screenshot"), ctx)
        pipe.execute(call("ui_snapshot"), ctx)
        assertNull(pipe.takeImage())
    }

    @Test
    fun `the question says the model when there is no provider name to give`() = runBlocking {
        val transport = FakeTransport(choice = "Allow once")
        pipeline(transport, FakeReader(picture), target = "").execute(call("ui_screenshot"), ctx)
        val asked = question(transport)
        assertTrue(asked, asked.contains("the model"))
    }

    @Test
    fun `the model cannot choose a region, a size or a file for the picture`() = runBlocking {
        for (argsJson in listOf("""{"region":[0,0,10,10]}""", """{"scale":0.1}""", """{"path":"/sdcard/x.png"}""")) {
            val transport = FakeTransport()
            val result = pipeline(transport, FakeReader(picture)).execute(call("ui_screenshot", argsJson), ctx)
            assertEquals(argsJson, "INVALID_ARGS", errOf(result).first)
            assertEquals(argsJson, 0, transport.calls.size)
        }
    }
}
