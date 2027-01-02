package app.autohost.capabilities.vision

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * S10-01 (ADR-117): finds a small picture (a button cut out of a screenshot) on the screen, fast enough for a macro step.
 *
 * Both pictures are first shrunk and every place of the small screen is scored (zero-mean normalised cross-correlation);
 * the best places are then looked at again in full size. A place counts only when its pattern is alike **and** its
 * colours are: correlation alone ignores brightness, so a greyed-out or dimmed button would pass. The idea of several
 * matches with a colour check is vFlow's (no code taken).
 *
 * Pure JVM. Pictures are ARGB ints, row by row. It does not find a picture that was turned or resized.
 */
object PictureFinder {

    /** A picture narrower or shorter than this holds too little to recognise. */
    const val MIN_SIDE = 24

    private const val COARSE_SIDE = 12
    private const val MAX_SHRINK = 8
    private const val CANDIDATES = 32
    private const val MIN_COARSE_SCORE = 0.3
    private const val MIN_CONTRAST = 3.0
    private const val SAMPLES_PER_SIDE = 40

    data class Found(val left: Int, val top: Int, val score: Double)

    sealed class Outcome {
        /** [matches] top to bottom, then left to right; [best] is how alike the closest place was, accepted or not. */
        data class Looked(val matches: List<Found>, val best: Double) : Outcome()

        /** The picture is one plain colour (or nearly), so it would "match" everywhere or nowhere. */
        object Flat : Outcome()
    }

    private class Gray(val v: FloatArray, val w: Int, val h: Int)

    fun find(
        screen: IntArray,
        screenWidth: Int,
        screenHeight: Int,
        picture: IntArray,
        pictureWidth: Int,
        pictureHeight: Int,
        threshold: Double,
    ): Outcome {
        require(screenWidth > 0 && screenHeight > 0) { "screen is empty" }
        require(pictureWidth >= MIN_SIDE && pictureHeight >= MIN_SIDE) { "picture is too small" }
        require(pictureWidth <= screenWidth && pictureHeight <= screenHeight) { "picture is larger than the screen" }
        val needle = gray(picture, pictureWidth, pictureHeight)
        if (contrast(needle) < MIN_CONTRAST) return Outcome.Flat
        val full = gray(screen, screenWidth, screenHeight)

        // shrink as far as the picture keeps some detail
        var shrink = (min(pictureWidth, pictureHeight) / COARSE_SIDE).coerceIn(1, MAX_SHRINK)
        var smallNeedle = shrunk(needle, shrink)
        while (shrink > 1 && contrast(smallNeedle) < MIN_CONTRAST) {
            shrink--
            smallNeedle = shrunk(needle, shrink)
        }
        val candidates = coarse(shrunk(full, shrink), smallNeedle)

        val step = max(1, min(pictureWidth, pictureHeight) / SAMPLES_PER_SIDE)
        val sampled = Sampled(needle, step)
        var best = 0.0
        val passed = ArrayList<Found>()
        for ((cx, cy) in candidates) {
            var bestX = -1
            var bestY = -1
            var bestScore = -2.0
            for (y in max(0, cy * shrink - shrink)..min(screenHeight - pictureHeight, cy * shrink + shrink)) {
                for (x in max(0, cx * shrink - shrink)..min(screenWidth - pictureWidth, cx * shrink + shrink)) {
                    val score = sampled.scoreAt(full, x, y)
                    if (score > bestScore) {
                        bestScore = score
                        bestX = x
                        bestY = y
                    }
                }
            }
            if (bestX < 0) continue
            val score = Sampled(needle, 1).scoreAt(full, bestX, bestY)
            val apart = colourDifference(screen, screenWidth, picture, pictureWidth, pictureHeight, bestX, bestY)
            // how alike, in one number: the weaker of "same pattern" and "same colours"
            val alike = min(score, 1.0 - apart).coerceIn(0.0, 1.0)
            best = max(best, alike)
            if (alike >= threshold) passed += Found(bestX, bestY, alike)
        }

        val kept = ArrayList<Found>()
        passed.sortedByDescending { it.score }.forEach { one ->
            val overlaps = kept.any {
                abs(it.left - one.left) < pictureWidth / 2 && abs(it.top - one.top) < pictureHeight / 2
            }
            if (!overlaps) kept += one
        }
        return Outcome.Looked(kept.sortedWith(compareBy<Found> { it.top }.thenBy { it.left }), best)
    }

    /** Whether [picture] is so much one colour that it would be "found" in many places. */
    fun isPlain(picture: IntArray, width: Int, height: Int): Boolean = contrast(gray(picture, width, height)) < MIN_CONTRAST

    private fun gray(argb: IntArray, w: Int, h: Int): Gray =
        Gray(FloatArray(w * h) { TemplateMatcher.grayscale(argb[it]).toFloat() }, w, h)

    /** Standard deviation of the grey levels. */
    private fun contrast(g: Gray): Double {
        var sum = 0.0
        var squares = 0.0
        for (p in g.v) {
            sum += p
            squares += p * p
        }
        val mean = sum / g.v.size
        return sqrt(max(0.0, squares / g.v.size - mean * mean))
    }

