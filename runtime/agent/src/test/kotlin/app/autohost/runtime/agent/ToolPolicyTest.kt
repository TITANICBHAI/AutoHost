package app.autohost.runtime.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P13-11 (AGENT_RUNTIME §6 policy column, §10; RM-B2): the policy table — the RM-G2 port of
 * ClosePaw's `PolicyEngineTest` rewritten to AutoHost types (the approval MODES are gone; the
 * structural rules survive: BLOCKED denies before anything asks, escape allows, non-screen-
 * changing allows, the stricter of current vs destination wins, the session list skips only the
 * sensitivity ask, unknown is CAUTIOUS).
 */
class ToolPolicyTest {

    private val catalog = ToolCatalog.load()

    // test tiers ride the userAdded seam — distinct names so no bundled entry collides
    private val sensitivity = AppSensitivity(
        userAdded = mapOf(
            "com.normal.test" to AppTier.NORMAL,
            "com.bank.test" to AppTier.BLOCKED,
        ),
    )
    private val packages = setOf("com.normal.test", "com.bank.test", "com.unknown.test")

    private fun ctx(packages: Set<String> = this.packages) = ToolPolicy.Context(packages, sensitivity)

    private fun args(json: String = "{}"): JsonObject? = Json.parseToJsonElement(json) as JsonObject

    private fun input(
        toolName: String,
        argsJson: String? = "{}",
        targetPkg: String? = null,
        foregroundPkg: String? = null,
        nodeLabel: String? = null,
        nodeIsPassword: Boolean = false,
        sessionAllowed: Set<String> = emptySet(),
    ) = ToolPolicy.Input(
        tool = catalog.find(toolName)!!,
        args = argsJson?.let { Json.parseToJsonElement(it) as JsonObject },
        targetPkg = targetPkg,
        foregroundPkg = foregroundPkg,
        nodeLabel = nodeLabel,
        nodeIsPassword = nodeIsPassword,
        sessionAllowed = sessionAllowed,
    )

    // --- BLOCKED (the upstream port: denied before anything asks, in every mode — modes are gone) ---

    @Test
    fun `given a blocked foreground app when a click is checked then denied (the upstream port)`() {
        val decision = ToolPolicy.check(
            input("ui_click", targetPkg = "com.bank.test", foregroundPkg = "com.bank.test"),
            ctx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Deny)
        assertEquals("OBSERVATION_BLOCKED", (decision as ToolPolicy.Decision.Deny).reason)
    }

    @Test
    fun `given a blocked app when the escape back is checked then allowed (the upstream port)`() {
        val decision = ToolPolicy.check(
            input("ui_press", argsJson = """{"key":"back"}""", foregroundPkg = "com.bank.test"),
            ctx(),
        )
        assertEquals(ToolPolicy.Decision.Allow, decision)
    }

    @Test
    fun `given a press that is not back when checked then denied (only the escape allows, the upstream port)`() {
        // the catalog enum only offers back; a smuggled key is still refused (defense in depth)
        val decision = ToolPolicy.check(
            input("ui_press", argsJson = """{"key":"home"}""", foregroundPkg = "com.normal.test"),
            ctx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Deny)
        assertEquals("INVALID_ARGS", (decision as ToolPolicy.Decision.Deny).code)
    }

    @Test
    fun `given a click labelled back when checked on a blocked app then denied (only ui_press is escape, the upstream port)`() {
        val decision = ToolPolicy.check(
            input("ui_click", targetPkg = "com.bank.test", nodeLabel = "back", foregroundPkg = "com.bank.test"),
            ctx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Deny)
    }

    // --- CAUTIOUS / NORMAL (the upstream port, modes collapsed) ---

    @Test
    fun `given an unknown app when a click is checked then asks (the upstream port)`() {
        val decision = ToolPolicy.check(
            input("ui_click", targetPkg = "com.unknown.test", foregroundPkg = "com.unknown.test"),
            ctx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Ask)
        assertEquals("unknown app — action requires approval", (decision as ToolPolicy.Decision.Ask).reason)
    }

    @Test
    fun `given a normal app when a click is checked then allowed (the upstream port)`() {
        val decision = ToolPolicy.check(
            input("ui_click", targetPkg = "com.normal.test", foregroundPkg = "com.normal.test"),
            ctx(),
        )
        assertEquals(ToolPolicy.Decision.Allow, decision)
    }

