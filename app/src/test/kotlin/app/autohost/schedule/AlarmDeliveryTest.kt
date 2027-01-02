package app.autohost.schedule

import android.app.AlarmManager
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.autohost.core.engine.schedule.AlarmBackend
import app.autohost.core.engine.schedule.ArmResult
import app.autohost.receiver.AlarmReceiver
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/**
 * The alarm a timed macro or a schedule arms has to have somewhere to go. Android hands a broadcast to a receiver that is
 * named in it, or whose intent filter matches; with neither it goes to nobody, silently, and the run never starts.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AlarmDeliveryTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `an armed alarm is addressed to the receiver that starts the run`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val armed = AlarmReceiver.backend(context).arm("trig-r1", atMs = 4_000_000_000_000L, allowWhileIdle = true)
        assertEquals(ArmResult.Armed, armed)

        val alarm = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.single()
        val sent = shadowOf(alarm.operation).savedIntent
        val reached = context.packageManager.queryBroadcastReceivers(sent, 0).map { it.activityInfo.name }

        assertEquals(listOf(AlarmReceiver::class.java.name), reached)
    }

    @Test
    fun `given two ids with the same hash then each keeps its own alarm`() {
        // "Aa" and "BB" hash alike, as two of the ids made for one macro's times can
        assertEquals("trig-Aa".hashCode(), "trig-BB".hashCode())
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val backend = AlarmReceiver.backend(context)
        backend.arm("trig-Aa", atMs = 4_000_000_000_000L, allowWhileIdle = true)
        backend.arm("trig-BB", atMs = 4_000_000_060_000L, allowWhileIdle = true)

        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms

        assertEquals(
            listOf("trig-Aa", "trig-BB"),
            alarms.map { shadowOf(it.operation).savedIntent.getStringExtra(AlarmBackend.EXTRA_FIRE_ID) }.sortedBy { it },
        )
    }
}
