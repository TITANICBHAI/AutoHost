package app.autohost.schedule

import android.content.Context
import android.os.PowerManager
import app.autohost.core.engine.orchestrator.RunRecord
import app.autohost.core.model.RunStatus

/**
 * Keeps the processor awake while a run is going: the run foreground service alone does not, so with the screen off a run
 * could stall half way. S09-11: that includes one started by hand, which may lock the screen or be left to wait. A run
 * started by hand that is paused or waiting for the person holds nothing. The lock lasts [LIMIT_MS] from the last change to
 * any run, so it cannot be left behind.
 */
class RunAwake(private val context: Context) {

    private val lock by lazy {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AutoHost:run").apply { setReferenceCounted(false) }
    }

    fun update(runs: List<RunRecord>) {
        if (runs.any { needsProcessor(it) }) {
            lock.acquire(LIMIT_MS)
        } else if (lock.isHeld) {
            lock.release()
        }
    }

    private fun needsProcessor(run: RunRecord): Boolean =
        run.active && (UnattendedRuns.isOne(run) || run.status == RunStatus.STARTING || run.status == RunStatus.RUNNING)

    companion object {
        const val LIMIT_MS = 10 * 60_000L
    }
}