    @Test
    fun `given the session allow-list when a cautious click is checked then allowed (the upstream port)`() {
        val decision = ToolPolicy.check(
            input(
                "ui_click", targetPkg = "com.unknown.test", foregroundPkg = "com.unknown.test",
                sessionAllowed = setOf("com.unknown.test"),
            ),
            ctx(),
        )
        assertEquals(ToolPolicy.Decision.Allow, decision)
    }

    @Test
    fun `given a null foreground when a click is checked then asks (unknown is CAUTIOUS, the upstream port)`() {
        val decision = ToolPolicy.check(input("ui_click"), ctx())
        assertTrue(decision is ToolPolicy.Decision.Ask)
    }

    // --- Destination tier (the upstream port: the stricter of current vs destination) ---

    @Test
    fun `given a normal current and a cautious destination when checked then asks (the upstream port)`() {
        // app_launch is non-act in AutoHost (§6: allow for p in P) — the destination rule shows
        // on the click family, whose target resolves inside the destination app after launch
        val decision = ToolPolicy.check(
            input("ui_click", targetPkg = "com.unknown.test", foregroundPkg = "com.normal.test"),
            ctx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Ask)
    }

    @Test
    fun `given a blocked destination when launch is checked then denied (the upstream port)`() {
        val decision = ToolPolicy.check(
            input("app_launch", argsJson = """{"package":"com.bank.test"}""", targetPkg = "com.bank.test", foregroundPkg = "com.normal.test"),
            ctx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Deny)
        assertEquals("OBSERVATION_BLOCKED", (decision as ToolPolicy.Decision.Deny).reason)
    }

    @Test
    fun `given a null destination when launch is checked then allowed for a packaged app (the upstream port)`() {
        val decision = ToolPolicy.check(
            input("app_launch", argsJson = """{"package":"com.normal.test"}""", targetPkg = "com.normal.test", foregroundPkg = "com.normal.test"),
            ctx(),
        )
        assertEquals(ToolPolicy.Decision.Allow, decision)
    }

    // --- Non-screen-changing (the upstream port) ---

    @Test
    fun `given host tools when checked then allowed regardless of tier (the upstream port)`() {
        assertEquals(ToolPolicy.Decision.Allow, ToolPolicy.check(input("todo_write", foregroundPkg = "com.bank.test"), ctx()))
        assertEquals(ToolPolicy.Decision.Allow, ToolPolicy.check(input("wait", foregroundPkg = "com.bank.test"), ctx()))
    }

    @Test
    fun `given observe tools when checked then allowed (the floor already filtered)`() {
        assertEquals(ToolPolicy.Decision.Allow, ToolPolicy.check(input("ui_snapshot", foregroundPkg = "com.normal.test"), ctx()))
        assertEquals(ToolPolicy.Decision.Allow, ToolPolicy.check(input("ui_find", foregroundPkg = "com.normal.test"), ctx()))
    }

    // --- Scope and password (AutoHost's §5.2 (4) defence and §6's set_text rule) ---

    @Test
    fun `given a target outside the run packages when checked then denied CAPABILITY_NOT_GRANTED`() {
        val decision = ToolPolicy.check(
            input("ui_click", targetPkg = "com.other.app", foregroundPkg = "com.normal.test"),
            ctx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Deny)
        assertEquals("CAPABILITY_NOT_GRANTED", (decision as ToolPolicy.Decision.Deny).reason)
    }

    @Test
    fun `given set_text on a password field when checked then denied PASSWORD_FIELD (never type secrets)`() {
        val decision = ToolPolicy.check(
            input(
                "ui_set_text", argsJson = """{"id":"[1]","text":"x"}""",
                targetPkg = "com.normal.test", foregroundPkg = "com.normal.test", nodeIsPassword = true,
            ),
            ctx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Deny)
        assertEquals("PASSWORD_FIELD", (decision as ToolPolicy.Decision.Deny).reason)
    }

    @Test
    fun `given malformed arguments when checked then denied before anything else (fail closed)`() {
        val decision = ToolPolicy.check(input("ui_click", argsJson = null), ctx())
        assertTrue(decision is ToolPolicy.Decision.Deny)
        assertEquals("INVALID_ARGS", (decision as ToolPolicy.Decision.Deny).code)
    }

    // --- Label hints (best-effort, ask-only, never the boundary, never skipped by the session list) ---

    @Test
    fun `given a risky label in a normal app when a click is checked then asks (the hint rule)`() {
        val decision = ToolPolicy.check(
            input("ui_click", targetPkg = "com.normal.test", foregroundPkg = "com.normal.test", nodeLabel = "Pay now"),
            ctx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Ask)
        assertTrue((decision as ToolPolicy.Decision.Ask).reason.contains("Pay now"))
    }

