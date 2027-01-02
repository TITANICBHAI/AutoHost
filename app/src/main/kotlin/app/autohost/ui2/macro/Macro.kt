package app.autohost.ui2.macro

/**
 * Quick macros (UI v2): a small "when this happens, do these steps" model for people who do not want to write a task.
 *
 * Concept credit: OpenTasker (MIT, Copyright (c) 2026 SysAdminDoc) — its profile = context + task split and its compact
 * editor shaped this. No OpenTasker code is used: a macro compiles to AutoHost's own flow runtime and trigger rules
 * ([MacroCompiler]), so there is no second engine to keep in step with the permission broker.
 */
enum class ParamKind {
    TEXT, PACKAGE, NUMBER, TIME,

    /** INT-M1: one or more times of day with commas between them, like "09:00, 18:00"; the compiler makes one trigger rule per time. */
    TIMES,

    /** Days of the week as numbers with commas, Monday = 1, like "1,3,5"; see [Weekdays]. */
    DAYS,

    /** A battery level from 1 to 100. */
    PERCENT,

    /** How "Repeat every" goes on after midnight: one of [app.autohost.schedule.RepeatTimes.DAILY] and `NONSTOP`. */
    REPEAT_MODE,
}

data class WhenParam(val key: String, val label: String, val kind: ParamKind, val required: Boolean = true, val hint: String = "")

/**
 * One kind of trigger a macro can start from. [source] is a value of schemas/trigger-rule.schema.json `source`;
 * [fixed] are rule params the kind always sets, which tell apart two kinds that share a source.
 */
data class WhenKind(
    val id: String,
    val label: String,
    val source: String,
    val params: List<WhenParam> = emptyList(),
    val fixed: Map<String, String> = emptyMap(),
)

/** The days a weekly start is limited to, kept as "1,3,5" (Monday = 1, as the schedule engine counts them). */
object Weekdays {
    val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    fun parse(text: String): List<Int> = text.split(',').mapNotNull { it.trim().toIntOrNull() }

    fun toggled(text: String, day: Int): String {
        val days = parse(text)
        return (if (day in days) days - day else days + day).sorted().joinToString(",")
    }

    /** "Mon, Wed" for 1 and 3; numbers that are no day are left out. */
    fun words(days: List<Int>): String = days.filter { it in 1..7 }.joinToString(", ") { names[it - 1] }
}

object WhenKinds {
    val all: List<WhenKind> = listOf(
        WhenKind("daily", "Every day at a time", "time.daily", listOf(WhenParam("time", "Time (24 h)", ParamKind.TIME, hint = "07:30"))),
        WhenKind(
            "daily_many", "Several times a day", "time.daily",
            listOf(WhenParam("times", "Times (24 h, with commas)", ParamKind.TIMES, hint = "09:00, 18:00")),
        ),
        WhenKind(
            "weekly", "Chosen days at a time", "time.weekly",
            listOf(
                WhenParam("days", "Days", ParamKind.DAYS),
                WhenParam("time", "Time (24 h)", ParamKind.TIME, hint = "07:30"),
            ),
        ),
        WhenKind("delay", "After a delay", "time.delay", listOf(WhenParam("seconds", "Seconds from now", ParamKind.NUMBER, hint = "60"))),
        WhenKind(
            "repeat", "Repeat every few hours or minutes", "time.interval",
            listOf(
                WhenParam("start", "Start at (24 h)", ParamKind.TIME, hint = "05:00"),
                WhenParam("hours", "Every so many hours", ParamKind.NUMBER, required = false, hint = "5"),
                WhenParam("minutes", "and so many minutes", ParamKind.NUMBER, required = false, hint = "30"),
                WhenParam("mode", "After the last time of the day", ParamKind.REPEAT_MODE, required = false),
            ),
        ),
        WhenKind("charger_on", "Charger plugged in", "power.connected"),
        WhenKind("charger_off", "Charger unplugged", "power.disconnected"),
        WhenKind("battery_low", "Battery gets low", "battery.low"),
        WhenKind(
            "battery_reaches", "Battery charges up to a level", "battery.level",
            listOf(WhenParam("percent", "Battery percent", ParamKind.PERCENT, hint = "80")),
            fixed = mapOf("op" to "gte", "crossing" to "true"),
        ),
        WhenKind(
            "battery_drops", "Battery drops to a level", "battery.level",
            listOf(WhenParam("percent", "Battery percent", ParamKind.PERCENT, hint = "30")),
            fixed = mapOf("op" to "lte", "crossing" to "true"),
        ),
        WhenKind("unlocked", "Phone unlocked", "user.present"),
        WhenKind("screen_on", "Screen turns on", "screen.on"),
        WhenKind("screen_off", "Screen turns off", "screen.off"),
        WhenKind("mobile_data", "Switched to mobile data", "network.type_changed", fixed = mapOf("type" to "cellular")),
        WhenKind("offline", "Internet goes away", "network.connected", fixed = mapOf("type" to "none")),
        WhenKind("app_opened", "An app is opened", "app.entered", listOf(WhenParam("package", "App", ParamKind.PACKAGE))),
        WhenKind("app_closed", "An app is closed", "app.exited", listOf(WhenParam("package", "App", ParamKind.PACKAGE))),
        WhenKind(
            "notification", "A notification arrives", "notification.posted",
            listOf(
                WhenParam("package", "From app (optional)", ParamKind.PACKAGE, required = false),
                WhenParam("text_regex", "Text contains (optional)", ParamKind.TEXT, required = false),
            ),
        ),
        WhenKind("wifi", "Joined a Wi-Fi network", "network.wifi_ssid", listOf(WhenParam("ssid", "Network name", ParamKind.TEXT))),
        WhenKind("webhook", "A webhook is called", "external", listOf(WhenParam("name", "Hook name", ParamKind.TEXT, hint = "doorbell"))),
    )

