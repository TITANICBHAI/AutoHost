package app.autohost.capabilities.a11y

/**
 * INT-B4b: a window-state event that comes from one of AutoHost's own floating windows (the ball, the run strip) is not "the
 * app in front". Those windows are the service's own, drawn over whatever app the person is using; if one of them were noted
 * as the foreground, the tracker would say AutoHost is in front while another app is, and everything that waits for the
 * watched app to be in front (picking from the screen, a run's checks) would wait for ever.
 *
 * Whether Android delivers such events for a service's own overlay windows was not checked on a phone; this keeps the
 * foreground right either way. The test is the event's class: an overlay window's root is a plain framework layout
 * (`android.widget.FrameLayout`, `android.widget.LinearLayout`, `android.view.ViewGroup`), while AutoHost's own screens report
 * their activity (`app.autohost.MainActivity`) or a Compose or app dialog class, which are kept. An event from any other
 * package is never ignored.
 */
object OwnWindowEvents {

    private val FRAMEWORK_LAYOUT_PREFIXES = listOf("android.widget.", "android.view.")

    /** True when the event is from [ownPackage] and its class is a plain framework view, i.e. one of our floating windows. */
    fun isOwnFloatingWindow(eventPackage: String?, ownPackage: String, className: String?): Boolean {
        if (eventPackage == null || eventPackage != ownPackage) return false
        if (className == null) return false
        return FRAMEWORK_LAYOUT_PREFIXES.any { className.startsWith(it) }
    }
}
