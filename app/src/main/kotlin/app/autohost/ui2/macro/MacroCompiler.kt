package app.autohost.ui2.macro

import app.autohost.capabilities.vision.VisionPolicy
import app.autohost.schedule.RepeatTimes
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A trigger rule ready to be stored (the same fields the Triggers editor writes). */
data class TriggerRuleSpec(val source: String, val params: JsonObject, val cooldownSeconds: Long, val debounceMs: Long, val busyPolicy: String)

/**
 * A macro ready to be stored. [rule] is its first trigger rule; [moreRules] holds the rest when it runs at several times a
 * day (INT-M1: one `time.daily` rule per time, so the trigger engine needs no change). Save stores [rules], all of them.
 */
data class CompiledMacro(
    val taskId: String,
    val folderName: String,
    val taskJson: String,
    val flowJson: String,
    val rule: TriggerRuleSpec,
    val moreRules: List<TriggerRuleSpec> = emptyList(),
) {
    val rules: List<TriggerRuleSpec> get() = listOf(rule) + moreRules
}

sealed interface MacroResult {
    data class Ok(val compiled: CompiledMacro) : MacroResult
    data class Invalid(val problems: List<String>) : MacroResult
}

/** Turns a [Macro] into a dev-folder task (task.json + flow.json) and one trigger rule. Pure; tested against the real parsers. */
object MacroCompiler {

    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    private val TIME = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")
    const val ID_PREFIX = "app.autohost.macro."

    private val NAME = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
    private val TASK_ID = Regex("^[a-z][a-z0-9]*(\\.[a-z0-9][a-z0-9-]*)+$")

    /** The flow runtime reads these as the start of a path (env.x, run.args, secret.x), so they cannot be a macro's own names. */
    private val RESERVED = setOf("env", "config", "profile", "run", "secret")

    /** The longest a task started by a macro may be waited for: the host never waits longer than ten minutes. */
    const val MAX_WAIT_SECONDS = 600

    /**
     * The longest a macro may wait for a notification: an hour. The phone side waits in slices of a minute, so no single call
     * is that long, but the run's own time limit grows by the wait (see [taskJson]).
     */
    const val MAX_NOTIFICATION_WAIT_SECONDS = 3600

    /** A Wait step takes a tenth of a second to an hour (the flow command's own limit); a pause between steps up to a minute. */
    private const val MAX_WAIT_STEP_MS = 3_600_000L
    private const val MAX_PAUSE_MS = 60_000L

    /** The audio capability's own limits for one step (S06-08). */
    private const val MAX_SPEECH_CHARS = 4_000
    private const val MAX_VIBRATE_STEP_MS = 10_000L

    /** The task manifest allows 1 to 1440 minutes (schemas/task.schema.json). */
    private const val MAX_TIMEOUT_MINUTES = 1440

    /** How long an app that was just opened gets before a step that cannot look for anything first. */
    private const val OPEN_SETTLE_MS = 2_000L

    /** The rest between two tries of one step. */
    private const val RETRY_PAUSE_MS = 1_000L

    private fun openedFirst(macro: Macro): String? = if (macro.openFirst) MacroSteps.appToOpenFirst(macro.steps) else null

    /** True when the app opened first needs [OPEN_SETTLE_MS] because the first screen step acts blind. */
    private fun needsSettle(macro: Macro): Boolean =
        openedFirst(macro) != null &&
            macro.steps.firstOrNull { MacroSteps.packageOf(it) != null }?.let(MacroSteps::actsBlind) == true

    /** An element's name in the app: either the full resource id (com.example:id/send) or just its last part (send). */
    private val RESOURCE_ID = Regex("^([A-Za-z][A-Za-z0-9_.]*:id/)?[A-Za-z0-9_]+$")

    /** How far down a list "which one" may count; a longer list is better found by its words. */
    const val MAX_NTH = 50

    /** INT-M1: how long a swipe or a hold may take, and how long a plain tap is drawn, in milliseconds. */
    const val MIN_SWIPE_MS = 50
    const val MIN_HOLD_MS = 200
    const val MAX_GESTURE_MS = 10_000
    private const val TAP_MS = 60

    private fun onScreen(spot: Spot): Boolean = spot.onScreen

