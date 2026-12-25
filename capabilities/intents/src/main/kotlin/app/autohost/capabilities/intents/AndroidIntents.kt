package app.autohost.capabilities.intents

import android.content.Context
import android.content.Intent

/**
 * The Android side of `device.intent` (P8-06): starts activities with FLAG_ACTIVITY_NEW_TASK and
 * sends broadcasts through the app context. Results are honest about being unverified — actual
 * foreground verification is `device.app.launch`'s job (S2 chain), this capability just dispatches.
 */
object AndroidIntents {

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var preferredActivityContext: (() -> Context?)? = null

    /**
     * [preferredActivityContext] is asked at every activity start and returns the context to start it from when there is
     * one right now: the app passes the accessibility service's context while the service is connected, the same context
     * `device.app launch` starts apps from (INT-N4c). It is a supplier because the service connects and disconnects.
     * Whether Android lets that context start an activity while AutoHost is not in front is not verified; the
     * application context stays as the fallback.
     */
    fun init(context: Context, preferredActivityContext: (() -> Context?)? = null) {
        appContext = context.applicationContext
        this.preferredActivityContext = preferredActivityContext
    }

    fun startActivity(builder: (Intent) -> Intent): Boolean =
        startFromFirstThatWorks(ActivityContexts.inOrder(preferredActivityContext, appContext)) { context ->
            context.startActivity(builder(Intent()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

    fun broadcast(builder: (Intent) -> Intent): Boolean = try {
        val context = appContext ?: return false
        context.sendBroadcast(builder(Intent()))
        true
    } catch (e: RuntimeException) {
        false
    }
}

/** Which contexts an activity start tries, best first (pure, so the order is testable without Android). */
internal object ActivityContexts {
    /** The preferred context when it exists right now, then the fallback. */
    fun <C : Any> inOrder(preferred: (() -> C?)?, fallback: C?): List<C> = listOfNotNull(preferred?.invoke(), fallback)
}

/**
 * Tries [start] on each candidate in order and stops at the first that does not throw. A start that threw did not
 * happen, so trying the next candidate cannot start the activity twice. No candidates, or all of them throwing, is false.
 */
internal fun <C : Any> startFromFirstThatWorks(candidates: List<C>, start: (C) -> Unit): Boolean {
    for (candidate in candidates) {
        try {
            start(candidate)
            return true
        } catch (e: RuntimeException) {
            // this context could not start it (for example a service that is going away); try the next one
        }
    }
    return false
}
