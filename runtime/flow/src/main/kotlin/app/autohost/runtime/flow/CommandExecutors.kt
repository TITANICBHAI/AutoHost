package app.autohost.runtime.flow

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * One command executor: runs a step against the scope/exec/state and either completes or throws
 * a typed [FlowFailure]. Top-level type alias (Kotlin forbids type aliases inside objects).
 */
internal typealias CommandExecutor =
    suspend (step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) -> Unit

/**
 * P6-02 + P6-04: one executor per flow command (plan §7.9). Each maps onto wave-1 broker
 * methods; failures are typed with broker error codes only (schemas/errors.json). This file is
 * the Kotlin mirror of the `_x_*` executors in `sdk-python/autohost_ref/flows.py`.
 */
internal object CommandExecutors {
    /** INT-A: how long a runTask step waits for the other task when the step has no `timeout`. */
    private const val TASK_WAIT_MS = 60_000L
    private const val SETTLE_BEFORE_TAP_MS = 2_000L

    // What `retry` with `anyFailure` still gives up on at once: another try cannot change these, and a locked or refused
    // thing must not be hammered. The same set is in the Python reference.
    private val NEVER_TRY_AGAIN = setOf(
        "CANCELLED", "PERMISSION_DENIED", "SCOPE_VIOLATION", "INVALID_ARGS", "NEEDS_SETUP", "INSECURE_FEATURE_DISABLED",
    )

    /** INT-N6b: one broker wait for a notification is at most this long, so a pause or a cancel is noticed between slices. */
    private const val NOTIFICATION_WAIT_SLICE_MS = 60_000L

    /** INT-G1: one clearNotifications step dismisses at most this many, so a phone with a flooded shade cannot keep a run busy. */
    private const val MAX_CLEARED = 100

    /** S06-06: how long `vibrate` buzzes when the step does not say. */
    private const val DEFAULT_VIBRATE_MS = 500

    /** S09-06: the pause between two looks at the screen; Android hands out about one screenshot a second. */
    private const val SEEN_POLL_MS = 1_100L

    private val registry: Map<String, CommandExecutor> = mapOf(
        "launchApp" to ::launchApp,
        "stopApp" to ::stopApp,
        "openLink" to ::openLink,
        "tapOn" to ::tapOn,
        "longPressOn" to ::longPressOn,
        "inputText" to ::inputText,
        "eraseText" to ::eraseText,
        "pressKey" to ::pressKey,
        "scroll" to ::scroll,
        "scrollUntilVisible" to ::scrollUntilVisible,
        "swipe" to ::swipe,
        "hideKeyboard" to ::hideKeyboard,
        "waitFor" to ::waitFor,
        "waitUntil" to ::waitUntil,
        "waitForAnimationToEnd" to ::waitForAnimationToEnd,
        "waitForNotification" to ::waitForNotification,
        "assertVisible" to ::assertVisible,
        "assertNotVisible" to ::assertNotVisible,
        "copyTextFrom" to ::copyTextFrom,
        "setClipboard" to ::setClipboard,
        "takeScreenshot" to ::takeScreenshot,
        "notify" to ::notify,
        "runFlow" to ::runFlow,
        "repeat" to ::repeat,
        "retry" to ::retry,
        "log" to ::log,
        "setResult" to ::setResult,
        "runTask" to ::runTask,
        "nextRun" to ::nextRun,
        "ask" to ::ask,
        "defineVariables" to ::defineVariables,
        "getClipboard" to ::getClipboard,
        "setVolume" to ::setVolume,
        "setRinger" to ::setRinger,
        "flashlight" to ::flashlight,
        "clearNotifications" to ::clearNotifications,
        "mediaKey" to ::mediaKey,
        "wait" to ::pauseFor,
        "wakeScreen" to ::wakeScreen,
        "unlockScreen" to ::unlockScreen,
        "lockScreen" to ::lockScreen,
        "speak" to ::speak,
        "vibrate" to ::vibrate,
        "tapSeen" to ::tapSeen,
        "waitSeen" to ::waitSeen,
        "tapPicture" to ::tapPicture,
        "waitPicture" to ::waitPicture,
    )

    suspend fun execute(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec,
                        state: RunState, label: String) {
        registry.getValue(step.command)(step, scope, ex, state, label)
    }

    // --- arg helpers -----------------------------------------------------------------------

    private fun body(step: app.autohost.core.model.FlowStep): JsonObject = step.body

