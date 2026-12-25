package app.autohost.surfaces

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.autohost.R
import app.autohost.capabilities.a11y.A11yBridge
import app.autohost.core.engine.surfaces.BallPolicy

/**
 * INT-B2 (ADR-107): the floating ball, the owner's request of 2026-11-14. A small round AutoHost logo over every app. Drag it
 * and it rests against the nearer side edge; tap it and a short panel of actions opens beside it (what the panel offers is
 * decided by [BallPolicy], not here).
 *
 * Two small windows, not one: the ball, and the panel while it is open. Both are `TYPE_ACCESSIBILITY_OVERLAY` windows of the
 * accessibility service (the same mechanism as the strip and the recorder), so no "draw over other apps" grant is needed and
 * they vanish honestly when the service is off. Both pass touches through outside their own bounds
 * ([OverlayWindowFlags.BALL]). While a run is active the ball's ring turns amber.
 *
 * Everything here runs on the main thread (the controller posts it there). Every window call can throw on some phones, so
 * each is guarded and a failure is a quiet no-op: the notification and the strip stay the way to see and stop a run.
 * No JVM test reaches this class (it needs a live accessibility service); the placement rules it uses are tested in
 * `BallPolicyTest`, and the flags in `OverlayWindowFlagsTest`.
 */
