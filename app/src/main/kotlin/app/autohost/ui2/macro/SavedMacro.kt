package app.autohost.ui2.macro

import java.io.File

/** A macro on the phone that can be opened and changed: which task it is, where it lives, and what was chosen for it. */
data class SavedMacro(val taskId: String, val dir: File, val macro: Macro) {

    companion object {
        /**
         * The macro of the task [taskId] in [dir], or null when the folder holds none: a task that is not a macro, or a
         * macro saved before the editor kept its own copy ([MacroFile]).
         */
        fun open(taskId: String, dir: File): SavedMacro? {
            val file = File(dir, MacroFile.NAME)
            if (!file.isFile) return null
            val macro = runCatching { MacroFile.read(file.readText()) }.getOrNull() ?: return null
            return SavedMacro(taskId, dir, macro)
        }
    }
}