    fun byId(id: String): WhenKind? = all.firstOrNull { it.id == id }
}

/**
 * What a step looks at to find its element: the words it shows, or what the app itself calls it (its description or its
 * name in the app), which stay the same when the language, the theme or the wording changes. INT-N1b.
 */
enum class FindBy(val label: String) {
    WORDS("Words on it"),
    DESCRIPTION("Its description"),
    ID("Its name in the app (id)"),
}

/**
 * How a step finds its element: through the accessibility nodes the phone already describes for every app, not by looking
 * at pixels. [part] matches part of the words or description instead of all of it; [nth] picks the 1st, 2nd, ... match
 * when the screen shows several of them.
 */
data class FindOptions(val by: FindBy = FindBy.WORDS, val part: Boolean = false, val nth: Int = 1)

/** The words the editor and the checks use for each way of finding an element, in one place so tests can pin them. */
object FindLabels {

    /** The label of the box that holds what to look for; the default way (words) keeps the wording people already know. */
    fun target(step: MacroStep, by: FindBy): String = when (step) {
        is MacroStep.Tap -> when (by) {
            FindBy.WORDS -> "Button text"
            FindBy.DESCRIPTION -> "Button description"
            FindBy.ID -> "Button name in the app (id)"
        }
        is MacroStep.WaitFor -> when (by) {
            FindBy.WORDS -> "Text to wait for"
            FindBy.DESCRIPTION -> "Description to wait for"
            FindBy.ID -> "Name in the app (id) to wait for"
        }
        is MacroStep.TypeText -> when (by) {
            FindBy.WORDS -> "Field label (blank: the field you just tapped)"
            FindBy.DESCRIPTION -> "Field description (blank: the field you just tapped)"
            FindBy.ID -> "Field name in the app (id) (blank: the field you just tapped)"
        }
        is MacroStep.ReadText -> when (by) {
            FindBy.WORDS -> "Words on the element to read"
            FindBy.DESCRIPTION -> "Description of the element to read"
            FindBy.ID -> "Name in the app (id) of the element to read"
        }
        is MacroStep.LongPress -> when (by) {
            FindBy.WORDS -> "Text of what to press and hold"
            FindBy.DESCRIPTION -> "Description of what to press and hold"
            FindBy.ID -> "Name in the app (id) of what to press and hold"
        }
        is MacroStep.ScrollTo -> when (by) {
            FindBy.WORDS -> "Text to scroll to"
            FindBy.DESCRIPTION -> "Description to scroll to"
            FindBy.ID -> "Name in the app (id) to scroll to"
        }
        is MacroStep.ClearField -> when (by) {
            FindBy.WORDS -> "Field label (blank: the field you just tapped)"
            FindBy.DESCRIPTION -> "Field description (blank: the field you just tapped)"
            FindBy.ID -> "Field name in the app (id) (blank: the field you just tapped)"
        }
        is MacroStep.Check -> when (by) {
            FindBy.WORDS -> "Text to look for"
            FindBy.DESCRIPTION -> "Description to look for"
            FindBy.ID -> "Name in the app (id) to look for"
        }
        else -> ""
    }

    /** What a step is missing when its box is empty, for the problem text "Step 2 (Tap a button) needs the button text." */
    fun missing(step: MacroStep, by: FindBy): String = when (step) {
        is MacroStep.Tap -> when (by) {
            FindBy.WORDS -> "the button text"
            FindBy.DESCRIPTION -> "the button description"
            FindBy.ID -> "the button's name in the app (id)"
        }
        is MacroStep.WaitFor -> when (by) {
            FindBy.WORDS -> "the text to wait for"
            FindBy.DESCRIPTION -> "the description to wait for"
            FindBy.ID -> "the name in the app (id) to wait for"
        }
        is MacroStep.ReadText -> when (by) {
            FindBy.WORDS -> "the words on the element to read"
            FindBy.DESCRIPTION -> "the description of the element to read"
            FindBy.ID -> "the name in the app (id) of the element to read"
        }
        is MacroStep.LongPress -> when (by) {
            FindBy.WORDS -> "the text of what to press and hold"
            FindBy.DESCRIPTION -> "the description of what to press and hold"
            FindBy.ID -> "the name in the app (id) of what to press and hold"
        }
        is MacroStep.ScrollTo -> when (by) {
            FindBy.WORDS -> "the text to scroll to"
            FindBy.DESCRIPTION -> "the description to scroll to"
            FindBy.ID -> "the name in the app (id) to scroll to"
        }
        is MacroStep.Check -> when (by) {
            FindBy.WORDS -> "the text to look for"
            FindBy.DESCRIPTION -> "the description to look for"
            FindBy.ID -> "the name in the app (id) to look for"
        }
        else -> "what to look for"
    }
}

