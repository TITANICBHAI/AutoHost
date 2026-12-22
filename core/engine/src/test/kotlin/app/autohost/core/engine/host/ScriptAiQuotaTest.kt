package app.autohost.core.engine.host

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** INT-L1 (ADR-113): how often scripts may ask the person's AI model, pure and bounded. */
class ScriptAiQuotaTest {

    @Test fun `a run gets its allowance and no more`() {
        val quota = ScriptAiQuota(perRun = 2, perTaskPerHour = 100)
        assertNotNull(quota.reserve("r", "t", 0L))
        assertNotNull(quota.reserve("r", "t", 1L))
        assertNull(quota.reserve("r", "t", 2L))
        assertNotNull("another run is not affected", quota.reserve("r2", "t", 3L))
    }

    @Test fun `a task gets its hourly allowance across runs, rolling`() {
        val quota = ScriptAiQuota(perRun = 100, perTaskPerHour = 2)
        assertNotNull(quota.reserve("a", "t", 0L))
        assertNotNull(quota.reserve("b", "t", 1_000L))
        assertNull(quota.reserve("c", "t", 3_599_999L))
        assertNotNull("the first place is an hour old", quota.reserve("c", "t", 3_600_000L))
        assertNull("the second is not yet", quota.reserve("d", "t", 3_600_001L))
        assertNotNull("another task has its own hour", quota.reserve("e", "other", 3_600_001L))
    }

    @Test fun `a refused request takes nothing`() {
        val quota = ScriptAiQuota(perRun = 1, perTaskPerHour = 1)
        assertNotNull(quota.reserve("r", "t", 0L))
        repeat(5) { assertNull(quota.reserve("r", "t", 10L)) }
        assertNotNull("an hour later the one place is free again", quota.reserve("r2", "t", 3_600_000L))
    }

    @Test fun `giving a place back restores both counts`() {
        val quota = ScriptAiQuota(perRun = 1, perTaskPerHour = 1)
        val slot = quota.reserve("r", "t", 0L)!!
        assertNull(quota.reserve("r", "t", 1L))
        quota.release(slot)
        assertNotNull("the run has its place back", quota.reserve("r", "t", 2L))
        assertNull("and it is held again", quota.reserve("r", "t", 3L))
    }

    @Test fun `giving a place back twice cannot hand out more than the allowance`() {
        val quota = ScriptAiQuota(perRun = 2, perTaskPerHour = 2)
        val slot = quota.reserve("r", "t", 0L)!!
        quota.release(slot)
        quota.release(slot)
        assertNotNull(quota.reserve("r", "t", 1L))
        assertNotNull(quota.reserve("r", "t", 2L))
        assertNull(quota.reserve("r", "t", 3L))
    }

    @Test fun `it forgets the oldest runs and tasks so memory stays bounded`() {
        val quota = ScriptAiQuota(perRun = 1, perTaskPerHour = 1_000, maxRuns = 2, maxTasks = 2)
        assertNotNull(quota.reserve("run-a", "t", 0L))
        assertNotNull(quota.reserve("run-b", "t", 1L))
        assertNotNull(quota.reserve("run-c", "t", 2L)) // run-a is forgotten here
        assertNotNull("run-a starts again from nothing", quota.reserve("run-a", "t", 3L))
        assertNull("run-c is still remembered", quota.reserve("run-c", "t", 4L))
    }
}
