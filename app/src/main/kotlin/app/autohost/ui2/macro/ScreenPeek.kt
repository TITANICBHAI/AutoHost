package app.autohost.ui2.macro

import app.autohost.core.common.Clock
import app.autohost.core.model.UiNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    private val onCaptured: (Int) -> Unit = {},
    private val screenSize: () -> Pair<Int, Int> = { 0 to 0 },
) {
    private val lock = Any()
    private var job: Job? = null
    private var snapshot: List<UiNode> = emptyList()
    private var snapshotSize: Pair<Int, Int> = 0 to 0
    private var startedMs: Long = 0L
    private var app: String = ""
    private val awaiting = MutableStateFlow(false)

    // A timed capture: when it is due (0 = no timer) and whether the screen is now kept as it was.
    private var captureAtMs: Long = 0L
    private var frozen = false
    private val captures = MutableStateFlow(0)

    /** Goes up by one each time a timed capture keeps a screen, so the editor knows to show the list. */
    val captureCount: StateFlow<Int> = captures.asStateFlow()

    /**
     * INT-B4: true from the moment a watch starts until the person has been shown the list (or the watch ends): the time they
     * are away from AutoHost, looking for the screen, and need a way back. The floating "Back to AutoHost" ball follows it.
     */
    val awaitingReturn: StateFlow<Boolean> = awaiting.asStateFlow()

    /** The app being watched, or empty when nothing is. */
    val watching: String get() = synchronized(lock) { app }

    /**
     * Starts watching [pkg] and opens it; a watch that was already running stops first. With [captureAfterMs] above zero the
     * screen in the app at that moment is kept and [onCaptured] is told how many things on it can be picked; if the app has
     * shown nothing by then, the first screen it shows afterwards is the one kept.
     */
    fun start(pkg: String, captureAfterMs: Long = 0L): PeekStart {
        if (pkg.isBlank()) return PeekStart.NO_APP
        if (!ready()) return PeekStart.NEEDS_ACCESSIBILITY
        synchronized(lock) {
            job?.cancel()
            snapshot = emptyList()
            app = pkg
            startedMs = clock.monotonicMs()
            captureAtMs = if (captureAfterMs > 0L) startedMs + captureAfterMs else 0L
            frozen = false
            awaiting.value = true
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
            // a captured screen is not overwritten; the watch only waits out its time limit
            if (frozen) return true
            app
        }
        // reading the screen is the slow part, so it happens outside the lock
        val nodes = if (foreground() == pkg) read(pkg) else emptyList()
        // asked while the app is in front: the person may turn the phone back before they look at the map
        val size = if (nodes.isNotEmpty()) screenSize() else 0 to 0
        var captured = 0
        synchronized(lock) {
            // stopped, or replaced by another app, while the screen was being read
            if (app != pkg) return false
            if (frozen) return true
            if (nodes.isNotEmpty()) {
                snapshot = nodes.take(MAX_NODES)
                snapshotSize = size
            }
            if (captureAtMs > 0L && clock.monotonicMs() >= captureAtMs) {
                captured = ElementPicker.rows(snapshot).size
                if (captured > 0) {
                    frozen = true
                    captures.value += 1
                }
            }
        }
        if (captured > 0) onCaptured(captured)
        return true
    }

    /** The newest snapshot of the watched app (empty until the app has been seen). */
    fun latest(): List<UiNode> = synchronized(lock) { snapshot }

    /** How big the whole screen was when [latest] was read, so a map of it keeps everything in place; (0, 0) when unknown. */
    fun latestScreenSize(): Pair<Int, Int> = synchronized(lock) { snapshotSize }

    /**
     * INT-B4: the person is back in AutoHost with the list in front of them. The watch goes on (the pick still needs what was
     * seen), but nothing needs to bring them back any more.
     */
    fun returned() {
        // the list is in front of them, so a timer still running has nothing left to do
        synchronized(lock) { captureAtMs = 0L }
        awaiting.value = false
    }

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
        snapshotSize = 0 to 0
        captureAtMs = 0L
        frozen = false
        awaiting.value = false
    }

    companion object {
        const val POLL_MS = 800L

        /** Ten minutes is plenty to open a screen and come back; after that the snapshot is dropped. */
        const val MAX_WATCH_MS = 10 * 60 * 1000L

        /** A snapshot keeps at most this many nodes, like the inspector's reader. */
        const val MAX_NODES = 600
    }
}
