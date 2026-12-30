package app.autohost.capabilities.a11y

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The numbers Android gives `TakeScreenshotCallback.onFailure` (AccessibilityService.ERROR_TAKE_SCREENSHOT_*). */
class ScreenshotCodesTest {

    @Test fun `each framework number gets its own name`() {
        val names = (1..6).map(ScreenshotA11yApi30::errorCodeName).map { it.removePrefix("ERROR_TAKE_SCREENSHOT_") }
        assertEquals(
            listOf(
                "INTERNAL_ERROR", "NO_ACCESSIBILITY_ACCESS", "INTERVAL_TIME_SHORT", "INVALID_DISPLAY", "INVALID_WINDOW",
                "SECURE_WINDOW",
            ),
            names,
        )
    }

    @Test fun `only a secure window or missing access counts as refusing capture`() {
        assertTrue(ScreenshotA11yApi30.isBlockedError(ScreenshotA11yApi30.errorCodeName(2)))
        assertTrue(ScreenshotA11yApi30.isBlockedError(ScreenshotA11yApi30.errorCodeName(6)))
        for (code in listOf(1, 3, 4, 5)) {
            assertFalse("code $code", ScreenshotA11yApi30.isBlockedError(ScreenshotA11yApi30.errorCodeName(code)))
        }
    }
}
