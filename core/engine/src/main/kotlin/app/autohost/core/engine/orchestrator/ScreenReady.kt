package app.autohost.core.engine.orchestrator

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The phone's screen, as far as getting it ready for a run needs it. */
interface ScreenPort {
    fun screenOn(): Boolean

    /** The lock screen is showing. */
    fun locked(): Boolean

    /** The phone has a PIN, pattern, password or fingerprint lock. */
    fun secure(): Boolean

    /** Turns the screen on and keeps it on until [rest]. */
    fun wake()

    /** Swipes the lock screen up. */
    fun swipeUp()

    /** Stops keeping the screen on, and locks the phone again when [lockAgain]. */
    fun rest(lockAgain: Boolean)
}

/**
 * S04-06: gets the screen usable for a run that was set for a time and has to read or touch it. A lock that a swipe does not
 * open is never worked around here: the answer is [Result.Blocked] and the run is not started.
 *
 * Every [Result.Ready] must be matched by one [close] when its run has ended. The screen is let go, and locked again if it was
 * opened here, only when the last of them has closed.
 */
class ScreenReady(private val port: ScreenPort) {

    sealed interface Result {
        data object Ready : Result

        /** [reason] is a catalog code. */
        data class Blocked(val reason: String) : Result
    }

    private val mutex = Mutex()
    private var holders = 0
    private var opened = false

    suspend fun open(): Result = mutex.withLock {
        port.wake()
        val result = unlock()
        if (result == Result.Ready) holders += 1 else if (holders == 0) port.rest(lockAgain = false)
        result
    }

    suspend fun close() = mutex.withLock {
        if (holders == 0) return@withLock
        holders -= 1
        if (holders == 0) {
            port.rest(lockAgain = opened)
            opened = false
        }
    }

    private suspend fun unlock(): Result {
        if (!until { port.screenOn() }) return Result.Blocked(LOCKED)
        if (!port.locked()) return Result.Ready
        port.swipeUp()
        if (until { !port.locked() }) {
            opened = true
            return Result.Ready
        }
        return Result.Blocked(if (port.secure()) SECURE else LOCKED)
    }

    private suspend fun until(done: () -> Boolean): Boolean {
        repeat(CHECKS) {
            if (done()) return true
            delay(CHECK_EVERY_MS)
        }
        return done()
    }

    companion object {
        private const val LOCKED = "SCREEN_LOCKED"
        private const val SECURE = "SECURE_LOCK"
        private const val CHECKS = 20
        private const val CHECK_EVERY_MS = 150L
    }
}
