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
        assertEquals(
            listOf(
                "Wait for text", "Check the screen", "Tap a button", "Press and hold", "Type text", "Clear a field",
                "Scroll until you see it", "Read text from the screen",
            ),
            offering,
        )
        assertFalse(MacroSteps.looksForElement(MacroStep.OpenApp(app)))
        assertFalse(MacroSteps.looksForElement(MacroStep.Scroll(app, "down")))
        assertFalse(MacroSteps.looksForElement(MacroStep.PressKey(app, "back")))
        assertFalse(MacroSteps.looksForElement(MacroStep.HideKeyboard(app)))
        assertFalse(MacroSteps.looksForElement(MacroStep.OpenLink("https://example.com/", app)))
        assertFalse(MacroSteps.looksForElement(MacroStep.WaitNotification(app, "ready")))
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

    @Test fun `a picked element also fills in the steps that press hold scroll clear and check`() {
        assertEquals(MacroStep.LongPress(app, "menu", picked), MacroSteps.withTarget(MacroStep.LongPress(app, ""), "menu", picked))
        assertEquals(
            MacroStep.ScrollTo(app, "publish", "up", picked, optional = true),
            MacroSteps.withTarget(MacroStep.ScrollTo(app, "", "up", optional = true), "publish", picked),
        )
        assertEquals(MacroStep.ClearField(app, "title", picked), MacroSteps.withTarget(MacroStep.ClearField(app, ""), "title", picked))
        assertEquals(
            MacroStep.Check(app, "done", picked, absent = true),
            MacroSteps.withTarget(MacroStep.Check(app, "", absent = true), "done", picked),
        )
        val hide = MacroStep.HideKeyboard(app)
        assertSame(hide, MacroSteps.withTarget(hide, "done", picked))
    }

    @Test fun `a field to clear matches part of the words by default like a field to type in`() {
        assertEquals(FindOptions(part = true), MacroSteps.defaultFind(MacroStep.ClearField("", "")))
        assertEquals(FindOptions(part = true), MacroSteps.defaultFind(MacroStep.TypeText("", "", "")))
        assertEquals(FindOptions(), MacroSteps.defaultFind(MacroStep.LongPress("", "")))
        assertEquals(FindOptions(), MacroSteps.defaultFind(MacroStep.Check("", "")))
        assertEquals(FindOptions(), MacroSteps.defaultFind(MacroStep.ScrollTo("", "")))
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
        val link = MacroStep.OpenLink("https://example.com/", app)
        assertSame(link, MacroSteps.withTarget(link, "create", picked))
        val wait = MacroStep.WaitNotification(app, "ready")
        assertSame(wait, MacroSteps.withTarget(wait, "create", picked))
    }
}
