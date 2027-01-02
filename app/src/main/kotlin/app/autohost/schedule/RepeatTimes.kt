package app.autohost.schedule

import app.autohost.core.model.isHhMm
import app.autohost.core.model.toMinutes

/**
 * The clock times of "Repeat every" with a start time. Pure, so the editor can show what will happen and a test can hold it
 * to that. There are two ways to repeat:
 *
 * - [DAILY]: start, start + gap, ... until midnight, then from the start time again the next day (5, 10, 15, 20, then 5).
 * - [NONSTOP]: the gap is counted on through the night (5, 10, 15, 20, 1, 6, ...).
 */
object RepeatTimes {

    const val DAILY = "daily"
    const val NONSTOP = "nonstop"

    private const val DAY = 24 * 60

    /** How many times the preview names before it cuts the list short. */
    private const val SHOWN = 6

    /** The times of one day for [DAILY]. Empty when [start] is not "05:00"-shaped or the gap is not at least a minute. */
    fun ofDay(start: String, minutes: Int): List<String> {
        if (!isHhMm(start) || minutes < 1) return emptyList()
        return (toMinutes(start) until DAY step minutes).map { clock(it) }
    }

    /** What the editor says under the choice, for example "05:00, 10:00, 15:00, 20:00, then 05:00 again the next day". */
    fun preview(start: String, minutes: Int, daily: Boolean): String {
        if (!isHhMm(start) || minutes < 1) return ""
        if (daily) {
            val day = ofDay(start, minutes)
            val named = if (day.size <= SHOWN + 1) {
                day.joinToString(", ")
            } else {
                day.take(SHOWN).joinToString(", ") + " ... " + day.last()
            }
            return "Runs at $named, then $start again the next day."
        }
        val first = toMinutes(start)
        val named = (0 until SHOWN).joinToString(", ") { clock(((first + it.toLong() * minutes) % DAY).toInt()) }
        return "Runs at $named, and keeps counting."
    }

    private fun clock(minuteOfDay: Int): String =
        (minuteOfDay / 60).toString().padStart(2, '0') + ":" + (minuteOfDay % 60).toString().padStart(2, '0')
}