/**
 * A spot on the screen as shares of its width and height (0 to 100), so it is the same place on any phone. INT-M1.
 * [xFine] and [yFine] add hundredths of a percent, so a spot that was placed or typed in pixels stays on that very pixel.
 */
data class Spot(val x: Int, val y: Int, val xFine: Int = 0, val yFine: Int = 0) {

    /** The way across as a flow writes it, "50%" or "49.72%". */
    val xShare: String get() = share(x, xFine)

    /** The way down as a flow writes it. */
    val yShare: String get() = share(y, yFine)

    val xPercent: Float get() = x + xFine / 100f
    val yPercent: Float get() = y + yFine / 100f

    /** The pixel this is on a screen [width] wide. */
    fun pixelX(width: Int): Int = pixel(x, xFine, width)

    /** The pixel this is on a screen [height] high. */
    fun pixelY(height: Int): Int = pixel(y, yFine, height)

    /** Both parts are in range and the spot is not past the far edge. */
    val onScreen: Boolean
        get() = x in 0..100 && y in 0..100 && xFine in 0..99 && yFine in 0..99 &&
            (x < 100 || xFine == 0) && (y < 100 || yFine == 0)

    companion object {
        private const val WHOLE = 10_000L

        /** The spot at pixel [px], [py] of a [width] by [height] screen; a pixel past an edge counts as that edge. */
        fun ofPixels(px: Int, py: Int, width: Int, height: Int): Spot {
            val across = hundredths(px, width)
            val down = hundredths(py, height)
            return Spot(across / 100, down / 100, across % 100, down % 100)
        }

        // The runtime truncates share * side, so the share is the first hundredth strictly past the pixel's start.
        private fun hundredths(px: Int, extent: Int): Int =
            if (extent <= 0) 0 else (px.coerceIn(0, extent - 1) * WHOLE / extent + 1).toInt()

        private fun pixel(whole: Int, fine: Int, extent: Int): Int =
            ((whole * 100L + fine) * extent / WHOLE).toInt().coerceIn(0, (extent - 1).coerceAtLeast(0))

        private fun share(whole: Int, fine: Int): String =
            if (fine == 0) "$whole%" else "$whole.${fine.toString().padStart(2, '0')}%"
    }
}

/** The steps a macro can run. Each maps to one AutoHost flow command (docs/UI_V2.md §6). */
sealed interface MacroStep {
    val label: String

    data class Notify(val title: String, val text: String) : MacroStep { override val label get() = "Show notification" }
    data class OpenApp(val pkg: String) : MacroStep { override val label get() = "Open app" }

    /**
     * Open the web address [url] (it can use {name} values) in the app that normally opens it, or in [pkg] when one is named. It
     * does not wait for the page to load; "Wait for text" does that. INT-N4b.
     */
    data class OpenLink(val url: String, val pkg: String = "") : MacroStep { override val label get() = "Open a web link" }

    /**
     * Tap the element [text] names (found the way [find] says), looking for it for up to [findSeconds] (INT-M1g). With
     * [optional] a missing element skips the step instead of failing it. [backup] is where the element was when it was picked;
     * it is tapped when the element cannot be found, see [usesBackup].
     */
    data class Tap(
        val pkg: String,
        val text: String,
        val find: FindOptions = FindOptions(),
        val optional: Boolean = false,
        val findSeconds: Int = MacroSteps.DEFAULT_FIND_SECONDS,
        val backup: Spot? = null,
    ) : MacroStep {
        override val label get() = "Tap a button"

        /** An optional step means "only if it is there", so it never taps a saved spot blind. */
        val usesBackup: Boolean get() = backup != null && !optional
    }

    /**
     * Wait up to [seconds] for the element [text] names to show up, or with [gone] to go away. With [optional] the macro
     * carries on when the time runs out instead of failing.
     */
    data class WaitFor(
        val pkg: String,
        val text: String,
        val seconds: Int,
        val find: FindOptions = FindOptions(),
        val gone: Boolean = false,
        val optional: Boolean = false,
    ) : MacroStep { override val label get() = "Wait for text" }

    /**
     * S09-08: tap the [nth] place where [text] can be read on the screen, for what has no name an app gives it (a game, a picture
     * of a button). The screen is read as a picture; with [part] a piece of a word is enough.
     */
    data class TapSeen(
        val pkg: String,
        val text: String,
        val part: Boolean = false,
        val nth: Int = 1,
        val seconds: Int = MacroSteps.DEFAULT_FIND_SECONDS,
        val optional: Boolean = false,
    ) : MacroStep { override val label get() = "Tap words seen on screen" }

