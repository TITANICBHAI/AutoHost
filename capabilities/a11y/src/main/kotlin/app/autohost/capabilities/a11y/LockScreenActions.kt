package app.autohost.capabilities.a11y

import android.view.accessibility.AccessibilityNodeInfo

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

    /**
     * Types [pin] on the lock screen's keypad and confirms it. Keys are pressed only in the system's own window, never another
     * app's, and only when all ten digit keys are there. False, with nothing pressed, when there is no such keypad or the SIM
     * card is the one asking.
     */
    fun typePin(pin: String): Boolean {
        val service = A11yBridge.service.value ?: return false
        val roots = (listOfNotNull(service.rootInActiveWindow) + service.windows.mapNotNull { it.root })
            .filter { it.packageName?.toString() == SYSTEM_UI }
        if (roots.any { root -> LockScreenPolicy.asksForTheSim { byId(root, it) != null } }) return false
        for (root in roots) {
            val keys = ('0'..'9').associateWith { digitKey(root, it) }
            if (keys.values.any { it == null }) continue
            // A refused press leaves the PIN half typed, so it is not confirmed.
            if (pin.all { keys[it]?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }) {
                // Some phones confirm by themselves after the last digit and have no such key.
                (byId(root, "key_enter") ?: labelled(root, "Enter"))?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            return true
        }
        return false
    }

    /** AOSP's keys have ids; other makers' keypads are found by the digit they show. */
    private fun digitKey(root: AccessibilityNodeInfo, digit: Char): AccessibilityNodeInfo? =
        byId(root, "key$digit") ?: labelled(root, digit.toString())

    private fun byId(root: AccessibilityNodeInfo, id: String): AccessibilityNodeInfo? =
        root.findAccessibilityNodeInfosByViewId("$SYSTEM_UI:id/$id").firstOrNull()

    /** The pressable thing whose own words, or a child's, are exactly [label]. */
    private fun labelled(root: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        val waiting = ArrayDeque(listOf(root))
        while (waiting.isNotEmpty()) {
            val node = waiting.removeFirst()
            if (node.text?.toString() == label || node.contentDescription?.toString() == label) {
                var pressable: AccessibilityNodeInfo? = node
                while (pressable != null && !pressable.isClickable) pressable = pressable.parent
                if (pressable != null) return pressable
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { waiting.add(it) }
        }
        return null
    }

    private const val SYSTEM_UI = "com.android.systemui"
    private const val FROM = 0.85f
    private const val TO = 0.15f
    private const val SWIPE_MS = 250L
}
