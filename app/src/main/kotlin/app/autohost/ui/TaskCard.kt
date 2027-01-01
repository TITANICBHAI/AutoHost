package app.autohost.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.autohost.R

/** What a card lets the person do. A null entry is not offered for this task. */
internal class TaskCardActions(
    val onOpen: () -> Unit,
    val onRun: (() -> Unit)?,
    val onEdit: (() -> Unit)?,
    val onCopy: (() -> Unit)?,
    val onDelete: (() -> Unit)?,
    val onAutomatic: (Boolean) -> Unit,
)

/**
 * One Library card: tap it to open the task, hold it to copy or delete it. [automatic] is the switch for its times and
 * events, null when it only starts by hand.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TaskCard(
    row: TaskRow,
    nowMs: Long,
    automatic: Boolean?,
    actions: TaskCardActions,
    readiness: app.autohost.ui2.TaskReadiness.Result? = null,
    onOpenSetup: () -> Unit = {},
) {
    val entry = row.entry
    var menuOpen by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    val hasMenu = actions.onCopy != null || actions.onDelete != null
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .combinedClickable(
                    onClickLabel = stringResource(R.string.action_open),
                    onLongClickLabel = if (hasMenu) stringResource(R.string.library_card_options, entry.name) else null,
                    onLongClick = if (hasMenu) ({ menuOpen = true }) else null,
                    onClick = actions.onOpen,
                )
                .padding(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(entry.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                val running = row.status == TaskStatus.RUNNING
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        stringResource(if (running) R.string.library_status_running else R.string.library_status_ready),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                actions.onEdit?.let { edit ->
                    val label = stringResource(R.string.library_edit, entry.name)
                    IconButton(onClick = edit, modifier = Modifier.semantics { contentDescription = label }) {
                        Text("\u270E", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                actions.onCopy?.let { copy ->
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_copy)) },
                        onClick = {
                            menuOpen = false
                            copy()
                        },
                    )
                }
                if (actions.onDelete != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.task_delete)) },
                        onClick = {
                            menuOpen = false
                            confirming = true
                        },
                    )
                }
            }
            val ago = row.lastRunAt?.let { agoText(TaskListModel.age(nowMs, it)) } ?: ""
            Text(
                when (row.lastResult) {
                    LastResult.NONE -> stringResource(R.string.library_last_none)
                    LastResult.SUCCEEDED -> stringResource(R.string.library_last_succeeded, ago)
                    LastResult.FAILED -> stringResource(R.string.library_last_failed, ago)
                    LastResult.STOPPED -> stringResource(R.string.library_last_stopped, ago)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (readiness != null && !readiness.ready) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        readiness.line(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onOpenSetup) { Text("Set up") }
                }
            }
            if (actions.onRun != null || automatic != null) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    actions.onRun?.let { run ->
                        Button(onClick = run) { Text(stringResource(R.string.action_run)) }
                    }
                    Spacer(Modifier.weight(1f))
                    if (automatic != null) {
                        Row(
                            Modifier.toggleable(value = automatic, role = Role.Switch, onValueChange = actions.onAutomatic),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.library_automatic),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            Switch(checked = automatic, onCheckedChange = null)
                        }
                    }
                }
            }
        }
    }
    val delete = actions.onDelete
    if (confirming && delete != null) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.task_delete_title, entry.name)) },
            text = { Text(stringResource(R.string.task_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        delete()
                    },
                ) { Text(stringResource(R.string.task_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.task_keep)) }
            },
        )
    }
}

@Composable
private fun agoText(age: Pair<TaskListModel.AgeUnit, Long>): String = when (age.first) {
    TaskListModel.AgeUnit.NOW -> stringResource(R.string.age_now)
    TaskListModel.AgeUnit.MINUTES -> stringResource(R.string.age_minutes, age.second.toInt())
    TaskListModel.AgeUnit.HOURS -> stringResource(R.string.age_hours, age.second.toInt())
    TaskListModel.AgeUnit.DAYS -> stringResource(R.string.age_days, age.second.toInt())
}