    /** S09-08: wait up to [seconds] for [text] to be readable on the screen. With [optional] the macro carries on if it is not. */
    data class WaitSeen(
        val pkg: String,
        val text: String,
        val seconds: Int = 10,
        val part: Boolean = false,
        val optional: Boolean = false,
    ) : MacroStep { override val label get() = "Wait for words seen on screen" }

    /**
     * S10-04: tap the [nth] place on the screen that looks like [image], a small picture (PNG as base64) cut from a screenshot,
     * for a button with no name and no words. [match] is how close it must be, one of [MacroSteps.PICTURE_MATCHES].
     */
    data class TapPicture(
        val pkg: String,
        val image: String,
        val match: String = "close",
        val nth: Int = 1,
        val seconds: Int = MacroSteps.DEFAULT_FIND_SECONDS,
        val optional: Boolean = false,
    ) : MacroStep { override val label get() = "Tap a picture seen on screen" }

    /** S10-04: wait up to [seconds] for [image] to show on the screen. With [optional] the macro carries on if it does not. */
    data class WaitPicture(
        val pkg: String,
        val image: String,
        val match: String = "close",
        val seconds: Int = 10,
        val optional: Boolean = false,
    ) : MacroStep { override val label get() = "Wait for a picture on screen" }

    /** Do nothing for [seconds] (a number such as 2 or 0.5), for an app that needs a moment. INT-M1i. */
    data class Wait(val seconds: String = "2") : MacroStep { override val label get() = "Wait" }

    /**
     * Wait up to [seconds] for the app [pkg] to post a notification (one that mentions [words] when some are given), then go on.
     * Only a notification that arrives after the step begins counts, so put it right after the step that makes the app post
     * it. It is a signal: what the notification says is neither kept nor handed to later steps. INT-N6c.
     */
    data class WaitNotification(val pkg: String, val words: String = "", val seconds: Int = 300) : MacroStep {
        override val label get() = "Wait for a notification"
    }

    data class Ask(val title: String, val message: String) : MacroStep { override val label get() = "Ask me to confirm" }
    data class Log(val message: String) : MacroStep { override val label get() = "Write to the run log" }

    /**
     * Type [text] into the field labelled [field] (found the way [find] says; a label matches part of the words unless told
     * otherwise); a blank [field] means the field you just tapped. The field is looked for for up to [findSeconds].
     */
    data class TypeText(
        val pkg: String,
        val field: String,
        val text: String,
        val find: FindOptions = FindOptions(part = true),
        val findSeconds: Int = MacroSteps.DEFAULT_FIND_SECONDS,
    ) : MacroStep {
        override val label get() = "Type text"
    }

    /**
     * Read the text of the one element [target] names (found the way [find] says) and keep it under [into]. Later steps use it
     * as {into}, and Finish can hand it to a script or another macro. Needs to look at the screen, never to tap it.
     */
    data class ReadText(val pkg: String, val target: String, val into: String, val find: FindOptions = FindOptions()) : MacroStep {
        override val label get() = "Read text from the screen"
    }

    /**
     * Press and hold the element [text] names (found the way [find] says), for a menu an app hides behind a long press. With
     * [optional] a missing element skips the step instead of failing it. It is looked for for up to [findSeconds]. INT-N3b.
     * [backup] is the saved spot, as for [Tap].
     */
    data class LongPress(
        val pkg: String,
        val text: String,
        val find: FindOptions = FindOptions(),
        val optional: Boolean = false,
        val findSeconds: Int = MacroSteps.DEFAULT_FIND_SECONDS,
        val backup: Spot? = null,
    ) : MacroStep {
        override val label get() = "Press and hold"

        /** As for [Tap.usesBackup]. */
        val usesBackup: Boolean get() = backup != null && !optional
    }

    /**
     * Scroll [direction] (one of [MacroSteps.DIRECTIONS]) until the element [text] names shows up, then go on; the phone gives
     * up after ten swipes. With [optional] an element that never shows up skips the step instead of failing it. INT-N3b.
     */
    data class ScrollTo(
        val pkg: String,
        val text: String,
        val direction: String = "down",
        val find: FindOptions = FindOptions(),
        val optional: Boolean = false,
    ) : MacroStep { override val label get() = "Scroll until you see it" }

    /**
     * Empty the field labelled [field] (found the way [find] says); a blank [field] means the field you just tapped. The field
     * is looked for for up to [findSeconds]. INT-N3b.
     */
    data class ClearField(
        val pkg: String,
        val field: String,
        val find: FindOptions = FindOptions(part = true),
        val findSeconds: Int = MacroSteps.DEFAULT_FIND_SECONDS,
    ) : MacroStep {
        override val label get() = "Clear a field"
    }

