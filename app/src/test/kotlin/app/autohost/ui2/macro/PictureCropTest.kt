package app.autohost.ui2.macro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S10-04: the box a person drags on a screenshot, turned into the picture a step looks for. */
class PictureCropTest {

    @Test
    fun `given a screenshot shown at half size then the box is in the screenshot's own pixels`() {
        val area = PictureCrop.area(50f, 100f, 150f, 160f, viewWidth = 540f, viewHeight = 1200f, imageWidth = 1080, imageHeight = 2400)

        assertEquals(PictureCrop.Area(left = 100, top = 200, width = 200, height = 120), area)
    }

    @Test
    fun `given a box dragged backwards and off the edge then it is turned round and kept inside`() {
        val area = PictureCrop.area(600f, 90f, 500f, -40f, viewWidth = 540f, viewHeight = 1200f, imageWidth = 1080, imageHeight = 2400)

        assertEquals(PictureCrop.Area(left = 1000, top = 0, width = 80, height = 180), area)
    }

    @Test
    fun `given nothing laid out yet then there is no box`() {
        assertNull(PictureCrop.area(0f, 0f, 10f, 10f, viewWidth = 0f, viewHeight = 0f, imageWidth = 1080, imageHeight = 2400))
    }

    @Test
    fun `given a box too small or of one colour then it is refused in plain words`() {
        val shaped = IntArray(40 * 40) { if ((it / 40 + it % 40) % 16 < 8) -0x1 else -0x1000000 }
        val plain = IntArray(40 * 40) { -0x1 }

        assertNotNull(PictureCrop.problem(20, 40, IntArray(20 * 40) { shaped[it] }))
        assertNotNull(PictureCrop.problem(40, 40, plain))
        assertNull(PictureCrop.problem(40, 40, shaped))
    }

    @Test
    fun `given a screenshot of this screen held either way then it is recognised`() {
        assertTrue(PictureCrop.isThisScreen(1080, 2400, 1080 to 2400))
        assertTrue(PictureCrop.isThisScreen(2400, 1080, 1080 to 2400))
        assertFalse(PictureCrop.isThisScreen(720, 1600, 1080 to 2400))
        assertTrue("an unknown screen is not a reason to warn", PictureCrop.isThisScreen(720, 1600, 0 to 0))
    }
}
