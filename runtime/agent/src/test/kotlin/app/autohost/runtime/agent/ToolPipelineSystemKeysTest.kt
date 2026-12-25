package app.autohost.runtime.agent

import app.autohost.core.llm.ToolCall
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INT-AK1: Home, Recents and Enter through the real pipeline. The key tool reaches the phone only for a request the
 * person allowed system keys for; Enter asks first in an unknown app and is refused outside the run's apps.
 */
class ToolPipelineSystemKeysTest {

    private val catalog = ToolCatalog.load()
    private val sensitivity = AppSensitivity(
        userAdded = mapOf("com.normal.test" to AppTier.NORMAL, "com.bank.test" to AppTier.BLOCKED),
    )
    private val packages = setOf("com.normal.test", "com.bank.test", "com.unknown.test")

    private class FakeTransport(var choice: String = "Allow once") : BrokerTransport {
        val calls = mutableListOf<Triple<String, String, JsonObject>>()

        override suspend fun call(permission: String, method: String, args: JsonObject): JsonObject {
            calls.add(Triple(permission, method, args))
            return if (permission == "ui.prompt") {
                buildJsonObject {
                    put("answered", true)
                    put("choice", choice)
                }
            } else {
                buildJsonObject { put("ok", true) }
            }
        }

        fun presses() = calls.filter { it.first == "device.ui" && it.second == "press" }
        fun asks() = calls.filter { it.first == "ui.prompt" && it.second == "ask" }
    }

    private fun pipeline(
        transport: FakeTransport,
        systemKeys: Boolean,
        foreground: String? = "com.normal.test",
        shown: ToolCatalog = catalog,
    ) = ToolPipeline(
        catalog = shown,
        transport = transport,
        budget = RunBudget(RunBudget.Limits(50, 600_000, 100, 10_000_000, 10, maxOutputTokens = 256)) { 0 },
        packages = packages,
        sensitivity = sensitivity,
        foregroundSource = { foreground },
        revalidator = { _, _ -> ToolPipeline.Revalidator.Revalidation(foreground, null, true) },
        systemKeys = systemKeys,
    )

    private val ctx = AgentLoop.TurnContext(1, AgentView.ViewIndex(1, emptyMap()), null)

    private fun call(name: String, argsJson: String) =
        ToolCall("c1", name, argsJson, Json.parseToJsonElement(argsJson) as? JsonObject)

    private fun errOf(result: JsonObject): Pair<String?, String?> =
        (result["error"] as? JsonObject)?.let {
            (it["code"] as? JsonPrimitive)?.content to (it["reason"] as? JsonPrimitive)?.content
        } ?: (null to null)

    private fun keyOf(press: Triple<String, String, JsonObject>): String? = (press.third["key"] as? JsonPrimitive)?.content

    @Test
    fun `a request that was not allowed system keys cannot press Home even though the full catalog has the tool`() = runBlocking {
        val transport = FakeTransport()
        val result = pipeline(transport, systemKeys = false).execute(call("ui_system_key", """{"key":"home"}"""), ctx)
        assertEquals("CAPABILITY_NOT_GRANTED", errOf(result).second)
        assertEquals(0, transport.calls.size)
    }

    @Test
    fun `a request whose tool list hides the key tool answers unknown tool and nothing reaches the phone`() = runBlocking {
        val transport = FakeTransport()
        val hidden = catalog.forRun(savedTasks = false, systemKeys = false)
        val result = pipeline(transport, systemKeys = false, shown = hidden)
            .execute(call("ui_system_key", """{"key":"home"}"""), ctx)
        assertEquals("INVALID_ARGS", errOf(result).first)
        assertEquals(0, transport.calls.size)
    }

    @Test
    fun `with system keys allowed Home and Recents reach the phone as one key press each and cost no question`() = runBlocking {
        for (key in listOf("home", "recents")) {
            val transport = FakeTransport()
            val result = pipeline(transport, systemKeys = true).execute(call("ui_system_key", """{"key":"$key"}"""), ctx)
            assertEquals(key, "true", (result["ok"] as JsonPrimitive).content)
            assertEquals(key, key, keyOf(transport.presses().single()))
            assertEquals(key, 0, transport.asks().size)
        }
    }

    @Test
    fun `Enter in a normal app of the run is pressed without a question`() = runBlocking {
        val transport = FakeTransport()
        val result = pipeline(transport, systemKeys = true).execute(call("ui_system_key", """{"key":"enter"}"""), ctx)
        assertEquals("true", (result["ok"] as JsonPrimitive).content)
        assertEquals("enter", keyOf(transport.presses().single()))
        assertEquals(0, transport.asks().size)
    }

    @Test
    fun `Enter in an unknown app asks in plain words and presses only after the person allows it`() = runBlocking {
        val transport = FakeTransport(choice = "Allow once")
        val result = pipeline(transport, systemKeys = true, foreground = "com.unknown.test")
            .execute(call("ui_system_key", """{"key":"enter"}"""), ctx)
        assertEquals("true", (result["ok"] as JsonPrimitive).content)
        val question = (transport.asks().single().third["message"] as JsonPrimitive).content
        assertTrue(question, question.contains("Enter"))
        assertFalse("no tool name for ordinary people: $question", question.contains("ui_system_key"))
        assertFalse("no package name for ordinary people: $question", question.contains("com.unknown.test"))
        assertEquals("enter", keyOf(transport.presses().single()))
    }

    @Test
    fun `Enter in an unknown app that the person denies is not pressed`() = runBlocking {
        val transport = FakeTransport(choice = "Deny")
        val result = pipeline(transport, systemKeys = true, foreground = "com.unknown.test")
            .execute(call("ui_system_key", """{"key":"enter"}"""), ctx)
        assertEquals("APPROVAL_DENIED", errOf(result).second)
        assertEquals(1, transport.asks().size)
        assertEquals(0, transport.presses().size)
    }

    @Test
    fun `Enter over the launcher or a blocked app is refused before anything is asked`() = runBlocking {
        for (foreground in listOf("com.android.launcher", "com.bank.test")) {
            val transport = FakeTransport()
            val result = pipeline(transport, systemKeys = true, foreground = foreground)
                .execute(call("ui_system_key", """{"key":"enter"}"""), ctx)
            assertEquals(foreground, "PERMISSION_DENIED", errOf(result).first)
            assertEquals(foreground, 0, transport.calls.size)
        }
    }

    @Test
    fun `keys outside Home, Recents and Enter are refused by the validator even with system keys allowed`() = runBlocking {
        for (key in listOf("back", "lock", "power_dialog", "notifications", "quick_settings")) {
            val transport = FakeTransport()
            val result = pipeline(transport, systemKeys = true).execute(call("ui_system_key", """{"key":"$key"}"""), ctx)
            assertEquals(key, "INVALID_ARGS", errOf(result).first)
            assertEquals(key, 0, transport.calls.size)
        }
    }
}
