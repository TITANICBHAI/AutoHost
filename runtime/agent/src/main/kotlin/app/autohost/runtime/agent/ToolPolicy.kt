package app.autohost.runtime.agent

// Adapted from closepaw tool/PolicyEngine.kt (Apache-2.0, Copyright 2026 ClosePaw Authors).
// Changes: the approval MODES collapse into ADR-091 (7)'s Stage-A rule — the model is untrusted,
// so (spec-risk floor, sensitivity, action kind, label hints) → allow / ask / deny with no user
// mode dial; the session allow-list is package-scoped and only ever skips the SENSITIVITY ask
// (never a label-hint ask, never a deny); the effective tier is the stricter of the current and
// the destination app (upstream's rule, kept); scope and BLOCKED deny before anything asks
// (docs/REUSE_MATRIX.md RM-B2, P13-11).

import kotlinx.serialization.json.JsonObject

/**
 * P13-11 (AGENT_RUNTIME §6 policy column, §10): the tool policy. The canonical order:
 *
 *  1. malformed arguments (the validator failed) → Deny — fail closed
 *  2. host tools (finish/todo_write/wait/task_status) and ask_user → Allow
 *  2b. `run_task` (INT-E1): a blocked app on screen denies; otherwise EVERY start asks (the task acts on its own,
 *      with its own permissions) unless the person chose "Allow for this run" for that ONE task. The list is a
 *      separate subject (`task:<id>`): it never loosens a click ask, and an app's entry never skips a task ask.
 *  2c. `ui_screenshot` (INT-V2): denied unless the person allowed screenshots for this request. Then it works only while
 *      one of the run's apps is in front (never a blocked app, never the launcher) and asks before the FIRST picture of
 *      each app: "Allow for this run" is a subject of its own (`picture:<package>`) that never skips any other ask
 *  3. non-act tools (observe/query/launch): a BLOCKED destination denies; otherwise Allow
 *     (the observation floor already filtered reads; `app_launch` allows for `p ∈ P` per §6)
 *  4. `ui_press` allows `back` only (the escape rule — the agent must not be trapped)
 *  4b. `ui_system_key` (INT-AK1): denied unless the person allowed system keys for this request; Home and Recents then
 *      allow (escapes, like Back), Enter works only inside one of the run's apps and asks in an unknown app
 *  5. an id-resolved target outside the run's packages P → Deny CAPABILITY_NOT_GRANTED
 *  6. effective sensitivity = stricter of (foreground, target) — BLOCKED → Deny
 *     OBSERVATION_BLOCKED
 *  7. `set_text` on a password field → Deny PASSWORD_FIELD (the agent never types secrets)
 *  8. label hints on the click family → Ask even in NORMAL apps — BEST-EFFORT and NEVER the
 *     security boundary (scope, grants, BLOCKED apps and supervised completion are)
 *  9. the session allow-list ("Allow for this run") skips ONLY the sensitivity ask
 * 10. click family (ui_click/ui_long_click/ui_set_text): CAUTIOUS → Ask, NORMAL → Allow;
 *     the other act tools (scroll/hide_keyboard/press) allow (§6's policy column)
 *
 * The spec `risk` is a floor, not a verdict: every click is `low` in the spec whatever it
 * clicks, so the floor alone never allows more than the table above.
 */
object ToolPolicy {

    /** The tool that starts one of the person's saved tasks (INT-E1). */
    const val RUN_TASK = "run_task"

    /** INT-E3c: the host tool that waits for a saved task `run_task` left running (answered by the pipeline, never the broker). */
    const val TASK_STATUS = "task_status"

    /** INT-E3c: the tools that only make sense with saved tasks; a run with none allowed is not shown them. */
    val TASK_TOOLS: Set<String> = setOf(RUN_TASK, TASK_STATUS)

    /** S09-19: the tool that opens an app. */
    const val APP_LAUNCH = "app_launch"

    /** S09-19: the host tool that looks an app up by its name. Only a run that may choose its own apps is shown it. */
    const val FIND_APP = "find_app"

