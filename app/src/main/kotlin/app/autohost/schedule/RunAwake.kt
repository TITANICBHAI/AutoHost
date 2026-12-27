package app.autohost.schedule

import android.content.Context
import android.os.PowerManager
import app.autohost.core.engine.orchestrator.RunRecord

/**
 * Keeps the processor awake while an unattended run is going: the run foreground service alone does not, so with the screen
 * off a timed run could stall half way. The lock lasts [LIMIT_MS] from the last change to any run, so it cannot be left
 * behind.
 */
class RunAwake(private val context: Context) {

    private val lock by lazy {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AutoHost:run").apply { setReferenceCounted(false) }
    }

    fun update(runs: List<RunRecord>) {
        if (runs.any { it.active && UnattendedRuns.isOne(it) }) {
            lock.acquire(LIMIT_MS)
        } else if (lock.isHeld) {
            lock.release()
        }
    }

    companion object {
        const val LIMIT_MS = 10 * 60_000L
    }
}
