package app.autohost.agent

import app.autohost.core.llm.ProviderProfile
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/**
 * INT-V3 (ADR-106): the app's rules for a picture of the screen on its way to a model, kept pure so JVM tests pin them.
 *
 *  - [modelAllows] is the model's own side: its pictures switch is on AND its text consent was given. They are two separate
 *    answers (the text consent covers filtered element text, not pixels). The chat adds "AI is on" and the message's own
 *    switch; the run's loop factory asks again with the saved model, so a switch turned off after the start, or a
 *    hand-written config, cannot send one.
 *  - The sizes. A phone screen is about 1,080 by 2,400 pixels, far more than a model needs to read it. The picture is shrunk
 *    to a long side of at most [MAX_LONG_SIDE] and sent as JPEG; one that is still bigger than [MAX_BASE64_CHARS]
 *    characters of text is not sent at all.
 *  - [isCaptureFile]: the reader only touches a file the phone's screenshot capture wrote, directly inside its folder.
 */
object PictureRules {

    /** The longest side, in pixels, of a picture sent to a model. */
    const val MAX_LONG_SIDE: Int = 1_280

    /** JPEG qualities tried in this order; the first whose text fits [MAX_BASE64_CHARS] is the one sent. */
    val JPEG_QUALITIES: List<Int> = listOf(70, 45)

    /** The most Base64 text one picture may be (about 1.1 MB of JPEG). A bigger one is dropped; an ordinary screen is a tenth of this. */
    const val MAX_BASE64_CHARS: Int = 1_500_000

    /** The model's side of "may a picture go there": its pictures switch is on and its text consent is given. */
    fun modelAllows(profile: ProviderProfile?): Boolean =
        profile != null && profile.sendScreenshots && profile.egressAcceptedAtMs != null

    /** The size to scale a [width] by [height] picture to, or null for one with no size. It never makes a picture bigger. */
    fun target(width: Int, height: Int): Pair<Int, Int>? {
        if (width <= 0 || height <= 0) return null
        val longSide = maxOf(width, height)
        if (longSide <= MAX_LONG_SIDE) return width to height
        val scale = MAX_LONG_SIDE.toDouble() / longSide
        return maxOf(1, (width * scale).roundToInt()) to maxOf(1, (height * scale).roundToInt())
    }

    /** The decoder's sample size: the biggest power of two that still leaves the long side at [MAX_LONG_SIDE] or more. */
    fun sampleSize(width: Int, height: Int): Int {
        val longSide = maxOf(width, height)
        var size = 1
        while (longSide / (size * 2) >= MAX_LONG_SIDE) size *= 2
        return size
    }

    /** Whether Base64 text of this length may be sent. */
    fun fits(base64Chars: Int): Boolean = base64Chars in 1..MAX_BASE64_CHARS

    /** The names the phone's capture gives its files: `shot-<time>.png`, and `shot-<time>-shell.png` from the shell tier. */
    private val CAPTURE_NAME = Regex("shot-[0-9]+(-shell)?\\.png")

    /**
     * Whether [path] is a capture file directly inside [folder] once `..` and links are resolved. The reader reads and deletes
     * nothing else, so a path that points anywhere else (another folder, a link out of the folder, any other name) is refused.
     */
    fun isCaptureFile(folder: File, path: String): Boolean = try {
        val file = File(path).canonicalFile
        file.parentFile == folder.canonicalFile && CAPTURE_NAME.matches(file.name)
    } catch (e: IOException) {
        false
    }
}
