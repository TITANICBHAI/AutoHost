package app.autohost.ui

import app.autohost.core.data.db.RunEventEntity
import app.autohost.core.model.BrokerEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * S09-13: a past run's log as it was saved. The database keeps no event type: a report without words was saved under its
 * type, so the type is read back from there and from what came with it.
 */
object StoredLog {

    private val PLAIN_TYPES = setOf("progress", "evidence", "result", "next_run", "agent", "stage_begin", "stage_end")

    fun event(row: RunEventEntity): BrokerEvent {
        val data = row.dataJson?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        val type = when {
            row.message == "step" && data?.containsKey("state") == true -> "step"
            row.message == "finished" && data?.containsKey("status") == true -> "finished"
            row.message in PLAIN_TYPES -> row.message
            else -> "log"
        }
        return BrokerEvent(
            type = type,
            ts = row.ts,
            level = row.level,
            stage = row.stage,
            message = row.message.takeIf { type == "log" },
            data = data,
        )
    }
}