    private fun argString(step: app.autohost.core.model.FlowStep, key: String, scope: FlowScope,
                          label: String, required: Boolean = true, allowEmpty: Boolean = false,
                          allowSecrets: Boolean = false): String {
        val raw = body(step)[key]
        if (raw == null) {
            if (required) throw FlowFailure("INVALID_ARGS", "$label: missing '$key'", label = label)
            return ""
        }
        if (!JsonValues.isStr(raw)) throw FlowFailure("INVALID_ARGS", "$label: $key must be a string", label = label)
        val resolved = try {
            scope.resolveString(raw, allowSecrets = allowSecrets)
        } catch (missing: SecretMissingException) {
            throw FlowFailure("NOT_FOUND", missing.message!!, label = label)
        }
        if (resolved !is JsonPrimitive || !resolved.isString) {
            throw FlowFailure("INVALID_ARGS", "$label: $key resolved to a non-string", label = label)
        }
        if (!allowEmpty && resolved.content.isEmpty()) {
            throw FlowFailure("INVALID_ARGS", "$label: $key must not be empty", label = label)
        }
        return resolved.content
    }

    private fun argBool(step: app.autohost.core.model.FlowStep, key: String, label: String, default: Boolean = false): Boolean {
        val raw = body(step)[key] ?: return default
        return JsonValues.bool(raw) ?: throw FlowFailure("INVALID_ARGS", "$label: $key must be a boolean", label = label)
    }

    private fun secretText(step: app.autohost.core.model.FlowStep, key: String, scope: FlowScope,
                           label: String, allowSecrets: Boolean): String {
        val raw = body(step).getValue(key)
        val resolved = try {
            scope.resolveString(raw, allowSecrets = allowSecrets)
        } catch (missing: SecretMissingException) {
            throw FlowFailure("NOT_FOUND", missing.message!!, label = label)
        }
        if (resolved !is JsonPrimitive || !resolved.isString) {
            throw FlowFailure("INVALID_ARGS", "$label: text resolved to a non-string", label = label)
        }
        return resolved.content
    }

    private fun selectorWire(step: app.autohost.core.model.FlowStep, scope: FlowScope, label: String): JsonObject =
        SelectorResolver.resolveLabels(FlowParser.toWireSelector(SelectorResolver.selectorPart(body(step)), label), scope, label)

    // --- app commands -----------------------------------------------------------------------

    private suspend fun launchApp(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val pkg = argString(step, "package", scope, label)
        if (argBool(step, "clearState", label)) {
            FlowInterpreter.call(ex, "device.app", "stop", buildJsonObject { put("package", pkg) }, label)
        }
        FlowInterpreter.call(ex, "device.app", "launch", buildJsonObject { put("package", pkg) }, label)
    }

    private suspend fun stopApp(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val pkg = argString(step, "package", scope, label)
        FlowInterpreter.call(ex, "device.app", "stop", buildJsonObject { put("package", pkg) }, label)
    }

    /**
     * INT-N4a: a link goes through `device.intent`. It used to call `device.app launch` with a `uri`, but that method
     * reads only `package`: a link that named an app silently opened the app's home screen, and a link without one
     * failed with INVALID_ARGS ("launch needs a 'package' argument"). Without an app: `open_url` (http and https only;
     * the system picks the app). With an app: a VIEW `start_activity` aimed at that package, which the grant must list
     * under `packages`. Neither waits for the page to appear; follow the step with a wait for something on it.
     */
    private suspend fun openLink(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val url = argString(step, "url", scope, label)
        if (body(step)["package"] == null) {
            FlowInterpreter.call(ex, "device.intent", "open_url", buildJsonObject { put("url", url) }, label)
            return
        }
        val pkg = argString(step, "package", scope, label)
        val args = buildJsonObject {
            put("action", "android.intent.action.VIEW")
            put("component", pkg)
            put("data", url)
        }
        FlowInterpreter.call(ex, "device.intent", "start_activity", args, label)
    }

    // --- ui act -----------------------------------------------------------------------------

    /**
     * `waitToSettle` is a short courtesy pause, never a condition: a screen with video or animation is never still, and the
     * tap looks for its element for its own timeout anyway. Any other failure of the wait still fails the step.
     */
    private suspend fun settleIfAsked(step: app.autohost.core.model.FlowStep, ex: FlowExec, label: String) {
        if (!argBool(step, "waitToSettle", label)) return
        try {
            FlowInterpreter.call(ex, "device.ui", "wait_for_settle", buildJsonObject { put("timeout_ms", SETTLE_BEFORE_TAP_MS) }, label)
        } catch (e: FlowFailure) {
            if (e.code != "TIMEOUT") throw e
        }
    }

    private suspend fun tapOn(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val wire = selectorWire(step, scope, label)
        settleIfAsked(step, ex, label)
        val args = buildJsonObject {
            put("target", buildJsonObject { put("selector", wire) })
            put("timeout_ms", FlowInterpreter.timeoutMs(step))
            if (argBool(step, "retryTapIfNoChange", label)) put("retry_if_no_change", true)
            orAtSpot(step, ex)?.let { put("fallback", it) }
        }
        val out = FlowInterpreter.call(ex, "device.ui", "click", args, label, wire)
        noteBackupSpot(out, ex)
        if (out["verified"]?.let { JsonValues.bool(it) } != true) {
            throw FlowFailure("TIMEOUT", "tap could not be verified", retryable = true, selector = wire, label = label)
        }
    }

