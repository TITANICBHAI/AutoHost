package app.autohost.ui2.macro

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The editor's own copy of a macro, kept beside the files compiled from it, so it can be opened and changed again. The
 * compiled flow cannot be turned back into the steps a person chose, so the steps are kept as they were chosen. The names
 * written here are part of the file: changing one loses the macros already saved.
 */
object MacroFile {

    const val NAME = "macro.json"

    private const val VERSION = 1

    fun write(macro: Macro): String = buildJsonObject {
        put("version", VERSION)
        put("name", macro.name)
        put("when", macro.whenId)
        put("when_values", buildJsonObject { macro.whenValues.forEach { (key, value) -> put(key, value) } })
        put("steps", buildJsonArray { macro.steps.forEachIndexed { i, s -> add(withFailure(step(s), macro.onFail.getOrNull(i))) } })
        put("inputs", named(macro.inputs))
        put("pause", macro.pauseSeconds)
        put("open_first", macro.openFirst)
    }.toString()

    /** The macro in [text], or null when it is not one this version can open whole. */
    fun read(text: String): Macro? = runCatching {
        val root = Json.parseToJsonElement(text).jsonObject
        require(root.number("version") == VERSION)
        val whenId = root.text("when")
        requireNotNull(WhenKinds.byId(whenId))
        val steps = root.getValue("steps").jsonArray.map { it.jsonObject }
        val onFail = steps.map { readFailure(it) }
        Macro(
            name = root.text("name"),
            whenId = whenId,
            whenValues = root.getValue("when_values").jsonObject.mapValues { it.value.jsonPrimitive.content },
            steps = steps.map { readStep(it) },
            onFail = onFail.takeIf { list -> list.any { it != OnFail() } }.orEmpty(),
            inputs = readNamed(root.getValue("inputs").jsonArray),
            pauseSeconds = root.text("pause"),
            // a macro saved before this choice existed opens its app first, like a new one
            openFirst = root["open_first"]?.jsonPrimitive?.content != "false",
        )
    }.getOrNull()

