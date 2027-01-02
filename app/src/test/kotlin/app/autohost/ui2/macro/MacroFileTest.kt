package app.autohost.ui2.macro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A saved macro opens with exactly what was chosen, and saving it again keeps it the same task. */
class MacroFileTest {

    @get:Rule val folder = TemporaryFolder()

    private val find = FindOptions(by = FindBy.DESCRIPTION, part = true, nth = 2)
    private val values = listOf(NamedValue("a", "1"), NamedValue("b"))

    private val everyStep: List<MacroStep> = listOf(
        MacroStep.Notify("t", "x"),
        MacroStep.OpenApp("p"),
        MacroStep.OpenLink("https://example.com", "p"),
        MacroStep.Tap("p", "OK", find, optional = true, findSeconds = 3),
        MacroStep.WaitFor("p", "OK", 9, find, gone = true, optional = true),
        MacroStep.Wait("0.5"),
        MacroStep.WaitNotification("p", "done", 12),
        MacroStep.Ask("t", "m"),
        MacroStep.Log("m"),
        MacroStep.TypeText("p", "Name", "Ann", find, 4),
        MacroStep.ReadText("p", "Total", "total", find),
        MacroStep.LongPress("p", "OK", find, optional = true, findSeconds = 5, backup = Spot(3, 4, 5, 6)),
        MacroStep.ScrollTo("p", "End", "up", find, optional = true),
        MacroStep.ClearField("p", "Name", find, 6),
        MacroStep.Check("p", "OK", find, absent = true),
        MacroStep.HideKeyboard("p"),
        MacroStep.WakeScreen,
        MacroStep.UnlockPhone(lockAgain = false),
        MacroStep.LockPhone,
        MacroStep.Speak("Done {total}"),
        MacroStep.Vibrate("1.5"),
        MacroStep.PressEnter("p"),
        MacroStep.CopyToClipboard("x"),
        MacroStep.ReadClipboard("clip"),
        MacroStep.SetVolume("ring", 30),
        MacroStep.SetRinger("silent"),
        MacroStep.Flashlight(false),
        MacroStep.MediaKey("next"),
        MacroStep.ClearNotifications("p"),
        MacroStep.Scroll("p", "left"),
        MacroStep.Swipe("p", Spot(1, 2, 3, 4), Spot(5, 6, 7, 8), 450),
        MacroStep.TapSpot("p", Spot(49, 70, 5, 9), "hold", 1500),
        MacroStep.PressKey("p", "back"),
        MacroStep.TapSeen("p", "Play", part = true, nth = 2, seconds = 7, optional = true),
        MacroStep.WaitSeen("p", "Done", seconds = 30, part = true, optional = true),
        MacroStep.TapPicture("p", "AAAA", match = "loose", nth = 2, seconds = 7, optional = true),
        MacroStep.WaitPicture("p", "BBBB", match = "exact", seconds = 30, optional = true),
        MacroStep.RunTask("other", values, 60, "out"),
        MacroStep.Finish("done", values),
    )

    private val macro = Macro(
        name = "Morning \"check\"",
        whenId = "daily",
        whenValues = mapOf("time" to "07:30"),
        steps = everyStep,
        inputs = values,
        pauseSeconds = "2",
    )

    @Test
    fun `given every kind of step when written and read then nothing changes`() {
        assertEquals(37, everyStep.map { it::class }.toSet().size)
        assertEquals(macro, MacroFile.read(MacroFile.write(macro)))
    }

    @Test
    fun `given a tap with a saved spot then it is kept, and one without writes none`() {
        val kept = macro.copy(steps = listOf(MacroStep.Tap("p", "OK", backup = Spot(1, 2, 3, 4))))
        assertEquals(kept, MacroFile.read(MacroFile.write(kept)))
        val without = macro.copy(steps = listOf(MacroStep.Tap("p", "OK")))
        assertTrue("\"backup\"" !in MacroFile.write(without))
        assertEquals(without, MacroFile.read(MacroFile.write(without)))
    }

    @Test
    fun `given a file saved before the open first choice then the app is opened first`() {
        val old = MacroFile.write(macro).replace(",\"open_first\":false", "")
        assertTrue("the key was removed", !old.contains("open_first"))
        assertTrue(MacroFile.read(old)!!.openFirst)
    }

    @Test
    fun `given a file that is not a whole macro then nothing is opened`() {
        assertNull(MacroFile.read("not json"))
        assertNull(MacroFile.read("{}"))
        assertNull(MacroFile.read(MacroFile.write(macro).replace("\"tap_spot\"", "\"later_kind\"")))
    }

    @Test
    fun `given a folder with a saved macro then it opens for that task`() {
        val dir = folder.newFolder("macro-morning")
        assertNull(SavedMacro.open("app.autohost.macro.morning", dir))
        File(dir, MacroFile.NAME).writeText(MacroFile.write(macro))

        val saved = SavedMacro.open("app.autohost.macro.morning", dir)!!

        assertEquals("app.autohost.macro.morning", saved.taskId)
        assertEquals(macro, saved.macro)
    }

    @Test
    fun `given a macro being changed when compiled again then it stays the same task`() {
        val simple = Macro("Morning", "daily", mapOf("time" to "07:30"), listOf(MacroStep.Notify("t", "x")))
        val first = (MacroCompiler.compile(simple, 1_000_000L) as MacroResult.Ok).compiled

        val again = (MacroCompiler.compile(simple.copy(name = "Later"), 9_999_999L, first.taskId) as MacroResult.Ok).compiled

        assertEquals(first.taskId, again.taskId)
        assertEquals(first.folderName, again.folderName)
        assertTrue(again.taskJson.contains("Later"))
    }
}
