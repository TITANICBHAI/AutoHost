package app.autohost.ui2.macro

import app.autohost.capabilities.vision.PictureFinder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** S10-04: the rules for cutting a button out of a screenshot, kept free of Android so they are tested on the JVM. */
object PictureCrop {

    /** A box in the screenshot's own pixels. */
    data class Area(val left: Int, val top: Int, val width: Int, val height: Int)

    /**
     * The box between two corners dragged on a screenshot that is shown [viewWidth] by [viewHeight] and is really
     * [imageWidth] by [imageHeight]. The corners may come in any order and may lie outside the picture. Null before the
     * picture has a size on screen.
     */
    fun area(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        viewWidth: Float,
        viewHeight: Float,
        imageWidth: Int,
        imageHeight: Int,
    ): Area? {
        if (viewWidth <= 0f || viewHeight <= 0f || imageWidth <= 0 || imageHeight <= 0) return null
        fun across(x: Float) = (x / viewWidth * imageWidth).roundToInt().coerceIn(0, imageWidth)
        fun down(y: Float) = (y / viewHeight * imageHeight).roundToInt().coerceIn(0, imageHeight)
        val left = min(across(x1), across(x2))
        val top = min(down(y1), down(y2))
        return Area(left, top, abs(across(x2) - across(x1)), abs(down(y2) - down(y1)))
    }

    /** Why this cut-out cannot be looked for, in words for the person; null when it can. */
    fun problem(width: Int, height: Int, pixels: IntArray): String? = when {
        min(width, height) < PictureFinder.MIN_SIDE -> "Mark a bigger area: drag right round the button."
        PictureFinder.isPlain(pixels, width, height) ->
            "That area is one plain colour, so it would match many places. Include some of the button's shape."
        else -> null
    }

    /** Whether a screenshot of this size can be one of this phone's [screen], held either way. An unknown screen passes. */
    fun isThisScreen(imageWidth: Int, imageHeight: Int, screen: Pair<Int, Int>): Boolean {
        if (screen.first <= 0 || screen.second <= 0) return true
        return min(imageWidth, imageHeight) == min(screen.first, screen.second) &&
            max(imageWidth, imageHeight) == max(screen.first, screen.second)
    }
}