    /** INT-AK1: the tool that presses Home, Recents or Enter. Only a request the person allowed system keys for is shown it, or may use it. */
    const val SYSTEM_KEY = "ui_system_key"

    /** INT-AK1: the tools a run that was not allowed system keys is not shown. */
    val SYSTEM_KEY_TOOLS: Set<String> = setOf(SYSTEM_KEY)

    /**
     * INT-V2 (ADR-106): the tool that takes a picture of the screen for a model that can look at pictures. Only a request the
     * person allowed screenshots for is shown it, or may use it.
     */
    const val SCREENSHOT = "ui_screenshot"

    /** INT-V2: the tools a run that was not allowed screenshots is not shown. */
    val SCREENSHOT_TOOLS: Set<String> = setOf(SCREENSHOT)

    /**
     * The session allow-list entry for one saved task. A package name never contains a colon, so a task entry
     * and an app entry can never be the same string.
     */
    fun taskSubject(id: String): String = "task:$id"

    /**
     * INT-V2: the session allow-list entry for the pictures of ONE app. It holds a colon, so it can never equal a package
     * name, and it differs from a task entry: an app's click entry, a task entry and a picture entry never skip one another.
     */
    fun pictureSubject(pkg: String): String = "picture:$pkg"

    /** Everything the policy needs about one resolved call. */
    data class Input(
        val tool: ToolCatalog.Tool,
        val args: JsonObject?,           // null = the call was malformed (denied before anything else)
        val targetPkg: String?,          // id-resolved target or the explicit package arg; null for selector-only/none
        val foregroundPkg: String?,
        val nodeLabel: String?,          // the target node's label (hints; truncated in ask text)
        val nodeIsPassword: Boolean,
        val sessionAllowed: Set<String>, // "Allow for this run" subjects — transient, never persisted
    )

    data class Context(
        val packages: Set<String>,       // the run's granted packages P
        val sensitivity: AppSensitivity,
        val systemKeys: Boolean = false, // INT-AK1: the person allowed Home / Recents / Enter for this request (default off)
        val screenshots: Boolean = false, // INT-V2: the person allowed pictures of the screen for this request (default off)
        /** S09-19: the person picked no apps, so opening one asks them first (unless they trust that app). */
        val askToOpen: Boolean = false,
    )

    sealed interface Decision {
        data object Allow : Decision

        /** Approval required — the reason is shown to the user (labels truncated to 40 chars). */
        data class Ask(val reason: String) : Decision

        /** [code] is a brokerError code; [reason] a reasonCode (null when none fits). */
        data class Deny(val code: String, val reason: String?, val message: String) : Decision
    }

