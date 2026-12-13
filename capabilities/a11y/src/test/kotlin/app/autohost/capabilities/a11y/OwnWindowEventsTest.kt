package app.autohost.capabilities.a11y

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INT-B4b: the ball and the run strip are windows of the accessibility service itself. A window-state event from one of them
 * must not be noted as "the app in front", or a pick from another app's screen (and every run check that waits for the watched
 * app to be in front) would see AutoHost in front while another app is.
 */
class OwnWindowEventsTest {

    private val own = "app.autohost"

    @Test
    fun `an own window whose class is a plain framework layout is a floating window`() {
        for (cls in listOf("android.widget.FrameLayout", "android.widget.LinearLayout", "android.view.ViewGroup")) {
            assertTrue(cls, OwnWindowEvents.isOwnFloatingWindow(own, own, cls))
        }
    }

    @Test
    fun `an own screen or dialog is kept, so AutoHost still counts as in front when its own screen is`() {
        for (cls in listOf("app.autohost.MainActivity", "androidx.compose.ui.platform.ComposeView", "android.app.AlertDialog")) {
            assertFalse(cls, OwnWindowEvents.isOwnFloatingWindow(own, own, cls))
        }
    }

    @Test
    fun `another app is never ignored, whatever its windows are called`() {
        assertFalse(OwnWindowEvents.isOwnFloatingWindow("com.example.video", own, "android.widget.FrameLayout"))
        assertFalse(OwnWindowEvents.isOwnFloatingWindow("com.example.video", own, "com.example.video.PlayerActivity"))
    }

    @Test
    fun `an event with no package or no class is kept`() {
        assertFalse(OwnWindowEvents.isOwnFloatingWindow(null, own, "android.widget.FrameLayout"))
        assertFalse(OwnWindowEvents.isOwnFloatingWindow(own, own, null))
    }
}