    /** A web address: http or https, then something without spaces. The phone opens no other kind (IntentPolicy.checkUrl). */
    private val WEB_ADDRESS = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)

    /** Whether [value] can be used as an element's name in the app: the full resource id or just its last part. */
    fun isElementId(value: String): Boolean = RESOURCE_ID.matches(value.trim())

    /**
     * The selector keys a step writes to look for [value] the way [find] says. The pick-from-screen code asks for exactly these
     * (and runs them through the flow parser and the selector engine), so a picked element and a typed one are found alike.
     */
    fun findKeys(value: String, find: FindOptions): JsonObject = buildJsonObject { putFind(value, find) }

    /** {name} or {name.more.parts}. A `$` right before it means the text is already a flow placeholder, which is left alone. */
    private val PLACEHOLDER = Regex("(?<![\$])\\{([A-Za-z_][A-Za-z0-9_]*)((?:\\.[A-Za-z0-9_]+)*)\\}")

    /** Turns {name} into the flow's own placeholder for names in [known]; every other piece of text stays as typed. */
    internal fun expand(text: String, known: Set<String>): String = PLACEHOLDER.replace(text) { m ->
        val root = m.groupValues[1]
        val rest = m.groupValues[2]
        when {
            root !in known -> m.value
            rest.isEmpty() -> "\${" + root + "}"
            else -> "\${env." + root + rest + "}"
        }
    }

    /** The {names} used in [text] that are not in [known], each once. */
    internal fun unknownNames(text: String, known: Set<String>): List<String> =
        PLACEHOLDER.findAll(text).map { it.groupValues[1] }.filter { it !in known }.distinct().toList()

    fun slug(name: String): String {
        val s = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return if (s.isEmpty() || !s[0].isLetterOrDigit()) "macro" else s.take(40).trim('-')
    }

    fun validate(macro: Macro): List<String> {
        val problems = ArrayList<String>()
        if (macro.name.isBlank()) problems += "Give the macro a name."
        val kind = WhenKinds.byId(macro.whenId)
        if (kind == null) problems += "Pick when it should run." else problems += validateWhen(kind, macro.whenValues)
        if (macro.steps.isEmpty()) problems += "Add at least one step."
        if (macro.onFail.any { it.tries !in 1..StepRows.MAX_TRIES }) problems += "A step can be tried 1 to ${StepRows.MAX_TRIES} times."
        if (macro.pauseSeconds.isNotBlank()) {
            val ms = MacroSteps.millisOf(macro.pauseSeconds)
            if (ms == null || ms > MAX_PAUSE_MS) problems += "The pause between steps is 0 to 60 seconds."
        }
        val known = LinkedHashSet<String>()
        macro.inputs.forEachIndexed { i, input ->
            val name = input.name.trim()
            val n = "Input ${i + 1}"
            if (checkName(n, "it", name, problems) && !known.add(name)) problems += "$n repeats the name $name."
        }
        macro.steps.forEachIndexed { i, step ->
            val n = "Step ${i + 1} (${step.label})"
            when (step) {
                is MacroStep.Notify -> {
                    if (step.title.isBlank()) problems += "$n needs a title."
                    checkText(n, step.title + " " + step.text, known, problems)
                }
                is MacroStep.OpenApp -> if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                is MacroStep.OpenLink -> {
                    val address = step.url.trim()
                    if (address.isEmpty()) {
                        problems += "$n needs the web address."
                    } else if (!address.startsWith("{") && !WEB_ADDRESS.matches(address)) {
                        // a leading {name} means the address comes from a value, which the phone checks when the step runs
                        problems += "$n: the web address must start with https:// or http:// and have no spaces."
                    }
                    checkText(n, step.url, known, problems)
                    // the app is optional: blank means "let the phone choose", but a named one must be a real app
                    if (step.pkg.isNotBlank() && !PACKAGE.matches(step.pkg)) problems += "$n needs an app from the list, or no app at all."
                }
                is MacroStep.Tap -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    checkFind(n, step, step.text, step.find, problems)
                    checkFindSeconds(n, step.findSeconds, problems)
                    if (step.backup?.let { !onScreen(it) } == true) problems += "$n: pick it from the screen again."
                }
                is MacroStep.WaitFor -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    checkFind(n, step, step.text, step.find, problems)
                    if (step.seconds !in 1..120) problems += "$n: wait between 1 and 120 seconds."
                }
                is MacroStep.TapSeen -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    checkSeen(n, step.text, known, problems)
                    if (step.nth !in 1..MAX_NTH) problems += "$n: which one must be from 1 to $MAX_NTH."
                    checkFindSeconds(n, step.seconds, problems)
                }
                is MacroStep.WaitSeen -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    checkSeen(n, step.text, known, problems)
                    if (step.seconds !in 1..120) problems += "$n: wait between 1 and 120 seconds."
                }
                is MacroStep.TapPicture -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    checkPicture(n, step.image, step.match, problems)
                    if (step.nth !in 1..MAX_NTH) problems += "$n: which one must be from 1 to $MAX_NTH."
                    checkFindSeconds(n, step.seconds, problems)
                }
                is MacroStep.WaitPicture -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    checkPicture(n, step.image, step.match, problems)
                    if (step.seconds !in 1..120) problems += "$n: wait between 1 and 120 seconds."
                }
                is MacroStep.WaitNotification -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    if (step.seconds !in 1..MAX_NOTIFICATION_WAIT_SECONDS) {
                        problems += "$n: wait between 1 and $MAX_NOTIFICATION_WAIT_SECONDS seconds."
                    }
                    checkText(n, step.words, known, problems)
                }
                is MacroStep.ReadText -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    checkFind(n, step, step.target, step.find, problems)
                    val into = step.into.trim()
                    if (checkName(n, "the saved text", into, problems)) {
                        if (into in known) {
                            problems += "$n saves its text as $into, which is already used."
                        } else {
                            known += into
                        }
                    }
                }
                is MacroStep.Ask -> {
                    if (step.title.isBlank() || step.message.isBlank()) problems += "$n needs a title and a message."
                    checkText(n, step.title + " " + step.message, known, problems)
                }
                is MacroStep.Log -> {
                    if (step.message.isBlank()) problems += "$n needs a message."
                    checkText(n, step.message, known, problems)
                }
                is MacroStep.TypeText -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    if (step.text.isEmpty()) problems += "$n needs the text to type."
                    checkText(n, step.text, known, problems)
                    // a blank field means "the field you just tapped", so there is nothing to find then
                    if (step.field.isNotBlank()) checkFind(n, step, step.field, step.find, problems)
                    checkFindSeconds(n, step.findSeconds, problems)
                }
                is MacroStep.Scroll -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    if (step.direction !in MacroSteps.DIRECTIONS) problems += "$n needs a direction."
                }
                is MacroStep.PressKey -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    if (step.key !in MacroSteps.KEYS) problems += "$n needs a key."
                }
                is MacroStep.PressEnter -> if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                is MacroStep.LongPress -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    checkFind(n, step, step.text, step.find, problems)
                    checkFindSeconds(n, step.findSeconds, problems)
                    if (step.backup?.let { !onScreen(it) } == true) problems += "$n: pick it from the screen again."
                }
                is MacroStep.ScrollTo -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    if (step.direction !in MacroSteps.DIRECTIONS) problems += "$n needs a direction."
                    checkFind(n, step, step.text, step.find, problems)
                }
                is MacroStep.ClearField -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    // a blank field means "the field you just tapped", so there is nothing to find then
                    if (step.field.isNotBlank()) checkFind(n, step, step.field, step.find, problems)
                    checkFindSeconds(n, step.findSeconds, problems)
                }
                is MacroStep.Wait -> {
                    val ms = MacroSteps.millisOf(step.seconds)
                    if (ms == null || ms !in 100..MAX_WAIT_STEP_MS) problems += "$n: wait between 0.1 and 3600 seconds."
                }
                is MacroStep.Check -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    checkFind(n, step, step.text, step.find, problems)
                }
                is MacroStep.HideKeyboard -> if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                // S06-04: waking and locking need nothing filled in. The host refuses to unlock for other starts (S06-03),
                // so say it now instead of letting the macro fail when it runs.
                is MacroStep.WakeScreen, is MacroStep.LockPhone -> Unit
                is MacroStep.UnlockPhone -> if (kind != null && !kind.source.startsWith("time.")) {
                    problems += "$n only works for a macro that runs at a time or after a delay. Change when it runs, or remove the step."
                }
                // INT-G1: the phone controls.
                is MacroStep.CopyToClipboard -> {
                    if (step.text.isEmpty()) problems += "$n needs the text to copy."
                    checkText(n, step.text, known, problems)
                }
                is MacroStep.ReadClipboard -> {
                    val into = step.into.trim()
                    if (checkName(n, "the saved text", into, problems)) {
                        if (into in known) {
                            problems += "$n saves the clipboard as $into, which is already used."
                        } else {
                            known += into
                        }
                    }
                }
                is MacroStep.SetVolume -> {
                    if (step.stream !in MacroSteps.STREAMS) problems += "$n needs a volume to set."
                    if (step.percent !in 0..100) problems += "$n: the volume must be between 0 and 100."
                }
                is MacroStep.SetRinger -> if (step.mode !in MacroSteps.RINGER_MODES) problems += "$n needs a mode."
                is MacroStep.Flashlight -> Unit
                is MacroStep.Speak -> {
                    if (step.text.isBlank()) problems += "$n needs the words to say."
                    if (step.text.length > MAX_SPEECH_CHARS) problems += "$n: keep the words to $MAX_SPEECH_CHARS characters or fewer."
                    checkText(n, step.text, known, problems)
                }
                is MacroStep.Vibrate -> {
                    val ms = MacroSteps.millisOf(step.seconds)
                    if (ms == null || ms !in 100..MAX_VIBRATE_STEP_MS) problems += "$n: vibrate for between 0.1 and 10 seconds."
                }
                is MacroStep.MediaKey -> if (step.key !in MacroSteps.MEDIA_KEYS) problems += "$n needs a button."
                // INT-M1: the gestures.
                is MacroStep.Swipe -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    if (!onScreen(step.from) || !onScreen(step.to)) {
                        problems += "$n: the points are from 0 to 100 (percent of the screen)."
                    } else if (step.from == step.to) {
                        problems += "$n needs two different points; to press one spot use Tap a spot on the screen."
                    }
                    if (step.millis !in MIN_SWIPE_MS..MAX_GESTURE_MS) {
                        problems += "$n: the swipe takes from $MIN_SWIPE_MS to $MAX_GESTURE_MS milliseconds."
                    }
                }
                is MacroStep.TapSpot -> {
                    if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                    if (!onScreen(step.at)) problems += "$n: the spot is from 0 to 100 (percent of the screen)."
                    if (step.how !in MacroSteps.TAP_KINDS) problems += "$n needs what to do there."
                    if (step.how == "hold" && step.holdMillis !in MIN_HOLD_MS..MAX_GESTURE_MS) {
                        problems += "$n: hold for $MIN_HOLD_MS to $MAX_GESTURE_MS milliseconds."
                    }
                }
                is MacroStep.ClearNotifications -> if (!PACKAGE.matches(step.pkg)) problems += "$n needs an app: choose one from the list."
                is MacroStep.RunTask -> {
                    if (!TASK_ID.matches(step.task.trim())) problems += "$n needs the task to run."
                    if (step.waitSeconds !in 1..MAX_WAIT_SECONDS) problems += "$n: wait between 1 and $MAX_WAIT_SECONDS seconds."
                    checkNamed(n, "an input", step.inputs, known, problems)
                    val into = step.into.trim()
                    if (into.isNotEmpty() && checkName(n, "the saved result", into, problems)) {
                        if (into in known) {
                            problems += "$n saves its result as $into, which is already used."
                        } else {
                            known += into
                        }
                    }
                }
                is MacroStep.Finish -> {
                    if (i != macro.steps.lastIndex) problems += "$n must be the last step."
                    if (step.code.isBlank()) problems += "$n needs a result word, for example DONE."
                    checkText(n, step.code, known, problems)
                    checkNamed(n, "a value", step.values, known, problems)
                }
            }
        }
        return problems
    }

    private fun checkName(n: String, what: String, name: String, problems: MutableList<String>): Boolean {
        if (!NAME.matches(name)) {
            problems += "$n: $what needs a name of letters, numbers and _ that starts with a letter."
            return false
        }
        if (name in RESERVED) {
            problems += "$n: $what needs another name, because $name is used by AutoHost itself."
            return false
        }
        return true
    }

    private fun checkText(n: String, text: String, known: Set<String>, problems: MutableList<String>) {
        val unknown = unknownNames(text, known)
        if (unknown.isEmpty()) return
        val list = unknown.joinToString(", ") { "{" + it + "}" }
        problems += "$n uses $list, which is not an input or a saved value at that point."
    }

    /** Words to look for on the screen need a letter or a digit: punctuation alone is never matched. */
    private fun checkSeen(n: String, text: String, known: Set<String>, problems: MutableList<String>) {
        if (text.none { it.isLetterOrDigit() }) problems += "$n needs the words to look for." else checkText(n, text, known, problems)
    }

    /** S10-04: a picture step carries its picture; the finder takes no bigger one than this. */
    private fun checkPicture(n: String, image: String, match: String, problems: MutableList<String>) {
        if (image.isBlank()) problems += "$n needs a picture: choose a screenshot and mark the button."
        if (image.length > VisionPolicy.MAX_NEEDLE_BYTES) problems += "$n: the picture is too big. Mark a smaller area."
        if (MacroSteps.PICTURE_MATCHES.none { it.first == match }) problems += "$n: choose how close the picture must be."
    }

    /** What a step looks for must be there, an element name must look like one, and "which one" must count something real. */
    // INT-M1g: 0 means "look once"; the upper limit is the longest wait a macro takes elsewhere.
    private fun checkFindSeconds(n: String, seconds: Int, problems: MutableList<String>) {
        if (seconds !in 0..MAX_WAIT_SECONDS) problems += "$n: look for it for 0 to $MAX_WAIT_SECONDS seconds."
    }

    private fun checkFind(n: String, step: MacroStep, value: String, find: FindOptions, problems: MutableList<String>) {
        val v = value.trim()
        if (v.isEmpty()) {
            problems += "$n needs ${FindLabels.missing(step, find.by)}."
        } else if (find.by == FindBy.ID && !RESOURCE_ID.matches(v)) {
            problems += "$n: the name in the app (id) looks like send_button or com.example.app:id/send_button."
        }
        if (find.nth !in 1..MAX_NTH) problems += "$n: \"which one\" must be a number from 1 to $MAX_NTH."
    }

    private fun checkNamed(n: String, what: String, items: List<NamedValue>, known: Set<String>, problems: MutableList<String>) {
        val seen = HashSet<String>()
        items.forEach { item ->
            val name = item.name.trim()
            if (checkName(n, what, name, problems) && !seen.add(name)) problems += "$n gives $what named $name twice."
            checkText(n, item.value, known, problems)
        }
    }

    private fun validateWhen(kind: WhenKind, values: Map<String, String>): List<String> {
        val out = ArrayList<String>()
        for (p in kind.params) {
            val v = values[p.key]?.trim().orEmpty()
            if (v.isEmpty()) {
                if (p.required) out += "${p.label} is required."
                continue
            }
            when (p.kind) {
                ParamKind.TIME -> if (!TIME.matches(TimeEntry.padded(v))) out += "${p.label} must look like 07:30."
                ParamKind.NUMBER -> if (v.toIntOrNull()?.let { it >= 1 } != true) out += "${p.label} must be a whole number of 1 or more."
                ParamKind.PACKAGE -> if (!PACKAGE.matches(v)) out += "${p.label}: choose an app from the list."
                ParamKind.TIMES -> out += timesProblems(p.label, v)
                ParamKind.DAYS -> {
                    val days = Weekdays.parse(v)
                    if (days.isEmpty() || days.any { it !in 1..7 }) out += "Pick at least one day."
                }
                ParamKind.PERCENT -> if (v.toIntOrNull()?.let { it in 1..100 } != true) {
                    out += "${p.label} must be a number from 1 to 100."
                }
                ParamKind.TEXT -> Unit
                ParamKind.REPEAT_MODE -> if (v != RepeatTimes.DAILY && v != RepeatTimes.NONSTOP) {
                    out += "Choose how it repeats."
                }
            }
        }
        if (kind.source == REPEAT_SOURCE && out.isEmpty()) {
            val every = repeatMinutes(values)
            if (every == 0L) out += "Say how often: hours, minutes or both."
            if (every > MAX_REPEAT_MINUTES) out += "Repeating can wait one week (168 hours) at most."
            if (every >= MINUTES_IN_A_DAY && values["mode"]?.trim() != RepeatTimes.NONSTOP) {
                out += "Starting again every day needs a gap under 24 hours. For longer gaps choose Keep counting."
            }
        }
        return out
    }

    private const val REPEAT_SOURCE = "time.interval"
    private const val MAX_REPEAT_MINUTES = 7L * 24 * 60
    private const val MINUTES_IN_A_DAY = 24L * 60

    private fun repeatMinutes(values: Map<String, String>): Long {
        fun number(key: String) = values[key]?.trim()?.toIntOrNull()?.toLong() ?: 0L
        return number("hours") * 60 + number("minutes")
    }

    /**
     * [nowMs] only makes the task id unique; the same new macro compiled twice at different times gets two ids. A macro
     * being changed passes [keepTaskId], so that it stays the same task instead of becoming a second one.
     */
    fun compile(macro: Macro, nowMs: Long, keepTaskId: String? = null): MacroResult {
        val problems = validate(macro)
        if (problems.isNotEmpty()) return MacroResult.Invalid(problems)
        val kind = WhenKinds.byId(macro.whenId)!!
        val folder = keepTaskId?.removePrefix(ID_PREFIX) ?: (slug(macro.name) + "-" + nowMs.toString(36).takeLast(4))
        val taskId = ID_PREFIX + folder
        val rules = rulesFor(kind, macro.whenValues)
        return MacroResult.Ok(
            CompiledMacro(
                taskId = taskId,
                folderName = "macro-$folder",
                taskJson = taskJson(taskId, macro).toString(),
                flowJson = flowJson(macro).toString(),
                rule = rules.first(),
                moreRules = rules.drop(1),
            ),
        )
    }

    /** The most times one macro can run at in a day: each one is a stored rule the phone keeps an alarm for. */
    const val MAX_TIMES = 12

    /** INT-M1: the times in a "Several times a day" box, in the order written; commas, semicolons and spaces all separate them. */
    fun times(text: String): List<String> =
        text.split(Regex("[,;\\s]+")).filter { it.isNotEmpty() }.map { TimeEntry.padded(it) }

    private fun timesProblems(label: String, text: String): List<String> {
        val all = times(text)
        return when {
            all.isEmpty() || all.any { !TIME.matches(it) } -> listOf("$label must look like 09:00, 18:00.")
            all.size > MAX_TIMES -> listOf("$label can hold at most $MAX_TIMES times.")
            all.size != all.toSet().size -> listOf("$label lists the same time twice.")
            else -> emptyList()
        }
    }

    /** One rule for a macro that starts one way; one `time.daily` rule per time for "Several times a day" (INT-M1). */
    private fun rulesFor(kind: WhenKind, values: Map<String, String>): List<TriggerRuleSpec> {
        // two boxes on the screen, one number in the rule
        if (kind.source == REPEAT_SOURCE) {
            val body = buildJsonObject {
                put("minutes", repeatMinutes(values).toInt())
                put("start", TimeEntry.padded(values["start"]?.trim().orEmpty()))
                put("mode", if (values["mode"]?.trim() == RepeatTimes.NONSTOP) RepeatTimes.NONSTOP else RepeatTimes.DAILY)
            }
            return listOf(ruleSpec(kind.source, body))
        }
        val many = kind.params.firstOrNull { it.kind == ParamKind.TIMES }
            ?: return listOf(ruleSpec(kind.source, params(kind, values)))
        return times(values[many.key].orEmpty()).map { t -> ruleSpec(kind.source, buildJsonObject { put("time", t) }) }
    }

    private fun ruleSpec(source: String, body: JsonObject) =
        TriggerRuleSpec(source, body, cooldownSeconds = 5, debounceMs = 0, busyPolicy = "drop")

    private fun params(kind: WhenKind, values: Map<String, String>): JsonObject = buildJsonObject {
        for (p in kind.params) {
            val v = values[p.key]?.trim().orEmpty()
            if (v.isEmpty()) continue
            when (p.kind) {
                ParamKind.NUMBER, ParamKind.PERCENT -> put(p.key, v.toInt())
                ParamKind.DAYS -> putJsonArray(p.key) { Weekdays.parse(v).distinct().sorted().forEach { add(JsonPrimitive(it)) } }
                ParamKind.TIME -> put(p.key, TimeEntry.padded(v))
                else -> put(p.key, v)
            }
        }
        kind.fixed.forEach { (key, value) -> put(key, value) }
    }

    /** The inputs go into the flow's own `env` block: that block is what a script or another macro is allowed to override. */
    private fun flowJson(macro: Macro): JsonObject = buildJsonObject {
        put("schema", 1)
        put("name", macro.name.trim())
        if (macro.inputs.isNotEmpty()) {
            putJsonObject("env") { macro.inputs.forEach { put(it.name.trim(), it.value) } }
        }
        val known = LinkedHashSet<String>()
        macro.inputs.forEach { known += it.name.trim() }
        putJsonArray("steps") {
            val between = pauseMs(macro)
            val first = openedFirst(macro)
            val openAt = openIndex(macro.steps)
            macro.steps.forEachIndexed { i, s ->
                if (between > 0 && pauseBefore(macro.steps, i)) add(waitStep(between))
                if (first != null && i == openAt) {
                    add(step(MacroStep.OpenApp(first), known))
                    if (needsSettle(macro)) add(waitStep(OPEN_SETTLE_MS))
                }
                add(withFailure(step(s, known), StepRows.onFailOf(macro, i)))
                if (s is MacroStep.RunTask && s.into.isNotBlank()) known += s.into.trim()
                if (s is MacroStep.ReadText) known += s.into.trim()
                if (s is MacroStep.ReadClipboard) known += s.into.trim()
            }
        }
    }

    // INT-M1i: the pause goes between two steps, except next to a Wait step, which sets its own time.
    private fun pauseBefore(steps: List<MacroStep>, i: Int): Boolean =
        i > 0 && steps[i] !is MacroStep.Wait && steps[i - 1] !is MacroStep.Wait

    private fun pauseMs(macro: Macro): Long = MacroSteps.millisOf(macro.pauseSeconds) ?: 0L

    /**
     * The compiled step with its failure setting. Carrying on marks the step `optional`. Several tries wrap it in `retry`, and
     * then the wrapper is what may be skipped: a skipped first try inside it would look like success and end the tries.
     */
    private fun withFailure(compiled: JsonElement, onFail: OnFail): JsonElement {
        if (onFail == OnFail()) return compiled
        val (command, body) = compiled.jsonObject.entries.single()
        val fields = body.jsonObject
        if (onFail.tries <= 1) {
            return buildJsonObject { put(command, JsonObject(fields + ("optional" to JsonPrimitive(true)))) }
        }
        val skip = onFail.carryOn || fields["optional"] == JsonPrimitive(true)
        return buildJsonObject {
            putJsonObject("retry") {
                put("times", onFail.tries - 1)
                put("backoff_ms", RETRY_PAUSE_MS)
                put("anyFailure", true)
                putJsonArray("steps") { add(buildJsonObject { put(command, JsonObject(fields - "optional")) }) }
                if (skip) put("optional", true)
            }
        }
    }

    /** How long one try of [step] can wait inside a broker call, in seconds (notification waits are counted apart). */
    private fun waitOf(step: MacroStep): Int = when (step) {
        is MacroStep.Tap -> step.findSeconds
        is MacroStep.LongPress -> step.findSeconds
        is MacroStep.TypeText -> step.findSeconds
        is MacroStep.ClearField -> step.findSeconds
        is MacroStep.WaitFor -> step.seconds
        is MacroStep.TapSeen -> step.seconds
        is MacroStep.WaitSeen -> step.seconds
        is MacroStep.TapPicture -> step.seconds
        is MacroStep.WaitPicture -> step.seconds
        is MacroStep.RunTask -> step.waitSeconds
        else -> 0
    }

    // S06-04: an app cannot be brought up over the lock, so "open the app first" comes after the last step that wakes or
    // unlocks the phone before anything touches the screen.
    private fun openIndex(steps: List<MacroStep>): Int {
        val screenStep = steps.indexOfFirst { MacroSteps.appToOpenFirst(listOf(it)) != null }
        return steps.take(screenStep.coerceAtLeast(0))
            .indexOfLast { it is MacroStep.WakeScreen || it is MacroStep.UnlockPhone } + 1
    }

    private fun waitStep(ms: Long): JsonObject = buildJsonObject { putJsonObject("wait") { put("duration", ms) } }

    private fun selector(text: String): JsonArray = JsonArray(listOf(JsonPrimitive(text.trim())))

    /**
     * Adds the selector keys that find one element: its words (`text`), its description (`desc`) or its name in the app (`id`).
     * [FindOptions.part] widens words and description to "contains"; an id may be the full resource id (com.example:id/send_button)
     * or just its short name (send_button), which the selector engine matches against the end of the full one
     * (core/model SelectorEngine.matchesId). [FindOptions.nth] picks the 1st, 2nd, ... match through the selector's own
     * 0-based `index`; [alwaysIndex] adds it even for the first, for steps that need exactly one element.
     */
    // INT-M1h: "the box you just tapped" is the text box holding the cursor. Search boxes often report
    // AutoCompleteTextView rather than EditText, so both count.
    private fun JsonObjectBuilder.putFocusedField() {
        putJsonObject("class") {
            put("value", "(EditText|AutoCompleteTextView)$")
            put("mode", "regex")
        }
        put("focused", true)
    }

    private fun JsonObjectBuilder.putFind(value: String, find: FindOptions, alwaysIndex: Boolean = false) {
        val v = value.trim()
        when (find.by) {
            FindBy.WORDS -> putMatch("text", v, find.part)
            FindBy.DESCRIPTION -> putMatch("desc", v, find.part)
            FindBy.ID -> put("id", selector(v))
        }
        if (find.nth > 1 || alwaysIndex) put("index", find.nth - 1)
    }

    private fun JsonObjectBuilder.putMatch(key: String, v: String, part: Boolean) {
        if (part) putJsonObject(key) { put("value", v); put("mode", "contains") } else put(key, selector(v))
    }

    /** Where to tap when the element never shows up; needs the same coordinate right as a spot step. */
    private fun JsonObjectBuilder.putBackup(spot: Spot?) {
        if (spot == null) return
        putJsonObject("orAt") { put("x", spot.xShare); put("y", spot.yShare) }
    }

    private fun swipe(from: Spot, to: Spot, millis: Int): JsonObject = buildJsonObject {
        putJsonObject("swipe") {
            put("x1", from.xShare)
            put("y1", from.yShare)
            put("x2", to.xShare)
            put("y2", to.yShare)
            put("duration", millis)
        }
    }

    private fun step(s: MacroStep, known: Set<String>): JsonElement = when (s) {
        is MacroStep.Notify -> buildJsonObject {
            putJsonObject("notify") { put("title", expand(s.title.trim(), known)); put("text", expand(s.text.trim(), known)) }
        }
        is MacroStep.OpenApp -> buildJsonObject { putJsonObject("launchApp") { put("package", s.pkg.trim()) } }
        // INT-N4b. The runtime sends the address through device.intent (INT-N4a); with an app named it asks that app to show it.
        is MacroStep.OpenLink -> buildJsonObject {
            putJsonObject("openLink") {
                put("url", expand(s.url.trim(), known))
                if (s.pkg.isNotBlank()) put("package", s.pkg.trim())
            }
        }
        is MacroStep.Tap -> buildJsonObject {
            putJsonObject("tapOn") {
                putFind(s.text, s.find)
                put("waitToSettle", true)
                put("timeout", s.findSeconds) // INT-M1g: how long the phone looks for it
                if (s.optional) put("optional", true)
                if (s.usesBackup) putBackup(s.backup)
            }
        }
        is MacroStep.WaitFor -> buildJsonObject {
            putJsonObject("waitUntil") {
                putJsonObject(if (s.gone) "notVisible" else "visible") { putFind(s.text, s.find) }
                put("timeout", s.seconds)
                if (s.optional) put("optional", true)
            }
        }
        is MacroStep.TapSeen -> buildJsonObject {
            putJsonObject("tapSeen") {
                put("text", expand(s.text.trim(), known))
                if (s.part) put("part", true)
                if (s.nth > 1) put("nth", s.nth)
                put("timeout", s.seconds)
                if (s.optional) put("optional", true)
            }
        }
        is MacroStep.WaitSeen -> buildJsonObject {
            putJsonObject("waitSeen") {
                put("text", expand(s.text.trim(), known))
                if (s.part) put("part", true)
                put("timeout", s.seconds)
                if (s.optional) put("optional", true)
            }
        }
        // S10-04: the picture goes into the flow as it is; nothing in it is a saved value.
        is MacroStep.TapPicture -> buildJsonObject {
            putJsonObject("tapPicture") {
                put("image", s.image)
                if (s.match != "close") put("match", s.match)
                if (s.nth > 1) put("nth", s.nth)
                put("timeout", s.seconds)
                if (s.optional) put("optional", true)
            }
        }
        is MacroStep.WaitPicture -> buildJsonObject {
            putJsonObject("waitPicture") {
                put("image", s.image)
                if (s.match != "close") put("match", s.match)
                put("timeout", s.seconds)
                if (s.optional) put("optional", true)
            }
        }
        // INT-N6c. A signal only: there is no `into`, so nothing a notification says reaches the macro's values. The runtime
        // waits for a notification newer than any the app already showed (ADR-104), so the step goes right after what causes it.
        is MacroStep.WaitNotification -> buildJsonObject {
            putJsonObject("waitForNotification") {
                put("package", s.pkg.trim())
                if (s.words.isNotBlank()) put("contains", expand(s.words.trim(), known))
                put("timeout", s.seconds)
            }
        }
        // copyTextFrom needs exactly one element, so the index is always written: the first match unless told otherwise.
        is MacroStep.Wait -> waitStep(requireNotNull(MacroSteps.millisOf(s.seconds))) // checked by validate
        is MacroStep.ReadText -> buildJsonObject {
            putJsonObject("copyTextFrom") {
                putFind(s.target, s.find, alwaysIndex = true)
                put("into", s.into.trim())
            }
        }
        is MacroStep.Ask -> buildJsonObject {
            putJsonObject("ask") {
                put("title", expand(s.title.trim(), known))
                put("message", expand(s.message.trim(), known))
                put("kind", "confirm")
            }
        }
        is MacroStep.Log -> buildJsonObject { putJsonObject("log") { put("message", expand(s.message.trim(), known)) } }
        // A blank field means "the field you just tapped": the focused editable one. A named field is found by its label.
        is MacroStep.TypeText -> buildJsonObject {
            putJsonObject("inputText") {
                putJsonObject("into") {
                    if (s.field.isBlank()) {
                        putFocusedField()
                    } else {
                        putFind(s.field, s.find)
                    }
                }
                put("text", expand(s.text, known))
                put("timeout", s.findSeconds)
            }
        }
        is MacroStep.Scroll -> buildJsonObject { putJsonObject("scroll") { put("direction", s.direction) } }
        is MacroStep.PressKey -> buildJsonObject { putJsonObject("pressKey") { put("key", s.key) } }
        is MacroStep.PressEnter -> buildJsonObject { putJsonObject("pressKey") { put("key", "enter") } }
        // INT-N3b. The phone side runs these through the accessibility nodes: long_click, scroll_until (its own swipes need no
        // allow_coordinates), set_text with an empty text, a look at the screen for assertVisible / assertNotVisible, and
        // hide_keyboard (the Back key, only while the keyboard shows).
        is MacroStep.LongPress -> buildJsonObject {
            putJsonObject("longPressOn") {
                putFind(s.text, s.find)
                put("waitToSettle", true)
                put("timeout", s.findSeconds)
                if (s.optional) put("optional", true)
                if (s.usesBackup) putBackup(s.backup)
            }
        }
        is MacroStep.ScrollTo -> buildJsonObject {
            putJsonObject("scrollUntilVisible") {
                putFind(s.text, s.find)
                put("direction", s.direction)
                if (s.optional) put("optional", true)
            }
        }
        // A blank field means "the field you just tapped", the same as for typing.
        is MacroStep.ClearField -> buildJsonObject {
            putJsonObject("eraseText") {
                putJsonObject("into") {
                    if (s.field.isBlank()) {
                        putFocusedField()
                    } else {
                        putFind(s.field, s.find)
                    }
                }
                put("timeout", s.findSeconds)
            }
        }
        is MacroStep.Check -> buildJsonObject {
            putJsonObject(if (s.absent) "assertNotVisible" else "assertVisible") { putFind(s.text, s.find) }
        }
        is MacroStep.HideKeyboard -> buildJsonObject { putJsonObject("hideKeyboard") { } }
        is MacroStep.WakeScreen -> buildJsonObject { putJsonObject("wakeScreen") { } }
        is MacroStep.UnlockPhone -> buildJsonObject { putJsonObject("unlockScreen") { put("lockAgain", s.lockAgain) } }
        is MacroStep.LockPhone -> buildJsonObject { putJsonObject("lockScreen") { } }
        // INT-G1. setClipboard writes through the system clipboard (it always works); getClipboard reads through the AutoHost
        // keyboard, the one reader Android allows while another app is in front. The volume is a percentage of the stream's range.
        is MacroStep.CopyToClipboard -> buildJsonObject { putJsonObject("setClipboard") { put("text", expand(s.text, known)) } }
        is MacroStep.ReadClipboard -> buildJsonObject { putJsonObject("getClipboard") { put("into", s.into.trim()) } }
        is MacroStep.SetVolume -> buildJsonObject { putJsonObject("setVolume") { put("stream", s.stream); put("percent", s.percent) } }
        is MacroStep.SetRinger -> buildJsonObject { putJsonObject("setRinger") { put("mode", s.mode) } }
        is MacroStep.Flashlight -> buildJsonObject { putJsonObject("flashlight") { put("on", s.on) } }
        is MacroStep.MediaKey -> buildJsonObject { putJsonObject("mediaKey") { put("key", s.key) } }
        is MacroStep.Speak -> buildJsonObject { putJsonObject("speak") { put("text", expand(s.text, known)) } }
        is MacroStep.Vibrate -> buildJsonObject {
            putJsonObject("vibrate") { put("ms", requireNotNull(MacroSteps.millisOf(s.seconds))) } // checked by validate
        }
        is MacroStep.ClearNotifications -> buildJsonObject { putJsonObject("clearNotifications") { put("package", s.pkg.trim()) } }
        // INT-M1. The points are written as shares of the screen, so the macro lands on the same place on any phone and after
        // the phone is turned. A spot is a swipe from a point to itself; a double tap is two of them, one after the other.
        is MacroStep.Swipe -> swipe(s.from, s.to, s.millis)
        is MacroStep.TapSpot -> when (s.how) {
            "hold" -> swipe(s.at, s.at, s.holdMillis)
            "double" -> buildJsonObject {
                putJsonObject("repeat") {
                    put("times", 2)
                    putJsonArray("steps") { add(swipe(s.at, s.at, TAP_MS)) }
                }
            }
            else -> swipe(s.at, s.at, TAP_MS)
        }
        is MacroStep.RunTask -> buildJsonObject {
            putJsonObject("runTask") {
                put("task", s.task.trim())
                if (s.inputs.isNotEmpty()) {
                    putJsonObject("args") { s.inputs.forEach { put(it.name.trim(), expand(it.value, known)) } }
                }
                if (s.into.isNotBlank()) put("into", s.into.trim())
                put("timeout", s.waitSeconds)
            }
        }
        // setResult only records the answer; validate() makes it the last step so "finish" means what it says.
        is MacroStep.Finish -> buildJsonObject {
            putJsonObject("setResult") {
                put("code", expand(s.code.trim(), known))
                if (s.values.isNotEmpty()) {
                    putJsonObject("data") { s.values.forEach { put(it.name.trim(), expand(it.value, known)) } }
                }
            }
        }
    }

    /** Capabilities the steps need, each scoped to exactly the packages the steps name (nothing broader). */
    private fun taskJson(taskId: String, macro: Macro): JsonObject {
        val launch = linkedSetOf<String>()
        val ui = linkedSetOf<String>()
        val see = linkedSetOf<String>() // apps a step only reads (no tapping), so those need no act grant
        val pictured = linkedSetOf<String>() // apps a step only reads as a picture, so those need no grant to see their elements
        var readsPicture = false // S09-08: the words steps read the screen as a picture (vision.read)
        val links = linkedSetOf<String>() // apps a web link is aimed at: the intent grant lists them (IntentPolicy.checkActivity)
        var openLink = false
        val tasks = linkedSetOf<String>()
        var notify = false
        var ask = false
        var waitTotal = 0
        val watched = linkedSetOf<String>() // apps a step waits for a notification from: the notifications grant lists them
        var notificationWait = 0
        var clipboardWrite = false // INT-G1: the phone controls, each a capability of its own with nothing to scope
        var clipboardRead = false
        var audio = false
        var screenControl = false // S06-04: wake and lock
        var unlock = false
        // The phone side refuses swipe gestures without allow_coordinates and every key except Back without allow_global
        // (CallContext.scopeFlag reads an absent flag as false for a grant that lists packages), and the flow runtime
        // scrolls with swipes. Without these flags a Scroll or a Home/Enter step failed on a phone. Asked for only when used.
        var coordinates = false
        var systemKeys = false
        var restMs = 0L // INT-M1i: Wait steps and pauses make no broker call, so they count in both limits too
        macro.steps.forEach {
            when (it) {
                is MacroStep.Wait -> restMs += MacroSteps.millisOf(it.seconds) ?: 0L
                is MacroStep.Notify -> notify = true
                is MacroStep.OpenApp -> launch += it.pkg.trim()
                is MacroStep.OpenLink -> {
                    openLink = true
                    if (it.pkg.isNotBlank()) links += it.pkg.trim()
                }
                is MacroStep.Tap -> {
                    ui += it.pkg.trim()
                    waitTotal += it.findSeconds
                    if (it.usesBackup) coordinates = true
                }
                is MacroStep.WaitFor -> {
                    ui += it.pkg.trim()
                    waitTotal += it.seconds
                }
                is MacroStep.WaitNotification -> {
                    watched += it.pkg.trim()
                    notificationWait += it.seconds
                }
                is MacroStep.TapSeen -> {
                    ui += it.pkg.trim()
                    coordinates = true // the place the words were read is tapped by its position
                    waitTotal += it.seconds
                    readsPicture = true
                }
                is MacroStep.WaitSeen -> {
                    pictured += it.pkg.trim()
                    waitTotal += it.seconds
                    readsPicture = true
                }
                is MacroStep.TapPicture -> {
                    ui += it.pkg.trim()
                    coordinates = true // the place the picture was found is tapped by its position
                    waitTotal += it.seconds
                    readsPicture = true
                }
                is MacroStep.WaitPicture -> {
                    pictured += it.pkg.trim()
                    waitTotal += it.seconds
                    readsPicture = true
                }
                is MacroStep.ReadText -> see += it.pkg.trim()
                is MacroStep.CopyToClipboard -> clipboardWrite = true
                is MacroStep.ReadClipboard -> clipboardRead = true
                is MacroStep.SetVolume, is MacroStep.SetRinger, is MacroStep.Flashlight, is MacroStep.MediaKey -> audio = true
                is MacroStep.Speak, is MacroStep.Vibrate -> audio = true
                is MacroStep.ClearNotifications -> watched += it.pkg.trim() // the notifications grant lists the apps it may see
                is MacroStep.Swipe -> {
                    ui += it.pkg.trim()
                    coordinates = true
                }
                is MacroStep.TapSpot -> {
                    ui += it.pkg.trim()
                    coordinates = true
                }
                is MacroStep.Ask -> ask = true
                is MacroStep.Log -> Unit
                is MacroStep.TypeText -> {
                    ui += it.pkg.trim()
                    waitTotal += it.findSeconds
                }
                is MacroStep.LongPress -> {
                    ui += it.pkg.trim()
                    waitTotal += it.findSeconds
                    if (it.usesBackup) coordinates = true
                }
                is MacroStep.ScrollTo -> ui += it.pkg.trim()
                is MacroStep.ClearField -> {
                    ui += it.pkg.trim()
                    waitTotal += it.findSeconds
                }
                is MacroStep.HideKeyboard -> ui += it.pkg.trim()
                is MacroStep.Check -> see += it.pkg.trim() // only looks, so it asks for no right to tap
                is MacroStep.Scroll -> {
                    ui += it.pkg.trim()
                    coordinates = true
                }
                is MacroStep.PressKey -> {
                    ui += it.pkg.trim()
                    if (it.key != "back") systemKeys = true
                }
                is MacroStep.PressEnter -> {
                    ui += it.pkg.trim()
                    systemKeys = true
                }
                is MacroStep.RunTask -> {
                    tasks += it.task.trim()
                    waitTotal += it.waitSeconds
                }
                is MacroStep.Finish -> Unit
                is MacroStep.WakeScreen, is MacroStep.LockPhone -> screenControl = true
                is MacroStep.UnlockPhone -> unlock = true
            }
        }
        // every extra try waits again, after the pause between tries
        macro.steps.forEachIndexed { i, s ->
            val extra = StepRows.onFailOf(macro, i).tries - 1
            if (extra > 0) {
                val pause = (RETRY_PAUSE_MS / 1000).toInt()
                if (s is MacroStep.WaitNotification) {
                    notificationWait += extra * (s.seconds + pause)
                } else {
                    waitTotal += extra * (waitOf(s) + pause)
                }
            }
        }
        openedFirst(macro)?.let { launch += it.trim() }
        if (needsSettle(macro)) restMs += OPEN_SETTLE_MS
        restMs += pauseMs(macro) * macro.steps.indices.count { pauseBefore(macro.steps, it) }
        waitTotal += ((restMs + 999) / 1000).toInt()
        fun packages(set: Set<String>): JsonObject = buildJsonObject { putJsonArray("packages") { set.forEach { add(JsonPrimitive(it)) } } }
        fun actScope(set: Set<String>): JsonObject = buildJsonObject {
            putJsonArray("packages") { set.forEach { add(JsonPrimitive(it)) } }
            if (coordinates) put("allow_coordinates", true)
            if (systemKeys) put("allow_global", true)
        }
        val usesUi = ui.isNotEmpty()
        val usesScreen = usesUi || see.isNotEmpty() || pictured.isNotEmpty()
        // Running a task, waiting for text and looking for an element each wait inside one broker call, and the idle
        // watchdog counts calls, so the limits grow by those waits.
        // A notification wait is made of calls of at most a minute each, so only the run's total time limit grows by it.
        val timeoutMinutes = (5 + (waitTotal + notificationWait + 59) / 60).coerceAtMost(MAX_TIMEOUT_MINUTES)
        val idleSeconds = 120 + waitTotal
        return buildJsonObject {
            put("schema", 1)
            put("id", taskId)
            put("name", macro.name.trim())
            put("version", "1.0.0")
            put("description", "Quick macro")
            put("host_api", ">=1 <2")
            putJsonObject("runtime") { put("type", "flow"); put("entry", "flow.json") }
            putJsonObject("needs") {
                putJsonArray("capabilities") {
                    if (launch.isNotEmpty()) add(buildJsonObject { put("id", "device.app.launch"); put("scope", packages(launch)) })
                    // A link with no app needs no scope (the phone opens any http or https address); a link aimed at an app needs it listed.
                    if (openLink) add(buildJsonObject { put("id", "device.intent"); put("scope", if (links.isEmpty()) buildJsonObject { } else packages(links)) })
                    if ((ui + see).isNotEmpty()) add(buildJsonObject { put("id", "device.ui.observe"); put("scope", packages(ui + see)) })
                    if (usesUi) add(buildJsonObject { put("id", "device.ui.act"); put("scope", actScope(ui)) })
                    if (readsPicture) add(buildJsonObject { put("id", "vision.read"); put("scope", buildJsonObject { }) })
                    // INT-N6c: a notification wait looks only at the apps it names, and only to know that one arrived.
                    if (watched.isNotEmpty()) add(buildJsonObject { put("id", "device.notifications"); put("scope", packages(watched)) })
                    if (notify) add(buildJsonObject { put("id", "notify.post"); put("scope", buildJsonObject { }) })
                    if (ask) add(buildJsonObject { put("id", "ui.prompt"); put("scope", buildJsonObject { }) })
                    if (tasks.isNotEmpty()) {
                        add(
                            buildJsonObject {
                                put("id", "tasks.run")
                                put("scope", buildJsonObject { putJsonArray("tasks") { tasks.forEach { add(JsonPrimitive(it)) } } })
                            },
                        )
                    }
                    // INT-G1: the clipboard is written through the system clipboard and read through the AutoHost keyboard.
                    if (clipboardWrite) add(buildJsonObject { put("id", "device.clipboard"); put("scope", buildJsonObject { }) })
                    if (clipboardRead) add(buildJsonObject { put("id", "device.ime"); put("scope", buildJsonObject { }) })
                    if (audio) add(buildJsonObject { put("id", "device.audio"); put("scope", buildJsonObject { }) })
                    if (screenControl) add(buildJsonObject { put("id", "device.screen.control"); put("scope", buildJsonObject { }) })
                    if (unlock) add(buildJsonObject { put("id", "device.unlock"); put("scope", buildJsonObject { }) })
                }
                putJsonArray("optional") { }
                putJsonArray("apps") { (launch + ui + see + pictured + links + watched).forEach { add(buildJsonObject { put("package", it) }) } }
            }
            putJsonObject("triggers") {
                put("manual", true)
                putJsonObject("schedule") { put("allowed", false) }
                putJsonArray("events") { }
            }
            putJsonObject("execution") {
                put("ui_exclusive", usesScreen)
                put("needs_unlocked_screen", usesScreen || launch.isNotEmpty() || openLink)
                put("pausable", true)
                put("timeout_minutes", timeoutMinutes)
                put("idle_timeout_seconds", idleSeconds)
                put("max_attempts", 1)
            }
            putJsonObject("ui") { put("mode", "auto") }
        }
    }
}
