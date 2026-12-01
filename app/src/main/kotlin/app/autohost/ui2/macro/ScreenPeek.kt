package app.autohost.ui2.macro

import app.autohost.core.common.Clock
import app.autohost.core.model.UiNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** How a [ScreenPeek.start] went, in the words the editor needs. */
enum class PeekStart {
    /** Watching, and the app was opened for the person. */
    OPENED,

    /** Watching, but the app could not be opened from here; the person opens it themselves. */
    OPEN_IT_YOURSELF,

    /** The accessibility service is off, so nothing can be seen. Nothing started. */
    NEEDS_ACCESSIBILITY,

    /** No app was chosen yet. Nothing started. */
    NO_APP,
}

/**
 * INT-N2: lets a person show AutoHost a screen of another app and pick an element on it from a list, instead of typing the
 * words. While it watches one app it keeps the newest accessibility snapshot of that app (read a little under once a second,
 * and only while that app is in front). The snapshot stays in memory: it is dropped when the person picks, cancels, starts
 * watching another app, or [MAX_WATCH_MS] pass, and nothing from it is logged or sent anywhere.
 *
 * Everything the phone provides comes in as a function, so the rules are unit-tested without a phone: [ready] says whether
 * the accessibility service is on, [foreground] names the app in front, [read] returns that app's nodes, [openApp] opens an app.
 */
class ScreenPeek(
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val ready: () -> Boolean,
    private val foreground: () -> String,
    private val read: (String) -> List<UiNode>,
    private val openApp: (String) -> Boolean,
    private val pollMs: Long = POLL_MS,
) {
    private val lock = Any()
    private var job: Job? = null
    private var snapshot: List<UiNode> = emptyList()
    private var startedMs: Long = 0L
    private var app: String = ""

    /** The app being watched, or empty when nothing is. */
    val watching: String get() = synchronized(lock) { app }

    /** Starts watching [pkg] and opens it; a watch that was already running stops first. */
    fun start(pkg: String): PeekStart {
        if (pkg.isBlank()) return PeekStart.NO_APP
        if (!ready()) return PeekStart.NEEDS_ACCESSIBILITY
        synchronized(lock) {
            job?.cancel()
            snapshot = emptyList()
            app = pkg
            startedMs = clock.monotonicMs()
            job = scope.launch {
                while (isActive && sample()) delay(pollMs)
            }
        }
        return if (openApp(pkg)) PeekStart.OPENED else PeekStart.OPEN_IT_YOURSELF
    }

    /**
     * One look: keeps the app's nodes when it is in front and has any. Returns false when the watch is over (stopped, or too
     * old), which also drops what was kept. The polling loop calls this; tests call it directly.
     */
    fun sample(): Boolean {
        val pkg = synchronized(lock) {
            if (app.isEmpty()) return false
            if (clock.monotonicMs() - startedMs >= MAX_WATCH_MS) {
                dropLocked()
                return false
            }
            app
        }
        // reading the screen is the slow part, so it happens outside the lock
        val nodes = if (foreground() == pkg) read(pkg) else emptyList()
        synchronized(lock) {
            // stopped, or replaced by another app, while the screen was being read
            if (app != pkg) return false
            if (nodes.isNotEmpty()) snapshot = nodes.take(MAX_NODES)
        }
        return true
    }

    /** The newest snapshot of the watched app (empty until the app has been seen). */
    fun latest(): List<UiNode> = synchronized(lock) { snapshot }

    /** Stops watching and forgets what was seen. */
    fun stop() {
        synchronized(lock) {
            job?.cancel()
            dropLocked()
        }
    }

    private fun dropLocked() {
        job = null
        app = ""
        snapshot = emptyList()
    }

    companion object {
        const val POLL_MS = 800L

        /** Ten minutes is plenty to open a screen and come back; after that the snapshot is dropped. */
        const val MAX_WATCH_MS = 10 * 60 * 1000L

        /** A snapshot keeps at most this many nodes, like the inspector's reader. */
        const val MAX_NODES = 600
    }
}