    /**
     * Look at the screen right now: stop the macro with a message unless the element [text] names is there, or with [absent]
     * unless it is not there. It does not wait; "Wait for text" is the step that waits. INT-N3b.
     */
    data class Check(val pkg: String, val text: String, val find: FindOptions = FindOptions(), val absent: Boolean = false) : MacroStep {
        override val label get() = "Check the screen"
    }

    /** Hide the on-screen keyboard when it is showing (the phone does it with the Back key; nothing happens when it is hidden). INT-N3b. */
    data class HideKeyboard(val pkg: String) : MacroStep { override val label get() = "Hide the keyboard" }

    /** Read [text] aloud (it can use {name} values) with the phone's speech engine. S06-08. */
    data class Speak(val text: String) : MacroStep { override val label get() = "Say text out loud" }

    /** Buzz for [seconds], 0.1 to 10, kept the way the person typed it. S06-08. */
    data class Vibrate(val seconds: String = "0.5") : MacroStep { override val label get() = "Vibrate" }

    /** Turn the screen on; the lock stays as it is. S06-04. */
    data object WakeScreen : MacroStep { override val label get() = "Wake the screen" }

    /**
     * Turn the screen on and get past the lock with the PIN saved under "Unlock for timed runs". With [lockAgain] the phone is
     * locked when the macro ends, if this step is what opened it. Only a start by hand or by a time may (S06-03).
     */
    data class UnlockPhone(val lockAgain: Boolean = true) : MacroStep { override val label get() = "Unlock the phone" }

    /** Lock the phone now. S06-04. */
    data object LockPhone : MacroStep { override val label get() = "Lock the phone" }

    /** Put [text] (it can use {name} values) on the phone's clipboard, for a later step or another app to paste. INT-G1. */
    data class CopyToClipboard(val text: String) : MacroStep { override val label get() = "Copy to the clipboard" }

    /**
     * Keep what is on the clipboard under [into] (for example text a Copy button in another app just put there), so later
     * steps can use it as {into}. Android lets only the keyboard read the clipboard while another app is in front, so this needs
     * the AutoHost keyboard to be switched on. INT-G1.
     */
    data class ReadClipboard(val into: String) : MacroStep { override val label get() = "Read the clipboard" }

    /** Set one volume ([stream] is one of [MacroSteps.STREAMS]) to [percent] of its range, 0 to 100. INT-G1. */
    data class SetVolume(val stream: String = "music", val percent: Int = 50) : MacroStep {
        override val label get() = "Set the volume"
    }

    /** Switch the ringer to [mode], one of [MacroSteps.RINGER_MODES]. Silent and vibrate may need "Do not disturb access". INT-G1. */
    data class SetRinger(val mode: String = "vibrate") : MacroStep { override val label get() = "Set the ringer mode" }

    /** Turn the flashlight on (or off with [on] false). INT-G1. */
    data class Flashlight(val on: Boolean = true) : MacroStep { override val label get() = "Flashlight" }

    /**
     * Press one media button ([key] is one of [MacroSteps.MEDIA_KEYS]) for whichever player the phone treats as current. The phone
     * says the press was sent, not that a player reacted. INT-G2.
     */
    data class MediaKey(val key: String = "pause") : MacroStep { override val label get() = "Play, pause or skip" }

    /**
     * Clear what [pkg] has in the notification list now. Notifications the phone keeps (a playing song, a running timer) stay;
     * nothing they say is kept. INT-G1.
     */
    data class ClearNotifications(val pkg: String) : MacroStep { override val label get() = "Clear an app's notifications" }

    /** Scroll the screen: [direction] is one of [MacroSteps.DIRECTIONS]. */
    data class Scroll(val pkg: String, val direction: String) : MacroStep { override val label get() = "Scroll" }

    /** Move a finger from [from] to [to] in [millis] milliseconds. Starts as the ready-made "scroll down". INT-M1. */
    data class Swipe(val pkg: String, val from: Spot = Spot(50, 70), val to: Spot = Spot(50, 30), val millis: Int = 300) : MacroStep {
        override val label get() = "Swipe"
    }

    /**
     * Tap, press and hold, or double tap the spot [at] ([how] is one of [MacroSteps.TAP_KINDS]; [holdMillis] counts for a hold).
     * For a button with words on it "Tap a button" is steadier; this is for pictures and games that name nothing. INT-M1.
     */
    data class TapSpot(val pkg: String, val at: Spot = Spot(50, 50), val how: String = "tap", val holdMillis: Int = 1000) : MacroStep {
        override val label get() = "Tap a spot on the screen"
    }

    /** Press a system key: [key] is one of [MacroSteps.KEYS]. */
    data class PressKey(val pkg: String, val key: String) : MacroStep { override val label get() = "Press a key" }

    /**
     * The keyboard's Enter (search, send, go, done) in the box that has the focus. "Press a key" can do it too, but people
     * did not find it there. S07-02.
     */
    data class PressEnter(val pkg: String) : MacroStep { override val label get() = "Press Enter on the keyboard" }

