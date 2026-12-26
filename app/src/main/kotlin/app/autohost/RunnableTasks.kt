package app.autohost

import app.autohost.core.model.TaskManifest
import kotlinx.serialization.json.JsonObject

/** What starting a run needs to know about a task, wherever the task lives. */
data class RunnableTask(
    val manifest: TaskManifest,
    val config: JsonObject,
    val bundlePath: String,
)

/**
 * The one lookup behind `AppGraph.startRun`: an installed task, otherwise a dev-folder task. Quick macros are saved to the
 * dev folder only, so without the second half no trigger, schedule, tile, widget or ball could ever start one.
 * [refreshDev] runs before the dev folder is read, because an alarm can start the process before any screen has scanned it.
 */
class RunnableTasks(
    private val installed: suspend (String) -> RunnableTask?,
    private val refreshDev: () -> Unit,
    private val devTasks: () -> List<DevTask>,
) {
    suspend fun find(taskId: String): RunnableTask? {
        installed(taskId)?.let { return it }
        refreshDev()
        return devTasks().firstOrNull { it.taskId == taskId }
            ?.let { RunnableTask(it.manifest, it.config, it.dir.absolutePath) }
    }
}
