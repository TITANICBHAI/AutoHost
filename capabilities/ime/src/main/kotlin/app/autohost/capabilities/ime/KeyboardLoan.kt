package app.autohost.capabilities.ime

/**
 * S07-03: lends the phone's keyboard to AutoHost for one typing or clipboard job and then gives it back, so the person can
 * keep their own keyboard. Android 11 lets an accessibility service change the keyboard; before that the person has to
 * choose AutoHost's keyboard themselves, and [use] only works while they have.
 *
 * [use] blocks: call it from a worker thread, never the main thread (the keyboard starts on the main thread).
 */
class KeyboardLoan(
    private val keyboards: Keyboards,
    /** True once AutoHost's keyboard is running and can do the job. */
    private val ready: () -> Boolean,
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
) {

    /** What the phone says about its keyboards. */
    interface Keyboards {
        /** The id of AutoHost's keyboard when it is switched on in Android's keyboard list, else null. */
        fun ownId(): String?

        /** The id of the keyboard in use, or null when unknown. */
        fun currentId(): String?

        /** Whether AutoHost may change the keyboard by itself right now (Android 11 or newer, accessibility on). */
        fun canSwitch(): Boolean

        fun switchTo(id: String): Boolean
    }

    /** Whether [use] has a chance: AutoHost's keyboard is in use, or it is switched on and can be borrowed. */
    fun available(): Boolean {
        val own = keyboards.ownId() ?: return false
        return keyboards.currentId() == own || keyboards.canSwitch()
    }

    /**
     * Runs [job] with AutoHost's keyboard, or returns null when the keyboard cannot be had. The keyboard that was in use
     * before comes back afterwards, also when [job] fails.
     */
    @Synchronized
    fun <T : Any> use(job: () -> T): T? {
        val own = keyboards.ownId() ?: return null
        val previous = keyboards.currentId()
        if (previous == own) return job()
        // Without knowing which keyboard to give back, do not take it.
        if (previous.isNullOrEmpty() || !keyboards.canSwitch() || !keyboards.switchTo(own)) return null
        try {
            var waited = 0L
            while (!ready()) {
                if (waited >= START_WAIT_MS) return null
                pause(POLL_MS)
                waited += POLL_MS
            }
            pause(SETTLE_MS) // the new keyboard is handed the focused box just after it starts
            return job()
        } finally {
            keyboards.switchTo(previous)
        }
    }

    internal companion object {
        const val START_WAIT_MS = 3_000L
        const val POLL_MS = 50L
        const val SETTLE_MS = 300L
    }
}
