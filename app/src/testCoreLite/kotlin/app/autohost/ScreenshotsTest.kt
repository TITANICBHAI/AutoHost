package app.autohost

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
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

    private fun waitForText(text: String, substring: Boolean = false) {
        compose.waitUntil(timeoutMillis = 40_000) { shown(text, substring) }
    }

    private fun clickText(text: String) {
        compose.onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick()
    }

    private fun scrollUntilShown(text: String) {
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
        waitForText(text)
    }

    private fun waitForTabBar() {
        compose.waitUntil(timeoutMillis = 40_000) {
            compose.onAllNodes(hasText("Build") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
        }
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
}
