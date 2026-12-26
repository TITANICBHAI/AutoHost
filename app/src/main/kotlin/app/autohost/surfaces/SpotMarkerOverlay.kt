package app.autohost.surfaces

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import app.autohost.ScreenSize
import app.autohost.capabilities.a11y.A11yBridge
import app.autohost.ui2.macro.MarkerSurface

/**
 * The markers of "Place markers on the screen": a small bar and one little window per marker (a numbered ring with a dot),
 * attached through the accessibility service. Each window takes only the touches on itself, so the app underneath stays
 * usable while the person walks to the screen they mean. The dot in the middle of a marker is where the tap will land.
 */
class SpotMarkerOverlay : MarkerSurface {

    private var service: Context? = null
    private var manager: WindowManager? = null
    private var bar: View? = null
    private var barParams: WindowManager.LayoutParams? = null
    private val markers = ArrayList<Pair<MarkerView, WindowManager.LayoutParams>>()

    override fun show(max: Int, onDone: (List<Pair<Int, Int>>) -> Unit, onCancel: () -> Unit): Boolean =
        MainThread.call(false) { attach(max, onDone, onCancel) }

    override fun hide() {
        MainThread.post { detach() }
    }

    private fun attach(max: Int, onDone: (List<Pair<Int, Int>>) -> Unit, onCancel: () -> Unit): Boolean {
        detach()
        val owner = A11yBridge.service.value ?: return false
        val wm = owner.getSystemService(WindowManager::class.java) ?: return false
        service = owner
        manager = wm

        val column = LinearLayout(owner).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BAR_COLOR)
            setPadding(px(owner, 12), px(owner, 8), px(owner, 12), px(owner, 8))
        }
        column.addView(
            TextView(owner).apply {
                text = if (max == 2) {
                    "Go to the screen. Add marker 1 where the swipe starts and marker 2 where it ends."
                } else {
                    "Go to the screen. Add a marker and drag its dot onto each place to tap."
                }
                setTextColor(Color.WHITE)
                textSize = 13f
            },
        )
        val first = row(owner)
        first.addView(button(owner, "Add marker") { add(max) })
        first.addView(button(owner, "Remove last") { removeLast() })
        val second = row(owner)
        second.addView(
            button(owner, "Done") {
                // nothing placed yet: stay, rather than come back with no spots
                if (markers.isNotEmpty()) onDone(markers.map { it.first.centre() })
            },
        )
        second.addView(button(owner, "Move bar") { flipBar() })
        second.addView(button(owner, "Cancel") { onCancel() })
        column.addView(first)
        column.addView(second)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            OverlayWindowFlags.TYPE,
            OverlayWindowFlags.BALL,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.BOTTOM or Gravity.START }
        return try {
            wm.addView(column, params)
            bar = column
            barParams = params
            true
        } catch (e: RuntimeException) {
            false // overlay denied (some phones)
        }
    }

    private fun add(max: Int) {
        val owner = service ?: return
        val wm = manager ?: return
        if (markers.size >= max) return
        val size = px(owner, MARKER_DP)
        val (width, height) = ScreenSize.of(owner)
        val number = markers.size + 1
        val view = MarkerView(owner, number)
        val params = WindowManager.LayoutParams(
            size,
            size,
            OverlayWindowFlags.TYPE,
            OverlayWindowFlags.MARKER,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // each new one starts a little lower, so it does not hide the one before
            x = width / 2 - size / 2
            y = height / 3 + (number - 1) * size / 2
        }
        drag(view, params)
        try {
            wm.addView(view, params)
            markers.add(view to params)
        } catch (e: RuntimeException) {
            // the service is going away; the bar goes with it
        }
    }

    private fun drag(view: View, params: WindowManager.LayoutParams) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - downX).toInt()
                    params.y = startY + (event.rawY - downY).toInt()
                    runCatching { manager?.updateViewLayout(view, params) }
                    true
                }
                else -> true
            }
        }
    }

    private fun removeLast() {
        val last = markers.removeLastOrNull() ?: return
        runCatching { manager?.removeView(last.first) }
    }

    private fun flipBar() {
        val view = bar ?: return
        val params = barParams ?: return
        val atBottom = params.gravity and Gravity.BOTTOM == Gravity.BOTTOM
        params.gravity = (if (atBottom) Gravity.TOP else Gravity.BOTTOM) or Gravity.START
        runCatching { manager?.updateViewLayout(view, params) }
    }

    private fun detach() {
        val wm = manager
        if (wm != null) {
            markers.forEach { runCatching { wm.removeView(it.first) } }
            bar?.let { runCatching { wm.removeView(it) } }
        }
        markers.clear()
        bar = null
        barParams = null
        manager = null
        service = null
    }

    private fun row(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

    private fun button(context: Context, label: String, onClick: () -> Unit) = Button(context).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        setOnClickListener { onClick() }
    }

    private fun px(context: Context, dp: Int): Int = (dp * context.resources.displayMetrics.density).toInt()

    /** A numbered ring with a dot: the dot is the spot. */
    private class MarkerView(context: Context, private val number: Int) : View(context) {
        private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0x33FF3D00
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0xFFFF3D00.toInt()
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFFFF3D00.toInt()
        }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            setShadowLayer(6f, 0f, 0f, Color.BLACK)
        }

        /** Where the dot is, in screen pixels: asked of the view, so status bar and cut-out offsets are counted. */
        fun centre(): Pair<Int, Int> {
            val at = IntArray(2)
            getLocationOnScreen(at)
            return (at[0] + width / 2) to (at[1] + height / 2)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val x = width / 2f
            val y = height / 2f
            val radius = width / 2f * 0.85f
            ring.strokeWidth = width / 20f
            label.textSize = width / 4f
            canvas.drawCircle(x, y, radius, halo)
            canvas.drawCircle(x, y, radius, ring)
            canvas.drawCircle(x, y, width / 16f, dot)
            canvas.drawText(number.toString(), x, y - height / 6f, label)
        }
    }

    private companion object {
        const val MARKER_DP = 64
        const val BAR_COLOR = 0xF0101010.toInt()
    }
}