    @Test
    fun `given a risky label when the package is session-allowed then STILL asks (hints are never skipped)`() {
        val decision = ToolPolicy.check(
            input(
                "ui_click", targetPkg = "com.normal.test", foregroundPkg = "com.normal.test",
                nodeLabel = "Delete account", sessionAllowed = setOf("com.normal.test"),
            ),
            ctx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Ask)
    }

    @Test
    fun `given a harmless label that merely contains a hint as a substring when checked then no ask (word matching)`() {
        assertEquals(false, ToolPolicy.labelHintHit("border radius"))
        assertEquals(true, ToolPolicy.labelHintHit("payments"))
        assertEquals(false, ToolPolicy.labelHintHit(null))
    }

    @Test
    fun `given act tools outside the click family when checked then allowed without asking (§6 policy column)`() {
        assertEquals(
            ToolPolicy.Decision.Allow,
            ToolPolicy.check(input("ui_scroll_until", argsJson = """{"selector":"x","direction":"up"}""", foregroundPkg = "com.unknown.test"), ctx()),
        )
        assertEquals(
            ToolPolicy.Decision.Allow,
            ToolPolicy.check(input("ui_hide_keyboard", foregroundPkg = "com.unknown.test"), ctx()),
        )
    }

    // --- INT-E1: run_task (a saved task the person allowed for this run) -------------------------

    private fun taskInput(
        id: String = "daily.upload",
        foregroundPkg: String? = "com.normal.test",
        sessionAllowed: Set<String> = emptySet(),
        label: String? = "Daily upload",
    ) = input(
        "run_task",
        argsJson = """{"task":"$id"}""",
        foregroundPkg = foregroundPkg,
        nodeLabel = label,
        sessionAllowed = sessionAllowed,
    )

    @Test
    fun `given a saved task when checked then it asks every time and the ask names the task`() {
        val decision = ToolPolicy.check(taskInput(), ctx())
        assertTrue(decision is ToolPolicy.Decision.Ask)
        assertTrue((decision as ToolPolicy.Decision.Ask).reason.contains("Daily upload"))
    }

    @Test
    fun `given the person allowed that one task for the run when checked then it starts without asking`() {
        val decision = ToolPolicy.check(
            taskInput(sessionAllowed = setOf(ToolPolicy.taskSubject("daily.upload"))),
            ctx(),
        )
        assertEquals(ToolPolicy.Decision.Allow, decision)
    }

    @Test
    fun `given another task or an app on the run list when a task is checked then it still asks`() {
        val otherTask = ToolPolicy.check(
            taskInput(sessionAllowed = setOf(ToolPolicy.taskSubject("other.task"))),
            ctx(),
        )
        assertTrue(otherTask is ToolPolicy.Decision.Ask)
        val anApp = ToolPolicy.check(taskInput(sessionAllowed = setOf("com.normal.test")), ctx())
        assertTrue(anApp is ToolPolicy.Decision.Ask)
    }

    @Test
    fun `given a task allowed for the run when a click in a cautious app is checked then the click still asks`() {
        val decision = ToolPolicy.check(
            input(
                "ui_click",
                argsJson = """{"id":"[1]"}""",
                targetPkg = "com.unknown.test",
                foregroundPkg = "com.unknown.test",
                nodeLabel = "Go",
                sessionAllowed = setOf(ToolPolicy.taskSubject("daily.upload")),
            ),
            ctx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Ask)
    }

    @Test
    fun `given a blocked app on screen when a saved task is checked then denied before anything asks`() {
        val decision = ToolPolicy.check(taskInput(foregroundPkg = "com.bank.test"), ctx())
        assertTrue(decision is ToolPolicy.Decision.Deny)
        assertEquals("OBSERVATION_BLOCKED", (decision as ToolPolicy.Decision.Deny).reason)
    }

    @Test
    fun `given a saved task started from outside the target apps when checked then it is only asked about`() {
        // a saved task may be started from the launcher or from any app: the foreground is no package rule for it
        val decision = ToolPolicy.check(taskInput(foregroundPkg = "com.elsewhere.test"), ctx())
        assertTrue(decision is ToolPolicy.Decision.Ask)
    }

    @Test
    fun `given run_task without a task when checked then denied as invalid`() {
        val decision = ToolPolicy.check(input("run_task", argsJson = "{}"), ctx())
        assertTrue(decision is ToolPolicy.Decision.Deny)
        assertEquals("INVALID_ARGS", (decision as ToolPolicy.Decision.Deny).code)
    }