    fun check(input: Input, context: Context): Decision {
        if (input.args == null) {
            return Decision.Deny("INVALID_ARGS", null, "the call had no parseable arguments")
        }
        // 2. host tools and ask_user
        if (input.tool.capability == null || input.tool.name == "ask_user") return Decision.Allow
        // 2b. a saved task: the id was already checked against the person's list (validator + the broker's grant)
        if (input.tool.name == RUN_TASK) {
            val id = input.args.str("task")
                ?: return Decision.Deny("INVALID_ARGS", null, "run_task needs the id of a saved task")
            if (input.foregroundPkg != null && context.sensitivity.isBlocked(input.foregroundPkg)) {
                return Decision.Deny(
                    "PERMISSION_DENIED", "OBSERVATION_BLOCKED",
                    "a blocked app is on screen — no saved task starts while it is",
                )
            }
            if (taskSubject(id) in input.sessionAllowed) return Decision.Allow
            return Decision.Ask("start the saved task \"${clip(input.nodeLabel ?: id)}\"")
        }
        // 2c. INT-V2: a picture of the screen
        if (input.tool.name == SCREENSHOT) return checkScreenshot(input, context)

        val destinationBlocked = input.targetPkg != null && context.sensitivity.isBlocked(input.targetPkg)
        // 3. non-act tools: reads are already floor-filtered; launch/query deny BLOCKED destinations
        if (input.tool.permission != "device.ui.act") {
            if (destinationBlocked) {
                return Decision.Deny(
                    "PERMISSION_DENIED", "OBSERVATION_BLOCKED",
                    "'${input.targetPkg}' is on the blocked list",
                )
            }
            // 3b. S09-19: this replaces picking apps beforehand. Once per app when the person says "Allow for this run",
            // which also covers that app's ordinary taps (the label hints below still ask)
            val opening = input.targetPkg
            if (context.askToOpen && input.tool.name == APP_LAUNCH && opening != null &&
                opening !in input.sessionAllowed && context.sensitivity.classify(opening) != AppTier.NORMAL
            ) {
                return Decision.Ask("open \"${clip(input.nodeLabel ?: opening)}\"")
            }
            return Decision.Allow
        }
        // 4. escape: back only (the catalog enum already restricts the key; defense in depth)
        if (input.tool.name == "ui_press") {
            val key = input.args.str("key")
            if (key != "back") {
                return Decision.Deny("INVALID_ARGS", null, "only key=back is allowed in Stage A")
            }
            return Decision.Allow
        }
        // 4b. INT-AK1: the system keys
        if (input.tool.name == SYSTEM_KEY) return checkSystemKey(input, context)
        // 5. the target must be inside the run's packages (the id-carrying defence in §5.2 (4))
        if (input.targetPkg != null && input.targetPkg !in context.packages) {
            return Decision.Deny(
                "PERMISSION_DENIED", "CAPABILITY_NOT_GRANTED",
                "the target app '${input.targetPkg}' is outside this run's packages",
            )
        }
        // 6. the stricter of current vs destination wins (the upstream rule)
        val effectiveTier = stricterOf(input.foregroundPkg, input.targetPkg, context.sensitivity)
        if (effectiveTier == AppTier.BLOCKED) {
            return Decision.Deny(
                "PERMISSION_DENIED", "OBSERVATION_BLOCKED",
                "the blocked app is on screen",
            )
        }
        // 7. never type into a password field
        if (input.tool.name == "ui_set_text" && input.nodeIsPassword) {
            return Decision.Deny(
                "TEXT_INPUT_REJECTED", "PASSWORD_FIELD",
                "that field is a password field — the agent never types secrets",
            )
        }
        // 8. label hints — best-effort, ask-only, never a deny and never skipped by the session list
        if (isClickFamily(input.tool) && labelHintHit(input.nodeLabel)) {
            return Decision.Ask(
                "the control is labelled \"${clip(input.nodeLabel!!)}\" — confirm this action",
            )
        }
        // 9/10. the click family asks in CAUTIOUS apps; the session allow-list skips that ask only
        if (isClickFamily(input.tool)) {
            val subject = input.targetPkg ?: input.foregroundPkg
            if (subject != null && subject in input.sessionAllowed) return Decision.Allow
            if (effectiveTier == AppTier.CAUTIOUS) {
                return Decision.Ask("unknown app — action requires approval")
            }
        }
        return Decision.Allow
    }

    /**
     * INT-AK1: Home, Recents and Enter, for a run the person allowed system keys for. The catalog hides the tool from every
     * other run, the phone refuses the keys without `allow_global`, and this refuses it a third time in case a call
     * arrives anyway.
     *  - Home and Recents are escapes like Back: they change nothing on the screen and are the way out of a stuck or blocked
     *    app, so a blocked app on screen does not stop them.
     *  - Enter presses the keyboard's action key on whatever field has the focus, which can send or submit, so it is treated
     *    like a tap. The phone does not check which app that field is in, so this does: it works only inside one of the run's
     *    apps, never in a blocked app, and in an unknown app it asks first (the run's "Allow for this run" list skips that ask).
     */
    private fun checkSystemKey(input: Input, context: Context): Decision {
        if (!context.systemKeys) {
            return Decision.Deny("PERMISSION_DENIED", "CAPABILITY_NOT_GRANTED", "system keys were not allowed for this request")
        }
        return when (input.args?.str("key")) {
            "home", "recents" -> Decision.Allow
            "enter" -> {
                val foreground = input.foregroundPkg
                if (foreground == null || foreground !in context.packages) {
                    Decision.Deny(
                        "PERMISSION_DENIED", "CAPABILITY_NOT_GRANTED",
                        "Enter works only inside one of this run's apps: open one first",
                    )
                } else {
                    when (context.sensitivity.classify(foreground)) {
                        AppTier.BLOCKED -> Decision.Deny("PERMISSION_DENIED", "OBSERVATION_BLOCKED", "the blocked app is on screen")
                        AppTier.CAUTIOUS ->
                            if (foreground in input.sessionAllowed) Decision.Allow
                            else Decision.Ask("unknown app — pressing Enter requires approval")
                        else -> Decision.Allow
                    }
                }
            }
            else -> Decision.Deny("INVALID_ARGS", null, "only home, recents and enter are system keys")
        }
    }

