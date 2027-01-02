package app.autohost.capabilities.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** S10-01: drawn screens with a drawn "button" on them, at places the shrinking does not land on exactly. */
class PictureFinderTest {

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    /** The same numbers on every run, so a failure can be looked at again. */
    private class Numbers(private var state: Long) {
        fun next(bound: Int): Int {
            state = (state * 1_103_515_245L + 12_345L) and 0x7fffffffL
            return ((state shr 16) % bound).toInt()
        }
    }

    /** A picture made of coloured 6 px blocks, which has shape the way an icon does. */
    private fun icon(w: Int, h: Int, seed: Long): IntArray {
        val numbers = Numbers(seed)
        val colours = Array((h + 5) / 6) { IntArray((w + 5) / 6) { argb(numbers.next(256), numbers.next(256), numbers.next(256)) } }
        return IntArray(w * h) { colours[it / w / 6][it % w / 6] }
    }

    private fun screen(w: Int, h: Int) = IntArray(w * h) {
        val v = 30 + (it % w) * 60 / w + (it / w) * 40 / h
        argb(v, v, v)
    }

    private fun IntArray.put(width: Int, picture: IntArray, pictureWidth: Int, left: Int, top: Int) {
        picture.forEachIndexed { i, p -> this[(top + i / pictureWidth) * width + left + i % pictureWidth] = p }
    }

    private fun looked(outcome: PictureFinder.Outcome) = outcome as PictureFinder.Outcome.Looked

    private val button = icon(60, 48, seed = 7)

    @Test
    fun `given one plain colour then it is called plain and a drawn button is not`() {
        assertTrue(PictureFinder.isPlain(IntArray(60 * 48) { argb(40, 90, 200) }, 60, 48))
        assertTrue(!PictureFinder.isPlain(button, 60, 48))
    }

    @Test
    fun `given the button once on the screen then it is found where it is`() {
        val screen = screen(360, 640).apply { put(360, button, 60, 137, 403) }

        val found = looked(PictureFinder.find(screen, 360, 640, button, 60, 48, threshold = 0.9))

        assertEquals(listOf(137 to 403), found.matches.map { it.left to it.top })
        assertTrue(found.best > 0.99)
    }

    @Test
    fun `given the button twice then both are found, the upper one first`() {
        val screen = screen(360, 640).apply {
            put(360, button, 60, 251, 500)
            put(360, button, 60, 21, 33)
        }

        val found = looked(PictureFinder.find(screen, 360, 640, button, 60, 48, threshold = 0.9))

        assertEquals(listOf(21 to 33, 251 to 500), found.matches.map { it.left to it.top })
    }

    @Test
    fun `given a screen without the button then nothing is found`() {
        val screen = screen(360, 640).apply { put(360, icon(60, 48, seed = 99), 60, 137, 403) }

        val found = looked(PictureFinder.find(screen, 360, 640, button, 60, 48, threshold = 0.9))

        assertEquals(emptyList<PictureFinder.Found>(), found.matches)
        assertTrue(found.best < 0.9)
    }

    @Test
    fun `given the same button dimmed then it does not count`() {
        val dimmed = IntArray(button.size) {
            val p = button[it]
            argb(((p shr 16) and 0xFF) / 2, ((p shr 8) and 0xFF) / 2, (p and 0xFF) / 2)
        }
        val screen = screen(360, 640).apply { put(360, dimmed, 60, 137, 403) }

        val found = looked(PictureFinder.find(screen, 360, 640, button, 60, 48, threshold = 0.8))

        assertEquals(emptyList<PictureFinder.Found>(), found.matches)
    }

    @Test
    fun `given a smooth background that correlates well then the colours tell the real place apart`() {
        val width = 200
        val height = 120
        val screen = IntArray(width * height) {
            val v = (it % width) * 255 / width
            argb(v, v, v)
        }
        val patch = IntArray(40 * 24) { argb(50 + (it % 40) * 3, 50 + (it % 40) * 3, 200 - (it / 40) * 2) }
        screen.put(width, patch, 40, 77, 33)

        val found = looked(PictureFinder.find(screen, width, height, patch, 40, 24, threshold = 0.95))

        assertEquals(listOf(77 to 33), found.matches.map { it.left to it.top })
    }

    @Test
    fun `given a picture of one plain colour then it is refused as flat`() {
        val plain = IntArray(40 * 40) { argb(20, 120, 220) }

        assertEquals(PictureFinder.Outcome.Flat, PictureFinder.find(screen(360, 640), 360, 640, plain, 40, 40, 0.9))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `given a picture that is too small then it is refused`() {
        PictureFinder.find(screen(360, 640), 360, 640, icon(12, 12, 1), 12, 12, 0.9)
    }
}
