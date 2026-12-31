package app.autohost.schedule

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.autohost.core.engine.orchestrator.RunRecord
import app.autohost.core.model.RunStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RunAwakeTest {

    private val awake = RunAwake(ApplicationProvider.getApplicationContext<Application>())

    private fun run(status: RunStatus, trigger: String) =
        RunRecord(runId = "r", taskId = "t", taskName = "Task", profileId = null, status = status, triggerType = trigger, startedAtMs = 0L)

    @Test
    fun `a timed run holds the processor awake until it ends`() {
        awake.update(listOf(run(RunStatus.RUNNING, "event")))
        val lock = ShadowPowerManager.getLatestWakeLock()
        assertTrue(lock.isHeld)

        awake.update(listOf(run(RunStatus.SUCCEEDED, "event")))
        assertFalse(lock.isHeld)
    }

    @Test
    fun `a run the person started holds the processor awake while it runs`() {
        awake.update(listOf(run(RunStatus.RUNNING, "manual")))

        assertTrue(ShadowPowerManager.getLatestWakeLock().isHeld)
    }

    @Test
    fun `a run the person started that waits for them holds nothing`() {
        awake.update(listOf(run(RunStatus.PAUSED, "manual")))

        // Robolectric keeps the last lock of an earlier test, so "none at all" cannot be asked for: none is held.
        assertFalse(ShadowPowerManager.getLatestWakeLock()?.isHeld == true)
    }
}
