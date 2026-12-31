package app.autohost.runtime.flow

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * S09-06: finds words in what `vision.ocr` read off the screen. Pure; the Python reference (autohost_ref/flows.py) has the
 * same rules, and the shared flow vectors pin them.
 */
internal object SeenWords {

    data class Box(val left: Int, val top: Int, val width: Int, val height: Int)

    private class Word(val text: String, val box: Box?)

    private val SPACES = Regex("\\s+")

    /** The words of [text], which must all stand next to each other on one line. */
    fun split(text: String): List<String> = text.split(SPACES).filter { it.isNotEmpty() }

    /**
     * One entry for every place [wanted] stands, the lines in the order they were read; null where the reader gave no
     * position. Whole words are compared without case and without the punctuation around them; [part] also matches inside
     * words.
     */
    fun matches(lines: JsonArray?, wanted: List<String>, part: Boolean): List<Box?> {
        if (lines == null || wanted.isEmpty()) return emptyList()
        return lines.filterIsInstance<JsonObject>().flatMap { inLine(wordsOf(it), wanted, part) }
    }

    /** The middle of [box], seen in a picture [shotWidth] by [shotHeight], as a pixel of a [width] by [height] screen. */
    fun tapPoint(box: Box, shotWidth: Int, shotHeight: Int, width: Int, height: Int): Pair<Int, Int> {
        val x = ((box.left + box.width / 2).toLong() * width / shotWidth).toInt()
        val y = ((box.top + box.height / 2).toLong() * height / shotHeight).toInt()
        return x.coerceIn(0, (width - 1).coerceAtLeast(0)) to y.coerceIn(0, (height - 1).coerceAtLeast(0))
    }

    private fun inLine(words: List<Word>, wanted: List<String>, part: Boolean): List<Box?> {
        val found = mutableListOf<Box?>()
        if (part) {
            val texts = words.map { it.text.lowercase() }
            val joined = texts.joinToString(" ")
            val needle = wanted.joinToString(" ") { it.lowercase() }
            var at = joined.indexOf(needle)
            while (at >= 0) {
                val covered = mutableListOf<Box?>()
                var start = 0
                texts.forEachIndexed { i, text ->
                    if (start < at + needle.length && start + text.length > at) covered.add(words[i].box)
                    start += text.length + 1
                }
                found.add(union(covered))
                at = joined.indexOf(needle, at + needle.length)
            }
            return found
        }
        val seen = words.map { clean(it.text) }
        val target = wanted.map { clean(it) }
        var at = 0
        while (at + target.size <= seen.size) {
            if (seen.subList(at, at + target.size) == target) {
                found.add(union(words.subList(at, at + target.size).map { it.box }))
                at += target.size
            } else {
                at++
            }
        }
        return found
    }

    /** Lower case without the punctuation around it; a word that is only punctuation stays as it is. */
    private fun clean(word: String): String {
        val lowered = word.lowercase()
        return lowered.trim { !it.isLetterOrDigit() }.toString().ifEmpty { lowered }
    }

    /** The words of one line with their boxes; a word without its own box takes the line's. */
    private fun wordsOf(line: JsonObject): List<Word> {
        val lineBox = boxOf(line["box"])
        val words = (line["words"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
            .map { Word(textOf(it), boxOf(it["box"]) ?: lineBox) }
        return words.ifEmpty { split(textOf(line)).map { Word(it, lineBox) } }
    }

    private fun textOf(of: JsonObject): String = (of["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()

    private fun boxOf(value: JsonElement?): Box? {
        val box = value as? JsonObject ?: return null
        fun side(name: String): Int? = (box[name] as? JsonPrimitive)?.content?.toIntOrNull()
        val left = side("left") ?: return null
        val top = side("top") ?: return null
        val width = side("width") ?: return null
        val height = side("height") ?: return null
        return Box(left, top, width, height)
    }

    private fun union(boxes: List<Box?>): Box? {
        val real = boxes.filterNotNull()
        if (real.isEmpty()) return null
        val left = real.minOf { it.left }
        val top = real.minOf { it.top }
        return Box(left, top, real.maxOf { it.left + it.width } - left, real.maxOf { it.top + it.height } - top)
    }
}
