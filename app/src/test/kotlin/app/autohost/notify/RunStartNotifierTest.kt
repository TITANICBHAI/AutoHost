package app.autohost.notify

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import app.autohost.core.engine.orchestrator.RunRecord
import app.autohost.core.model.RunStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RunStartNotifierTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val notifier = RunStartNotifier(context)

    private fun run(status: RunStatus, trigger: String = "manual") = RunRecord(
        runId = "r1",
        taskId = "app.autohost.macro.morning",
        taskName = "Morning",
        profileId = null,
        status = status,
        triggerType = trigger,
        startedAtMs = 0L,
        reason = null,
    )

    private fun titles() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications
        .map { it.extras.getCharSequence(Notification.EXTRA_TITLE).toString() }

    @Test
    fun `a run that starts is announced once, however it was started`() {
        notifier.onRuns(listOf(run(RunStatus.STARTING)))
        notifier.onRuns(listOf(run(RunStatus.RUNNING)))

        assertEquals(listOf("Morning started"), titles())
    }

    @Test
    fun `the notice stays after the run is over, so a short run is not missed`() {
        notifier.onRuns(listOf(run(RunStatus.RUNNING, trigger = "event")))
        notifier.onRuns(listOf(run(RunStatus.SUCCEEDED, trigger = "event")))

        assertEquals(listOf("Morning started"), titles())
    }

    @Test
    fun `the next run of the same task takes the place of the last notice`() {
        notifier.onRuns(listOf(run(RunStatus.RUNNING)))
        notifier.onRuns(listOf(run(RunStatus.RUNNING).copy(runId = "r2")))

        assertEquals(listOf("Morning started"), titles())
    }

    @Test
    fun `a run already over when first seen says nothing`() {
        notifier.onRuns(listOf(run(RunStatus.FAILED)))

        assertEquals(emptyList<String>(), titles())
    }
}
