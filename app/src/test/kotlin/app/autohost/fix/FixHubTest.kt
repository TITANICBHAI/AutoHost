package app.autohost.fix

import android.app.Application
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S04-10: the fix names that the health check and errors.json emit each open a real system page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FixHubTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun opens(name: String): String? = FixHub.intent(context, name)?.action

    @Test
    fun `battery fixes open the battery exemption request`() {
        for (name in listOf("OPEN_BATTERY_SETTINGS", "REQUEST_BATTERY_EXEMPTION", "BATTERY_EXEMPTION")) {
            assertEquals(name, Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, opens(name))
        }
    }

    @Test
    fun `exact alarm and notification fixes open their pages`() {
        assertEquals(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, opens("OPEN_EXACT_ALARM_SETTINGS"))
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, opens("OPEN_NOTIFICATION_SETTINGS"))
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, opens("REQUEST_POST_NOTIFICATIONS"))
        assertEquals(
            Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS,
            opens("OPEN_NOTIFICATION_ACCESS_SETTINGS"),
        )
    }
}
