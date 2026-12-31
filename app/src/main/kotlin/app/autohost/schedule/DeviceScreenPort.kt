package app.autohost.schedule

import android.content.Context
import app.autohost.capabilities.a11y.A11yBridge
import app.autohost.capabilities.a11y.LockScreenActions
import app.autohost.capabilities.screen.KeyguardHelper
import app.autohost.capabilities.screen.ScreenOnActivity
import app.autohost.capabilities.screen.WakeHelper
import app.autohost.core.engine.orchestrator.ScreenPort

/** S04-06: the phone behind [app.autohost.core.engine.orchestrator.ScreenReady]. */
class DeviceScreenPort(private val context: Context) : ScreenPort {

    private val keyguard = KeyguardHelper(context)
    private val wakeLock = WakeHelper(context)

    override fun screenOn(): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive

    override fun locked(): Boolean = keyguard.isLocked()

    override fun secure(): Boolean = keyguard.isSecure()

    override fun wake() {
        // Released first: a lock already held does not turn a screen back on.
        wakeLock.release()
        wakeLock.acquire("run", LIMIT_MS)
    }

    override fun wakeAgain() {
        // Refused by some phones; ScreenReady looks at the screen to find out.
        runCatching { ScreenOnActivity.show(A11yBridge.service.value ?: context) }
    }

    override fun wakeDone() {
        ScreenOnActivity.close()
    }

    override fun swipeUp() {
        LockScreenActions.swipeUp()
    }

    override fun typePin(pin: String): Boolean = LockScreenActions.typePin(pin)

    override fun rest(lockAgain: Boolean) {
        wakeLock.release()
        if (lockAgain) LockScreenActions.lockNow()
    }

    companion object {
        /** The screen is not held longer than this for one run; Android drops the lock by itself after it. */
        const val LIMIT_MS = 30 * 60_000L
    }
}
