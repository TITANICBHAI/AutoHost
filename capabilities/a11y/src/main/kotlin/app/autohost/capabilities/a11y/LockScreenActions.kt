package app.autohost.capabilities.a11y

/**
 * S04-06: what the accessibility service does to the lock screen before and after a timed run. It goes to the service directly,
 * not through the broker: tasks can't reach it, and it works on the system's own window, which no task is granted.
 */
object LockScreenActions {

    /** Swipes from near the bottom to near the top. False when the service is not connected or Android refused. */
    fun swipeUp(): Boolean {
        val service = A11yBridge.service.value ?: return false
        val screen = service.resources.displayMetrics
        val x = screen.widthPixels / 2f
        return Gestures.swipe(service, x, screen.heightPixels * FROM, x, screen.heightPixels * TO, SWIPE_MS)
    }

    /** Locks the phone, the same as pressing the power button. */
    fun lockNow(): Boolean {
        val service = A11yBridge.service.value ?: return false
        return GlobalActions.perform(service, GlobalActions.LOCK)
    }

    private const val FROM = 0.85f
    private const val TO = 0.15f
    private const val SWIPE_MS = 250L
}
