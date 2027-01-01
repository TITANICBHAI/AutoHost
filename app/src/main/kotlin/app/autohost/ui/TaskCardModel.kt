package app.autohost.ui

import app.autohost.ui2.macro.MacroCompiler
import app.autohost.ui2.script.ScriptTasks

/** What a Library card may offer for a task, decided away from the screen so that it is tested. Pure: no Android, no I/O. */
object TaskCardModel {

    /** A task made by one of the app's own editors. Only these can be changed or copied. */
    enum class OwnKind { MACRO, SCRIPT }

    /** Null for a task someone else put in the folder: its files are theirs, so the card never touches them. */
    fun ownKind(folderName: String, taskId: String): OwnKind? = when {
        folderName.startsWith("macro-") && taskId.startsWith(MacroCompiler.ID_PREFIX) -> OwnKind.MACRO
        folderName.startsWith(ScriptTasks.FOLDER_PREFIX) && taskId.startsWith(ScriptTasks.ID_PREFIX) -> OwnKind.SCRIPT
        else -> null
    }

    /**
     * The card's switch: [ruleStates] holds one entry per time or event the task has, true when that one is on. Null
     * (no switch) for a task that only ever starts by hand.
     */
    fun automatic(ruleStates: List<Boolean>): Boolean? = if (ruleStates.isEmpty()) null else ruleStates.any { it }

    private val COPY_SUFFIX = Regex(" \\(copy( \\d+)?\\)$")

    /** "Name (copy)", then "Name (copy 2)" and so on; a copy of a copy is numbered, not nested. */
    fun copyName(name: String, taken: Collection<String>): String {
        val base = name.trim().replace(COPY_SUFFIX, "")
        var candidate = "$base (copy)"
        var number = 2
        while (candidate in taken) candidate = "$base (copy ${number++})"
        return candidate
    }
}
