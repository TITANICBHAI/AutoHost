package app.autohost.ui2.chat

import app.autohost.core.common.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * INT-B5: the floating ball's "Ask about this screen" asks the agent chat to open ready for one question about the app that
 * was in front. This holds that one request, in memory, on its way from the ball to the chat.
 *
 * It is in memory on purpose and not an extra on the intent that opens AutoHost: the activity can be started by any app, and
 * a request that turns on "Let the agent look at the screen" must come only from the ball, which is AutoHost's own code. It is
 * also only a prefill (see [AgentChat.forScreenQuestion]): nothing is sent until the person types the question and taps Send,
 * and the pictures switch stays visible and can be turned off first.
 *
 * A request lives for [FRESH_MS] at most and can be taken once, so one that nobody picked up (the app did not come forward)
 * cannot switch anything on later, when the person opens the chat for something else.
 */
class ScreenQuestion(private val clock: Clock) {

    /** [pkg] is the app that was in front, or empty when that could not be told. */
    data class Request(val pkg: String, val atMs: Long)

    private val pending = MutableStateFlow<Request?>(null)

    /** The request waiting for the chat, or null. The chat reads this to notice a new one, then calls [take]. */
    val request: StateFlow<Request?> = pending.asStateFlow()

    /** The ball asks; a request that has not been taken yet is replaced. */
    fun offer(pkg: String) {
        pending.value = Request(pkg, clock.monotonicMs())
    }

    /** The waiting request if it is still fresh. It is forgotten either way, so it can only ever apply once. */
    fun take(): Request? {
        val waiting = pending.value ?: return null
        pending.value = null
        return if (clock.monotonicMs() - waiting.atMs <= FRESH_MS) waiting else null
    }

    companion object {
        /** How long a request waits for the chat to open (a minute is far more than bringing the app forward takes). */
        const val FRESH_MS = 60_000L
    }
}
