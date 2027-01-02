package app.autohost.receiver

import android.content.Context
import android.os.PowerManager
import kotlinx.coroutines.Job

/**
 * An alarm keeps the processor awake only while `onReceive` is running, and the run is started after `onReceive` has
 * returned. With the screen off the phone could go back to sleep in between, so a wake lock covers the hand-over.
 */
object AlarmAwake {

    /** Long enough for a cold start and a start that waits its turn; Android drops the lock by itself after this. */
    const val LIMIT_MS = 60_000L

    /** Holds the processor awake until [work] ends, however it ends. */
    fun holdUntil(context: Context, work: Job) {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AutoHost:alarm")
        lock.setReferenceCounted(false)
        lock.acquire(LIMIT_MS)
        work.invokeOnCompletion { if (lock.isHeld) lock.release() }
    }
}