class BallOverlay(
    private val savedSpot: () -> BallPolicy.Spot?,
    private val onSpot: (BallPolicy.Spot) -> Unit,
    private val rows: () -> List<BallPolicy.Action>,
    private val onAction: (BallPolicy.Action) -> Unit,
) {

    private var host: Context? = null
    private var windowManager: WindowManager? = null
    private var ball: FrameLayout? = null
    private var ballParams: WindowManager.LayoutParams? = null
    private var ring: GradientDrawable? = null
    private var panel: LinearLayout? = null
    private var sizePx = 0
    private var running = false

    private val handler = Handler(Looper.getMainLooper())
    private val closePanel = Runnable { hidePanel() }

    /** The phone turned or changed size: the ball may now be off the screen, so bring it back (after the new size settles). */
    private val configCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            handler.postDelayed({ settle(persist = false) }, CONFIG_SETTLE_MS)
        }

        override fun onLowMemory() = Unit
    }

    val showing: Boolean get() = ball != null

    fun show() {
        if (ball != null) return
        val service = A11yBridge.service.value ?: return
        val wm = try {
            service.getSystemService(WindowManager::class.java) ?: return
        } catch (e: RuntimeException) {
            return
        }
        val size = px(service, BALL_DP)
        val ringWidth = px(service, RING_DP)
        val area = areaOf(service, wm)
        val first = savedSpot()?.let { BallPolicy.snap(it.x, it.y, size, area) } ?: BallPolicy.defaultSpot(size, area)

        val ringDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setStroke(ringWidth, ringColor())
        }
        val logo = ImageView(service).apply {
            setImageResource(R.drawable.ic_autohost)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(INDIGO)
            }
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        val frame = FrameLayout(service).apply {
            background = ringDrawable
            setPadding(ringWidth, ringWidth, ringWidth, ringWidth)
            addView(logo, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            contentDescription = ballDescription()
            alpha = BALL_ALPHA
        }
        val params = WindowManager.LayoutParams(
            size,
            size,
            OverlayWindowFlags.TYPE,
            OverlayWindowFlags.BALL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = first.x
            y = first.y
        }
        installTouch(frame, params, ViewConfiguration.get(service).scaledTouchSlop)
        frame.setOnClickListener { tap() }

        host = service
        windowManager = wm
        sizePx = size
        ring = ringDrawable
        ballParams = params
        ball = frame
        try {
            wm.addView(frame, params)
        } catch (e: RuntimeException) {
            clear() // overlay denied (some OEMs): visibility stays on the notification
            return
        }
        runCatching { service.registerComponentCallbacks(configCallbacks) }
    }

    fun hide() {
        val wm = windowManager
        val frame = ball
        val column = panel
        host?.let { runCatching { it.unregisterComponentCallbacks(configCallbacks) } }
        clear()
        if (wm == null) return
        column?.let { runCatching { wm.removeView(it) } }
        frame?.let { runCatching { wm.removeView(it) } }
    }

    /** True while any run is active: the ring turns amber, and an open panel closes (its rows would be out of date). */
    fun setRunning(isRunning: Boolean) {
        if (running == isRunning) return
        running = isRunning
        ring?.setStroke(px(host ?: return, RING_DP), ringColor())
        hidePanel()
    }

    /**
     * INT-B4: what the ball offers may have changed (a pick began or ended, tasks were chosen): an open panel closes, since its
     * rows would be out of date, and the spoken description says what a tap does now.
     */
    fun refresh() {
        hidePanel()
        ball?.contentDescription = ballDescription()
    }

    private fun clear() {
        handler.removeCallbacksAndMessages(null)
        ball = null
        ballParams = null
        ring = null
        panel = null
        host = null
        windowManager = null
    }

    // ---- the ball: drag, rest, tap ----

    private fun installTouch(frame: View, params: WindowManager.LayoutParams, slop: Int) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        frame.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (dragging || dx * dx + dy * dy > slop * slop) {
                        if (!dragging) {
                            dragging = true
                            hidePanel()
                        }
                        params.x = startX + dx
                        params.y = startY + dy
                        runCatching { windowManager?.updateViewLayout(frame, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) settle(persist = true) else view.performClick()
                    dragging = false
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) settle(persist = true)
                    dragging = false
                    true
                }
                else -> false
            }
        }
    }

    /** Puts the ball against the nearer edge, inside the screen; [persist] saves the spot (not done after a turn of the phone). */
    private fun settle(persist: Boolean) {
        val service = host ?: return
        val wm = windowManager ?: return
        val params = ballParams ?: return
        val frame = ball ?: return
        hidePanel()
        val spot = BallPolicy.snap(params.x, params.y, sizePx, areaOf(service, wm))
        params.x = spot.x
        params.y = spot.y
        runCatching { wm.updateViewLayout(frame, params) }
        if (persist) onSpot(spot)
    }

    // ---- the panel ----

    /** A tap does the one thing the ball offers (the way back), or opens the panel when it offers several. */
    private fun tap() {
        val only = BallPolicy.tapDoes(rows())
        if (only == null) {
            togglePanel()
        } else {
            hidePanel()
            onAction(only)
        }
    }

    private fun ballDescription(): String {
        val only = BallPolicy.tapDoes(rows())
        return if (only == null) "AutoHost. Tap for actions, drag to move." else "${labelOf(only)}. Drag to move."
    }

    private fun togglePanel() {
        if (panel != null) hidePanel() else showPanel()
    }

    private fun showPanel() {
        val service = host ?: return
        val wm = windowManager ?: return
        val params = ballParams ?: return
        if (panel != null) return
        val column = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            val pad = px(service, PANEL_PAD_DP)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(PANEL_COLOR)
                cornerRadius = px(service, PANEL_RADIUS_DP).toFloat()
                setStroke(px(service, 1), PANEL_EDGE)
            }
        }
        for (action in rows()) column.addView(rowFor(service, action))
        val unbounded = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        column.measure(unbounded, unbounded)
        val at = BallPolicy.panelSpot(
            ballAt = BallPolicy.Spot(params.x, params.y),
            ball = sizePx,
            panelWidth = column.measuredWidth,
            panelHeight = column.measuredHeight,
            area = areaOf(service, wm),
            gap = px(service, PANEL_GAP_DP),
        )
        val panelParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            OverlayWindowFlags.TYPE,
            OverlayWindowFlags.BALL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = at.x
            y = at.y
        }
        try {
            wm.addView(column, panelParams)
            panel = column
            handler.postDelayed(closePanel, PANEL_OPEN_MS)
        } catch (e: RuntimeException) {
            panel = null
        }
    }

    private fun hidePanel() {
        handler.removeCallbacks(closePanel)
        val column = panel ?: return
        panel = null
        val wm = windowManager ?: return
        runCatching { wm.removeView(column) }
    }

    private fun rowFor(context: Context, action: BallPolicy.Action): TextView = TextView(context).apply {
        text = labelOf(action)
        textSize = 14f
        setTextColor(if (action is BallPolicy.Action.StopAll) AMBER else TEXT)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        minHeight = px(context, ROW_DP)
        setPadding(px(context, ROW_PAD_DP), 0, px(context, ROW_PAD_DP), 0)
        layoutParams = LinearLayout.LayoutParams(px(context, ROW_WIDTH_DP), LinearLayout.LayoutParams.WRAP_CONTENT)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(PRESSED))
            addState(intArrayOf(), ColorDrawable(0x00000000))
        }
        isClickable = true
        setOnClickListener {
            hidePanel()
            onAction(action)
        }
    }

    private fun labelOf(action: BallPolicy.Action): String = when (action) {
        BallPolicy.Action.StopAll -> "Stop everything"
        is BallPolicy.Action.RunTask -> "Run: ${action.label}"
        BallPolicy.Action.AskAgent -> "Ask the agent"
        BallPolicy.Action.AskAboutScreen -> "Ask about this screen"
        BallPolicy.Action.OpenApp -> "Open AutoHost"
        BallPolicy.Action.HideBall -> "Hide the ball"
        BallPolicy.Action.BackToAutoHost -> "Back to AutoHost"
    }

    // ---- measuring ----

    private fun ringColor(): Int = if (running) AMBER else RING_IDLE

    private fun px(context: Context, dp: Int): Int = (dp * context.resources.displayMetrics.density + 0.5f).toInt()

    /** The whole display in pixels, and the status bar and navigation bar strips the ball must stay clear of. */
    private fun areaOf(context: Context, wm: WindowManager): BallPolicy.Area {
        val width: Int
        val height: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            width = bounds.width()
            height = bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            width = metrics.widthPixels
            height = metrics.heightPixels
        }
        return BallPolicy.Area(
            width = width,
            height = height,
            top = systemDimension(context, "status_bar_height"),
            bottom = systemDimension(context, "navigation_bar_height"),
        )
    }

    private fun systemDimension(context: Context, name: String): Int {
        val id = context.resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }

    private companion object {
        const val BALL_DP = 52
        const val RING_DP = 3
        const val BALL_ALPHA = 0.92f
        const val PANEL_PAD_DP = 6
        const val PANEL_RADIUS_DP = 16
        const val PANEL_GAP_DP = 8
        const val ROW_DP = 44
        const val ROW_PAD_DP = 12
        const val ROW_WIDTH_DP = 220
        const val PANEL_OPEN_MS = 8_000L
        const val CONFIG_SETTLE_MS = 250L

        // The logo's indigo and amber (ic_autohost): amber means "the one thing that acts", so it marks a run in progress.
        val INDIGO = 0xFF4B3FD8.toInt()
        val AMBER = 0xFFFFB020.toInt()
        val RING_IDLE = 0x66FFFFFF
        val PANEL_COLOR = 0xF2181826.toInt()
        val PANEL_EDGE = 0x33FFFFFF
        val PRESSED = 0x33FFFFFF
        val TEXT = 0xFFF4F1FF.toInt()
    }
}
