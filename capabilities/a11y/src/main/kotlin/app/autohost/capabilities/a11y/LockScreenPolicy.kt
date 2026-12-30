package app.autohost.capabilities.a11y

/** What may be typed where on the lock screen, apart from the Android calls in [LockScreenActions]. */
object LockScreenPolicy {

    /** AOSP's SIM PIN and PUK screens, and the box on each. */
    private val SIM_SCREENS = listOf("simPinEntry", "pukEntry", "keyguard_sim_pin_view", "keyguard_sim_puk_view")

    /**
     * True when the SIM card, not the phone, is asking. Those screens have the same keys as the phone's lock, and wrong tries
     * there lock the SIM card, so nothing is typed. [shows] says whether the lock screen has the view with that id.
     */
    fun asksForTheSim(shows: (id: String) -> Boolean): Boolean = SIM_SCREENS.any(shows)
}
