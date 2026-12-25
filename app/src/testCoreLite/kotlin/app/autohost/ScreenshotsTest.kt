package app.autohost

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.autohost.core.engine.orchestrator.RunRecord
import app.autohost.core.llm.ProviderProfile
import app.autohost.core.model.BrokerEvent
import app.autohost.core.model.RunStatus
import app.autohost.ui2.chat.ChatEntry
import app.autohost.ui2.chat.ChatTranscript
import app.autohost.ui2.chat.ChatTranscriptStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * INT-S1: a screenshot rig. Nobody on this project had ever SEEN the app: the UI was built blind and checked only by tests
 * that look for words. This walks the real app (the welcome, every onboarding step, the five tabs, "What this phone
 * allows") on a phone-sized and on a small (320 dp wide) screen with Robolectric's native graphics and writes each screen
 * as a PNG file in `app/build/screenshots`, plus a short `_report-<size>.txt`. The workflow publishes that folder to the
 * `ci-screens` branch (one forced commit, no history), so a screen can be looked at without a phone.
 *
 * INT-S1b: three more sessions start as a returning person (onboarding already done, an AI model saved, three agent runs
 * seeded) and photograph the tabs and the key screens: AI model settings, the quick macro editor, the agent chat, schedules,
 * health, tiles and bubble, templates, the old Ask screen and the run list. They run on a phone sized screen, on a 320 dp
 * screen with the system text at 1.3 times (set by name, the report says whether it took) and in dark mode. Pop-up windows
 * (menus, dialogs) are not part of the activity window, so they are not in the pictures.
 *
 * It is a diagnostic for hierarchy, fit and colour, NOT a pixel-exact picture of a real phone (fonts, spacing and the
 * system bars differ). It fails only when no screen drew at all (every image blank or no image written), and a shot that
 * cannot be taken is recorded in the report instead of stopping the walk. SDK 35 for the same reason as [LaunchSmokeTest].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ScreenshotsTest {

    @get:Rule val compose = createEmptyComposeRule()

    private val outDir = File("build/screenshots").apply { mkdirs() }
    private val report = mutableListOf<String>()
    private var counter = 0
    private var drewSomething = false
    private var scenario: ActivityScenario<MainActivity>? = null
    private var composeCaptureWorks = true

    private fun shown(text: String, substring: Boolean = false): Boolean =
        compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    private fun waitForText(text: String, substring: Boolean = false, timeoutMs: Long = 40_000) {
        compose.waitUntil(timeoutMillis = timeoutMs) { shown(text, substring) }
    }

    /** Clicks the first button with this text; with large system text a bottom tab shows no label, so it is found by what its icon says. */
    private fun clickText(text: String) {
        val byText = compose.onAllNodes(hasText(text) and hasClickAction())
        if (byText.fetchSemanticsNodes().isNotEmpty()) {
            byText.onFirst().performClick()
        } else {
            compose.onAllNodes(hasContentDescription(text) and hasClickAction()).onFirst().performClick()
        }
    }

    /** The Settings tab from its top: a list that was scrolled keeps its place when its own tab is tapped again, so go through another tab. */
    private fun openSettings() {
        clickText("Tasks")
        clickText("Settings")
        scrollTo("AI AND AGENT")
    }

    private fun scrollUntilShown(text: String) {
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
        waitForText(text)
    }

    private fun tabBarShown(): Boolean =
        compose.onAllNodes((hasText("Build") or hasContentDescription("Build")) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()

    private fun waitForTabBar() {
        compose.waitUntil(timeoutMillis = 40_000) { tabBarShown() }
    }

    /**
     * Brings [text] into view in the first scrolling list, or, for a plain scrolling column that cannot scroll to a node (the
     * AI settings screen), scrolls to the node itself.
     */
    private fun scrollTo(text: String, substring: Boolean = false) {
        try {
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text, substring = substring))
        } catch (e: Throwable) {
            compose.onAllNodes(hasText(text, substring = substring)).onFirst().performScrollTo()
        }
        waitForText(text, substring, timeoutMs = 15_000)
    }

    /** Distinct colours on a coarse grid: a blank (one-colour) image means the graphics did not draw. */
    private fun colourCount(bitmap: Bitmap): Int {
        val seen = HashSet<Int>()
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                seen.add(bitmap.getPixel(x, y))
                x += 6
            }
            y += 6
        }
        return seen.size
    }

    private fun describe(e: Throwable): String {
        val frames = e.stackTrace.take(7).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        return "${e.javaClass.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(200)} [$frames]"
    }

    /**
     * The window's top view drawn straight into a bitmap. Run 84 showed Compose's own capture timing out after 2000 ms on every
     * screen while the walk itself and waitForIdle worked, so this is the fallback that needs no Compose idle wait and no PixelCopy.
     */
    private fun drawWindow(): Bitmap {
        var bitmap: Bitmap? = null
        var failure: Throwable? = null
        val running = scenario ?: throw IllegalStateException("no activity is running")
        running.onActivity { activity ->
            try {
                val view = activity.window.decorView
                var w = view.width
                var h = view.height
                if (w <= 0 || h <= 0) {
                    val metrics = activity.resources.displayMetrics
                    w = metrics.widthPixels
                    h = metrics.heightPixels
                    view.measure(
                        View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
                    )
                    view.layout(0, 0, w, h)
                }
                val drawn = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(drawn))
                bitmap = drawn
            } catch (t: Throwable) {
                failure = t
            }
        }
        failure?.let { throw it }
        return bitmap ?: throw IllegalStateException("the window drew nothing")
    }

    private fun shot(prefix: String, name: String) {
        counter++
        val label = "%s-%02d-%s".format(prefix, counter, name)
        val notes = mutableListOf<String>()
        try {
            compose.waitForIdle()
        } catch (e: Throwable) {
            notes.add("waitForIdle: ${describe(e)}")
        }
        var bitmap: Bitmap? = null
        var how = ""
        if (composeCaptureWorks) {
            try {
                bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
                how = "captureToImage"
            } catch (e: Throwable) {
                composeCaptureWorks = false // tried once; the reason is in the report, later shots go straight to the fallback
                notes.add("captureToImage failed and is skipped from now on: ${describe(e)}")
            }
        }
        if (bitmap == null) {
            try {
                bitmap = drawWindow()
                how = "window draw"
            } catch (e: Throwable) {
                notes.add("window draw failed: ${describe(e)}")
            }
        }
        val image = bitmap
        if (image == null) {
            report.add("FAIL $label | ${notes.joinToString(" | ")}")
            return
        }
        val file = File(outDir, "$label.png")
        FileOutputStream(file).use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val colours = colourCount(image)
        if (colours > 3) drewSomething = true
        val extra = if (notes.isEmpty()) "" else " | " + notes.joinToString(" | ")
        report.add("ok   $label ${image.width}x${image.height} px, ${file.length()} bytes, $colours colours, via $how$extra")
    }

    private fun walk(prefix: String) {
        try {
            ActivityScenario.launch(MainActivity::class.java).use { launched ->
                scenario = launched
                waitForText("Welcome to AutoHost")
                shot(prefix, "welcome")
                clickText("Set up my phone")
                waitForText("Step 1 of", substring = true)
                var step = 1
                shot(prefix, "step-$step")
                var guard = 0
                while (!shown("Almost there") && guard++ < 12) {
                    clickText("Skip for now")
                    step++
                    compose.waitForIdle()
                    if (!shown("Almost there")) shot(prefix, "step-$step")
                }
                waitForText("Almost there")
                shot(prefix, "almost-there")
                clickText("Open AutoHost")
                waitForTabBar()
                waitForText("AutoHost")
                shot(prefix, "tab-tasks")
                clickText("Agent"); waitForText("Ask the agent"); shot(prefix, "tab-agent")
                clickText("Build"); waitForText("Quick macro"); shot(prefix, "tab-build")
                clickText("Activity"); waitForText("Nothing has run yet"); shot(prefix, "tab-activity")
                clickText("Settings"); waitForText("AI AND AGENT"); shot(prefix, "tab-settings")
                scrollUntilShown("What this phone allows")
                clickText("What this phone allows")
                waitForText("abilities work now", substring = true)
                shot(prefix, "phone-allows")
            }
        } catch (e: Throwable) {
            report.add("STOPPED: ${e.javaClass.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(300)}")
        } finally {
            File(outDir, "_report-$prefix.txt").writeText(report.joinToString("\n") + "\n")
        }
        assertTrue("no screen drew, see the report: $report", drewSomething)
    }

    // ---- the key screens, from an already onboarded start -----------------------------------------------------------------

    private val app: AutoHostApp get() = ApplicationProvider.getApplicationContext<AutoHostApp>()

    private val seededAt = 1_795_000_000_000L
    private var lost = 0

    private fun markOnboarded() {
        runBlocking { app.graph.setOnboarded(true) }
    }

    private fun event(kind: String, vararg fields: Pair<String, Any>) = BrokerEvent(
        type = "log",
        data = buildJsonObject {
            put("kind", kind)
            for ((key, value) in fields) {
                when (value) {
                    is Boolean -> put(key, value)
                    else -> put(key, value.toString())
                }
            }
        },
    )

    private fun seedRun(
        runId: String,
        status: RunStatus,
        offsetMs: Long,
        events: List<BrokerEvent> = emptyList(),
        reason: String? = null,
        message: String? = null,
        stage: String? = null,
    ) {
        val store = app.graph.runStore
        store.create(
            RunRecord(
                runId = runId, taskId = "builtin.agent.adhoc", taskName = "Ask", profileId = "p1",
                status = status, startedAtMs = seededAt + offsetMs, stage = stage, reason = reason, message = message,
            ),
        )
        for (e in events) store.appendEvent(runId, e)
    }

    /** A saved AI model and three agent runs (finished, failed, still going) written before the app starts, so the Agent tab and the Activity tab have something in them. */
    private fun seedConversation() {
        app.graph.aiProfileStore.save(
            listOf(ProviderProfile(id = "p1", label = "Gemini", baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai", model = "gemini-2.5-flash")),
        )
        seedRun(
            "run-ok", RunStatus.SUCCEEDED, 0L,
            listOf(
                event("agent.thought", "text" to "I will open the shop app first"),
                event("agent.action", "tool" to "app_launch", "args" to "package=com.example.secret.shop"),
                event("agent.result", "tool" to "app_launch", "ok" to true),
                event("agent.action", "tool" to "ui_click", "args" to "package=com.example.secret.shop"),
                event("agent.result", "tool" to "ui_click", "ok" to true),
            ),
            message = "Opened the shop app and tapped Buy",
        )
        seedRun("run-bad", RunStatus.FAILED, 60_000L, reason = "BUDGET_TURNS", message = "java.lang.IllegalStateException: boom")
        seedRun(
            "run-live", RunStatus.RUNNING, 120_000L,
            listOf(event("agent.action", "tool" to "ui_snapshot", "args" to "package=com.example.secret.shop")),
            stage = "think",
        )
        val transcript = ChatTranscript(
            entries = listOf(
                ChatEntry("run-ok", "Open the shop app and tap Buy", seededAt),
                ChatEntry("run-bad", "Collect today's reward in the game", seededAt + 60_000L),
                ChatEntry("run-live", "Check my email and tell me what is new", seededAt + 120_000L),
            ),
        )
        app.getSharedPreferences(ChatTranscriptStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(ChatTranscriptStore.KEY, transcript.toJson()).commit()
    }

    /** Robolectric's own switch for the system font size, looked up by name so a version without it cannot break the build. */
    private fun setFontScale(scale: Float) {
        try {
            val method = Class.forName("org.robolectric.RuntimeEnvironment").getMethod("setFontScale", java.lang.Float.TYPE)
            method.invoke(null, scale)
            report.add("font scale $scale requested")
        } catch (e: Throwable) {
            report.add("FONT SCALE NOT SET: ${describe(e)}")
        }
    }

    private fun pressBack() {
        val running = scenario ?: throw IllegalStateException("no activity is running")
        running.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun backToTabs() {
        var guard = 0
        while (!tabBarShown() && guard++ < 4) pressBack()
        compose.waitUntil(timeoutMillis = 10_000) { tabBarShown() }
    }

    /** One screen of the walk: when it cannot be reached or drawn, the reason goes into the report and the walk goes on. */
    private fun attempt(label: String, body: () -> Unit) {
        try {
            body()
        } catch (e: Throwable) {
            report.add("SKIPPED $label | ${describe(e)}")
            try {
                backToTabs()
            } catch (again: Throwable) {
                report.add("no way back to the tabs after $label | ${describe(again)}")
                if (++lost >= 2) throw IllegalStateException("the walk lost the tab bar twice and stops here")
            }
        }
    }

    private fun tabs(prefix: String) {
        attempt("tasks tab") { clickText("Tasks"); waitForText("AutoHost", timeoutMs = 15_000); shot(prefix, "tab-tasks") }
        attempt("agent tab") { clickText("Agent"); waitForText("Ask the agent", timeoutMs = 15_000); shot(prefix, "tab-agent") }
        attempt("build tab") { clickText("Build"); waitForText("Quick macro", timeoutMs = 15_000); shot(prefix, "tab-build") }
        attempt("activity tab") { clickText("Activity"); waitForText("What needs you", substring = true, timeoutMs = 15_000); shot(prefix, "tab-activity") }
        attempt("settings tab") { openSettings(); shot(prefix, "tab-settings") }
    }

    private fun keyScreens(prefix: String, everything: Boolean) {
        attempt("settings, scrolled") {
            openSettings()
            scrollTo("Task folder")
            shot(prefix, "settings-middle")
            scrollTo("Labs: Record and Studio")
            shot(prefix, "settings-bottom")
        }
        attempt("AI model settings") {
            openSettings()
            clickText("AI model (your own key)"); waitForText("AI features", timeoutMs = 15_000)
            shot(prefix, "ai-settings")
            scrollTo("Add a provider")
            shot(prefix, "ai-settings-add")
            backToTabs()
        }
        attempt("quick macro editor") {
            clickText("Build"); waitForText("Quick macro", timeoutMs = 15_000)
            clickText("Quick macro"); waitForText("+ Add step", timeoutMs = 15_000)
            shot(prefix, "macro-editor")
            scrollTo("Save")
            shot(prefix, "macro-editor-bottom")
            backToTabs()
        }
        attempt("the agent chat with a conversation") {
            clickText("Agent"); waitForText("Ask the agent", timeoutMs = 15_000)
            waitForText("Open the shop app and tap Buy", timeoutMs = 20_000)
            shot(prefix, "agent-conversation")
        }
        if (!everything) return
        attempt("schedules and triggers") {
            clickText("Activity"); waitForText("Schedules and triggers", timeoutMs = 15_000)
            clickText("Schedules and triggers"); waitForText("ARMED RULES", timeoutMs = 15_000)
            shot(prefix, "schedules")
            backToTabs()
        }
        attempt("health check") {
            openSettings()
            scrollTo("Health check"); clickText("Health check"); waitForText("Setup & Health", timeoutMs = 20_000)
            shot(prefix, "health")
            backToTabs()
        }
        attempt("floating ball, tiles and shortcuts") {
            openSettings()
            scrollTo("Floating ball, tiles and shortcuts"); clickText("Floating ball, tiles and shortcuts"); waitForText("Surfaces", timeoutMs = 15_000)
            shot(prefix, "surfaces")
            scrollTo("RUN_TASK", substring = true)
            shot(prefix, "surfaces-bottom")
            backToTabs()
        }
        attempt("from a template") {
            clickText("Build"); waitForText("From a template", timeoutMs = 15_000)
            clickText("From a template"); waitForText("New from template", timeoutMs = 15_000)
            shot(prefix, "templates")
            backToTabs()
        }
        attempt("the old ask screen") {
            openSettings()
            clickText("Ask the agent"); waitForText("goal", substring = true, timeoutMs = 15_000)
            shot(prefix, "old-ask")
            backToTabs()
        }
        attempt("runs and history") {
            openSettings()
            clickText("Runs and history"); waitForText("Runs", timeoutMs = 15_000)
            runCatching { waitForText("Agent job", timeoutMs = 8_000) } // the list fills from the database a moment after the screen opens
            shot(prefix, "runs")
            backToTabs()
        }
    }

    private fun explore(prefix: String, fontScale: Float?, everything: Boolean) {
        try {
            if (fontScale != null) setFontScale(fontScale)
            markOnboarded()
            seedConversation()
            ActivityScenario.launch(MainActivity::class.java).use { launched ->
                scenario = launched
                launched.onActivity { activity ->
                    val metrics = activity.resources.displayMetrics
                    val night = activity.resources.configuration.uiMode and 0x30 // UI_MODE_NIGHT_MASK
                    report.add("window ${metrics.widthPixels}x${metrics.heightPixels} px, font scale ${activity.resources.configuration.fontScale}, night bits $night")
                }
                waitForTabBar()
                tabs(prefix)
                keyScreens(prefix, everything)
            }
        } catch (e: Throwable) {
            report.add("STOPPED: ${e.javaClass.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(300)}")
        } finally {
            File(outDir, "_report-$prefix.txt").writeText(report.joinToString("\n") + "\n")
        }
        assertTrue("no screen drew, see the report: $report", drewSomething)
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-hdpi")
    fun `the app walked on a phone sized screen is photographed`() {
        walk("phone")
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-hdpi")
    fun `the app walked on a small screen is photographed`() {
        walk("small")
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-hdpi")
    fun `the key screens of a returning person on a phone sized screen are photographed`() {
        explore("keys-phone", fontScale = null, everything = true)
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-hdpi")
    fun `the key screens on a small screen with large system text are photographed`() {
        explore("keys-small-big", fontScale = 1.3f, everything = true)
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-night-hdpi")
    fun `the main screens in dark mode are photographed`() {
        explore("keys-dark", fontScale = null, everything = false)
    }
}
