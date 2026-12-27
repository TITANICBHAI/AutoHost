package app.autohost.receiver

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Job
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AlarmAwakeTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `the processor stays awake until the run has been started`() {
        val starting = Job()

        AlarmAwake.holdUntil(context, starting)
        val lock = ShadowPowerManager.getLatestWakeLock()
        assertTrue(lock.isHeld)

        starting.complete()
        assertFalse(lock.isHeld)
    }

    @Test
    fun `a start that fails lets the phone sleep again`() {
        val starting = Job()

        AlarmAwake.holdUntil(context, starting)
        starting.cancel()

        assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld)
    }
}
