package app.autohost

import app.autohost.core.model.RuntimeSpec
import app.autohost.core.model.TaskManifest
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A saved quick macro lives in the dev folder only; triggers and surfaces must still be able to start it. */
class RunnableTasksTest {

    private val manifest = TaskManifest(
        schema = 1,
        id = "app.autohost.macro.morning",
        name = "Morning",
        runtime = RuntimeSpec(type = "flow", entry = "flow.json"),
    )

    private val dir = File("/dev-root/morning")
    private val dev = DevTask(manifest.id, manifest.name, manifest, dir, JsonObject(emptyMap()))

    @Test
    fun `given a task only in the dev folder when looked up then it is found with its folder`() = runBlocking {
        var scanned = emptyList<DevTask>()
        val tasks = RunnableTasks(installed = { null }, refreshDev = { scanned = listOf(dev) }, devTasks = { scanned })

        val found = tasks.find(manifest.id)

        assertEquals(dir.absolutePath, found?.bundlePath)
        assertEquals(manifest.id, found?.manifest?.id)
    }

    @Test
    fun `given an installed task when looked up then the installed copy is used`() = runBlocking {
        val installed = RunnableTask(manifest, JsonObject(emptyMap()), "/installed/morning")
        val tasks = RunnableTasks(installed = { installed }, refreshDev = {}, devTasks = { listOf(dev) })

        assertEquals("/installed/morning", tasks.find(manifest.id)?.bundlePath)
    }

    @Test
    fun `given an unknown task when looked up then nothing is returned`() = runBlocking {
        val tasks = RunnableTasks(installed = { null }, refreshDev = {}, devTasks = { listOf(dev) })

        assertNull(tasks.find("app.autohost.macro.other"))
    }
}
