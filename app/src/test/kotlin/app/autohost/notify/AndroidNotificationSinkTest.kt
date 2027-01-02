package app.autohost.notify

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import app.autohost.core.engine.host.NotificationRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** S04-09: a notification Android will not show is not reported as posted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AndroidNotificationSinkTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val sink = AndroidNotificationSink(context)

    private val request = NotificationRequest(
        taskId = "com.example.t",
        title = "Done",
        text = "All good",
        channel = null,
        actions = emptyList(),
        progress = null,
    )

    @Test
    fun `a posted notification returns its id`() {
        assertNotEquals(-1, sink.post(request))
        assertEquals(1, shadowOf(manager).allNotifications.size)
    }

    @Test
    fun `notifications switched off for the app returns -1`() {
        shadowOf(manager).setNotificationsEnabled(false)

        assertEquals(-1, sink.post(request))
    }

    @Test
    fun `the alerts channel switched off returns -1`() {
        manager.createNotificationChannel(
            NotificationChannel(AndroidNotificationSink.CHANNEL_ALERTS, "Task alerts", NotificationManager.IMPORTANCE_NONE),
        )

        assertEquals(-1, sink.post(request))
    }
}
