package app.autohost.ui2.script

import app.autohost.ui2.macro.MacroCompiler
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

enum class ScriptLanguage(val label: String, val runtime: String, val file: String, val example: String) {
    PYTHON("Python", "python", "main.py", "from autohost import log\n\nlog.info(\"Hello from my script\")"),
    JAVASCRIPT("JavaScript", "javascript", "main.js", "export function main() {\n  autohost.log.info(\"Hello from my script\");\n}"),
}

/**
 * S07-05: a script the person typed, pasted or picked from a file, and what it may do. [apps] are the apps it may open,
 * read and touch; [websites] is a comma-separated list of the sites it may reach.
 */
data class ScriptTask(
    val name: String,
    val language: ScriptLanguage,
    val code: String,
    val apps: List<String> = emptyList(),
    val notify: Boolean = false,
    val websites: String = "",
)

/** The files of one script task in the dev folder. */
data class CompiledScript(val taskId: String, val folderName: String, val files: Map<String, String>)

/** Turns a [ScriptTask] into a task folder and reads it back. Pure, so it is tested without a phone. */
object ScriptTasks {

    const val ID_PREFIX = "app.autohost.script."
    const val FOLDER_PREFIX = "script-"
    const val SETTINGS_FILE = "script.json"
    const val MAX_CHARS = 200_000

    private val SITE = Regex("^(\\*\\.)?([a-z0-9]([a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,}$")
    private val MAIN = Regex("\\bmain\\b")

    fun languageOf(fileName: String): ScriptLanguage? {
        val lower = fileName.lowercase()
        return ScriptLanguage.entries.firstOrNull { lower.endsWith("." + it.file.substringAfter('.')) }
    }

    fun websites(text: String): List<String> =
        text.lowercase().split(Regex("[,;\\s]+")).filter { it.isNotEmpty() }.distinct()

    /** What stops this script from being saved, in words; empty when nothing does. */
    fun problems(task: ScriptTask, pythonInBuild: Boolean): List<String> = buildList {
        if (task.name.isBlank()) add("Give the script a name.")
        if (task.code.isBlank()) add("Type or paste the script, or choose a file.")
        if (task.code.length > MAX_CHARS) add("The script is too long to save here.")
        if (task.code.contains('\u0000')) add("That is not a text file.")
        if (task.language == ScriptLanguage.PYTHON && !pythonInBuild) add("This version of AutoHost has no Python. Use JavaScript.")
        if (task.language == ScriptLanguage.JAVASCRIPT && task.code.isNotBlank() && !MAIN.containsMatchIn(task.code)) {
            add("A JavaScript script needs a main function: export function main() { }")
        }
        websites(task.websites).filterNot { SITE.matches(it) }.forEach { add("\"$it\" is not a website name. Write it like example.com.") }
    }

    /** [keepTaskId] keeps a saved script's identity, so macros that run it still find it. */
    fun compile(task: ScriptTask, nowMs: Long, keepTaskId: String? = null): CompiledScript {
        val folder = keepTaskId?.removePrefix(ID_PREFIX) ?: (MacroCompiler.slug(task.name) + "-" + nowMs.toString(36).takeLast(4))
        val taskId = ID_PREFIX + folder
        return CompiledScript(
            taskId = taskId,
            folderName = FOLDER_PREFIX + folder,
            files = mapOf(
                "task.json" to manifest(taskId, task).toString(),
                task.language.file to task.code,
                SETTINGS_FILE to settings(task).toString(),
            ),
        )
    }

    private fun manifest(taskId: String, task: ScriptTask): JsonObject {
        val apps = task.apps.filter { it.isNotBlank() }.distinct()
        val sites = websites(task.websites)
        return buildJsonObject {
            put("schema", 1)
            put("id", taskId)
            put("name", task.name.trim())
            put("version", "1.0.0")
            put("description", task.language.label + " script")
            put("host_api", ">=1 <2")
            putJsonObject("runtime") { put("type", task.language.runtime); put("entry", task.language.file) }
            putJsonObject("needs") {
                putJsonArray("capabilities") {
                    if (apps.isNotEmpty()) {
                        for (id in listOf("device.app.launch", "device.app.query", "device.ui.observe")) {
                            add(need(id, buildJsonObject { put("packages", strings(apps)) }))
                        }
                        add(
                            need(
                                "device.ui.act",
                                buildJsonObject {
                                    put("packages", strings(apps))
                                    put("allow_coordinates", true)
                                    put("allow_global", true)
                                },
                            ),
                        )
                    }
                    if (task.notify) add(need("notify.post", buildJsonObject { }))
                    if (sites.isNotEmpty()) add(need("net.http", buildJsonObject { put("domains", strings(sites)) }))
                }
                putJsonArray("optional") { }
                putJsonArray("apps") { apps.forEach { add(buildJsonObject { put("package", it) }) } }
            }
            putJsonObject("triggers") {
                put("manual", true)
                putJsonObject("schedule") { put("allowed", false) }
                putJsonArray("events") { }
            }
            putJsonObject("execution") {
                put("ui_exclusive", apps.isNotEmpty())
                put("needs_unlocked_screen", apps.isNotEmpty())
                put("pausable", true)
                put("timeout_minutes", 10)
                put("idle_timeout_seconds", 300)
                put("max_attempts", 1)
            }
            putJsonObject("ui") { put("mode", "auto") }
        }
    }

    private fun need(id: String, scope: JsonObject) = buildJsonObject {
        put("id", id)
        put("scope", scope)
    }

    private fun strings(values: List<String>) = JsonArray(values.map { JsonPrimitive(it) })

    private fun settings(task: ScriptTask): JsonObject = buildJsonObject {
        put("name", task.name.trim())
        put("language", task.language.name)
        put("apps", strings(task.apps.filter { it.isNotBlank() }.distinct()))
        put("notify", task.notify)
        put("websites", websites(task.websites).joinToString(", "))
    }

    /** The script saved as [settingsText] with [code], or null when the text is not one of ours. */
    fun read(settingsText: String, code: (ScriptLanguage) -> String?): ScriptTask? {
        val o = runCatching { Json.parseToJsonElement(settingsText) as? JsonObject }.getOrNull() ?: return null
        fun text(key: String): String? = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val language = ScriptLanguage.entries.firstOrNull { it.name == text("language") } ?: return null
        return ScriptTask(
            name = text("name") ?: return null,
            language = language,
            code = code(language) ?: return null,
            apps = (o["apps"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty(),
            notify = (o["notify"] as? JsonPrimitive)?.booleanOrNull == true,
            websites = text("websites").orEmpty(),
        )
    }
}
