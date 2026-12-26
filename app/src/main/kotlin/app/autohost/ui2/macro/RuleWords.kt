package app.autohost.ui2.macro

import app.autohost.core.common.AhJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A stored trigger rule said the way the editor says it: "Every day at a time: 07:30". No ids or package names. */
object RuleWords {

    /** The parts of a rule that are worth saying to a person; an app's package name is not one of them. */
    private val SAID = listOf("time", "seconds", "ssid", "name")

    fun of(source: String, paramsJson: String): String {
        val kind = WhenKinds.all.firstOrNull { it.source == source } ?: return "Another way of starting"
        val params = runCatching { AhJson.json.parseToJsonElement(paramsJson) as? JsonObject }.getOrNull()
        val detail = SAID.firstNotNullOfOrNull { key -> (params?.get(key) as? JsonPrimitive)?.content }
        return if (detail.isNullOrEmpty()) kind.label else "${kind.label}: $detail"
    }
}
