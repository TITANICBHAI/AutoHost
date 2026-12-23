package app.autohost

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Gestures and scrolling use the size of the whole screen as it is turned at that moment. */
@RunWith(RobolectricTestRunner::class)
class ScreenSizeTest {

    private fun size() = ScreenSize.of(ApplicationProvider.getApplicationContext())

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
    fun `held upright the screen is taller than it is wide`() {
        assertEquals(720 to 1280, size())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w640dp-h360dp-land-xhdpi")
    fun `turned on its side the two swap`() {
        assertEquals(1280 to 720, size())
    }
}
