package app.autohost.ui2.script

import app.autohost.core.common.AhJson
import app.autohost.core.model.TaskManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptTaskTest {

    private val python = ScriptTask("My Script", ScriptLanguage.PYTHON, "print('hi')")

    private fun manifestOf(task: ScriptTask): TaskManifest = AhJson.json.decodeFromString(
        TaskManifest.serializer(),
        ScriptTasks.compile(task, nowMs = 1_000L).files.getValue("task.json"),
    )

    @Test fun `a script with nothing ticked may do nothing beyond running`() {
        val manifest = manifestOf(python)
        assertEquals("python", manifest.runtime.type)
        assertEquals("main.py", manifest.runtime.entry)
        assertEquals(emptyList<String>(), manifest.needs.capabilities.map { it.id })
        assertTrue(manifest.id.startsWith(ScriptTasks.ID_PREFIX + "my-script-"))
    }

    @Test fun `what was ticked is what the script asks for`() {
        val manifest = manifestOf(
            python.copy(apps = listOf("com.example.app"), notify = true, websites = "example.com, api.example.com"),
        )
        assertEquals(
            listOf("device.app.launch", "device.app.query", "device.ui.observe", "device.ui.act", "notify.post", "net.http"),
            manifest.needs.capabilities.map { it.id },
        )
        assertTrue(manifest.execution.needsUnlockedScreen)
        assertEquals("com.example.app", manifest.needs.apps.single().packageName)
    }

    @Test fun `a saved script reads back and keeps its identity when saved again`() {
        val task = python.copy(language = ScriptLanguage.JAVASCRIPT, code = ScriptLanguage.JAVASCRIPT.example, notify = true)
        val first = ScriptTasks.compile(task, nowMs = 1_000L)
        val read = ScriptTasks.read(first.files.getValue(ScriptTasks.SETTINGS_FILE)) { first.files[it.file] }
        assertEquals(task, read)
        val again = ScriptTasks.compile(task.copy(name = "Renamed"), nowMs = 999_999L, keepTaskId = first.taskId)
        assertEquals(first.taskId, again.taskId)
        assertEquals(first.folderName, again.folderName)
        assertNull(ScriptTasks.read("not json") { "" })
    }

    @Test fun `what cannot work is said before saving`() {
        assertEquals(emptyList<String>(), ScriptTasks.problems(python, pythonInBuild = true))
        assertEquals(2, ScriptTasks.problems(ScriptTask("", ScriptLanguage.PYTHON, ""), pythonInBuild = true).size)
        assertEquals(1, ScriptTasks.problems(python, pythonInBuild = false).size)
        assertEquals(1, ScriptTasks.problems(python.copy(language = ScriptLanguage.JAVASCRIPT), pythonInBuild = true).size)
        assertEquals(1, ScriptTasks.problems(python.copy(websites = "nosite"), pythonInBuild = true).size)
    }

    @Test fun `a picked file says its language by its ending`() {
        assertEquals(ScriptLanguage.PYTHON, ScriptTasks.languageOf("Do This.PY"))
        assertEquals(ScriptLanguage.JAVASCRIPT, ScriptTasks.languageOf("go.js"))
        assertNull(ScriptTasks.languageOf("notes.txt"))
    }
}