    // --- INT-AK1: ui_system_key (Home / Recents / Enter, only for a request the person allowed them for) ---

    private fun keysCtx(packages: Set<String> = this.packages) = ToolPolicy.Context(packages, sensitivity, systemKeys = true)

    private fun keyInput(key: String, foregroundPkg: String? = "com.normal.test", sessionAllowed: Set<String> = emptySet()) =
        input("ui_system_key", argsJson = """{"key":"$key"}""", foregroundPkg = foregroundPkg, sessionAllowed = sessionAllowed)

    @Test
    fun `given a request that was not allowed system keys when any system key is checked then denied`() {
        assertEquals(false, ToolPolicy.Context(packages, sensitivity).systemKeys)
        for (key in listOf("home", "recents", "enter")) {
            val decision = ToolPolicy.check(keyInput(key), ctx())
            assertTrue("$key: $decision", decision is ToolPolicy.Decision.Deny)
            assertEquals("CAPABILITY_NOT_GRANTED", (decision as ToolPolicy.Decision.Deny).reason)
        }
    }

    @Test
    fun `given system keys allowed when home or recents is checked then allowed, even over a blocked app (an escape, like back)`() {
        for (key in listOf("home", "recents")) {
            assertEquals(key, ToolPolicy.Decision.Allow, ToolPolicy.check(keyInput(key), keysCtx()))
            assertEquals(key, ToolPolicy.Decision.Allow, ToolPolicy.check(keyInput(key, foregroundPkg = "com.bank.test"), keysCtx()))
            assertEquals(key, ToolPolicy.Decision.Allow, ToolPolicy.check(keyInput(key, foregroundPkg = null), keysCtx()))
        }
    }

    @Test
    fun `given system keys allowed when enter is checked in a normal app of the run then allowed`() {
        assertEquals(ToolPolicy.Decision.Allow, ToolPolicy.check(keyInput("enter"), keysCtx()))
    }

    @Test
    fun `given system keys allowed when enter is checked in an unknown app then it asks, and the run list skips that ask for that app only`() {
        val asked = ToolPolicy.check(keyInput("enter", foregroundPkg = "com.unknown.test"), keysCtx())
        assertTrue(asked is ToolPolicy.Decision.Ask)
        val listed = ToolPolicy.check(
            keyInput("enter", foregroundPkg = "com.unknown.test", sessionAllowed = setOf("com.unknown.test")),
            keysCtx(),
        )
        assertEquals(ToolPolicy.Decision.Allow, listed)
        val other = ToolPolicy.check(
            keyInput("enter", foregroundPkg = "com.unknown.test", sessionAllowed = setOf("com.normal.test")),
            keysCtx(),
        )
        assertTrue(other is ToolPolicy.Decision.Ask)
    }

    @Test
    fun `given system keys allowed when enter is checked over a blocked app then denied, and the run list does not help`() {
        val decision = ToolPolicy.check(
            keyInput("enter", foregroundPkg = "com.bank.test", sessionAllowed = setOf("com.bank.test")),
            keysCtx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Deny)
        assertEquals("OBSERVATION_BLOCKED", (decision as ToolPolicy.Decision.Deny).reason)
    }

    @Test
    fun `given system keys allowed when enter is checked outside the run's apps or with no known app then denied`() {
        // the phone does not check which app the focused field is in for this key, so the policy does
        val outside = ToolPolicy.check(keyInput("enter", foregroundPkg = "com.other.app"), keysCtx())
        assertTrue(outside is ToolPolicy.Decision.Deny)
        assertEquals("CAPABILITY_NOT_GRANTED", (outside as ToolPolicy.Decision.Deny).reason)
        assertTrue(ToolPolicy.check(keyInput("enter", foregroundPkg = null), keysCtx()) is ToolPolicy.Decision.Deny)
        // after Home the launcher is in front, and it is not one of the run's apps either
        assertTrue(ToolPolicy.check(keyInput("enter", foregroundPkg = "com.android.launcher"), keysCtx()) is ToolPolicy.Decision.Deny)
    }

    @Test
    fun `given system keys allowed when a key that is not a system key is checked then denied as invalid`() {
        for (key in listOf("back", "lock", "power_dialog", "notifications", "quick_settings", "volume_up", "")) {
            val decision = ToolPolicy.check(keyInput(key), keysCtx())
            assertTrue("$key: $decision", decision is ToolPolicy.Decision.Deny)
            assertEquals("INVALID_ARGS", (decision as ToolPolicy.Decision.Deny).code)
        }
    }

