package app.autohost.notify

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import app.autohost.core.engine.orchestrator.RunRecord
import app.autohost.core.model.RunStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RunOutcomeNotifierTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val notifier = RunOutcomeNotifier(context)

    private fun run(status: RunStatus, trigger: String = "event", reason: String? = null, runId: String = "r1") = RunRecord(
        runId = runId,
        taskId = "app.autohost.macro.morning",
        taskName = "Morning",
        profileId = null,
        status = status,
        triggerType = trigger,
        startedAtMs = 0L,
        reason = reason,
    )

    private fun shown(): List<Notification> =
        shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications

    private fun titles() = shown().map { it.extras.getCharSequence(Notification.EXTRA_TITLE).toString() }

    @Test
    fun `a timed run that reached the end is reported once`() {
        notifier.onRuns(listOf(run(RunStatus.SUCCEEDED)))
        notifier.onRuns(listOf(run(RunStatus.SUCCEEDED)))

        assertEquals(listOf("Morning finished"), titles())
    }

    @Test
    fun `a failure says why in plain words`() {
        notifier.onRuns(listOf(run(RunStatus.FAILED, reason = "A11Y_SERVICE_DISABLED")))

        assertEquals(listOf("Morning did not finish"), titles())
        val text = shown().single().extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(text.startsWith("Accessibility is turned off"))
    }

    @Test
    fun `nothing is said about a run the person started, one still going, or one they cancelled`() {
        notifier.onRuns(
            listOf(
                run(RunStatus.SUCCEEDED, trigger = "manual", runId = "a"),
                run(RunStatus.RUNNING, runId = "b"),
                run(RunStatus.CANCELLED, reason = "USER_CANCELLED", runId = "c"),
            ),
        )

        assertEquals(emptyList<String>(), titles())
    }

    @Test
    fun `a stop the worker was too slow for is still the person's own stop`() {
        notifier.onRuns(listOf(run(RunStatus.CANCELLED, reason = "CANCEL_KILLED")))

        assertEquals(emptyList<String>(), titles())
    }

    @Test
    fun `a lock that stopped a timed run is named, and the general text does not replace it`() {
        notifier.blocked("app.autohost.macro.morning", "Morning", "SECURE_LOCK", alsoNotStarted = true)
        notifier.notStarted("app.autohost.macro.morning", "Morning")

        val text = shown().single().extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(text.startsWith("A secure lock screen"))
    }
}
