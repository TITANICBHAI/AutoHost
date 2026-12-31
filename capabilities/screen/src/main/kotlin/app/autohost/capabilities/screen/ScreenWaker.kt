package app.autohost.capabilities.screen

import kotlinx.coroutines.delay

/** S09-11: turning the screen on and checking that it did. */
object ScreenWaker {
    const val LOOK_EVERY_MS = 100L
    const val LOOKS = 15

    /** True once [isOn] says so. Each of [ways] is tried in turn and given [LOOKS] looks to take effect. */
    suspend fun wake(
        isOn: () -> Boolean,
        ways: List<() -> Unit>,
        pause: suspend (Long) -> Unit = { delay(it) },
    ): Boolean {
        if (isOn()) return true
        for (way in ways) {
            runCatching { way() } // a way the phone refuses must not stop the next one
            repeat(LOOKS) {
                pause(LOOK_EVERY_MS)
                if (isOn()) return true
            }
        }
        return false
    }
}
