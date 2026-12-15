package app.autohost.core.engine.host

import app.autohost.core.broker.CallContext
import app.autohost.core.model.Envelope
import app.autohost.core.model.ErrorCode
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P8-11: device.settings reads + tasks.run chain policy and limits. */
class SettingsAndChainProvidersTest {

    // ---- device.settings ----------------------------------------------------------------------

    @Test fun `settings read returns the value or an honest absence`() = runBlocking {
        val provider = SystemSettingsProvider(reader = { table, key -> if (table == "secure" && key == "k") "v" else null })
        val hit = provider.invoke(ctx(), "read", buildJsonObject { put("table", "secure"); put("key", "k") })
        assertEquals("v", hit.result!!.jsonObject["value"]!!.jsonPrimitive.content)
        val miss = provider.invoke(ctx(), "read", buildJsonObject { put("table", "system"); put("key", "nope") })
        assertEquals(false, miss.result!!.jsonObject["exists"]!!.jsonPrimitive.content.toBooleanStrict())
        assertTrue(miss.ok)
    }

    @Test fun `settings read_many returns only existing keys`() = runBlocking {
        val provider = SystemSettingsProvider(reader = { _, key -> if (key == "a") "1" else null })
        val result = provider.invoke(ctx(), "read_many", buildJsonObject {
            put("table", "global")
            put("keys", JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive("b"))))
        })
        val values = result.result!!.jsonObject["values"]!!.jsonObject
        assertEquals("1", values["a"]!!.jsonPrimitive.content)
        assertTrue(!values.containsKey("b"))
    }

    @Test fun `settings table and key are validated`() = runBlocking {
        val provider = SystemSettingsProvider(reader = { _, _ -> null })
        assertEquals(ErrorCode.INVALID_ARGS.name, provider.invoke(ctx(), "read", buildJsonObject { put("table", "x"); put("key", "k") }).error?.code)
        assertEquals(ErrorCode.INVALID_ARGS.name, provider.invoke(ctx(), "read", buildJsonObject { put("table", "system"); put("key", "") }).error?.code)
    }

    // ---- tasks.run ----------------------------------------------------------------------------

    private class FakeRunner : TasksRunProvider.ChainRunner {
        var outcome: TasksRunProvider.ChainRunner.Outcome = TasksRunProvider.ChainRunner.Outcome.Terminal("SUCCEEDED", "ok")
        val starts = mutableListOf<Triple<String, String?, Int>>()
        val parents = mutableListOf<String>()
        var refuse = false
        override fun start(taskId: String, profileId: String?, args: JsonObject?, depth: Int, parentRunId: String): String? {
            if (refuse) return null
            starts.add(Triple(taskId, profileId, depth))
            parents.add(parentRunId)
            return "child-${starts.size}"
        }
        override suspend fun await(runId: String, timeoutMs: Long) = outcome
    }

    private fun grantsWith(task: String, depth: Int = 0) = mapOf(
        "tasks.run" to buildJsonObject {
            put("tasks", JsonArray(listOf(JsonPrimitive(task))))
            put("__chain_depth", JsonPrimitive(depth.toString()))
        },
    )

    private fun grantsNaming(vararg tasks: String) = mapOf(
        "tasks.run" to buildJsonObject { put("tasks", JsonArray(tasks.map { JsonPrimitive(it) })) },
    )

    private class FakeCatalog(vararg tasks: TasksRunProvider.TaskInfo) : TasksRunProvider.TaskCatalog {
        private val byId = tasks.associateBy { it.id }
        val asked = mutableListOf<String>()
        override suspend fun describe(taskId: String): TasksRunProvider.TaskInfo? {
            asked.add(taskId)
            return byId[taskId]
        }
    }

    @Test fun `chain start waits and reports the terminal status`() = runBlocking {
        val runner = FakeRunner()
        val provider = TasksRunProvider(runner)
        val result = provider.invoke(
            CallContext("r", "t", null, grantsWith("task-b"), 0),
            "run", buildJsonObject { put("task", "task-b"); put("profile", "p1") },
        )
        val json = result.result!!.jsonObject
        assertEquals("SUCCEEDED", json["status"]!!.jsonPrimitive.content)
        assertEquals("task-b", runner.starts.single().first)
        assertEquals(1, runner.starts.single().third) // depth incremented for the child
    }

    @Test fun `target outside the scope is a scope violation`() = runBlocking {
        val provider = TasksRunProvider(FakeRunner())
        val result = provider.invoke(
            CallContext("r", "t", null, grantsWith("task-b"), 0),
            "run", buildJsonObject { put("task", "task-other") },
        )
        assertEquals(ErrorCode.SCOPE_VIOLATION.name, result.error?.code)
    }

    @Test fun `no grant at all is permission denied (fail closed)`() = runBlocking {
        val provider = TasksRunProvider(FakeRunner())
        val result = provider.invoke(ctx(), "run", buildJsonObject { put("task", "task-b") })
        assertEquals(ErrorCode.PERMISSION_DENIED.name, result.error?.code)
    }

    @Test fun `chain depth limit terminates cycles`() = runBlocking {
        val runner = FakeRunner()
        val provider = TasksRunProvider(runner)
        val result = provider.invoke(
            CallContext("r", "t", null, grantsWith("task-a", depth = TasksRunProvider.MAX_CHAIN_DEPTH), 0),
            "run", buildJsonObject { put("task", "task-a") },
        )
        assertEquals(ErrorCode.INTERNAL.name, result.error?.code)
        assertEquals("CHAIN_DEPTH", result.error?.reason)
        assertTrue(runner.starts.isEmpty())
    }

    @Test fun `unknown task is not found and timeout reports RUNNING honestly`() = runBlocking {
        val runner = FakeRunner()
        runner.refuse = true
        val provider = TasksRunProvider(runner)
        assertEquals(ErrorCode.NOT_FOUND.name, provider.invoke(
            CallContext("r", "t", null, grantsWith("task-b"), 0),
            "run", buildJsonObject { put("task", "task-b") },
        ).error?.code)

        runner.refuse = false
        runner.outcome = TasksRunProvider.ChainRunner.Outcome.Timeout
        val stillRunning = provider.invoke(
            CallContext("r", "t", null, grantsWith("task-b"), 0),
            "run", buildJsonObject { put("task", "task-b") },
        )
        assertEquals("RUNNING", stillRunning.result!!.jsonObject["status"]!!.jsonPrimitive.content)
    }

    // ---- INT-R: what the caller gets back as `result` ------------------------------------------

    @Test fun `a child that finished with code and data hands both back as JSON text`() {
        val finished = buildJsonObject {
            put("code", "COPIED")
            put("data", buildJsonObject { put("idea", "a cat on a skateboard") })
        }
        val text = TasksRunProvider.resultText(finished)!!
        val back = kotlinx.serialization.json.Json.parseToJsonElement(text).jsonObject
        assertEquals("COPIED", back["code"]!!.jsonPrimitive.content)
        assertEquals("a cat on a skateboard", back["data"]!!.jsonObject["idea"]!!.jsonPrimitive.content)
    }

    @Test fun `no result gives no text and an older plain result string comes through unchanged`() {
        assertEquals(null, TasksRunProvider.resultText(null))
        assertEquals("done", TasksRunProvider.resultText(buildJsonObject { put("result", "done") }))
    }

    @Test fun `the chain call returns the child's result text to the caller`() = runBlocking {
        val runner = FakeRunner()
        runner.outcome = TasksRunProvider.ChainRunner.Outcome.Terminal("SUCCEEDED", "{\"code\":\"OK\",\"data\":{}}")
        val result = TasksRunProvider(runner).invoke(
            CallContext("r", "t", null, grantsWith("task-b"), 0),
            "run", buildJsonObject { put("task", "task-b") },
        )
        assertEquals("{\"code\":\"OK\",\"data\":{}}", result.result!!.jsonObject["result"]!!.jsonPrimitive.content)
    }

    @Test fun `the chain call tells the runner which run is starting the child`() = runBlocking {
        val runner = FakeRunner()
        TasksRunProvider(runner).invoke(
            CallContext("parent-run", "t", null, grantsWith("task-b"), 0),
            "run", buildJsonObject { put("task", "task-b") },
        )
        assertEquals(listOf("parent-run"), runner.parents)
    }

    @Test fun `a refused chain call starts nothing and tells the runner nothing`() = runBlocking {
        val runner = FakeRunner()
        TasksRunProvider(runner).invoke(
            CallContext("parent-run", "t", null, grantsWith("task-a"), 0),
            "run", buildJsonObject { put("task", "task-b") },
        )
        assertTrue(runner.starts.isEmpty())
        assertTrue(runner.parents.isEmpty())
    }

    // ---- INT-G3: list and read ----------------------------------------------------------------

    private val gemini = TasksRunProvider.TaskInfo("gemini-send", "Send to Gemini", "Quick macro", buildJsonObject { put("prompt", "Make a video") })
    private val clipper = TasksRunProvider.TaskInfo("clip-it", "Clip it", "", null)
    private val secret = TasksRunProvider.TaskInfo("not-granted", "Not granted", "", null)

    @Test fun `list shows the installed tasks the grant names and nothing else`() = runBlocking {
        val catalog = FakeCatalog(gemini, clipper, secret)
        val provider = TasksRunProvider(FakeRunner(), catalog)
        val result = provider.invoke(
            CallContext("r", "t", null, grantsNaming("gemini-send", "clip-it", "gone", "clip-it"), 0),
            "list", buildJsonObject { },
        )
        val rows = result.result!!.jsonObject["tasks"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("gemini-send", "clip-it"), rows.map { it["id"]!!.jsonPrimitive.content })
        assertEquals("Send to Gemini", rows[0]["name"]!!.jsonPrimitive.content)
        assertEquals("Quick macro", rows[0]["description"]!!.jsonPrimitive.content)
        assertTrue("an empty description is left out", "description" !in rows[1])
        assertTrue("list never carries the inputs", rows.none { "inputs" in it })
        assertTrue("a task the grant does not name is never looked up", "not-granted" !in catalog.asked)
    }

    @Test fun `list needs the grant and stops at one hundred`() = runBlocking {
        val none = TasksRunProvider(FakeRunner(), FakeCatalog())
        assertEquals(ErrorCode.PERMISSION_DENIED.name, none.invoke(ctx(), "list", buildJsonObject { }).error?.code)

        val many = (1..150).map { TasksRunProvider.TaskInfo("t$it", "Task $it", "", null) }
        val big = TasksRunProvider(FakeRunner(), FakeCatalog(*many.toTypedArray()))
        val rows = big.invoke(
            CallContext("r", "t", null, grantsNaming(*many.map { it.id }.toTypedArray()), 0),
            "list", buildJsonObject { },
        ).result!!.jsonObject["tasks"]!!.jsonArray
        assertEquals(TasksRunProvider.MAX_LISTED, rows.size)
    }

    @Test fun `read gives one granted task with the inputs its flow accepts`() = runBlocking {
        val provider = TasksRunProvider(FakeRunner(), FakeCatalog(gemini, clipper))
        val ctx = CallContext("r", "t", null, grantsNaming("gemini-send", "clip-it"), 0)
        val info = provider.invoke(ctx, "read", buildJsonObject { put("task", "gemini-send") }).result!!.jsonObject
        assertEquals("gemini-send", info["id"]!!.jsonPrimitive.content)
        assertEquals("Make a video", info["inputs"]!!.jsonObject["prompt"]!!.jsonPrimitive.content)
        val plain = provider.invoke(ctx, "read", buildJsonObject { put("task", "clip-it") }).result!!.jsonObject
        assertTrue("a task whose inputs are not known shows none", "inputs" !in plain)
    }

    @Test fun `read refuses a task the grant does not name and one that is not installed`() = runBlocking {
        val catalog = FakeCatalog(gemini, secret)
        val provider = TasksRunProvider(FakeRunner(), catalog)
        val ctx = CallContext("r", "t", null, grantsNaming("gemini-send", "gone"), 0)
        assertEquals(ErrorCode.SCOPE_VIOLATION.name, provider.invoke(ctx, "read", buildJsonObject { put("task", "not-granted") }).error?.code)
        assertEquals(ErrorCode.NOT_FOUND.name, provider.invoke(ctx, "read", buildJsonObject { put("task", "gone") }).error?.code)
        assertEquals(ErrorCode.INVALID_ARGS.name, provider.invoke(ctx, "read", buildJsonObject { }).error?.code)
        assertTrue("a refused read never asks about a task outside the grant", "not-granted" !in catalog.asked)
    }

    @Test fun `a build with no catalog says so instead of listing nothing`() = runBlocking {
        val provider = TasksRunProvider(FakeRunner())
        val ctx = CallContext("r", "t", null, grantsNaming("gemini-send"), 0)
        assertEquals(ErrorCode.CAPABILITY_UNAVAILABLE.name, provider.invoke(ctx, "list", buildJsonObject { }).error?.code)
        assertEquals(ErrorCode.CAPABILITY_UNAVAILABLE.name, provider.invoke(ctx, "read", buildJsonObject { put("task", "gemini-send") }).error?.code)
    }

    @Test fun `run list and read are all asked for under the tasks run permission`() {
        val provider = TasksRunProvider(FakeRunner())
        for (method in listOf("run", "list", "read")) {
            assertEquals(method, "tasks.run", provider.permissionFor(method, buildJsonObject { }))
        }
        assertEquals(null, provider.permissionFor("delete", buildJsonObject { }))
    }

    private fun ctx() = CallContext("r", "t", null, emptyMap(), 0)
}