    /** Each [by] x [by] block averaged into one pixel. */
    private fun shrunk(g: Gray, by: Int): Gray {
        if (by == 1) return g
        val w = g.w / by
        val h = g.h / by
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sum = 0f
                for (dy in 0 until by) {
                    val row = (y * by + dy) * g.w + x * by
                    for (dx in 0 until by) sum += g.v[row + dx]
                }
                out[y * w + x] = sum / (by * by)
            }
        }
        return Gray(out, w, h)
    }

    /** The places of the shrunk screen that look most like the shrunk picture, best first, no two on top of each other. */
    private fun coarse(screen: Gray, needle: Gray): List<Pair<Int, Int>> {
        val columns = screen.w - needle.w + 1
        val rows = screen.h - needle.h + 1
        if (columns < 1 || rows < 1) return emptyList()
        val n = needle.w * needle.h
        var mean = 0f
        for (p in needle.v) mean += p
        mean /= n
        val centred = FloatArray(n) { needle.v[it] - mean }
        var magnitude = 0.0
        for (p in centred) magnitude += p * p
        magnitude = sqrt(magnitude)

        // running totals, so each window's mean and spread cost four look-ups
        val stride = screen.w + 1
        val sums = DoubleArray(stride * (screen.h + 1))
        val squares = DoubleArray(stride * (screen.h + 1))
        for (y in 0 until screen.h) {
            var rowSum = 0.0
            var rowSquares = 0.0
            for (x in 0 until screen.w) {
                val p = screen.v[y * screen.w + x].toDouble()
                rowSum += p
                rowSquares += p * p
                sums[(y + 1) * stride + x + 1] = sums[y * stride + x + 1] + rowSum
                squares[(y + 1) * stride + x + 1] = squares[y * stride + x + 1] + rowSquares
            }
        }
        fun area(t: DoubleArray, x: Int, y: Int): Double =
            t[(y + needle.h) * stride + x + needle.w] - t[y * stride + x + needle.w] -
                t[(y + needle.h) * stride + x] + t[y * stride + x]

        val scores = FloatArray(columns * rows)
        for (y in 0 until rows) {
            for (x in 0 until columns) {
                val sum = area(sums, x, y)
                val spread = area(squares, x, y) - sum * sum / n
                if (spread <= 1e-3 || magnitude <= 0.0) continue
                var dot = 0f
                var i = 0
                for (dy in 0 until needle.h) {
                    val row = (y + dy) * screen.w + x
                    for (dx in 0 until needle.w) dot += screen.v[row + dx] * centred[i++]
                }
                // correlation ignores brightness, so a place that is much lighter or darker than the picture ranks lower
                val lighter = abs(sum / n - mean) / 255
                scores[y * columns + x] = (dot / (sqrt(spread) * magnitude) - lighter).toFloat()
            }
        }

        val out = ArrayList<Pair<Int, Int>>()
        val apartX = max(1, needle.w / 2)
        val apartY = max(1, needle.h / 2)
        while (out.size < CANDIDATES) {
            var at = -1
            var top = MIN_COARSE_SCORE.toFloat()
            for (i in scores.indices) {
                if (scores[i] > top) {
                    top = scores[i]
                    at = i
                }
            }
            if (at < 0) break
            val x = at % columns
            val y = at / columns
            out += x to y
            for (yy in max(0, y - apartY + 1)..min(rows - 1, y + apartY - 1)) {
                for (xx in max(0, x - apartX + 1)..min(columns - 1, x + apartX - 1)) scores[yy * columns + xx] = 0f
            }
        }
        return out
    }

    /** The picture's pixels on a grid [step] apart, centred on their mean, ready to be compared with places on the screen. */
    private class Sampled(needle: Gray, step: Int) {
        private val xs = IntArray((needle.w + step - 1) / step) { it * step }
        private val ys = IntArray((needle.h + step - 1) / step) { it * step }
        private val values: FloatArray
        private val magnitude: Double

        init {
            val raw = FloatArray(xs.size * ys.size)
            var i = 0
            for (y in ys) for (x in xs) raw[i++] = needle.v[y * needle.w + x]
            var mean = 0f
            for (p in raw) mean += p
            mean /= raw.size
            values = FloatArray(raw.size) { raw[it] - mean }
            var sum = 0.0
            for (p in values) sum += p * p
            magnitude = sqrt(sum)
        }

        fun scoreAt(screen: Gray, left: Int, top: Int): Double {
            var dot = 0.0
            var sum = 0.0
            var squares = 0.0
            var i = 0
            for (y in ys) {
                val row = (top + y) * screen.w + left
                for (x in xs) {
                    val p = screen.v[row + x].toDouble()
                    dot += p * values[i++]
                    sum += p
                    squares += p * p
                }
            }
            val spread = squares - sum * sum / values.size
            if (spread <= 1e-3 || magnitude <= 0.0) return 0.0
            return (dot / (sqrt(spread) * magnitude)).coerceIn(-1.0, 1.0)
        }
    }

    /** The average difference per colour channel between the picture and the screen at (left, top), 0 to 1. */
    private fun colourDifference(
        screen: IntArray,
        screenWidth: Int,
        picture: IntArray,
        pictureWidth: Int,
        pictureHeight: Int,
        left: Int,
        top: Int,
    ): Double {
        var total = 0L
        for (y in 0 until pictureHeight) {
            val row = (top + y) * screenWidth + left
            for (x in 0 until pictureWidth) {
                val a = screen[row + x]
                val b = picture[y * pictureWidth + x]
                total += abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF))
                total += abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF))
                total += abs((a and 0xFF) - (b and 0xFF))
            }
        }
        return total.toDouble() / (pictureWidth.toLong() * pictureHeight * 3 * 255)
    }
}
