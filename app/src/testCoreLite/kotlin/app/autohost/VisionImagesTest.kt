package app.autohost

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import app.autohost.browser.VisionImages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Where screen reading gets the screen from: accessibility first, so it works without the screen recording permission. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class VisionImagesTest {

    @get:Rule val folder = TemporaryFolder()

    private var recordingAsked = 0

    private fun images(accessibility: () -> Bitmap?) = VisionImages(
        captureScreen = { recordingAsked++; null },
        cacheDir = folder.root,
        runDirs = { emptyList() },
        accessibilityScreen = accessibility,
    )

    @Test fun `the accessibility screenshot is used before screen recording`() {
        val red = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val shot = images { red }.screenshotArgb()!!
        assertEquals("a11y", shot.provider)
        assertEquals(4, shot.pixels.width)
        assertEquals(3, shot.pixels.height)
        assertEquals(Color.RED, shot.pixels.argb.first())
        assertEquals(0, recordingAsked)
    }

    @Test fun `without an accessibility screenshot it asks screen recording`() {
        assertNull(images { null }.screenshotArgb())
        assertEquals(1, recordingAsked)
    }
}