    /** `orAt` as pixels on the screen as it is now, or null when the step has none. */
    private fun orAtSpot(step: app.autohost.core.model.FlowStep, ex: FlowExec): JsonObject? {
        val spot = body(step)["orAt"] as? JsonObject ?: return null
        val (width, height) = ex.viewport()
        return buildJsonObject {
            for ((key, extent) in listOf("x" to width, "y" to height)) {
                val value = spot.getValue(key)
                val share = ScreenShare.of(value)
                put(key, if (share == null) JsonValues.int(value) else ScreenShare.pixel(share, extent))
            }
        }
    }

    /** A run that had to fall back to the saved spot says so, or a changed app would go unnoticed. */
    private fun noteBackupSpot(out: JsonObject, ex: FlowExec) {
        if (out["fallback_used"]?.let { JsonValues.bool(it) } != true) return
        ex.emit(buildJsonObject {
            put("type", "log")
            put("level", "warn")
            put("message", "The button was not found, so the saved spot was tapped")
        })
    }

    private suspend fun longPressOn(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val wire = selectorWire(step, scope, label)
        settleIfAsked(step, ex, label)
        // INT-M1g: the phone keeps looking for the element this long, the same as for a tap.
        val out = FlowInterpreter.call(ex, "device.ui", "long_click", buildJsonObject {
            put("target", buildJsonObject { put("selector", wire) })
            put("timeout_ms", FlowInterpreter.timeoutMs(step))
            orAtSpot(step, ex)?.let { put("fallback", it) }
        }, label, wire)
        noteBackupSpot(out, ex)
    }

    private suspend fun inputText(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val secret = argBool(step, "secret", label)
        val text = secretText(step, "text", scope, label, allowSecrets = secret)
        val wire = SelectorResolver.resolveNested(body(step).getValue("into"), scope, label, "$label: into")
        FlowInterpreter.call(ex, "device.ui", "set_text", buildJsonObject {
            put("target", buildJsonObject { put("selector", wire) })
            put("text", text)
            put("secret", secret)
            put("timeout_ms", FlowInterpreter.timeoutMs(step))
        }, label, wire)
    }

    private suspend fun eraseText(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val wire = SelectorResolver.resolveNested(body(step).getValue("into"), scope, label, "$label: into")
        FlowInterpreter.call(ex, "device.ui", "set_text", buildJsonObject {
            put("target", buildJsonObject { put("selector", wire) })
            put("text", "")
            put("secret", false)
            put("timeout_ms", FlowInterpreter.timeoutMs(step))
        }, label, wire)
    }

    private suspend fun pressKey(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        FlowInterpreter.call(ex, "device.ui", "press", buildJsonObject {
            put("key", JsonValues.str(body(step).getValue("key")))
        }, label)
    }

