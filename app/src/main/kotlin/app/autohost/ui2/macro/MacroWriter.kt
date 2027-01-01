package app.autohost.ui2.macro

import app.autohost.AppGraph
import app.autohost.core.common.Ids
import app.autohost.core.data.db.TriggerRuleEntity
import java.io.File

/** Puts a compiled macro on the phone: the one way a macro is stored, used by the editor and by "Copy" on a card. */
object MacroWriter {

    /** [startsOn] false stores its times and events switched off. */
    suspend fun write(graph: AppGraph, dir: File, macro: Macro, compiled: CompiledMacro, nowMs: Long, startsOn: Boolean) {
        dir.mkdirs()
        File(dir, "task.json").writeText(compiled.taskJson)
        File(dir, "flow.json").writeText(compiled.flowJson)
        File(dir, MacroFile.NAME).writeText(MacroFile.write(macro))
        // a macro saved again must not keep the times it had before as well
        graph.data.triggers.ofTask(compiled.taskId).forEach { graph.data.triggers.delete(it.ruleId) }
        // INT-M1: "Several times a day" is one rule per time; every other start is a single rule
        compiled.rules.forEach { rule ->
            graph.data.triggers.upsert(
                TriggerRuleEntity(
                    ruleId = Ids.ulid(nowMs),
                    taskId = compiled.taskId,
                    source = rule.source,
                    paramsJson = rule.params.toString(),
                    cooldownSeconds = rule.cooldownSeconds,
                    debounceMs = rule.debounceMs,
                    busyPolicy = rule.busyPolicy,
                    queueMax = 5,
                    enabled = startsOn,
                    armed = false,
                    createdAt = nowMs,
                    updatedAt = nowMs,
                ),
            )
        }
        graph.refreshDevTasks()
        // Without these two the trigger is only stored: no grant drops the event, no reconcile leaves a time unarmed
        // until the app is next started.
        graph.data.grants.replaceAll(
            compiled.taskId,
            MacroTriggerGrants.records(compiled.rules.map { it.source }, graph.grantService::fingerprint),
            granted = true,
        )
        graph.triggerController.reconcile("macro_saved")
    }
}
