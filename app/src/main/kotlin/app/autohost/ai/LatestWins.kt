package app.autohost.ai

/**
 * INT-L0: holds the answer of the read that STARTED last. Two reads of the same thing can finish in either order (the
 * start-up read of the saved AI settings, and a refresh from the AI settings screen), and the one that finishes last is not
 * always the newest. Each read takes a number with [start] before it looks at anything, and [publish] keeps a result only when
 * its number is higher than the one showing, so a slower, older read can never put an old answer back. Pure, no Android.
 */
class LatestWins<T>(initial: T) {
    private val lock = Any()
    private var started = 0L
    private var published = 0L

    @Volatile
    var value: T = initial
        private set

    /** Take a number before reading. Later calls get higher numbers. */
    fun start(): Long = synchronized(lock) { ++started }

    /** Keeps [result] only when [ticket] is newer than the answer showing; true when it was kept. */
    fun publish(ticket: Long, result: T): Boolean = synchronized(lock) {
        if (ticket > published) {
            published = ticket
            value = result
            true
        } else {
            false
        }
    }
}
