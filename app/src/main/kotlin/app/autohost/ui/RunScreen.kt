package app.autohost.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.autohost.AutoHostApp
import app.autohost.MainActivity
import app.autohost.R
import app.autohost.core.designsystem.components.LogLine
import app.autohost.core.designsystem.components.StatusChip
import app.autohost.core.model.BrokerEvent
import app.autohost.core.model.RunStatus
import app.autohost.ui2.RunLabels
import app.autohost.ui2.RunStatusChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Run screen (P5-10, docs/UI_SPEC.md S08): live log + stage timeline + incidents + audit viewer +
 * pause/resume/resume-waiting-user/stop/export. Incidents (§12.5) list first while open; the audit
 * trail shows the last 20 broker calls with outcome and duration.
 */
@Composable
fun RunScreen(activity: MainActivity, runId: String?, onBack: () -> Unit) {
    val graph = (activity.application as AutoHostApp).graph
    val runs by graph.runStore.runs.collectAsState()
    val run = runs.firstOrNull { it.runId == runId }
    var events by remember(runId) { mutableStateOf<List<BrokerEvent>>(emptyList()) }
    // S09-13: a run from before the app was last closed is only in the database
    var stored by remember(runId) { mutableStateOf<app.autohost.core.data.db.RunEntity?>(null) }
    val entries by remember(graph) {
        TaskCatalog.observe(graph.data.tasks.observeActive(), graph.devTasks.tasks)
    }.collectAsState(initial = emptyList())
    LaunchedEffect(runId) {
        val activeRunId = runId ?: return@LaunchedEffect
        if (graph.runStore.get(activeRunId) == null) {
            stored = graph.data.runs.byRunId(activeRunId)
            events = savedLog(graph, activeRunId)
            return@LaunchedEffect
        }
        events = graph.runStore.snapshot(activeRunId, limit = RunLog.MAX)
        graph.runStore.events(activeRunId).collect { event ->
            events = RunLog.add(events, event)
        }
    }
    val incidents = runId?.let { graph.incidents.openOf(it) }.orEmpty()
    val audit = runId?.let { graph.auditMem.forRun(it).takeLast(20) }.orEmpty()
    val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    // P14-04 (S30): agent runs render the thought → action timeline, the usage panel and the
    // host verdict. The holder ignores non-agent events, so feeding unconditionally is safe;
    // the detail renders only for the synthesized agent task.
    val agentDetailState = remember(runId) { app.autohost.ui.agent.AgentRunDetailState(graph.clock) }
    var agentDetail by remember(runId) { mutableStateOf(agentDetailState.snapshot()) }
    LaunchedEffect(runId) {
        val activeRunId = runId ?: return@LaunchedEffect
        var seen = if (graph.runStore.get(activeRunId) == null) {
            savedLog(graph, activeRunId)
        } else {
            graph.runStore.snapshot(activeRunId, limit = RunLog.MAX)
        }
        seen.forEach {
            agentDetailState.onEvent(it)
        }
        agentDetail = agentDetailState.snapshot()
        graph.runStore.events(activeRunId).collect { event ->
            val next = RunLog.add(seen, event)
            if (next !== seen) {
                seen = next
                agentDetailState.onEvent(event)
                agentDetail = agentDetailState.snapshot()
            }
        }
    }
    val taskId = run?.taskId ?: stored?.taskId
    val isAgentRun = taskId == "builtin.agent.adhoc"

    // R4/S31: the just-exported bundle can be viewed in place (no picker); the viewer also
    // accepts an external bundle via its own document picker
    val agentViewerState = remember(runId) {
        // identity redact is CORRECT here: a bundle was already redacted at export time
        // (AppRunExporter applies the shared Redactor before the zip is written)
        app.autohost.ui.agent.AgentSectionViewerState(redact = { it })
    }
    var agentViewerBytes by remember(runId) { mutableStateOf<ByteArray?>(null) }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                val savedName = taskId?.let { id -> RunLabels.taskName(id, entries.firstOrNull { it.taskId == id }?.name) }
                Text(run?.taskName ?: savedName.orEmpty(), style = MaterialTheme.typography.titleLarge)
                Text(
                    "attempt ${run?.attempt ?: stored?.attempt ?: 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val savedStatus = stored?.status?.let { RunLabels.statusOf(it) }
            if (run != null) StatusChip(run.status) else if (savedStatus != null) RunStatusChip(savedStatus)
        }
        run?.stage?.let { stage ->
            Text("stage: $stage", style = MaterialTheme.typography.labelMedium)
        }
        RunLog.why(run?.reason ?: stored?.reasonCode)?.let { reason ->
            Text(
                reason,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (isAgentRun) {
            app.autohost.ui.agent.AgentRunDetail(state = agentDetailState, modifier = Modifier.fillMaxWidth())
            // `agentDetail` is read to recompose this scope when the state advances
            Text(
                "${agentDetail.entries.size} timeline entries",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // R4/S31: the .aarun agent-section viewer — in place for the just-exported bundle,
            // with the document picker for an external one
            app.autohost.ui.agent.AgentBundleViewer(
                state = agentViewerState,
                initialBundleBytes = agentViewerBytes,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // ---- actions: pause/resume (cooperative), resume-after-WAITING_USER/INTERRUPTED, stop, export
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (run?.status == RunStatus.RUNNING) {
                OutlinedButton(onClick = { graph.orchestrator.requestPause(runId ?: return@OutlinedButton) }) {
                    Text("Pause")
                }
            }
            if (run?.status == RunStatus.PAUSED) {
                Button(onClick = { graph.orchestrator.requestResume(runId ?: return@Button) }) {
                    Text("Resume")
                }
            }
            if (run?.status == RunStatus.WAITING_USER || run?.status == RunStatus.INTERRUPTED) {
                Button(onClick = {
                    if (runId == null) return@Button
                    val checkpoint = graph.checkpoints.load(runId)
                    graph.appScope.launch { graph.orchestrator.resume(runId, checkpoint) }
                }) {
                    Text("Resume run")
                }
            }
            Button(
                onClick = { if (runId != null) graph.orchestrator.cancel(runId) },
                enabled = run != null && run.status.active,
            ) {
                Text(stringResource(R.string.action_stop))
            }
            OutlinedButton(onClick = {
                val exportRunId = runId ?: return@OutlinedButton
                graph.appScope.launch(Dispatchers.IO) {
                    val bytes = graph.runExporter.export(exportRunId) ?: return@launch
                    File(graph.runsRoot(), "$exportRunId.aarun").writeBytes(bytes)
                    agentViewerBytes = bytes // R4: view the just-exported bundle in place
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(
                            graph.appContext,
                            "saved $exportRunId.aarun",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }) {
                Text("Export")
            }
            OutlinedButton(onClick = onBack) { Text("Back") }
        }

        // ---- incidents (§12.5): unresolved first
        if (incidents.isNotEmpty()) {
            Text("INCIDENTS", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
            for (incident in incidents) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(8.dp)) {
                        Text(
                            "${incident.capability}.${incident.method} → ${incident.errorCode ?: "FAILED"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            "stage: ${incident.stage ?: "-"} · opened ${timeFormat.format(Date(incident.openedAtMs))}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }

        // ---- stage timeline (§13.1): begin/end pairs from the event stream
        val stageEvents = events.filter { it.type == "stage_begin" || it.type == "stage_end" }
        if (stageEvents.isNotEmpty()) {
            Text("TIMELINE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            for (event in stageEvents.takeLast(12)) {
                val ok = event.data?.get("ok")?.toString()
                Text(
                    "${timeFormat.format(Date(event.ts))}  ${if (event.type == "stage_begin") "▶" else "■"} ${event.stage ?: ""}" +
                        if (event.type == "stage_end" && ok != null) " ($ok)" else "",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        // ---- audit trail (§13.1): last 20 broker calls
        if (audit.isNotEmpty()) {
            Text("AUDIT", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            for (entry in audit.takeLast(8)) {
                Text(
                    "${timeFormat.format(Date(entry.tsMs))}  ${entry.capability}.${entry.method} " +
                        "${if (entry.ok) "ok" else "FAIL ${entry.errorCode ?: ""}"} ${entry.durationMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = if (entry.ok) Color.Unspecified else MaterialTheme.colorScheme.error,
                )
            }
        }

        Text("LOG", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        val lines = events.mapNotNull { event -> RunLog.row(event)?.let { event.ts to it } }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // No keys: two reports can read the same, and a repeated key stops the app.
            items(lines) { (ts, row) ->
                LogLine(
                    time = timeFormat.format(Date(ts)),
                    level = row.level,
                    message = words(row),
                )
            }
        }
    }
}

private suspend fun savedLog(graph: app.autohost.AppGraph, runId: String): List<BrokerEvent> = try {
    graph.data.runs.eventsAfter(runId, 0L, RunLog.MAX).map { StoredLog.event(it) }
} catch (e: kotlin.coroutines.cancellation.CancellationException) {
    throw e
} catch (e: Exception) {
    emptyList() // an unreadable log shows as an empty one, the screen still opens
}

/** S09-10: a log line put into words. */
@Composable
private fun words(row: RunLog.Row): String = when (row) {
    is RunLog.Row.Said -> row.text
    is RunLog.Row.Step -> {
        val name = stringResource(RunLog.nameOf(row.command))
        when (row.state) {
            "started" -> stringResource(R.string.step_log_started, name)
            "done" -> stringResource(R.string.step_log_done, name)
            "skipped" -> stringResource(R.string.step_log_skipped)
            "again" -> stringResource(R.string.step_log_again, row.attempt, row.of)
            else -> stringResource(R.string.step_log_failed, name, row.why.orEmpty()).trim()
        }
    }
    is RunLog.Row.Ended -> when (row.status) {
        "SUCCEEDED" -> stringResource(R.string.run_log_finished)
        "CANCELLED" -> stringResource(R.string.run_log_stopped)
        "WAITING_USER" -> stringResource(R.string.run_log_waiting, row.why.orEmpty()).trim()
        else -> stringResource(R.string.run_log_failed, row.why.orEmpty()).trim()
    }
}