    private suspend fun scroll(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val direction = (body(step)["direction"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "down"
        val (w, h) = ex.viewport()
        val cx = w / 2
        val cy = h / 2
        val (x1, y1, x2, y2) = when (direction) {
            "down" -> listOf(cx, (h * 0.7).toInt(), cx, (h * 0.3).toInt())
            "up" -> listOf(cx, (h * 0.3).toInt(), cx, (h * 0.7).toInt())
            "left" -> listOf((w * 0.8).toInt(), cy, (w * 0.2).toInt(), cy)
            else -> listOf((w * 0.2).toInt(), cy, (w * 0.8).toInt(), cy)
        }
        FlowInterpreter.call(ex, "device.ui", "swipe", buildJsonObject {
            put("x1", x1); put("y1", y1); put("x2", x2); put("y2", y2); put("duration_ms", 300)
        }, label)
    }

    private suspend fun scrollUntilVisible(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val wire = selectorWire(step, scope, label)
        val direction = (body(step)["direction"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "down"
        val out = FlowInterpreter.call(ex, "device.ui", "scroll_until", buildJsonObject {
            put("selector", wire)
            put("direction", direction)
        }, label, wire)
        if (out["found"]?.let { JsonValues.bool(it) } != true) {
            throw FlowFailure("NOT_FOUND", "element never became visible", selector = wire, label = label)
        }
    }

    private suspend fun swipe(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val (width, height) = ex.viewport()
        val args = buildJsonObject {
            for (key in listOf("x1", "y1", "x2", "y2")) {
                val value = body(step).getValue(key)
                val share = ScreenShare.of(value)
                val extent = if (key.startsWith("x")) width else height
                put(key, if (share == null) JsonValues.int(value) else ScreenShare.pixel(share, extent))
            }
            if (body(step)["duration"] != null) put("duration_ms", JsonValues.int(body(step).getValue("duration")))
        }
        FlowInterpreter.call(ex, "device.ui", "swipe", args, label)
    }

    /** INT-M1: a plain pause. The host's sleep stops when the run is stopped and holds while it is paused. */
    private suspend fun pauseFor(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        ex.sleep(JsonValues.long(body(step).getValue("duration")))
    }

    private suspend fun hideKeyboard(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        FlowInterpreter.call(ex, "device.ui", "hide_keyboard", buildJsonObject { }, label)
    }

    // --- observe ----------------------------------------------------------------------------

    private suspend fun waitFor(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val wire = selectorWire(step, scope, label)
        val out = FlowInterpreter.call(ex, "device.ui", "wait_for", buildJsonObject {
            put("selector", wire)
            put("timeout_ms", FlowInterpreter.timeoutMs(step))
        }, label, wire)
        if (out["node"] is JsonNull || out["node"] == null) {
            throw FlowFailure("TIMEOUT", "element did not appear in time", retryable = true, selector = wire, label = label)
        }
    }

    // --- words seen on the screen (S09-06) ----------------------------------------------------

    /** Where the words were found, and the size of the picture they were found in. */
    private class Seen(val box: SeenWords.Box?, val width: Int, val height: Int)

    private suspend fun waitSeen(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        lookForWords(step, scope, ex, label)
    }

    private suspend fun tapSeen(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val seen = lookForWords(step, scope, ex, label)
        val box = seen.box
        if (box == null || seen.width <= 0 || seen.height <= 0) {
            throw FlowFailure("CAPABILITY_UNAVAILABLE", "the words were seen but not where they are", label = label)
        }
        tapMiddle(ex, box, seen, label)
    }

    /** Taps the middle of [box], which was seen in the picture [seen] describes. */
    private suspend fun tapMiddle(ex: FlowExec, box: SeenWords.Box, seen: Seen, label: String) {
        val (width, height) = ex.viewport()
        val (x, y) = SeenWords.tapPoint(box, seen.width, seen.height, width, height)
        FlowInterpreter.call(ex, "device.ui", "tap", buildJsonObject { put("x", x); put("y", y) }, label)
    }

    // --- a picture seen on the screen (S10-03) ------------------------------------------------

    private suspend fun waitPicture(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        lookForPicture(step, ex, label)
    }

    private suspend fun tapPicture(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val seen = lookForPicture(step, ex, label)
        val box = seen.box
            ?: throw FlowFailure("CAPABILITY_UNAVAILABLE", "the picture was found but not where it is", label = label)
        tapMiddle(ex, box, seen, label)
    }

    /**
     * Looks at the screen until the picture shows, or the step's time is up. The picture is taken as it stands (nothing in
     * it is resolved) and is never put in an event or a message.
     */
    private suspend fun lookForPicture(step: app.autohost.core.model.FlowStep, ex: FlowExec, label: String): Seen {
        val nth = body(step)["nth"]?.let { JsonValues.int(it) } ?: 1
        val match = body(step)["match"]?.let { JsonValues.str(it) } ?: "close"
        val args = buildJsonObject {
            put("needle_png", JsonValues.str(body(step).getValue("image")))
            put("threshold", FlowParser.PICTURE_MATCHES.getValue(match))
        }
        val budget = FlowInterpreter.timeoutMs(step)
        var spent = 0L
        while (true) {
            val out = FlowInterpreter.call(ex, "vision", "template_match", args, label)
            val hits = out["matches"] as? JsonArray
            val width = wholeNumber(out, "width").toInt()
            val height = wholeNumber(out, "height").toInt()
            if (hits != null && hits.size >= nth && width > 0 && height > 0) {
                return Seen(pictureBox(hits[nth - 1]), width, height)
            }
            spent += wholeNumber(out, "duration_ms")
            if (spent + SEEN_POLL_MS > budget) {
                throw FlowFailure("TIMEOUT", "the picture did not show on the screen in time", retryable = true, label = label)
            }
            ex.sleep(SEEN_POLL_MS)
            spent += SEEN_POLL_MS
            ex.checkCancel()
        }
    }

    private fun pictureBox(match: kotlinx.serialization.json.JsonElement): SeenWords.Box? {
        val box = (match as? JsonObject)?.get("box") as? JsonObject ?: return null
        return SeenWords.Box(
            wholeNumber(box, "left").toInt(),
            wholeNumber(box, "top").toInt(),
            wholeNumber(box, "width").toInt(),
            wholeNumber(box, "height").toInt(),
        )
    }

    /** Reads the screen until the words show, or the step's time is up. What was read is never logged or kept. */
    private suspend fun lookForWords(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, label: String): Seen {
        val wanted = SeenWords.split(argString(step, "text", scope, label))
        if (wanted.isEmpty()) throw FlowFailure("INVALID_ARGS", "$label: text must hold a word", label = label)
        val part = argBool(step, "part", label)
        val nth = body(step)["nth"]?.let { JsonValues.int(it) } ?: 1
        val budget = FlowInterpreter.timeoutMs(step)
        var spent = 0L
        while (true) {
            val out = FlowInterpreter.call(ex, "vision", "ocr", buildJsonObject { }, label)
            val hits = SeenWords.matches(out["lines"] as? JsonArray, wanted, part)
            if (hits.size >= nth) {
                return Seen(hits[nth - 1], wholeNumber(out, "width").toInt(), wholeNumber(out, "height").toInt())
            }
            spent += wholeNumber(out, "duration_ms")
            if (spent + SEEN_POLL_MS > budget) {
                throw FlowFailure("TIMEOUT", "the words did not show on the screen in time", retryable = true, label = label)
            }
            ex.sleep(SEEN_POLL_MS)
            spent += SEEN_POLL_MS
            ex.checkCancel()
        }
    }

    private fun wholeNumber(out: JsonObject, key: String): Long = (out[key] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L

    private suspend fun waitUntil(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val key = if ("visible" in body(step)) "visible" else "notVisible"
        val wire = SelectorResolver.resolveNested(body(step).getValue(key), scope, label, "$label: $key")
        val out = FlowInterpreter.call(ex, "device.ui", "wait_for", buildJsonObject {
            put("selector", wire)
            put("timeout_ms", FlowInterpreter.timeoutMs(step))
        }, label, wire)
        val appeared = out["node"] !is JsonNull && out["node"] != null
        if ((key == "visible") == appeared) return
        val message = if (key == "visible") "element did not appear in time" else "element is still visible"
        throw FlowFailure("TIMEOUT", message, retryable = true, selector = wire, label = label)
    }

    private suspend fun waitForAnimationToEnd(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val out = FlowInterpreter.call(ex, "device.ui", "wait_for_settle", buildJsonObject {
            put("timeout_ms", FlowInterpreter.timeoutMs(step))
        }, label)
        if (out["settled"]?.let { JsonValues.bool(it) } != true) {
            throw FlowFailure("TIMEOUT", "animation did not settle in time", retryable = true, label = label)
        }
    }

    /**
     * INT-N6b: waits until the named app posts a notification (optionally one that mentions some words) that is newer
     * than anything the app already had in the shade when the step began. Without that, a "Your video is ready" left over
     * from yesterday would end the wait at once. The starting point is read from the device (the newest arrival time among
     * the app's current notifications), so the runner needs no clock of its own. One broker wait lasts at most
     * [NOTIFICATION_WAIT_SLICE_MS], so a pause or a cancel is noticed between slices; the step's `timeout` (default 10
     * seconds) is the total. The step is a signal only: nothing the notification says is kept.
     */
    private suspend fun waitForNotification(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val pkg = argString(step, "package", scope, label)
        val words = argString(step, "contains", scope, label, required = false, allowEmpty = true).trim().ifEmpty { null }
        val existing = FlowInterpreter.call(ex, "device.notifications", "list", buildJsonObject { put("package", pkg) }, label)
        val newest = (existing["notifications"] as? JsonArray)
            ?.mapNotNull { ((it as? JsonObject)?.get("posted_at_ms") as? JsonPrimitive)?.longOrNull }
            ?.maxOrNull()
        var remaining = FlowInterpreter.timeoutMs(step)
        while (true) {
            val slice = minOf(remaining, NOTIFICATION_WAIT_SLICE_MS)
            try {
                FlowInterpreter.call(ex, "device.notifications", "wait_for", buildJsonObject {
                    put("package", pkg)
                    if (words != null) put("contains", words)
                    if (newest != null) put("since_ms", newest + 1)
                    put("timeout_ms", slice)
                }, label)
                return
            } catch (failure: FlowFailure) {
                if (failure.code != "TIMEOUT") throw failure
            }
            remaining -= slice
            if (remaining <= 0) break
            ex.checkCancel()
        }
        throw FlowFailure("TIMEOUT", "no matching notification arrived in time", retryable = true, label = label)
    }

    private suspend fun assertVisible(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val wire = selectorWire(step, scope, label)
        if (FlowInterpreter.find(ex, wire, 1, label).isEmpty()) {
            throw FlowFailure("NOT_FOUND", "no element matches the selector", selector = wire, label = label)
        }
    }

    private suspend fun assertNotVisible(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val wire = selectorWire(step, scope, label)
        if (FlowInterpreter.find(ex, wire, 1, label).isNotEmpty()) {
            throw FlowFailure("NOT_FOUND", "element is visible but should not be", selector = wire, label = label)
        }
    }

    private suspend fun copyTextFrom(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val wire = selectorWire(step, scope, label)
        val nodes = FlowInterpreter.find(ex, wire, 2, label)
        if (nodes.isEmpty()) {
            throw FlowFailure("NOT_FOUND", "no element matches the selector", selector = wire, label = label)
        }
        if (nodes.size > 1) {
            throw FlowFailure("INVALID_ARGS", "selector matched ${nodes.size} nodes; copyTextFrom needs exactly one",
                selector = wire, label = label)
        }
        val node = nodes[0] as JsonObject
        val text = (node["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: (node["desc"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw FlowFailure("NOT_FOUND", "node carries no text", selector = wire, label = label)
        scope.env[JsonValues.str(body(step).getValue("into"))] = JsonPrimitive(text)
    }

    // --- data, notifications, prompts -------------------------------------------------------

    private suspend fun setClipboard(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val secret = argBool(step, "secret", label)
        val text = secretText(step, "text", scope, label, allowSecrets = secret)
        // INT-G1: the system clipboard always accepts a write; the keyboard route this used before worked only once the
        // AutoHost keyboard was switched on, so a macro that copied text failed on a phone that had not set it up.
        FlowInterpreter.call(ex, "device.clipboard", "set", buildJsonObject { put("text", text) }, label)
    }

    /**
     * INT-G1: keeps what is on the clipboard under `into`. Android lets only the keyboard read the clipboard while another app
     * is in front, so this goes through the AutoHost keyboard; without it the phone answers NEEDS_SETUP and the step fails with
     * that. An empty clipboard gives an empty text.
     */
    private suspend fun getClipboard(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val out = FlowInterpreter.call(ex, "device.ime", "clipboard_get", buildJsonObject { }, label)
        val text = (out["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        scope.env[JsonValues.str(body(step).getValue("into"))] = JsonPrimitive(text)
    }

    /** INT-G1: sets one volume to a percentage of its range (the phone's audio capability reads `level` as 0 to 100). */
    private suspend fun setVolume(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val stream = (body(step)["stream"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "music"
        val percent = JsonValues.int(body(step).getValue("percent"))
        FlowInterpreter.call(ex, "device.audio", "volume", buildJsonObject {
            put("stream", stream)
            put("level", percent)
        }, label)
    }

    /** INT-G1: normal, vibrate or silent. A phone that wants "Do not disturb access" for it answers NEEDS_SETUP. */
    private suspend fun setRinger(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val mode = JsonValues.str(body(step).getValue("mode"))
        FlowInterpreter.call(ex, "device.audio", "ringer", buildJsonObject { put("mode", mode) }, label)
    }

    private suspend fun flashlight(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val on = JsonValues.bool(body(step).getValue("on")) == true
        FlowInterpreter.call(ex, "device.audio", "flashlight", buildJsonObject { put("on", on) }, label)
    }

    /** S06-02: turns the screen on. It does not unlock. */
    private suspend fun wakeScreen(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val out = FlowInterpreter.call(ex, "device.screen", "wake", buildJsonObject {}, label)
        // S09-11: the phone was asked and the screen is still off: a failed step, not a done one.
        if ((out["on"] as? JsonPrimitive)?.content == "false") {
            throw FlowFailure("SCREEN_STAYED_OFF", "the screen did not come on", false, null, label)
        }
    }

    /** S06-02: asks the app to open the lock with the PIN saved there; the flow never holds the PIN. */
    private suspend fun unlockScreen(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val lockAgain = body(step)["lockAgain"]?.let { JsonValues.bool(it) } ?: true
        FlowInterpreter.call(ex, "device.unlock", "open", buildJsonObject { put("lock_again", lockAgain) }, label)
    }

    private suspend fun lockScreen(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val out = FlowInterpreter.call(ex, "device.screen", "lock", buildJsonObject {}, label)
        // The phone answers that it did not lock (the accessibility service is off): that is a failed step, not a done one.
        if ((out["locked"] as? JsonPrimitive)?.content == "false") {
            throw FlowFailure("CAPABILITY_UNAVAILABLE", "the phone did not lock", false, null, label)
        }
    }

    /** S06-06: reads the text aloud. The phone answers that it queued it, not that anyone heard it. */
    private suspend fun speak(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val text = argString(step, "text", scope, label)
        // Queued, so a second speak step waits for the first instead of cutting it off.
        val args = buildJsonObject { put("text", text); put("queue", true) }
        FlowInterpreter.call(ex, "device.audio", "speak", args, label)
    }

    private suspend fun vibrate(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val ms = body(step)["ms"]?.let { JsonValues.int(it) } ?: DEFAULT_VIBRATE_MS
        val out = FlowInterpreter.call(ex, "device.audio", "vibrate", buildJsonObject { put("ms", ms) }, label)
        if ((out["vibrated"] as? JsonPrimitive)?.content == "false") {
            throw FlowFailure("CAPABILITY_UNAVAILABLE", "the phone did not vibrate", false, null, label)
        }
    }

    /** INT-G2: one media button (play/pause, next, ...). The phone answers that the key was sent, not that a player reacted. */
    private suspend fun mediaKey(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val key = JsonValues.str(body(step).getValue("key"))
        FlowInterpreter.call(ex, "device.audio", "media_key", buildJsonObject { put("key", key) }, label)
    }

    /**
     * INT-G1: dismisses what one app has in the notification list now (the notifications the phone lets go: ongoing ones, like a
     * playing song, stay). It asks for the list and then dismisses each one by the id the phone gave; nothing the notifications say
     * is kept, and the run's `device.notifications` grant decides which apps it may see at all.
     */
    private suspend fun clearNotifications(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val pkg = argString(step, "package", scope, label)
        val shown = FlowInterpreter.call(ex, "device.notifications", "list", buildJsonObject {
            put("package", pkg)
            put("include_ongoing", false)
        }, label)
        val rows = shown["notifications"] as? JsonArray ?: JsonArray(emptyList())
        val ids = rows.mapNotNull { row -> ((row as? JsonObject)?.get("id") as? JsonPrimitive)?.takeIf { it.isString }?.content }
        for (id in ids.take(MAX_CLEARED)) {
            try {
                FlowInterpreter.call(ex, "device.notifications", "dismiss", buildJsonObject { put("id", id) }, label)
            } catch (failure: FlowFailure) {
                // One that went away between the list and now (replaced, or swiped by the person) is what clearing wants.
                // Any other refusal, such as the phone saying no, still ends the step with the phone's own code.
                if (failure.code != "NOT_FOUND") throw failure
            }
        }
    }

    private suspend fun takeScreenshot(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val out = FlowInterpreter.call(ex, "device.screenshot", "capture", buildJsonObject { }, label)
        val into = (body(step)["into"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val path = (out["path"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (into != null && path != null) scope.env[into] = JsonPrimitive(path)
    }

    private suspend fun notify(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val title = argString(step, "title", scope, label)
        val text = argString(step, "text", scope, label, allowEmpty = true)
        FlowInterpreter.call(ex, "notify.post", "post", buildJsonObject {
            put("title", title); put("text", text)
        }, label)
    }

    private suspend fun ask(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val raw = body(step)
        val kind = (raw["kind"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "confirm"
        val args = buildJsonObject {
            put("title", argString(step, "title", scope, label))
            put("message", argString(step, "message", scope, label))
            put("kind", kind)
            if (kind == "choice") put("choices", raw.getValue("choices"))
            if (step.timeoutMs != null) put("timeout_ms", FlowInterpreter.timeoutMs(step))
        }
        val out = FlowInterpreter.call(ex, "ui.prompt", "ask", args, label)
        if (kind == "confirm") {
            val confirmed = out["confirmed"]?.let { JsonValues.bool(it) } == true
            val into = (raw["into"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (into != null) scope.env[into] = JsonPrimitive(confirmed)
            if (!confirmed) throw FlowWaitUserException("$label: prompt was not answered")
            return
        }
        val answer = (out["answer"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (answer == null) throw FlowWaitUserException("$label: prompt was not answered")
        scope.env[JsonValues.str(raw.getValue("into"))] = JsonPrimitive(answer)
    }

    // --- bookkeeping ------------------------------------------------------------------------

    private suspend fun log(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val message = argString(step, "message", scope, label, allowEmpty = true)
        val level = (body(step)["level"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "info"
        ex.emit(buildJsonObject {
            put("type", "log")
            put("level", level)
            put("message", scope.redact(message))
        })
    }

    private suspend fun setResult(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val code = argString(step, "code", scope, label)
        val data = scope.resolveValue(body(step)["data"] ?: buildJsonObject { })
        state.result = code to (data as? JsonObject ?: JsonObject(emptyMap()))
    }

    /**
     * INT-A: run another task (a macro, a flow or a Python script) and wait for it. This is the `tasks.run` broker call,
     * so the target has to be named in this task's `tasks.run` grant and the chain depth limit applies. The values in
     * `args` reach a flow only through the names its own `env` block declares (INT-B). With `into`, the variable holds
     * what came back ({status, run_id, code, data, text}) even when the step then fails, so an optional step can still
     * be inspected. Without a `timeout`, the wait is [TASK_WAIT_MS]; the host never waits longer than ten minutes.
     */
    private suspend fun runTask(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val task = argString(step, "task", scope, label)
        val args = scope.resolveValue(body(step)["args"] ?: JsonObject(emptyMap())) as? JsonObject ?: JsonObject(emptyMap())
        for ((name, value) in args) {
            if (!JsonValues.isScalar(value)) {
                throw FlowFailure("INVALID_ARGS", "$label: args.$name must be text, a number or true/false", label = label)
            }
        }
        val out = FlowInterpreter.call(ex, "tasks.run", "run", buildJsonObject {
            put("task", task)
            if (args.isNotEmpty()) put("args", args)
            put("timeout_ms", step.timeoutMs ?: TASK_WAIT_MS)
        }, label)
        val status = (out["status"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        val into = (body(step)["into"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (into != null) scope.env[into] = taskAnswer(out, status)
        when (status) {
            "SUCCEEDED" -> Unit
            "RUNNING" -> throw FlowFailure(
                "TIMEOUT", "$label: task '$task' was still running when the wait ended", retryable = true, label = label,
            )
            "CANCELLED" -> throw FlowFailure("CANCELLED", "$label: task '$task' was cancelled", label = label)
            else -> throw FlowFailure(
                "INTERNAL", "$label: task '$task' ended ${status.ifEmpty { "without a status" }}", label = label,
            )
        }
    }

    /**
     * What `into` holds after a runTask. `code` and `data` come from the child's `setResult` (the host hands them back
     * as JSON text); a child that answered with plain text, or with nothing, leaves them empty and the plain text in
     * `text`. Every field is always present, so a placeholder such as env.name.code never stays a literal.
     */
    private fun taskAnswer(out: JsonObject, status: String): JsonObject {
        val text = (out["result"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val decoded = text?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } as? JsonObject
        val code = (decoded?.get("code") as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        val data = (decoded?.get("data") as? JsonObject) ?: JsonObject(emptyMap())
        return buildJsonObject {
            put("status", status)
            put("run_id", (out["run_id"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty())
            put("code", code)
            put("data", data)
            put("text", text.orEmpty())
        }
    }

    private suspend fun nextRun(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val after = buildJsonObject { put("afterMinutes", JsonValues.int(body(step).getValue("afterMinutes"))) }
        state.nextRun = after
        ex.emit(buildJsonObject {
            put("type", "next_run")
            put("data", after)
        })
    }

    private suspend fun defineVariables(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        for ((name, value) in body(step)) {
            scope.env[name] = scope.resolveValue(value)
        }
    }

    // --- control flow (P6-04) ---------------------------------------------------------------

    private suspend fun runFlow(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val name = argString(step, "file", scope, label)
        val doc = ex.subflows[name]
            ?: throw FlowFailure("INVALID_ARGS", "subflow '$name' is not registered", label = label)
        if (state.depth + 1 > FlowInterpreter.MAX_FLOW_DEPTH) {
            throw FlowFailure("INVALID_ARGS", "flow nesting deeper than ${FlowInterpreter.MAX_FLOW_DEPTH}", label = label)
        }
        val childScope = scope.child(emptyMap())
        doc.env.forEach { (k, v) -> childScope.env[k] = v }
        body(step)["env"]?.let { overlay ->
            (overlay as? JsonObject)?.forEach { (k, v) -> childScope.env[k] = scope.resolveValue(v) }
        }
        state.depth += 1
        try {
            FlowInterpreter.runSteps(doc.onFlowStart, childScope, ex, state)
            FlowInterpreter.runSteps(doc.steps, childScope, ex, state)
            FlowInterpreter.runSteps(doc.onFlowComplete, childScope, ex, state)
        } finally {
            state.depth -= 1
        }
    }

    private suspend fun repeat(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val steps = step.steps
        val times = step.times
        if (times != null) {
            repeat(times) {
                ex.checkCancel()
                for (inner in steps) FlowInterpreter.runStep(inner, scope, ex, state)
            }
            return
        }
        var iterations = 0
        while (true) {
            val expr = step.whileExpr ?: throw FlowFailure("INVALID_ARGS", "$label: while missing", label = label)
            val value = try {
                ExprEvaluator.eval(expr, scope)
            } catch (error: ExprError) {
                throw FlowFailure("INVALID_ARGS", "expression failed: ${error.message}", label = label)
            }
            when (JsonValues.bool(value)) {
                false -> return
                null -> throw FlowFailure(
                    "INVALID_ARGS",
                    "while must evaluate to true/false, got ${ExprEvaluator.render(value)}",
                    label = label,
                )
                else -> Unit
            }
            iterations += 1
            if (iterations > FlowInterpreter.MAX_WHILE_ITERATIONS) {
                throw FlowFailure("INVALID_ARGS", "while exceeded ${FlowInterpreter.MAX_WHILE_ITERATIONS} iterations", label = label)
            }
            ex.checkCancel()
            for (inner in steps) FlowInterpreter.runStep(inner, scope, ex, state)
        }
    }

    private suspend fun retry(step: app.autohost.core.model.FlowStep, scope: FlowScope, ex: FlowExec, state: RunState, label: String) {
        val steps = step.steps
        val times = step.times ?: 0
        val anyFailure = argBool(step, "anyFailure", label)
        var attempt = 0
        while (true) {
            ex.checkCancel()
            try {
                for (inner in steps) FlowInterpreter.runStep(inner, scope, ex, state)
                return
            } catch (failure: FlowFailure) {
                val again = failure.retryable || (anyFailure && failure.code !in NEVER_TRY_AGAIN)
                if (!again || attempt >= times) throw failure
                attempt += 1
                // the first try was 1, so this one is attempt + 1 of times + 1
                ex.onStep(StepNote(step.command, StepNote.AGAIN, failure.code, attempt + 1, times + 1))
                ex.sleep(step.backoffMs)
            }
        }
    }
}
