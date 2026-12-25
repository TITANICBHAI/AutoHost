package app.autohost.runtime.flow

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * INT-M1 (ADR-112 (b)): a point of a swipe may be written as a share of the screen ("50%" or "12.5%") instead of pixels, so a
 * flow made on one phone still lands on the same spot on another, or after the phone is turned. The Python reference has the
 * same rule.
 */
internal object ScreenShare {
    private val FORM = Regex("([0-9]{1,3}(\\.[0-9]{1,2})?)%")

    /** The share (0 to 100) that [value] stands for, or null when it is not one. */
    fun of(value: JsonElement?): Double? {
        val primitive = value as? JsonPrimitive ?: return null
        if (!primitive.isString) return null
        val share = FORM.matchEntire(primitive.content)?.groupValues?.get(1)?.toDouble() ?: return null
        return if (share <= 100.0) share else null
    }

    /** The pixel that share of a side points at; never past the last one. */
    fun pixel(share: Double, extent: Int): Int =
        (share * extent / 100.0).toInt().coerceIn(0, (extent - 1).coerceAtLeast(0))
}
