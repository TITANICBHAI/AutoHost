package app.autohost.ui2.macro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** INT-N2: which steps look for an element on the screen, and how a picked element is written into each of them. */
class MacroStepsTargetTest {

    private val app = "com.example.video"
    private val picked = FindOptions(by = FindBy.ID, part = false, nth = 2)

    @Test fun `exactly the steps that look for an element offer to pick it`() {
        val offering = MacroSteps.menu().filter { MacroSteps.looksForElement(it) }.map { it.label }
        assertEquals(listOf("Wait for text", "Tap a button", "Type text", "Read text from the screen"), offering)
        assertFalse(MacroSteps.looksForElement(MacroStep.OpenApp(app)))
        assertFalse(MacroSteps.looksForElement(MacroStep.Scroll(app, "down")))
        assertFalse(MacroSteps.looksForElement(MacroStep.PressKey(app, "back")))
    }

    @Test fun `a picked element becomes what the step looks for`() {
        assertEquals(MacroStep.Tap(app, "create", picked), MacroSteps.withTarget(MacroStep.Tap(app, ""), "create", picked))
        assertEquals(
            MacroStep.WaitFor(app, "done", 12, picked, gone = true, optional = true),
            MacroSteps.withTarget(MacroStep.WaitFor(app, "", 12, gone = true, optional = true), "done", picked),
        )
        assertEquals(MacroStep.TypeText(app, "title", "hello", picked), MacroSteps.withTarget(MacroStep.TypeText(app, "", "hello"), "title", picked))
        assertEquals(MacroStep.ReadText(app, "caption", "idea", picked), MacroSteps.withTarget(MacroStep.ReadText(app, "", "idea"), "caption", picked))
    }

    @Test fun `the rest of the step is left as the person set it`() {
        val tap = MacroStep.Tap(app, "old", FindOptions(by = FindBy.WORDS, part = true), optional = true)
        val changed = MacroSteps.withTarget(tap, "create", picked) as MacroStep.Tap
        assertEquals(app, changed.pkg)
        assertTrue(changed.optional)
        assertEquals("create", changed.text)
        assertEquals(picked, changed.find)
    }

    @Test fun `a step that looks for nothing comes back unchanged`() {
        val scroll = MacroStep.Scroll(app, "down")
        assertSame(scroll, MacroSteps.withTarget(scroll, "create", picked))
        val log = MacroStep.Log("hello")
        assertSame(log, MacroSteps.withTarget(log, "create", picked))
    }
}
