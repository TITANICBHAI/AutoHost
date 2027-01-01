package app.autohost.ui

import app.autohost.AppGraph
import app.autohost.core.model.ScheduleRule
import app.autohost.schedule.TimedTriggers
import app.autohost.ui2.macro.MacroCompiler
import app.autohost.ui2.macro.MacroResult
import app.autohost.ui2.macro.MacroWriter
import app.autohost.ui2.macro.SavedMacro
import app.autohost.ui2.script.ScriptLanguage
import app.autohost.ui2.script.ScriptTasks
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the card and the task page do to a whole task. */
object TaskActions {

    /** Turns every time and event of the task on or off. Starting it by hand is not affected. */
    suspend fun setAutomatic(graph: AppGraph, taskId: String, on: Boolean) {
        val now = graph.clock.nowMs()
        graph.data.triggers.ofTask(taskId).filter { it.enabled != on }.forEach {
            graph.data.triggers.upsert(TimedTriggers.switched(it, on, now))
        }
        graph.data.schedules.ofTask(taskId).filter { it.enabled != on }.forEach { state ->
            if (on) {
                ScheduleRule.fromJson(state.ruleJson)?.let { graph.scheduleController.upsertAndArm(it.copy(enabled = true)) }
            } else {
                graph.scheduleController.disable(state.scheduleId)
            }
        }
        graph.triggerController.reconcile("rule_switched")
    }

    /** Stops the task's runs, forgets its times and events and removes its files. Past runs stay in History. */
    suspend fun delete(graph: AppGraph, entry: TaskEntry) {
        graph.cancelRunsOfTask(entry.taskId)
        graph.data.triggers.ofTask(entry.taskId).forEach { graph.data.triggers.delete(it.ruleId) }
        graph.data.schedules.ofTask(entry.taskId).forEach { graph.scheduleController.remove(it.scheduleId) }
        val dev = entry.dev
        if (dev != null) {
            withContext(Dispatchers.IO) { dev.dir.deleteRecursively() }
            graph.refreshDevTasks()
        } else {
            graph.data.tasks.remove(entry.taskId)
            graph.taskRemover.remove(entry.taskId, keepHistory = true)
        }
        graph.triggerController.reconcile("task_deleted")
    }

    /**
     * A second task with the same steps, under a new name, with its times and events switched off so that the two do
     * not start together. False when the task was not made here or its saved copy cannot be read.
     */
    suspend fun copy(graph: AppGraph, devRoot: File, entry: TaskEntry, takenNames: Collection<String>): Boolean {
        val dev = entry.dev ?: return false
        val name = TaskCardModel.copyName(entry.name, takenNames)
        val now = graph.clock.nowMs()
        return when (TaskCardModel.ownKind(dev.dir.name, dev.taskId)) {
            TaskCardModel.OwnKind.MACRO -> {
                val macro = SavedMacro.open(dev.taskId, dev.dir)?.macro?.copy(name = name) ?: return false
                val compiled = (MacroCompiler.compile(macro, now) as? MacroResult.Ok)?.compiled ?: return false
                MacroWriter.write(graph, File(devRoot, compiled.folderName), macro, compiled, now, startsOn = false)
                true
            }
            TaskCardModel.OwnKind.SCRIPT -> withContext(Dispatchers.IO) {
                val settings = File(dev.dir, ScriptTasks.SETTINGS_FILE).takeIf { it.isFile }?.readText()
                val script = settings?.let { text ->
                    ScriptTasks.read(text) { language: ScriptLanguage ->
                        File(dev.dir, language.file).takeIf { it.isFile }?.readText()
                    }
                } ?: return@withContext false
                val compiled = ScriptTasks.compile(script.copy(name = name), now)
                val dir = File(devRoot, compiled.folderName).apply { mkdirs() }
                compiled.files.forEach { (file, text) -> File(dir, file).writeText(text) }
                graph.refreshDevTasks()
                true
            }
            null -> false
        }
    }
}
