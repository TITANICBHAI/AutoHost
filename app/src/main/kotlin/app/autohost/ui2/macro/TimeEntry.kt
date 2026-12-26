package app.autohost.ui2.macro

/** Times of day as the editor writes them ("07:30"), for filling the time boxes from a clock instead of typing. */
object TimeEntry {

    /** Where the clock starts when the box holds nothing it can read. */
    val DEFAULT: Pair<Int, Int> = 9 to 0

    fun format(hour: Int, minute: Int): String =
        "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

    /** The last time written in [text], or [DEFAULT]; so the clock opens where the person left off. */
    fun start(text: String): Pair<Int, Int> {
        val last = MacroCompiler.times(text).lastOrNull() ?: return DEFAULT
        val parts = last.split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it in 0..23 } ?: return DEFAULT
        val minute = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..59 } ?: return DEFAULT
        return hour to minute
    }

    /** [times] with [time] added at the end; a time already listed is not listed twice. */
    fun added(times: String, time: String): String = (MacroCompiler.times(times) + time).distinct().joinToString(", ")
}
