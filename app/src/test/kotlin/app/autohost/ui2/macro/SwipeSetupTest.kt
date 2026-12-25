package app.autohost.ui2.macro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** INT-M1: the ready-made swipes, their speeds and the arithmetic of the drag pad. */
class SwipeSetupTest {

    private val app = "com.example.video"

    @Test fun `the ready-made swipes set both points and the time and are recognised again`() {
        assertEquals(listOf("down", "up", "next", "back", "refresh"), SwipeSetup.PRESETS.map { it.id })
        val plain = MacroStep.Swipe(app)
        assertEquals("down", SwipeSetup.presetOf(plain))
        SwipeSetup.PRESETS.forEach { preset ->
            val set = SwipeSetup.withPreset(plain, preset.id)
            assertEquals(preset.id, SwipeSetup.presetOf(set))
            assertEquals(preset.millis, set.millis)
            assertEquals(app, set.pkg)
        }
        assertSame(plain, SwipeSetup.withPreset(plain, "sideways"))
        assertEquals("", SwipeSetup.presetOf(plain.copy(to = Spot(50, 31))))
    }

    @Test fun `every ready-made swipe passes the macro checks`() {
        SwipeSetup.PRESETS.forEach { preset ->
            val step = SwipeSetup.withPreset(MacroStep.Swipe(app), preset.id)
            assertEquals(preset.id, emptyList<String>(), MacroCompiler.validate(Macro("m", "charger_on", emptyMap(), listOf(step))))
        }
    }

    @Test fun `speeds have names and any other time is offered as its own`() {
        assertEquals(listOf("flick", "normal", "slow"), SwipeSetup.speedOptions(300).map { it.first })
        assertEquals("normal", SwipeSetup.speedOf(300))
        assertEquals("own", SwipeSetup.speedOf(450))
        assertEquals("own" to "Own (450 ms)", SwipeSetup.speedOptions(450).last())
        val step = MacroStep.Swipe(app, millis = 450)
        assertEquals(1000, SwipeSetup.withSpeed(step, "slow").millis)
        assertEquals(100, SwipeSetup.withSpeed(step, "flick").millis)
        assertSame(step, SwipeSetup.withSpeed(step, "own"))
    }

    @Test fun `a touch on the pad becomes a share of the screen and a finger past an edge counts as the edge`() {
        assertEquals(Spot(50, 25), SwipeSetup.spotAt(67.5f, 60f, 135, 240))
        assertEquals(Spot(0, 100), SwipeSetup.spotAt(-20f, 900f, 135, 240))
        assertEquals(Spot(0, 0), SwipeSetup.spotAt(10f, 10f, 0, 0))
    }
}
