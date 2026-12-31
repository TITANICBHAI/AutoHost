package app.autohost

import androidx.test.core.app.ApplicationProvider
import app.autohost.core.common.AhJson
import app.autohost.core.common.AhResult
import app.autohost.core.engine.orchestrator.StartRequest
import app.autohost.core.model.RunStatus
import app.autohost.core.model.TaskManifest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * S09-07: what a running task reports (its log lines, its heartbeats, that it finished) has to reach the app's run engine.
 * The engine's own tests hand it events directly, so nothing noticed that the real app never connected the two: runs stayed
 * "running" for ever and their logs stayed empty. This runs a real flow through the real graph. SDK 35 for the same reason
 * as [LaunchSmokeTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RunReportsReachTheAppTest {

    @Test fun `a flow that ran to the end is shown as finished with its log line`() {
        val app = ApplicationProvider.getApplicationContext<AutoHostApp>()
        val graph = app.graph
        val folder = File(app.filesDir, "tasks/run-reports-test").apply { mkdirs() }
        File(folder, "flow.json").writeText("""{"schema": 1, "steps": [{"log": {"message": "said by the flow"}}]}""")
        val manifest = AhJson.json.decodeFromString(
            TaskManifest.serializer(),
            """{"schema": 1, "id": "app.autohost.test.reports", "name": "Reports", "version": "1.0.0",
               "host_api": ">=1 <2", "runtime": {"type": "flow", "entry": "flow.json"}, "needs": {"capabilities": []}}""",
        )

        val started = graph.orchestrator.start(
            StartRequest(
                taskId = manifest.id,
                taskName = manifest.name,
                manifest = manifest,
                config = JsonObject(emptyMap()),
                profile = JsonObject(emptyMap()),
                profileId = null,
                taskPath = folder.absolutePath,
                runDir = File(app.filesDir, "runs/run-reports-test").absolutePath,
            ),
        )
        val runId = (started as AhResult.Ok).value.runId
        val ended = runBlocking {
            withTimeoutOrNull(20_000) {
                graph.runStore.runs.first { runs -> runs.any { it.runId == runId && !it.active } }
            }
        }

        assertNotNull("the run never ended, it is ${graph.runStore.get(runId)?.status}", ended)
        assertEquals(RunStatus.SUCCEEDED, graph.runStore.get(runId)?.status)
        assertTrue(
            "the log line is missing: ${graph.runStore.snapshot(runId).map { it.type }}",
            graph.runStore.snapshot(runId).any { it.message == "said by the flow" },
        )
    }
}
