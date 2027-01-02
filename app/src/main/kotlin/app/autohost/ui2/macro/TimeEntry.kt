package app.autohost.ui2.macro

/** What a time box holds and where its typing cursor is. */
data class TimeText(val text: String, val cursor: Int)

/** Times of day as the editor writes them ("07:30"): shaping what is typed, and filling a box from a clock instead. */
object TimeEntry {

    /** Where the clock starts when the box holds nothing it can read. */
    val DEFAULT: Pair<Int, Int> = 9 to 0

    /** The characters that end one time and start the next; the same ones [MacroCompiler.times] splits on. */
    private const val SEPARATORS = ",; \n"

    private val SHORT_HOUR = Regex("^\\d:\\d\\d$")
    private val COMPLETE = Regex("^\\d{1,2}:\\d\\d$")

    fun format(hour: Int, minute: Int): String =
        "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

    /** "5:00" as "05:00"; anything else as it is. */
    fun padded(time: String): String = if (SHORT_HOUR.matches(time)) "0$time" else time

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

    /** The time the cursor is on (inside it or touching either end), or null when it is not on a whole time. */
    fun timeAt(text: String, cursor: Int): String? {
        val span = spans(text).firstOrNull { cursor >= it.first && cursor <= it.last + 1 } ?: return null
        val time = padded(text.substring(span))
        return time.takeIf { COMPLETE.matches(it) }
    }

    /** [text] with the time under [cursor] replaced by [time], the cursor left at the end of it. */
    fun changed(text: String, cursor: Int, time: String): TimeText {
        val spans = spans(text)
        val index = spans.indexOfFirst { cursor >= it.first && cursor <= it.last + 1 }
        val all = MacroCompiler.times(text).toMutableList()
        if (index < 0 || index >= all.size) return added(text, time).let { TimeText(it, it.length) }
        all[index] = time
        val joined = all.distinct().joinToString(", ")
        return TimeText(joined, joined.indexOf(time) + time.length)
    }

    /**
     * The keyboard turned [old] into [new] and left the cursor at [cursor]. One character typed at the end is shaped into
     * "09:00" (and, when [many], "09:00, 18:00") so that digits are enough; every other change (deleting, pasting, typing in
     * the middle) is kept as it is, so nothing moves under the person's finger.
     */
    fun typed(old: String, new: String, cursor: Int, many: Boolean): TimeText {
        if (new.length != old.length + 1 || !new.startsWith(old) || cursor != new.length) return TimeText(new, cursor)
        val ch = new.last()
        val tokenStart = old.indexOfLast { it in SEPARATORS } + 1
        val head = old.substring(0, tokenStart)
        val token = old.substring(tokenStart)
        val result = when {
            ch.isDigit() -> withDigit(head, token, ch, many)
            ch == ':' || ch == '.' -> if (token.length in 1..2 && ':' !in token) head + token.padStart(2, '0') + ":" else old
            ch in SEPARATORS -> if (many && token.isNotEmpty()) head + finished(token) + ", " else old
            else -> new
        }
        return TimeText(result, result.length)
    }

    private fun withDigit(head: String, token: String, digit: Char, many: Boolean): String {
        if (COMPLETE.matches(token)) {
            // the time is full, so this digit starts the next one
            return if (many) head + padded(token) + ", " + withDigit("", "", digit, many) else head + token
        }
        val colon = token.indexOf(':')
        if (colon >= 0) {
            val tensOfMinutes = colon == token.length - 1
            return head + token + (if (tensOfMinutes) minutesStartingWith(digit) else digit.toString())
        }
        val digits = token + digit
        val before = if (head.endsWith(",") && token.isEmpty()) "$head " else head
        return before + when {
            digits.length == 1 -> if (digit >= '3') "0$digit:" else digits
            digits.length == 2 -> if (digits.toInt() <= 23) "$digits:" else "0${digits[0]}:" + minutesStartingWith(digits[1])
            digits.length == 3 && digits.take(2).toInt() <= 23 -> digits.take(2) + ":" + minutesStartingWith(digits[2])
            else -> digits
        }
    }

    /** No minute starts with 6 or more, so such a digit is the whole number: 7 is "07". */
    private fun minutesStartingWith(digit: Char): String = if (digit > '5') "0$digit" else digit.toString()

    /** A time the person ended with a comma or a space: "7" and "07:" are seven o'clock. */
    private fun finished(token: String): String = when {
        token.length <= 2 && token.all { it.isDigit() } -> token.padStart(2, '0') + ":00"
        token.endsWith(":") -> token + "00"
        else -> padded(token)
    }

    private fun spans(text: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var from = -1
        text.forEachIndexed { i, c ->
            if (c in SEPARATORS) {
                if (from >= 0) out += from until i
                from = -1
            } else if (from < 0) {
                from = i
            }
        }
        if (from >= 0) out += from until text.length
        return out
    }
}