    /**
     * Start another task (a macro or a script) and wait up to [waitSeconds] for it. [inputs] are handed to it; its answer
     * is kept under [into] when that is not blank, and can be used in later steps as {into.code} or {into.data.name}.
     */
    data class RunTask(val task: String, val inputs: List<NamedValue>, val waitSeconds: Int, val into: String) : MacroStep {
        override val label get() = "Run another task"
    }

    /** End the macro with a result word and some named values, which a script (or another macro) can read. */
    data class Finish(val code: String, val values: List<NamedValue>) : MacroStep { override val label get() = "Finish with a result" }
}

/** A name and a value: a macro input with its default, a value handed to another task, or one value a macro finishes with. */
data class NamedValue(val name: String, val value: String = "")

/** Small pure helpers the editor and the compiler share. */
object MacroSteps {
    val DIRECTIONS = listOf("up", "down", "left", "right")

    /** How long a step that acts on an element looks for it before giving up, unless the person changes it. INT-M1g. */
    const val DEFAULT_FIND_SECONDS = 10

    private val SECONDS = Regex("""\d{1,5}([.,]\d{1,3})?|[.,]\d{1,3}""")

    /** A time typed as seconds ("2", "0.5", ".5", "1,5") in milliseconds, or null when it is not such a number. INT-M1i. */
    fun millisOf(text: String): Long? {
        val t = text.trim()
        return if (SECONDS.matches(t)) Math.round(t.replace(',', '.').toDouble() * 1000) else null
    }

    /** The volumes a step can set, as the phone's audio capability names them (INT-G1). */
    val STREAMS = listOf("music", "ring", "notification", "alarm")

    /** How close a picture step's match must be (S10-04): the flow's names and what the person reads. */
    val PICTURE_MATCHES = listOf("exact" to "Exact", "close" to "Close", "loose" to "Loose")

    /** The ringer modes a step can switch to, as the phone's audio capability names them (INT-G1). */
    val RINGER_MODES = listOf("normal", "vibrate", "silent")

    /** The media buttons a step can press, as the phone's audio capability names them (INT-G2). */
    val MEDIA_KEYS = listOf("pause", "play", "next", "previous", "stop", "play_pause")

    /** What a "Tap a spot" step can do there (INT-M1). */
    val TAP_KINDS = listOf("tap", "hold", "double")

    /** The words a person reads for one of [TAP_KINDS]. */
    fun tapKindLabel(kind: String): String = when (kind) {
        "tap" -> "Tap"
        "hold" -> "Press and hold"
        "double" -> "Double tap"
        else -> kind
    }

    /** Every key the flow runtime and the phone side press (INT-N0 made lock, power_dialog and enter real on the phone). */
    val KEYS = listOf("back", "home", "recents", "enter", "notifications", "quick_settings", "lock", "power_dialog")

    private val KEY_LABELS = mapOf(
        "back" to "Back",
        "home" to "Home",
        "recents" to "Recent apps",
        "enter" to "Enter",
        "notifications" to "Open the notifications",
        "quick_settings" to "Open quick settings",
        "lock" to "Lock the screen",
        "power_dialog" to "Open the power menu",
    )

    /** The words a person reads for [key]. */
    fun keyLabel(key: String): String = KEY_LABELS[key] ?: key

    /** The words a person reads for a volume. */
    fun streamLabel(stream: String): String = when (stream) {
        "music" -> "Media (music and video)"
        "ring" -> "Ringtone"
        "notification" -> "Notifications"
        "alarm" -> "Alarms"
        else -> stream
    }

    /** The words a person reads for a ringer mode. */
    fun ringerLabel(mode: String): String = when (mode) {
        "normal" -> "Normal (it rings)"
        "vibrate" -> "Vibrate only"
        "silent" -> "Silent"
        else -> mode
    }

    /** The words a person reads for a media button. */
    fun mediaKeyLabel(key: String): String = when (key) {
        "pause" -> "Pause"
        "play" -> "Play"
        "next" -> "Next track"
        "previous" -> "Previous track"
        "stop" -> "Stop"
        "play_pause" -> "Play or pause (switches)"
        else -> key
    }

