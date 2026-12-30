package app.autohost.capabilities.a11y

import android.os.Build
import android.os.Bundle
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
     * Types [secret], a PIN or a password, on the lock screen and confirms it. It goes only into the system's own window, never
     * another app's: on a keypad with all ten digit keys, or into a password box. False, with nothing sent, when there is
     * neither or the SIM card is the one asking.
     */
    fun typePin(secret: String): Boolean {
        val service = A11yBridge.service.value ?: return false
        val roots = (listOfNotNull(service.rootInActiveWindow) + service.windows.mapNotNull { it.root })
            .filter { it.packageName?.toString() == SYSTEM_UI }
        if (roots.any { root -> LockScreenPolicy.asksForTheSim { byId(root, it) != null } }) return false
        return LockScreenPolicy.ways(secret).any { way ->
            when (way) {
                LockScreenPolicy.Way.KEYPAD -> roots.any { pressKeys(it, secret) }
                LockScreenPolicy.Way.PASSWORD_BOX -> roots.any { fillBox(it, secret) }
            }
        }
    }

    private fun pressKeys(root: AccessibilityNodeInfo, pin: String): Boolean {
        val keys = ('0'..'9').associateWith { digitKey(root, it) }
        if (keys.values.any { it == null }) return false
        // A refused press leaves the PIN half typed, so it is not confirmed.
        if (pin.all { keys[it]?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }) {
            // Some phones confirm by themselves after the last digit and have no such key.
            enterKey(root)?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        return true
    }

    /**
     * False when nothing was sent to the phone to check: no box, or no way to confirm what was put in it, and then it is emptied
     * again. Android 10 has no "enter" for a box, so there the screen needs an Enter button of its own.
     */
    private fun fillBox(root: AccessibilityNodeInfo, password: String): Boolean {
        val box = byId(root, "passwordEntry") ?: passwordBox(root) ?: return false
        if (!box.isPassword || !box.isEditable) return false
        box.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (!setText(box, password)) return false
        box.refresh()
        // Android answers "done" to its enter action even when the box is not focused and nothing happened, so focus first.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && box.isFocused &&
            box.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        ) {
            return true
        }
        if (enterKey(root)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return true
        setText(box, "")
        return false
    }

    private fun setText(box: AccessibilityNodeInfo, text: String): Boolean = box.performAction(
        AccessibilityNodeInfo.ACTION_SET_TEXT,
        Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) },
    )

    private fun enterKey(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        byId(root, "key_enter") ?: labelled(root, "Enter")

    private fun passwordBox(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val waiting = ArrayDeque(listOf(root))
        while (waiting.isNotEmpty()) {
            val node = waiting.removeFirst()
            if (node.isPassword && node.isEditable) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let { waiting.add(it) }
        }
        return null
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
