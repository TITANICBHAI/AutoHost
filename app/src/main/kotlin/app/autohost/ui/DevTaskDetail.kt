package app.autohost.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.autohost.AppGraph
import app.autohost.DevTask
import app.autohost.R
import app.autohost.ui2.macro.SavedMacro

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
        if (saved != null) {
            OutlinedButton(onClick = { onEdit(task.taskId) }) { Text(stringResource(R.string.task_change)) }
        }
    }
}
