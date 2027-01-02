package app.autohost.bridge

import app.autohost.core.engine.orchestrator.InMemoryRunStore
import app.autohost.core.engine.orchestrator.RunRecord
import app.autohost.core.model.RunStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReconcilerTest {

    private val live = InMemoryRunStore()

    @Test
    fun `a run an alarm has just started is not taken for one a crash left behind`() {
        live.create(RunRecord(runId = "new", taskId = "t", taskName = "Task", profileId = null, status = RunStatus.RUNNING, startedAtMs = 0L))

        assertFalse(CrashReconciler.isOrphan("new", live))
        assertTrue(CrashReconciler.isOrphan("from-before-the-restart", live))
    }
}
