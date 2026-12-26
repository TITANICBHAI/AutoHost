package app.autohost.ui2.macro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Placed and typed spots land on the very pixel, and the ways of saying where to tap swap without losing the app. */
class SpotAndTapMethodTest {

    /** What the flow runtime does with a share: truncate share * side. */
    private fun runtimePixel(share: String, extent: Int): Int =
        (share.removeSuffix("%").toDouble() * extent / 100.0).toInt().coerceIn(0, extent - 1)

    @Test
    fun `given any pixel when stored as a spot then the runtime lands on that pixel`() {
        for (extent in listOf(720, 1080, 1600, 2340, 2400, 3200)) {
            for (px in 0 until extent) {
                val spot = Spot.ofPixels(px, px, extent, extent)
                assertEquals("$px of $extent", px, runtimePixel(spot.xShare, extent))
                assertEquals("$px of $extent", px, spot.pixelY(extent))
                assertTrue(spot.onScreen)
            }
        }
    }

    @Test
    fun `given a whole percent spot then it is written as before`() {
        assertEquals("50%", Spot(50, 70).xShare)
        assertEquals("49.05%", Spot(49, 70, 5).xShare)
        assertFalse(Spot(100, 0, 1).onScreen)
    }

    @Test
    fun `given a button step when switched to a place then the app and the kind of press stay`() {
        assertEquals(MacroStep.TapSpot("p"), TapMethods.switched(MacroStep.Tap("p", "Skip"), TapMethods.MARKERS))
        assertEquals(MacroStep.TapSpot("p", how = "hold"), TapMethods.switched(MacroStep.LongPress("p", "Skip"), TapMethods.NUMBERS))
        assertEquals(MacroStep.LongPress("p", ""), TapMethods.switched(MacroStep.TapSpot("p", how = "hold"), TapMethods.BUTTON))
    }

    @Test
    fun `given three markers for a spot step then three taps follow one another`() {
        val spots = listOf(Spot(1, 1), Spot(2, 2), Spot(3, 3))
        val steps = listOf(MacroStep.OpenApp("p"), MacroStep.TapSpot("p", how = "double"), MacroStep.Log("end"))

        val after = TapMethods.placed(steps, 1, spots)

        assertEquals(5, after.size)
        assertEquals(spots, after.subList(1, 4).map { (it as MacroStep.TapSpot).at })
        assertEquals("double", (after[3] as MacroStep.TapSpot).how)
        assertEquals(steps.last(), after.last())
    }

    @Test
    fun `given two markers for a swipe then it goes from the first to the second`() {
        val after = TapMethods.placed(listOf(MacroStep.Swipe("p")), 0, listOf(Spot(10, 20), Spot(30, 40)))

        val swipe = after.single() as MacroStep.Swipe
        assertEquals(Spot(10, 20), swipe.from)
        assertEquals(Spot(30, 40), swipe.to)
    }

    private class FakeSurface : MarkerSurface {
        var shown = false
        lateinit var done: (List<Pair<Int, Int>>) -> Unit

        override fun show(max: Int, onDone: (List<Pair<Int, Int>>) -> Unit, onCancel: () -> Unit): Boolean {
            shown = true
            done = onDone
            return true
        }

        override fun hide() {
            shown = false
        }
    }

    @Test
    fun `given placed markers when done then the spots are handed back and the app returns`() {
        val surface = FakeSurface()
        var back = 0
        val markers = SpotMarkers({ true }, { true }, { 1000 to 2000 }, surface) { back += 1 }

        assertEquals(PeekStart.OPENED, markers.start("p", 3))
        surface.done(listOf(500 to 1000))

        assertEquals(listOf(Spot.ofPixels(500, 1000, 1000, 2000)), markers.placed.value)
        assertFalse(surface.shown)
        assertEquals(1, back)
        markers.consume()
        assertNull(markers.placed.value)
    }

    @Test
    fun `given accessibility off when starting then nothing is shown`() {
        val surface = FakeSurface()
        val markers = SpotMarkers({ false }, { true }, { 1000 to 2000 }, surface) { }

        assertEquals(PeekStart.NEEDS_ACCESSIBILITY, markers.start("p", 3))
        assertFalse(surface.shown)
    }
}
