package app.autohost

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display

/**
 * The size, in pixels, of the whole screen as it is turned right now. A gesture is drawn on the whole screen (the status and
 * navigation bars included) and a phone can be turned while a task runs, so this is asked again each time it is needed.
 */
object ScreenSize {
    fun of(context: Context): Pair<Int, Int> {
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        val real = DisplayMetrics()
        @Suppress("DEPRECATION") // the newer window-metrics call needs API 30; this one covers API 29 too
        display?.getRealMetrics(real)
        if (real.widthPixels > 0 && real.heightPixels > 0) return real.widthPixels to real.heightPixels
        val app = context.resources.displayMetrics
        return app.widthPixels to app.heightPixels
    }
}
