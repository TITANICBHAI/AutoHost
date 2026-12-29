package app.autohost.capabilities.a11y

import android.accessibilityservice.AccessibilityService

/**
 * S07-03: changes the phone's keyboard through the accessibility service, which Android allows from version 11. The keyboard
 * asked for has to be switched on in Android's keyboard list already; false means the phone did not do it.
 */
class KeyboardSwitch(private val service: () -> AccessibilityService?) {

    fun canSwitch(): Boolean = android.os.Build.VERSION.SDK_INT >= 30 && service() != null

    fun switchTo(id: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 30) return false // written out so Android's lint can see the guard
        val active = service() ?: return false
        return try {
            active.softKeyboardController.switchToInputMethod(id)
        } catch (e: RuntimeException) {
            false
        }
    }
}