    /** The steps the editor offers, under the headings it shows them by, each with its starting values. */
    fun menuGroups(): List<Pair<String, List<MacroStep>>> = listOf(
        "Apps and links" to listOf(MacroStep.OpenApp(""), MacroStep.OpenLink("")),
        "Waiting" to listOf(
            MacroStep.WaitFor("", "", 10), MacroStep.WaitSeen("", ""), MacroStep.WaitPicture("", ""), MacroStep.Wait(),
            MacroStep.WaitNotification(""),
        ),
        "Touching the screen" to listOf(
            MacroStep.Tap("", ""),
            MacroStep.TapSeen("", ""),
            MacroStep.TapPicture("", ""),
            MacroStep.LongPress("", ""),
            MacroStep.TapSpot(""),
            MacroStep.TypeText("", "", ""),
            MacroStep.PressEnter(""),
            MacroStep.ClearField("", ""),
            MacroStep.Scroll("", "down"),
            MacroStep.Swipe(""),
            MacroStep.ScrollTo("", ""),
            MacroStep.PressKey("", "back"),
            MacroStep.HideKeyboard(""),
        ),
        "Reading the screen" to listOf(MacroStep.Check("", ""), MacroStep.ReadText("", "", "")),
        "Screen lock" to listOf(MacroStep.WakeScreen, MacroStep.UnlockPhone(), MacroStep.LockPhone),
        "Phone controls" to listOf(
            MacroStep.CopyToClipboard(""),
            MacroStep.ReadClipboard(""),
            MacroStep.ClearNotifications(""),
            MacroStep.SetVolume(),
            MacroStep.SetRinger(),
            MacroStep.Flashlight(),
            MacroStep.MediaKey(),
            MacroStep.Vibrate(),
        ),
        "Messages and log" to listOf(MacroStep.Notify("", ""), MacroStep.Ask("", ""), MacroStep.Speak(""), MacroStep.Log("")),
        "Other tasks and results" to listOf(MacroStep.RunTask("", emptyList(), 60, ""), MacroStep.Finish("DONE", emptyList())),
    )

    /** Every step the editor offers, in menu order. */
    fun menu(): List<MacroStep> = menuGroups().flatMap { it.second }

    /** The app a step names, or null when the step does not name one. */
    fun packageOf(step: MacroStep): String? = when (step) {
        is MacroStep.OpenApp -> step.pkg
        is MacroStep.OpenLink -> step.pkg
        is MacroStep.Tap -> step.pkg
        is MacroStep.WaitFor -> step.pkg
        is MacroStep.TypeText -> step.pkg
        is MacroStep.Scroll -> step.pkg
        is MacroStep.PressKey -> step.pkg
        is MacroStep.PressEnter -> step.pkg
        is MacroStep.ReadText -> step.pkg
        is MacroStep.LongPress -> step.pkg
        is MacroStep.ScrollTo -> step.pkg
        is MacroStep.ClearField -> step.pkg
        is MacroStep.Check -> step.pkg
        is MacroStep.HideKeyboard -> step.pkg
        is MacroStep.WaitNotification -> step.pkg
        is MacroStep.ClearNotifications -> step.pkg
        is MacroStep.Swipe -> step.pkg
        is MacroStep.TapSpot -> step.pkg
        is MacroStep.TapSeen -> step.pkg
        is MacroStep.WaitSeen -> step.pkg
        is MacroStep.TapPicture -> step.pkg
        is MacroStep.WaitPicture -> step.pkg
        is MacroStep.Notify, is MacroStep.Ask, is MacroStep.Log, is MacroStep.RunTask, is MacroStep.Finish -> null
        is MacroStep.CopyToClipboard, is MacroStep.ReadClipboard, is MacroStep.SetVolume, is MacroStep.SetRinger,
        is MacroStep.Flashlight, is MacroStep.MediaKey, is MacroStep.Wait -> null
        is MacroStep.WakeScreen, is MacroStep.UnlockPhone, is MacroStep.LockPhone -> null
        is MacroStep.Speak, is MacroStep.Vibrate -> null
    }

    /**
     * [step] with its app set to [pkg]; steps that name no app come back unchanged. A web link comes back unchanged too: its app
     * is optional and means "open it in this app", so a new link must not start with the app the last step used.
     */
    fun withPackage(step: MacroStep, pkg: String): MacroStep = when (step) {
        is MacroStep.OpenApp -> step.copy(pkg = pkg)
        is MacroStep.Tap -> step.copy(pkg = pkg, backup = step.backup.takeIf { pkg == step.pkg })
        is MacroStep.WaitFor -> step.copy(pkg = pkg)
        is MacroStep.TypeText -> step.copy(pkg = pkg)
        is MacroStep.Scroll -> step.copy(pkg = pkg)
        is MacroStep.PressKey -> step.copy(pkg = pkg)
        is MacroStep.PressEnter -> step.copy(pkg = pkg)
        is MacroStep.ReadText -> step.copy(pkg = pkg)
        is MacroStep.LongPress -> step.copy(pkg = pkg, backup = step.backup.takeIf { pkg == step.pkg })
        is MacroStep.ScrollTo -> step.copy(pkg = pkg)
        is MacroStep.ClearField -> step.copy(pkg = pkg)
        is MacroStep.Check -> step.copy(pkg = pkg)
        is MacroStep.HideKeyboard -> step.copy(pkg = pkg)
        is MacroStep.WaitNotification -> step.copy(pkg = pkg)
        is MacroStep.ClearNotifications -> step.copy(pkg = pkg)
        is MacroStep.Swipe -> step.copy(pkg = pkg)
        is MacroStep.TapSpot -> step.copy(pkg = pkg)
        is MacroStep.TapSeen -> step.copy(pkg = pkg)
        is MacroStep.WaitSeen -> step.copy(pkg = pkg)
        is MacroStep.TapPicture -> step.copy(pkg = pkg)
        is MacroStep.WaitPicture -> step.copy(pkg = pkg)
        is MacroStep.OpenLink, is MacroStep.Notify, is MacroStep.Ask, is MacroStep.Log, is MacroStep.RunTask, is MacroStep.Finish -> step
        is MacroStep.CopyToClipboard, is MacroStep.ReadClipboard, is MacroStep.SetVolume, is MacroStep.SetRinger,
        is MacroStep.Flashlight, is MacroStep.MediaKey, is MacroStep.Wait -> step
        is MacroStep.WakeScreen, is MacroStep.UnlockPhone, is MacroStep.LockPhone -> step
        is MacroStep.Speak, is MacroStep.Vibrate -> step
    }

