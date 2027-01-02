package app.autohost.ui

import app.autohost.R
import app.autohost.core.model.BrokerEvent
import app.autohost.ui2.ReasonCopy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** S09-09: the events the run screen shows. */
object RunLog {
    const val MAX = 500

    /** One line of the log, still to be put into words. */
    sealed interface Row {
        val level: String

        /** Something the run said itself. */
        data class Said(val text: String, override val level: String) : Row

        /** S09-10: a step starting, ending, failing, being passed over or tried again. */
        data class Step(
            val command: String,
            val state: String,
            val why: String?,
            val attempt: Int = 0,
            val of: Int = 0,
        ) : Row {
            override val level get() = when (state) {
                "failed" -> "ERROR"
                "skipped", "again" -> "WARN"
                else -> "INFO"
            }
        }

        /** How the run ended. */
        data class Ended(val status: String, val why: String?) : Row {
            override val level get() = if (status == "FAILED") "ERROR" else "INFO"
        }
    }

    /**
     * [events] with [event] at the end. The same report handed over twice (once from the stored log, once from the live
     * stream's replay) is shown once, and then [events] itself comes back. Two reports that only read the same are both kept.
     */
    fun add(events: List<BrokerEvent>, event: BrokerEvent): List<BrokerEvent> =
        if (events.any { it === event }) events else (events + event).takeLast(MAX)

    /** The line for [event], or null for what only the app itself has use for. */
    fun row(event: BrokerEvent): Row? = when (event.type) {
        "step" -> event.data?.let { data ->
            Row.Step(
                command = data.text("command").orEmpty(),
                state = data.text("state").orEmpty(),
                why = data.text("code")?.let { why(it) ?: ReasonCopy.text("STEP_FAILED") },
                attempt = data.text("attempt")?.toIntOrNull() ?: 0,
                of = data.text("of")?.toIntOrNull() ?: 0,
            )
        }
        "finished" -> event.data?.let { data ->
            Row.Ended(data.text("status").orEmpty(), why(data.text("reason")))
        }
        else -> event.message?.takeIf { it.isNotBlank() && !SKIP_LINE.containsMatchIn(it) }
            ?.let { Row.Said(it, (event.level ?: "info").uppercase()) }
    }

    /**
     * The flow format's own line for a passed-over step. It carries the raw code and message and the step's note already
     * says the same in plain words, so the screen leaves it out; an exported run still has it.
     */
    private val SKIP_LINE = Regex("^step '.*' failed and was skipped: ")

    /** The catalog's plain words for a reason or a step's error code, or null when it has none. */
    fun why(code: String?): String? = if (code == null) null else ReasonCopy.text("STEP_$code") ?: ReasonCopy.text(code)

    /** What a person calls the step a flow command does. */
    fun nameOf(command: String): Int = NAMES[command] ?: R.string.step_name_other

    private val NAMES: Map<String, Int> = mapOf(
        "launchApp" to R.string.step_name_open_app,
        "stopApp" to R.string.step_name_close_app,
        "openLink" to R.string.step_name_open_link,
        "tapOn" to R.string.step_name_tap,
        "longPressOn" to R.string.step_name_long_press,
        "inputText" to R.string.step_name_type,
        "eraseText" to R.string.step_name_erase,
        "pressKey" to R.string.step_name_key,
        "scroll" to R.string.step_name_scroll,
        "scrollUntilVisible" to R.string.step_name_scroll_to,
        "swipe" to R.string.step_name_swipe,
        "hideKeyboard" to R.string.step_name_hide_keyboard,
        "waitFor" to R.string.step_name_wait_for,
        "waitUntil" to R.string.step_name_wait_for,
        "waitForAnimationToEnd" to R.string.step_name_settle,
        "assertVisible" to R.string.step_name_check,
        "assertNotVisible" to R.string.step_name_check,
        "copyTextFrom" to R.string.step_name_read_text,
        "setClipboard" to R.string.step_name_copy,
        "getClipboard" to R.string.step_name_read_clipboard,
        "takeScreenshot" to R.string.step_name_screenshot,
        "notify" to R.string.step_name_notify,
        "runTask" to R.string.step_name_run_task,
        "setResult" to R.string.step_name_result,
        "nextRun" to R.string.step_name_next_run,
        "ask" to R.string.step_name_ask,
        "defineVariables" to R.string.step_name_values,
        "waitForNotification" to R.string.step_name_wait_notification,
        "setVolume" to R.string.step_name_volume,
        "setRinger" to R.string.step_name_ringer,
        "flashlight" to R.string.step_name_torch,
        "clearNotifications" to R.string.step_name_clear_notifications,
        "mediaKey" to R.string.step_name_media,
        "wait" to R.string.step_name_wait,
        "wakeScreen" to R.string.step_name_wake,
        "unlockScreen" to R.string.step_name_unlock,
        "lockScreen" to R.string.step_name_lock,
        "speak" to R.string.step_name_speak,
        "vibrate" to R.string.step_name_vibrate,
        "tapSeen" to R.string.step_name_tap_seen,
        "waitSeen" to R.string.step_name_wait_seen,
        "tapPicture" to R.string.step_name_tap_picture,
        "waitPicture" to R.string.step_name_wait_picture,
    )

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.content
}
