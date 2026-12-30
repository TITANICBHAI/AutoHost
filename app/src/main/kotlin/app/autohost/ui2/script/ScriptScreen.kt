package app.autohost.ui2.script

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.autohost.AppGraph
import app.autohost.DevTask
import app.autohost.ui2.pickers.AppPickerButton
import app.autohost.ui2.pickers.PickerModel
import app.autohost.ui2.pickers.rememberInstalledApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * S07-05: write, paste or pick a Python or JavaScript script and save it as a task. A macro runs it with its "Run another
 * task" step. With [editing] the saved script opens for changes.
 */
@Composable
fun ScriptScreen(
    graph: AppGraph,
    devRoot: File?,
    pythonInBuild: Boolean,
    editing: DevTask?,
    onBack: () -> Unit,
    onSaved: (taskId: String) -> Unit,
) {
    val context = graph.appContext
    val scope = rememberCoroutineScope()
    val start = remember(editing) {
        editing?.let { task ->
            runCatching {
                ScriptTasks.read(File(task.dir, ScriptTasks.SETTINGS_FILE).readText()) { File(task.dir, it.file).readText() }
            }.getOrNull()
        }
    }
    val first = if (pythonInBuild) ScriptLanguage.PYTHON else ScriptLanguage.JAVASCRIPT
    var task by remember(editing) { mutableStateOf(start ?: ScriptTask("", first, "")) }
    var problems by remember { mutableStateOf(emptyList<String>()) }
    var saving by remember { mutableStateOf(false) }
    val apps = rememberInstalledApps(graph)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                runCatching {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                        // one character more than allowed is enough to know the file is too long
                        val buffer = CharArray(ScriptTasks.MAX_CHARS + 1)
                        var length = 0
                        while (length < buffer.size) {
                            val read = reader.read(buffer, length, buffer.size - length)
                            if (read < 0) break
                            length += read
                        }
                        String(buffer, 0, length)
                    }
                    if (text == null) null else name to text
                }.getOrNull()
            }
            if (picked == null) {
                problems = listOf("The file could not be read.")
            } else {
                val (name, text) = picked
                problems = emptyList()
                task = task.copy(
                    code = text,
                    language = ScriptTasks.languageOf(name) ?: task.language,
                    name = task.name.ifBlank { name.substringBeforeLast('.') },
                )
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onBack) { Text("\u2190 Back") }
        Text(if (editing == null) "New script" else "Change script", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = task.name, onValueChange = { task = task.copy(name = it) }, label = { Text("Name") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (language in ScriptLanguage.entries) {
                if (language == task.language) {
                    Button(onClick = {}) { Text(language.label) }
                } else {
                    OutlinedButton(onClick = { task = task.copy(language = language) }) { Text(language.label) }
                }
            }
        }
        OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text("Choose a .py or .js file")
        }
        OutlinedTextField(
            value = task.code,
            onValueChange = { task = task.copy(code = it) },
            label = { Text("Script") },
            placeholder = { Text(task.language.example) },
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            minLines = 10,
            maxLines = 24,
            modifier = Modifier.fillMaxWidth(),
        )

        Text("What may it do?", style = MaterialTheme.typography.titleMedium)
        Text("Open, read and tap in these apps:", style = MaterialTheme.typography.bodyMedium)
        for (pkg in task.apps) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(PickerModel.appLabel(apps, pkg) ?: "An app that is not installed", modifier = Modifier.weight(1f))
                TextButton(onClick = { task = task.copy(apps = task.apps - pkg) }) { Text("Remove") }
            }
        }
        AppPickerButton("", "", apps, context.packageName, blankText = "+ Add an app") { pkg ->
            if (pkg.isNotBlank() && pkg !in task.apps) task = task.copy(apps = task.apps + pkg)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Show notifications", modifier = Modifier.weight(1f))
            Switch(checked = task.notify, onCheckedChange = { task = task.copy(notify = it) })
        }
        OutlinedTextField(
            value = task.websites, onValueChange = { task = task.copy(websites = it) },
            label = { Text("Websites it may reach, for example example.com") }, modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Only save code you trust. These choices limit the AutoHost commands, but a Python script runs inside AutoHost and " +
                "could get at what AutoHost keeps on this phone, including a saved lock PIN or password.",
            style = MaterialTheme.typography.bodySmall,
        )

        problems.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Button(
            enabled = !saving,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                problems = ScriptTasks.problems(task, pythonInBuild)
                if (problems.isEmpty() && devRoot == null) {
                    problems = listOf("This phone has no app storage available for tasks right now.")
                }
                if (problems.isEmpty() && devRoot != null) {
                    saving = true
                    val compiled = ScriptTasks.compile(task, graph.clock.nowMs(), editing?.taskId)
                    scope.launch {
                        val written = withContext(Dispatchers.IO) {
                            runCatching {
                                val dir = (editing?.dir ?: File(devRoot, compiled.folderName)).apply { mkdirs() }
                                // a script that changed language must not keep the old file beside the new one
                                ScriptLanguage.entries.forEach { File(dir, it.file).delete() }
                                compiled.files.forEach { (name, text) -> File(dir, name).writeText(text) }
                                graph.refreshDevTasks()
                            }.isSuccess
                        }
                        if (written) {
                            onSaved(compiled.taskId)
                        } else {
                            saving = false
                            problems = listOf("The script could not be saved. Check that the phone has free space, then try again.")
                        }
                    }
                }
            },
        ) { Text("Save script") }
        Text(
            "To start it from a time, a button or another event, make a quick macro and add the step \"Run another task\".",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
