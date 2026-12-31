package app.autohost.capabilities.screen

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import java.lang.ref.WeakReference

/**
 * S09-11: a clear window that asks for the screen to be turned on, for phones where the wake lock alone does not do it. It
 * shows nothing and does not dismiss the lock. Android lets an app with a running accessibility service open it from the
 * background; a maker's own pop-up restriction may still stop it, which the caller finds out by looking at the screen.
 */
class ScreenOnActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        shown = WeakReference(this)
        handler.postDelayed({ finish() }, TIMEOUT_MS)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        const val TIMEOUT_MS = 3_000L

        @Volatile
        private var shown: WeakReference<ScreenOnActivity>? = null

        fun show(context: Context) {
            context.startActivity(
                Intent(context, ScreenOnActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        }

        /** Gets out of the way of the next step. True when there was a window to close. */
        fun close(): Boolean {
            val activity = shown?.get() ?: return false
            shown = null
            activity.runOnUiThread { activity.finish() }
            return true
        }
    }
}
