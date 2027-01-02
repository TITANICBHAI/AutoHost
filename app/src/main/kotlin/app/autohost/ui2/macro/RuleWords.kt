package app.autohost.ui2.macro

import app.autohost.core.common.AhJson
import app.autohost.schedule.RepeatTimes
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A stored trigger rule said the way the editor says it: "Every day at a time: 07:30". No ids or package names. */
object RuleWords {

    /** The parts of a rule that are worth saying to a person; an app's package name is not one of them. */
    private val SAID = listOf("time", "seconds", "ssid", "name")

    fun of(source: String, paramsJson: String): String {
        val params = runCatching { AhJson.json.parseToJsonElement(paramsJson) as? JsonObject }.getOrNull()
        // Two kinds can share a source, so a kind is only the one when its fixed params are in the rule too.
        val kind = WhenKinds.all.firstOrNull { kind ->
            kind.source == source && kind.fixed.all { (key, value) -> (params?.get(key) as? JsonPrimitive)?.content == value }
        } ?: return "Another way of starting"
        val said = SAID.firstNotNullOfOrNull { key -> (params?.get(key) as? JsonPrimitive)?.content }
        val days = (params?.get("days") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.toIntOrNull() }
        val level = (params?.get("percent") as? JsonPrimitive)?.content
        val every = (params?.get("minutes") as? JsonPrimitive)?.content?.toIntOrNull()
        val start = (params?.get("start") as? JsonPrimitive)?.content
        val nonstop = (params?.get("mode") as? JsonPrimitive)?.content == RepeatTimes.NONSTOP
        val detail = when {
            every != null -> listOfNotNull(
                (every / 60).takeIf { it > 0 }?.let { "$it h" },
                (every % 60).takeIf { it > 0 }?.let { "$it min" },
                start?.let { "from $it, " + if (nonstop) "keeps counting" else "starts again each day" },
            ).joinToString(" ")
            days != null -> listOfNotNull(Weekdays.words(days), said).joinToString(" at ")
            level != null -> "$level%"
            else -> said
        }
        return if (detail.isNullOrEmpty()) kind.label else "${kind.label}: $detail"
    }
}
