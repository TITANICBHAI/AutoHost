package app.autohost.core.common

/**
 * AH-D3: which of [count] worker processes are free. A process holds one run: a second would share the first one's globals and
 * token, and die when the first one ends. The slot freed longest ago is given out first, so one whose process is still exiting
 * is left alone as long as there is another.
 */
class WorkerSlots(count: Int) {

    private val free = ArrayDeque((0 until count).toList())

    /** One run's hold on a slot. */
    inner class Lease(val slot: Int) {
        private var held = true

        /** Frees the slot; a second call does nothing, so an old run can't free a slot another has taken since. */
        fun release() {
            synchronized(this@WorkerSlots) {
                if (held) {
                    held = false
                    free.addLast(slot)
                }
            }
        }
    }

    /** A free slot, or null when every one is in use. */
    @Synchronized
    fun take(): Lease? = free.removeFirstOrNull()?.let { Lease(it) }
}