    @Test
    fun `given system keys allowed when ui_press is checked then it is still back only`() {
        val home = ToolPolicy.check(
            input("ui_press", argsJson = """{"key":"home"}""", foregroundPkg = "com.normal.test"),
            keysCtx(),
        )
        assertTrue(home is ToolPolicy.Decision.Deny)
        assertEquals(
            ToolPolicy.Decision.Allow,
            ToolPolicy.check(input("ui_press", argsJson = """{"key":"back"}""", foregroundPkg = "com.normal.test"), keysCtx()),
        )
    }

    // --- INT-V2: ui_screenshot (a picture of the screen, only for a request the person allowed it for) ---

    private fun shotCtx(packages: Set<String> = this.packages) = ToolPolicy.Context(packages, sensitivity, screenshots = true)

    private fun shotInput(foregroundPkg: String? = "com.normal.test", sessionAllowed: Set<String> = emptySet()) =
        input("ui_screenshot", foregroundPkg = foregroundPkg, sessionAllowed = sessionAllowed)

    @Test
    fun `given a request that was not allowed screenshots when a picture is checked then denied, even in a normal app`() {
        assertEquals(false, ToolPolicy.Context(packages, sensitivity).screenshots)
        val decision = ToolPolicy.check(shotInput(sessionAllowed = setOf(ToolPolicy.pictureSubject("com.normal.test"))), ctx())
        assertTrue(decision is ToolPolicy.Decision.Deny)
        assertEquals("CAPABILITY_NOT_GRANTED", (decision as ToolPolicy.Decision.Deny).reason)
    }

    @Test
    fun `given screenshots allowed when a picture is checked in an app of the run then it asks the first time, in a normal app and in an unknown one`() {
        for (app in listOf("com.normal.test", "com.unknown.test")) {
            val decision = ToolPolicy.check(shotInput(foregroundPkg = app), shotCtx())
            assertTrue("$app: $decision", decision is ToolPolicy.Decision.Ask)
        }
    }

    @Test
    fun `given screenshots allowed when the person allowed one app's pictures for the run then that app is not asked again, and no other`() {
        val listed = setOf(ToolPolicy.pictureSubject("com.normal.test"))
        assertEquals(ToolPolicy.Decision.Allow, ToolPolicy.check(shotInput(sessionAllowed = listed), shotCtx()))
        val other = ToolPolicy.check(shotInput(foregroundPkg = "com.unknown.test", sessionAllowed = listed), shotCtx())
        assertTrue(other is ToolPolicy.Decision.Ask)
    }

    @Test
    fun `given screenshots allowed when a blocked app is in front then denied, and the run list does not help`() {
        val decision = ToolPolicy.check(
            shotInput(
                foregroundPkg = "com.bank.test",
                sessionAllowed = setOf(ToolPolicy.pictureSubject("com.bank.test"), "com.bank.test"),
            ),
            shotCtx(),
        )
        assertTrue(decision is ToolPolicy.Decision.Deny)
        assertEquals("OBSERVATION_BLOCKED", (decision as ToolPolicy.Decision.Deny).reason)
    }

    @Test
    fun `given screenshots allowed when none of the run's apps is in front then denied`() {
        // the launcher after Home, an app outside the run, and not knowing which app is in front
        for (app in listOf("com.android.launcher", "com.other.app", null)) {
            val decision = ToolPolicy.check(shotInput(foregroundPkg = app), shotCtx())
            assertTrue("$app: $decision", decision is ToolPolicy.Decision.Deny)
            assertEquals("$app", "CAPABILITY_NOT_GRANTED", (decision as ToolPolicy.Decision.Deny).reason)
        }
    }

    @Test
    fun `given pictures and clicks when one is allowed for the run then the other still asks`() {
        // a picture entry never skips a click ask in an unknown app, and an app entry or a task entry never skips a picture ask
        val click = input(
            "ui_click", argsJson = """{"selector":"OK"}""", foregroundPkg = "com.unknown.test",
            sessionAllowed = setOf(ToolPolicy.pictureSubject("com.unknown.test")),
        )
        assertTrue(ToolPolicy.check(click, shotCtx()) is ToolPolicy.Decision.Ask)
        val picture = shotInput(
            foregroundPkg = "com.unknown.test",
            sessionAllowed = setOf("com.unknown.test", ToolPolicy.taskSubject("t1")),
        )
        assertTrue(ToolPolicy.check(picture, shotCtx()) is ToolPolicy.Decision.Ask)
        assertEquals("picture:com.unknown.test", ToolPolicy.pictureSubject("com.unknown.test"))
    }
}