    /** What a step's find options are before anyone changes them: a field label matches part of the words, the others all of them. */
    fun defaultFind(step: MacroStep): FindOptions =
        if (step is MacroStep.TypeText || step is MacroStep.ClearField) FindOptions(part = true) else FindOptions()

    /** Whether [step] looks for an element on the screen, so it can be filled in by picking that element from the screen. */
    fun looksForElement(step: MacroStep): Boolean =
        step is MacroStep.Tap || step is MacroStep.WaitFor || step is MacroStep.TypeText || step is MacroStep.ReadText ||
            step is MacroStep.LongPress || step is MacroStep.ScrollTo || step is MacroStep.ClearField || step is MacroStep.Check

    /** [step] with the element it looks for set to [value], found the way [find] says; a step that looks for nothing comes back unchanged. */
    fun withTarget(step: MacroStep, value: String, find: FindOptions): MacroStep = when (step) {
        is MacroStep.Tap -> step.copy(text = value, find = find, backup = null)
        is MacroStep.WaitFor -> step.copy(text = value, find = find)
        is MacroStep.TypeText -> step.copy(field = value, find = find)
        is MacroStep.ReadText -> step.copy(target = value, find = find)
        is MacroStep.LongPress -> step.copy(text = value, find = find, backup = null)
        is MacroStep.ScrollTo -> step.copy(text = value, find = find)
        is MacroStep.ClearField -> step.copy(field = value, find = find)
        is MacroStep.Check -> step.copy(text = value, find = find)
        else -> step
    }

    /** Whether [step] can fall back to a saved spot: the two that act on one element, when they must not be skipped. */
    fun takesSpot(step: MacroStep): Boolean =
        (step is MacroStep.Tap && !step.optional) || (step is MacroStep.LongPress && !step.optional)

    /** [step] with [spot] saved as its backup; steps that cannot use one come back unchanged. */
    fun withBackup(step: MacroStep, spot: Spot?): MacroStep = when (step) {
        is MacroStep.Tap -> step.copy(backup = spot)
        is MacroStep.LongPress -> step.copy(backup = spot)
        else -> step
    }

    /** The app named by the latest step that names one, so the next step can start with it filled in. */
    fun lastPackage(steps: List<MacroStep>): String =
        steps.asReversed().firstNotNullOfOrNull { s -> packageOf(s)?.takeIf { it.isNotBlank() } }.orEmpty()

    /**
     * The app to open before the steps begin: the one the first screen step acts on, unless something before it already
     * brings an app up (Open app, a web link, another task). Null when there is nothing to open.
     */
    fun appToOpenFirst(steps: List<MacroStep>): String? {
        for (step in steps) {
            when (step) {
                is MacroStep.OpenApp, is MacroStep.OpenLink, is MacroStep.RunTask -> return null
                is MacroStep.Tap, is MacroStep.LongPress, is MacroStep.TapSpot, is MacroStep.TypeText,
                is MacroStep.ClearField, is MacroStep.Scroll, is MacroStep.ScrollTo, is MacroStep.Swipe,
                is MacroStep.WaitFor, is MacroStep.Check, is MacroStep.ReadText, is MacroStep.TapSeen, is MacroStep.WaitSeen,
                is MacroStep.TapPicture, is MacroStep.WaitPicture,
                -> return packageOf(step)?.takeIf { it.isNotBlank() }
                else -> Unit
            }
        }
        return null
    }

    /** True for a step that touches the screen without first looking for something, so it cannot wait for the app itself. */
    fun actsBlind(step: MacroStep): Boolean =
        step is MacroStep.TapSpot || step is MacroStep.Swipe || step is MacroStep.Scroll
}

/**
 * [inputs] are values something else can pass when it starts the macro (each with a default); steps use them as {name}.
 * [pauseSeconds] is how long to rest between two steps (blank or 0 for no rest; a Wait step sets its own time). INT-M1i.
 * With [openFirst] the app the first screen step acts on is opened before the steps (see [MacroSteps.appToOpenFirst]); the
 * editor has it on unless the person turns it off. [onFail] is empty, or holds one setting for each step in [steps].
 */
data class Macro(
    val name: String,
    val whenId: String,
    val whenValues: Map<String, String>,
    val steps: List<MacroStep>,
    val inputs: List<NamedValue> = emptyList(),
    val pauseSeconds: String = "",
    val openFirst: Boolean = false,
    val onFail: List<OnFail> = emptyList(),
)