    /**
     * INT-V2 (ADR-106): a picture of the screen goes to the model's provider, so it is the most revealing thing the agent
     * can do. The catalog hides the tool from every run the person did not allow screenshots for, the run holds no
     * `device.screenshot` grant then, and this refuses it a third time in case a call arrives anyway.
     *  - The picture shows whatever is in front, not a chosen element, so the app in front must be one of the run's apps:
     *    never the launcher, never an app outside the run, never a blocked app (the run list does not help there).
     *  - Every app's FIRST picture asks (the person may allow that one app for the rest of the run). It asks in a NORMAL app
     *    too: the observation floor filters what the agent READS, but a picture is not filtered, and "allowed once" must
     *    still mean once.
     */
    private fun checkScreenshot(input: Input, context: Context): Decision {
        if (!context.screenshots) {
            return Decision.Deny("PERMISSION_DENIED", "CAPABILITY_NOT_GRANTED", "screenshots were not allowed for this request")
        }
        val foreground = input.foregroundPkg
        if (foreground == null || foreground !in context.packages) {
            return Decision.Deny(
                "PERMISSION_DENIED", "CAPABILITY_NOT_GRANTED",
                "a picture can be taken only inside one of this run's apps: open one first",
            )
        }
        if (context.sensitivity.classify(foreground) == AppTier.BLOCKED) {
            return Decision.Deny("PERMISSION_DENIED", "OBSERVATION_BLOCKED", "the blocked app is on screen")
        }
        if (pictureSubject(foreground) in input.sessionAllowed) return Decision.Allow
        return Decision.Ask("send a picture of the screen to the model")
    }

    /** The label-hint vocabulary (§6); English-first v1, other languages UNVERIFIED. */
    val HINT_WORDS = listOf(
        "pay", "send", "delete", "remove", "uninstall", "buy", "order",
        "confirm", "submit", "transfer", "post",
    )

    fun labelHintHit(label: String?): Boolean {
        if (label.isNullOrBlank()) return false
        return label.lowercase().split(Regex("[^a-z]+")).any { token ->
            token.isNotEmpty() && HINT_WORDS.any { hint -> token.startsWith(hint) }
        }
    }

    private fun isClickFamily(tool: ToolCatalog.Tool): Boolean =
        tool.name == "ui_click" || tool.name == "ui_long_click" || tool.name == "ui_set_text"

    /**
     * The stricter tier of the two apps (BLOCKED < CAUTIOUS < NORMAL by ordinal). An UNKNOWN
     * foreground is CAUTIOUS (the upstream fail-safe: classify(null) never says NORMAL); a
     * target without a resolved package (selector-only) inherits the foreground's tier — the
     * selector resolves inside the current screen.
     */
    private fun stricterOf(foreground: String?, target: String?, sensitivity: AppSensitivity): AppTier {
        val fgTier = foreground?.let { sensitivity.classify(it) } ?: AppTier.CAUTIOUS
        val targetTier = if (target != null) sensitivity.classify(target) else fgTier
        return minOf(fgTier, targetTier)
    }

    private fun clip(label: String): String =
        if (label.length <= 40) label else label.take(39) + "…"
}

private fun JsonObject.str(key: String): String? = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.content