    private fun step(step: MacroStep): JsonObject = buildJsonObject {
        when (step) {
            is MacroStep.Notify -> { put("kind", "notify"); put("title", step.title); put("text", step.text) }
            is MacroStep.OpenApp -> { put("kind", "open_app"); put("pkg", step.pkg) }
            is MacroStep.OpenLink -> { put("kind", "open_link"); put("url", step.url); put("pkg", step.pkg) }
            is MacroStep.Tap -> {
                put("kind", "tap"); put("pkg", step.pkg); put("text", step.text); put("find", find(step.find))
                put("optional", step.optional); put("find_seconds", step.findSeconds)
                step.backup?.let { put("backup", spot(it)) }
            }
            is MacroStep.WaitFor -> {
                put("kind", "wait_for"); put("pkg", step.pkg); put("text", step.text); put("seconds", step.seconds)
                put("find", find(step.find)); put("gone", step.gone); put("optional", step.optional)
            }
            is MacroStep.TapSeen -> {
                put("kind", "tap_seen"); put("pkg", step.pkg); put("text", step.text); put("part", step.part)
                put("nth", step.nth); put("seconds", step.seconds); put("optional", step.optional)
            }
            is MacroStep.WaitSeen -> {
                put("kind", "wait_seen"); put("pkg", step.pkg); put("text", step.text); put("seconds", step.seconds)
                put("part", step.part); put("optional", step.optional)
            }
            is MacroStep.TapPicture -> {
                put("kind", "tap_picture"); put("pkg", step.pkg); put("image", step.image); put("match", step.match)
                put("nth", step.nth); put("seconds", step.seconds); put("optional", step.optional)
            }
            is MacroStep.WaitPicture -> {
                put("kind", "wait_picture"); put("pkg", step.pkg); put("image", step.image); put("match", step.match)
                put("seconds", step.seconds); put("optional", step.optional)
            }
            is MacroStep.Wait -> { put("kind", "wait"); put("seconds", step.seconds) }
            is MacroStep.WaitNotification -> {
                put("kind", "wait_notification"); put("pkg", step.pkg); put("words", step.words); put("seconds", step.seconds)
            }
            is MacroStep.Ask -> { put("kind", "ask"); put("title", step.title); put("message", step.message) }
            is MacroStep.Log -> { put("kind", "log"); put("message", step.message) }
            is MacroStep.TypeText -> {
                put("kind", "type_text"); put("pkg", step.pkg); put("field", step.field); put("text", step.text)
                put("find", find(step.find)); put("find_seconds", step.findSeconds)
            }
            is MacroStep.ReadText -> {
                put("kind", "read_text"); put("pkg", step.pkg); put("target", step.target); put("into", step.into)
                put("find", find(step.find))
            }
            is MacroStep.LongPress -> {
                put("kind", "long_press"); put("pkg", step.pkg); put("text", step.text); put("find", find(step.find))
                put("optional", step.optional); put("find_seconds", step.findSeconds)
                step.backup?.let { put("backup", spot(it)) }
            }
            is MacroStep.ScrollTo -> {
                put("kind", "scroll_to"); put("pkg", step.pkg); put("text", step.text); put("direction", step.direction)
                put("find", find(step.find)); put("optional", step.optional)
            }
            is MacroStep.ClearField -> {
                put("kind", "clear_field"); put("pkg", step.pkg); put("field", step.field); put("find", find(step.find))
                put("find_seconds", step.findSeconds)
            }
            is MacroStep.Check -> {
                put("kind", "check"); put("pkg", step.pkg); put("text", step.text); put("find", find(step.find))
                put("absent", step.absent)
            }
            is MacroStep.HideKeyboard -> { put("kind", "hide_keyboard"); put("pkg", step.pkg) }
            is MacroStep.Speak -> { put("kind", "speak"); put("text", step.text) }
            is MacroStep.Vibrate -> { put("kind", "vibrate"); put("seconds", step.seconds) }
            is MacroStep.WakeScreen -> put("kind", "wake_screen")
            is MacroStep.UnlockPhone -> { put("kind", "unlock_phone"); put("lock_again", step.lockAgain) }
            is MacroStep.LockPhone -> put("kind", "lock_phone")
            is MacroStep.CopyToClipboard -> { put("kind", "copy"); put("text", step.text) }
            is MacroStep.ReadClipboard -> { put("kind", "read_clipboard"); put("into", step.into) }
            is MacroStep.SetVolume -> { put("kind", "volume"); put("stream", step.stream); put("percent", step.percent) }
            is MacroStep.SetRinger -> { put("kind", "ringer"); put("mode", step.mode) }
            is MacroStep.Flashlight -> { put("kind", "flashlight"); put("on", step.on) }
            is MacroStep.MediaKey -> { put("kind", "media_key"); put("key", step.key) }
            is MacroStep.ClearNotifications -> { put("kind", "clear_notifications"); put("pkg", step.pkg) }
            is MacroStep.Scroll -> { put("kind", "scroll"); put("pkg", step.pkg); put("direction", step.direction) }
            is MacroStep.Swipe -> {
                put("kind", "swipe"); put("pkg", step.pkg); put("from", spot(step.from)); put("to", spot(step.to))
                put("millis", step.millis)
            }
            is MacroStep.TapSpot -> {
                put("kind", "tap_spot"); put("pkg", step.pkg); put("at", spot(step.at)); put("how", step.how)
                put("hold_millis", step.holdMillis)
            }
            is MacroStep.PressKey -> { put("kind", "press_key"); put("pkg", step.pkg); put("key", step.key) }
            is MacroStep.PressEnter -> { put("kind", "press_enter"); put("pkg", step.pkg) }
            is MacroStep.RunTask -> {
                put("kind", "run_task"); put("task", step.task); put("inputs", named(step.inputs))
                put("wait_seconds", step.waitSeconds); put("into", step.into)
            }
            is MacroStep.Finish -> { put("kind", "finish"); put("code", step.code); put("values", named(step.values)) }
        }
    }

