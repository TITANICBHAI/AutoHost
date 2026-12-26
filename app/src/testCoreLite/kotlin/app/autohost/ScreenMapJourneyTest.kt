package app.autohost

import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import app.autohost.core.model.Bounds
import app.autohost.core.model.UiNode
import app.autohost.ui2.macro.ElementPicker
import app.autohost.ui2.macro.PickPhase
import app.autohost.ui2.macro.PickState
import app.autohost.ui2.macro.SCREEN_MAP_NAME
import app.autohost.ui2.macro.ScreenElement
import app.autohost.ui2.macro.ScreenMapPicker
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Draws the real screen map and taps it where a button was on the captured screen: the button must be what gets picked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class ScreenMapJourneyTest {

    @get:Rule val compose = createEmptyComposeRule()

    private val pkg = "com.example.video"

    private val nodes = listOf(
        UiNode(0, -1, 0, pkg, "android.widget.FrameLayout", "", "", "", Bounds(0, 0, 1000, 2000), setOf("visible")),
        UiNode(1, 0, 1, pkg, "android.widget.Button", "", "Create", "", Bounds(0, 0, 500, 500), setOf("visible", "clickable")),
        UiNode(2, 0, 1, pkg, "android.widget.Button", "", "Share", "", Bounds(500, 1500, 1000, 2000), setOf("visible", "clickable")),
    )

    private val listing = PickState(
        step = 0, phase = PickPhase.LISTING, rows = ElementPicker.rows(nodes), nodes = nodes,
        screenWidth = 1000, screenHeight = 2000,
    )

    private fun shown(text: String): Boolean = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun waitForText(text: String) = compose.waitUntil(timeoutMillis = 40_000) { shown(text) }

    @Test fun `tapping a place on the map picks what was there`() {
        val picked = mutableListOf<ScreenElement>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { ScreenMapPicker(listing, onChoose = { e -> picked += e }, onCancel = {}) } }
            waitForText("Tap the one you mean")
            // near the bottom right corner of the map, where "Share" was
            compose.onNodeWithContentDescription(SCREEN_MAP_NAME).performTouchInput { click(Offset(width * 0.75f, height * 0.9f)) }
            waitForText("Use this one")
            compose.onAllNodes(hasText("Use this one") and hasClickAction()).onFirst().performClick()
            compose.waitForIdle()
        }
        assertEquals(listOf(2), picked.map { it.node.index })
    }
}
