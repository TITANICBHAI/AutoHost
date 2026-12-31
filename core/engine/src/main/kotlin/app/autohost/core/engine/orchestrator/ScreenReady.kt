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

    /** S09-11: a second way to turn the screen on, for when [wake] did not. */
    fun wakeAgain() = Unit

    /** S09-11: clears away whatever [wakeAgain] showed. */
    fun wakeDone() = Unit

    /** Swipes the lock screen up. */
    fun swipeUp()

    /**
     * Sends [pin], a PIN or a password, to the lock screen. False when there is nowhere to put it, and then nothing was sent to
     * be checked.
     */
    fun typePin(pin: String): Boolean

    /** Stops keeping the screen on, and locks the phone again when [lockAgain]. */
    fun rest(lockAgain: Boolean)
}

/**
 * S04-07: the lock PIN or password the person chose to save for timed runs. It is marked before it is typed and unmarked only
 * once it is known to be good or was never typed, so a wrong one is tried once and never again, even if the app dies in
 * between.
 */
interface UnlockPin {
    /** The PIN or password to try, or null when none is saved or the saved one is marked. */
    fun pin(): String?

    /** It is about to be typed. */
    fun trying()

    /** It opened the phone, or was not typed after all. */
    fun settled()
}

/**
 * S04-06/07: gets the screen usable for a run that was set for a time and has to read or touch it. A lock that a swipe does not
 * open is opened only with the PIN the person saved for this, typed once. Otherwise the answer is [Result.Blocked] and the run
 * is not started.
 *
 * Every [Result.Ready] must be matched by one [close] when its run has ended. The screen is let go, and locked again if it was
 * opened here, only when the last of them has closed.
 */
class ScreenReady(private val port: ScreenPort, private val saved: UnlockPin) {

    sealed interface Result {
        data object Ready : Result

        /** [reason] is a catalog code. */
        data class Blocked(val reason: String) : Result
    }

    private val mutex = Mutex()
    private var holders = 0
    private var opened = false

    suspend fun open(): Result = mutex.withLock {
        val wasLocked = port.locked()
        port.wake()
        var ready = false
        try {
            val result = unlock()
            ready = result == Result.Ready
            if (ready) holders += 1
            result
        } finally {
            // Also when the call is cancelled half way: nothing stays held on, and a phone this opened is locked again.
            if (!ready && holders == 0) port.rest(lockAgain = wasLocked && !port.locked())
        }
    }

    /** The person asked for the phone to stay open: the last [close] lets the screen go without locking it. */
    suspend fun keepUnlocked() = mutex.withLock { opened = false }

    suspend fun close() = mutex.withLock {
        if (holders == 0) return@withLock
        holders -= 1
        if (holders == 0) {
            port.rest(lockAgain = opened)
            opened = false
        }
    }

    private suspend fun unlock(): Result {
        if (!until { port.screenOn() }) {
            port.wakeAgain()
            val on = until { port.screenOn() }
            port.wakeDone()
            if (!on) return Result.Blocked(LOCKED)
            delay(CHECK_EVERY_MS * 2) // the window has to be gone before the lock screen is touched
        }
        if (!port.locked()) return Result.Ready
        port.swipeUp()
        val pin = if (port.secure()) saved.pin() else null
        if (pin == null) {
            if (until { !port.locked() }) return openedHere()
            return Result.Blocked(if (port.secure()) SECURE else LOCKED)
        }
        saved.trying()
        var typed = false
        // The keypad takes a moment to appear; a phone that opens by itself (trusted place or watch) needs no PIN.
        until {
            if (!port.locked()) return@until true
            typed = port.typePin(pin)
            typed
        }
        if (until { !port.locked() }) {
            saved.settled()
            return openedHere()
        }
        if (typed) return Result.Blocked(REFUSED)
        saved.settled()
        return Result.Blocked(SECURE)
    }

    private fun openedHere(): Result {
        opened = true
        return Result.Ready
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
        private const val REFUSED = "UNLOCK_PIN_REFUSED"
        private const val CHECKS = 20
        private const val CHECK_EVERY_MS = 150L
    }
}