    private fun readStep(o: JsonObject): MacroStep = when (o.text("kind")) {
        "notify" -> MacroStep.Notify(o.text("title"), o.text("text"))
        "open_app" -> MacroStep.OpenApp(o.text("pkg"))
        "open_link" -> MacroStep.OpenLink(o.text("url"), o.text("pkg"))
        "tap" -> MacroStep.Tap(
            o.text("pkg"), o.text("text"), readFind(o), o.flag("optional"), o.number("find_seconds"), readBackup(o),
        )
        "wait_for" -> MacroStep.WaitFor(o.text("pkg"), o.text("text"), o.number("seconds"), readFind(o), o.flag("gone"), o.flag("optional"))
        "tap_seen" -> MacroStep.TapSeen(
            o.text("pkg"), o.text("text"), o.flag("part"), o.number("nth"), o.number("seconds"), o.flag("optional"),
        )
        "wait_seen" -> MacroStep.WaitSeen(o.text("pkg"), o.text("text"), o.number("seconds"), o.flag("part"), o.flag("optional"))
        "tap_picture" -> MacroStep.TapPicture(
            o.text("pkg"), o.text("image"), o.text("match"), o.number("nth"), o.number("seconds"), o.flag("optional"),
        )
        "wait_picture" -> MacroStep.WaitPicture(
            o.text("pkg"), o.text("image"), o.text("match"), o.number("seconds"), o.flag("optional"),
        )
        "wait" -> MacroStep.Wait(o.text("seconds"))
        "wait_notification" -> MacroStep.WaitNotification(o.text("pkg"), o.text("words"), o.number("seconds"))
        "ask" -> MacroStep.Ask(o.text("title"), o.text("message"))
        "log" -> MacroStep.Log(o.text("message"))
        "type_text" -> MacroStep.TypeText(o.text("pkg"), o.text("field"), o.text("text"), readFind(o), o.number("find_seconds"))
        "read_text" -> MacroStep.ReadText(o.text("pkg"), o.text("target"), o.text("into"), readFind(o))
        "long_press" -> MacroStep.LongPress(
            o.text("pkg"), o.text("text"), readFind(o), o.flag("optional"), o.number("find_seconds"), readBackup(o),
        )
        "scroll_to" -> MacroStep.ScrollTo(o.text("pkg"), o.text("text"), o.text("direction"), readFind(o), o.flag("optional"))
        "clear_field" -> MacroStep.ClearField(o.text("pkg"), o.text("field"), readFind(o), o.number("find_seconds"))
        "check" -> MacroStep.Check(o.text("pkg"), o.text("text"), readFind(o), o.flag("absent"))
        "hide_keyboard" -> MacroStep.HideKeyboard(o.text("pkg"))
        "speak" -> MacroStep.Speak(o.text("text"))
        "vibrate" -> MacroStep.Vibrate(o.text("seconds"))
        "wake_screen" -> MacroStep.WakeScreen
        "unlock_phone" -> MacroStep.UnlockPhone(o.flag("lock_again"))
        "lock_phone" -> MacroStep.LockPhone
        "copy" -> MacroStep.CopyToClipboard(o.text("text"))
        "read_clipboard" -> MacroStep.ReadClipboard(o.text("into"))
        "volume" -> MacroStep.SetVolume(o.text("stream"), o.number("percent"))
        "ringer" -> MacroStep.SetRinger(o.text("mode"))
        "flashlight" -> MacroStep.Flashlight(o.flag("on"))
        "media_key" -> MacroStep.MediaKey(o.text("key"))
        "clear_notifications" -> MacroStep.ClearNotifications(o.text("pkg"))
        "scroll" -> MacroStep.Scroll(o.text("pkg"), o.text("direction"))
        "swipe" -> MacroStep.Swipe(o.text("pkg"), readSpot(o, "from"), readSpot(o, "to"), o.number("millis"))
        "tap_spot" -> MacroStep.TapSpot(o.text("pkg"), readSpot(o, "at"), o.text("how"), o.number("hold_millis"))
        "press_key" -> MacroStep.PressKey(o.text("pkg"), o.text("key"))
        "press_enter" -> MacroStep.PressEnter(o.text("pkg"))
        "run_task" -> MacroStep.RunTask(
            o.text("task"), readNamed(o.getValue("inputs").jsonArray), o.number("wait_seconds"), o.text("into"),
        )
        "finish" -> MacroStep.Finish(o.text("code"), readNamed(o.getValue("values").jsonArray))
        else -> throw IllegalArgumentException("unknown step")
    }

    /** The step's failure setting, written only when it is not the default. */
    private fun withFailure(step: JsonObject, onFail: OnFail?): JsonObject {
        if (onFail == null || onFail == OnFail()) return step
        return JsonObject(step + mapOf("tries" to JsonPrimitive(onFail.tries), "carry_on" to JsonPrimitive(onFail.carryOn)))
    }

    private fun readFailure(o: JsonObject): OnFail = OnFail(
        tries = if (o.containsKey("tries")) o.number("tries") else 1,
        carryOn = o.containsKey("carry_on") && o.flag("carry_on"),
    )

    private fun find(find: FindOptions): JsonObject = buildJsonObject {
        put("by", find.by.name)
        put("part", find.part)
        put("nth", find.nth)
    }

    private fun readFind(o: JsonObject): FindOptions {
        val f = o.getValue("find").jsonObject
        return FindOptions(FindBy.valueOf(f.text("by")), f.flag("part"), f.number("nth"))
    }

    private fun spot(spot: Spot): JsonObject = buildJsonObject {
        put("x", spot.x)
        put("y", spot.y)
        put("x_fine", spot.xFine)
        put("y_fine", spot.yFine)
    }

    private fun readSpot(o: JsonObject, key: String): Spot {
        val s = o.getValue(key).jsonObject
        return Spot(s.number("x"), s.number("y"), s.number("x_fine"), s.number("y_fine"))
    }

    // Macros saved before this existed have no saved spot, which is what a missing key means.
    private fun readBackup(o: JsonObject): Spot? = if (o.containsKey("backup")) readSpot(o, "backup") else null

    private fun named(values: List<NamedValue>): JsonArray = buildJsonArray {
        values.forEach { add(buildJsonObject { put("name", it.name); put("value", it.value) }) }
    }

    private fun readNamed(array: JsonArray): List<NamedValue> =
        array.map { NamedValue(it.jsonObject.text("name"), it.jsonObject.text("value")) }

    private fun JsonObject.primitive(key: String): JsonPrimitive = getValue(key).jsonPrimitive
    private fun JsonObject.text(key: String): String = primitive(key).content
    private fun JsonObject.number(key: String): Int = primitive(key).content.toInt()
    private fun JsonObject.flag(key: String): Boolean = primitive(key).content.toBooleanStrict()
}
