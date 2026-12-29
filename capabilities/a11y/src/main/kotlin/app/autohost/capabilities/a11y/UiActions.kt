package app.autohost.capabilities.a11y

import android.accessibilityservice.AccessibilityService

/**
 * Indirection over the framework touchpoints so [A11yUiProvider]'s routing and argument handling stay
 * unit-testable on the JVM (fakes record the calls; the real impl talks to the service). Handles may be
 * null when a window vanished between snapshot and action — implementations report failure honestly.
 */
interface UiActions {
    fun click(info: android.view.accessibility.AccessibilityNodeInfo?): NodeActions.ClickOutcome
    fun longClick(info: android.view.accessibility.AccessibilityNodeInfo?): NodeActions.ClickOutcome
    fun setText(info: android.view.accessibility.AccessibilityNodeInfo?, text: String): Boolean
    fun paste(info: android.view.accessibility.AccessibilityNodeInfo?): Boolean
    fun tap(x: Float, y: Float): Boolean
    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean
    fun global(key: String): Boolean

    /**
     * P12-07 (A3/RM-A2): the click chains whose coordinate stroke is AWAITED. The default keeps
     * the legacy unawaited chain so JVM fakes (which override the sync methods) keep working and
     * recording; [ServiceUiActions] overrides with the real [GestureInjector.awaitStroke] path.
     */
    suspend fun awaitedClick(info: android.view.accessibility.AccessibilityNodeInfo?): NodeActions.ClickOutcome =
        click(info)

    suspend fun awaitedLongClick(info: android.view.accessibility.AccessibilityNodeInfo?): NodeActions.ClickOutcome =
        longClick(info)

    /** The element that has the input focus now, or null. S07-01. */
    fun focusedField(): android.view.accessibility.AccessibilityNodeInfo? = null

    /**
     * Where the text goes once [clicked] has been clicked. A search bar that is only a button opens the real box somewhere
     * else: then it is that box, if it belongs to one of [packages] (null: any app). See [TypingTarget]. S07-01.
     */
    fun typingTarget(
        clicked: android.view.accessibility.AccessibilityNodeInfo?,
        focusedBefore: android.view.accessibility.AccessibilityNodeInfo?,
        packages: Set<String>?,
    ): android.view.accessibility.AccessibilityNodeInfo? = clicked
}

/** Which element to type into after a click, kept apart from the framework so it can be tested. S07-01. */
internal object TypingTarget {
    /**
     * The clicked element when it is still there and takes text. Otherwise the editable field that now has the focus, but
     * only when our click is what brought it up (the clicked element went away, or the focus moved): a field that already
     * had the focus may be a different one, such as the password box under an "Email" label.
     */
    fun <T> choose(
        clicked: T,
        clickedThere: Boolean,
        clickedEditable: Boolean,
        focusedBefore: T?,
        focusedNow: T?,
        focusedUsable: Boolean,
    ): T = when {
        clickedThere && clickedEditable -> clicked
        focusedNow == null || !focusedUsable -> clicked
        !clickedThere || focusedNow != focusedBefore -> focusedNow
        else -> clicked
    }
}

/** Real implementation: everything goes through the connected service. */
class ServiceUiActions(private val service: () -> AccessibilityService?) : UiActions {

    override fun click(info: android.view.accessibility.AccessibilityNodeInfo?): NodeActions.ClickOutcome {
        val active = service() ?: return NodeActions.ClickOutcome(null, false)
        info ?: return NodeActions.ClickOutcome(null, false)
        return NodeActions.click(active, info)
    }

    override fun longClick(info: android.view.accessibility.AccessibilityNodeInfo?): NodeActions.ClickOutcome {
        val active = service() ?: return NodeActions.ClickOutcome(null, false)
        info ?: return NodeActions.ClickOutcome(null, false)
        return NodeActions.longClick(active, info)
    }

    override suspend fun awaitedClick(info: android.view.accessibility.AccessibilityNodeInfo?): NodeActions.ClickOutcome {
        val active = service() ?: return NodeActions.ClickOutcome(null, false)
        info ?: return NodeActions.ClickOutcome(null, false)
        return NodeActions.awaitedClick(active, info)
    }

    override suspend fun awaitedLongClick(info: android.view.accessibility.AccessibilityNodeInfo?): NodeActions.ClickOutcome {
        val active = service() ?: return NodeActions.ClickOutcome(null, false)
        info ?: return NodeActions.ClickOutcome(null, false)
        return NodeActions.awaitedLongClick(active, info)
    }

    override fun focusedField(): android.view.accessibility.AccessibilityNodeInfo? = try {
        service()?.rootInActiveWindow?.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT)
    } catch (e: RuntimeException) {
        null
    }

    override fun typingTarget(
        clicked: android.view.accessibility.AccessibilityNodeInfo?,
        focusedBefore: android.view.accessibility.AccessibilityNodeInfo?,
        packages: Set<String>?,
    ): android.view.accessibility.AccessibilityNodeInfo? {
        clicked ?: return null
        val there = try {
            clicked.refresh()
        } catch (e: RuntimeException) {
            false
        }
        val now = focusedField()
        val usable = now != null && now.isEditable && (packages == null || now.packageName?.toString() in packages)
        return TypingTarget.choose(clicked, there, there && clicked.isEditable, focusedBefore, now, usable)
    }

    override fun setText(info: android.view.accessibility.AccessibilityNodeInfo?, text: String): Boolean {
        info ?: return false
        return NodeActions.setText(info, text)
    }

    override fun paste(info: android.view.accessibility.AccessibilityNodeInfo?): Boolean {
        info ?: return false
        return NodeActions.paste(info)
    }

    override fun tap(x: Float, y: Float): Boolean {
        val active = service() ?: return false
        return Gestures.tap(active, x, y)
    }

    override fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
        val active = service() ?: return false
        return Gestures.swipe(active, x1, y1, x2, y2, durationMs)
    }

    override fun global(key: String): Boolean {
        val active = service() ?: return false
        return GlobalActions.perform(active, key)
    }
}

/** Where "did the UI stop changing" comes from (A11yBridge tracks window events). */
fun interface WindowChangeSource {
    fun lastChangeMs(): Long
}
