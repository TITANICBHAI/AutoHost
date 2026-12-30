package app.autohost.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.autohost.AppGraph
import app.autohost.DevTask
import app.autohost.R
import app.autohost.core.designsystem.components.SectionHeader
import app.autohost.ui2.macro.RuleWords
import app.autohost.ui2.macro.SavedMacro
import kotlinx.coroutines.launch

/**
 * The page of a task that is not installed from a bundle, such as a quick macro. [task] is null when nothing by that id
 * exists, which says so instead of drawing an empty screen.
 */
@Composable
fun DevTaskDetail(
    graph: AppGraph,
    task: DevTask?,
    onBack: () -> Unit,
    onOpenRun: (String) -> Unit,
    onEdit: (String) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.task_back)) }
        if (task == null) {
            Text(stringResource(R.string.task_gone), style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        Text(task.name, style = MaterialTheme.typography.headlineSmall)
        if (task.manifest.description.isNotEmpty()) {
            Text(task.manifest.description, style = MaterialTheme.typography.bodyMedium)
        }
        Button(
            onClick = {
                val record = graph.devTaskStarter.start(
                    task.taskId, task.name, task.manifest, task.config, task.dir.absolutePath,
                ).getOrNull()
                if (record != null) onOpenRun(record.runId)
            },
        ) { Text(stringResource(R.string.action_run)) }
        val saved = remember(task) { SavedMacro.open(task.taskId, task.dir) }
        // S07-05: a script saved in the app opens for changes too
        val isScript = task.dir.name.startsWith(app.autohost.ui2.script.ScriptTasks.FOLDER_PREFIX) &&
            task.taskId.startsWith(app.autohost.ui2.script.ScriptTasks.ID_PREFIX)
        if (saved != null || isScript) {
            OutlinedButton(onClick = { onEdit(task.taskId) }) { Text(stringResource(R.string.task_change)) }
        }

        val scope = rememberCoroutineScope()
        val allRules by remember { graph.data.triggers.observeAll() }.collectAsState(initial = emptyList())
        val rules = allRules.filter { it.taskId == task.taskId }
        SectionHeader(stringResource(R.string.task_when))
        if (rules.isEmpty()) {
            Text(stringResource(R.string.task_when_never), style = MaterialTheme.typography.bodySmall)
        }
        rules.forEach { rule ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    RuleWords.of(rule.source, rule.paramsJson),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = { on ->
                        scope.launch {
                            graph.data.triggers.upsert(app.autohost.schedule.TimedTriggers.switched(rule, on, graph.clock.nowMs()))
                            graph.triggerController.reconcile("rule_switched")
                        }
                    },
                )
            }
        }

        // only what the app's own editors made: other folders here are someone's own files
        var confirming by remember { mutableStateOf(false) }
        if (task.dir.name.startsWith("macro-") || isScript) {
            TextButton(onClick = { confirming = true }) { Text(stringResource(R.string.task_delete)) }
        }
        if (confirming) {
            AlertDialog(
                onDismissRequest = { confirming = false },
                title = { Text(stringResource(R.string.task_delete_title, task.name)) },
                text = { Text(stringResource(R.string.task_delete_body)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirming = false
                            scope.launch {
                                graph.cancelRunsOfTask(task.taskId)
                                graph.data.triggers.ofTask(task.taskId).forEach { graph.data.triggers.delete(it.ruleId) }
                                task.dir.deleteRecursively()
                                graph.refreshDevTasks()
                                graph.triggerController.reconcile("macro_deleted")
                                onBack()
                            }
                        },
                    ) { Text(stringResource(R.string.task_delete)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.task_keep)) }
                },
            )
        }
    }
}
