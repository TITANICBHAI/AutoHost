package app.autohost.core.engine.surfaces

import app.autohost.core.engine.surfaces.BallPolicy.Action
import app.autohost.core.engine.surfaces.BallPolicy.Area
import app.autohost.core.engine.surfaces.BallPolicy.QuickTask
import app.autohost.core.engine.surfaces.BallPolicy.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** INT-B1 (ADR-107): the floating ball's rules: what it offers, what is saved, where it rests and where its panel opens. */
class BallPolicyTest {

    private val daily = QuickTask("daily-video", "Daily video")
    private val backup = QuickTask("backup", "Back up photos")
    private val tidy = QuickTask("tidy", "Tidy downloads")
    private val extra = QuickTask("extra", "One more")
    private val all = listOf(daily, backup, tidy, extra)

    // ---- what the open ball offers ----

    @Test fun `with nothing running and no chosen tasks the ball offers ask, ask about the screen, open and hide in that order`() {
        assertEquals(
            listOf(Action.AskAgent, Action.AskAboutScreen, Action.OpenApp, Action.HideBall),
            BallPolicy.actions(running = false, quick = emptyList()),
        )
    }

    @Test fun `asking about the screen is offered only by the full ball, never by the way back`() {
        assertTrue(Action.AskAboutScreen in BallPolicy.actions(running = true, quick = listOf(daily)))
        assertFalse(Action.AskAboutScreen in BallPolicy.actions(running = false, quick = emptyList(), mode = BallPolicy.Mode.BACK))
    }

    @Test fun `while a run is active Stop comes first`() {
        val rows = BallPolicy.actions(running = true, quick = listOf(daily))
        assertEquals(Action.StopAll, rows.first())
        assertEquals(Action.RunTask("daily-video", "Daily video"), rows[1])
    }

    @Test fun `Stop is not offered when nothing is running`() {
        assertFalse(Action.StopAll in BallPolicy.actions(running = false, quick = listOf(daily, backup)))
    }

    @Test fun `chosen tasks keep their order and sit between Stop and Ask`() {
        val rows = BallPolicy.actions(running = true, quick = listOf(backup, daily, tidy))
        assertEquals(
            listOf(
                Action.StopAll,
                Action.RunTask("backup", "Back up photos"),
                Action.RunTask("daily-video", "Daily video"),
                Action.RunTask("tidy", "Tidy downloads"),
                Action.AskAgent,
                Action.AskAboutScreen,
                Action.OpenApp,
                Action.HideBall,
            ),
            rows,
        )
    }

    @Test fun `a fourth chosen task is left out`() {
        val rows = BallPolicy.actions(running = false, quick = listOf(daily, backup, tidy, extra))
        assertEquals(3, rows.count { it is Action.RunTask })
        assertFalse(rows.any { it is Action.RunTask && it.taskId == "extra" })
    }

    @Test fun `a long task name is shortened on its row`() {
        val long = QuickTask("long", "Download and sort every receipt from the shared folder")
        val row = BallPolicy.actions(running = false, quick = listOf(long)).first() as Action.RunTask
        assertEquals("long", row.taskId)
        assertEquals(BallPolicy.MAX_LABEL, row.label.length)
        assertTrue(row.label.endsWith("…"))
    }

    // ---- one short line per task ----

    @Test fun `a short name stays as it is`() {
        assertEquals("Daily video", BallPolicy.shorten("Daily video"))
    }

    @Test fun `whitespace is trimmed and collapsed`() {
        assertEquals("Daily video", BallPolicy.shorten("  Daily \n  video  "))
    }

    @Test fun `a name of exactly the limit is not cut`() {
        val name = "x".repeat(BallPolicy.MAX_LABEL)
        assertEquals(name, BallPolicy.shorten(name))
    }

    @Test fun `a name one over the limit is cut to the limit with an ellipsis`() {
        val cut = BallPolicy.shorten("x".repeat(BallPolicy.MAX_LABEL + 1))
        assertEquals("x".repeat(BallPolicy.MAX_LABEL - 1) + "…", cut)
    }

    @Test fun `a cut never leaves half of an emoji`() {
        // Twenty letters, then two emoji of two chars each: cutting at 21 chars would split the first emoji.
        val cut = BallPolicy.shorten("a".repeat(20) + "😀😀")
        assertEquals("a".repeat(20) + "…", cut)
        assertTrue(cut.none { it.isHighSurrogate() || it.isLowSurrogate() })
    }

    @Test fun `a blank name gets a plain stand in`() {
        assertEquals("Untitled task", BallPolicy.shorten("   "))
    }

    // ---- which tasks to offer ----

    @Test fun `resolve keeps the order the person chose`() {
        assertEquals(listOf(tidy, daily), BallPolicy.resolve(listOf("tidy", "daily-video"), all))
    }

    @Test fun `resolve drops a task that no longer exists`() {
        assertEquals(listOf(daily), BallPolicy.resolve(listOf("gone", "daily-video"), all))
    }

    @Test fun `resolve counts a repeated id once`() {
        assertEquals(listOf(daily, backup), BallPolicy.resolve(listOf("daily-video", "daily-video", "backup"), all))
    }

    @Test fun `resolve gives at most three even when missing ones came first`() {
        val chosen = listOf("gone", "daily-video", "backup", "tidy", "extra")
        assertEquals(listOf(daily, backup, tidy), BallPolicy.resolve(chosen, all))
    }

    @Test fun `resolve with nothing chosen is empty`() {
        assertEquals(emptyList<QuickTask>(), BallPolicy.resolve(emptyList(), all))
    }

    // ---- the Settings checklist ----

    @Test fun `toggle adds a task at the end`() {
        assertEquals(listOf("a", "b"), BallPolicy.toggle(listOf("a"), "b"))
    }

    @Test fun `toggle removes a task that was chosen`() {
        assertEquals(listOf("a", "c"), BallPolicy.toggle(listOf("a", "b", "c"), "b"))
    }

    @Test fun `toggle ignores a fourth task`() {
        val three = listOf("a", "b", "c")
        assertEquals(three, BallPolicy.toggle(three, "d"))
    }

    @Test fun `toggle still removes a task when three are chosen`() {
        assertEquals(listOf("a", "b"), BallPolicy.toggle(listOf("a", "b", "c"), "c"))
    }

    // ---- what is saved ----

    @Test fun `saved ids read back the same`() {
        val ids = listOf("daily-video", "backup", "tidy")
        assertEquals(ids, BallPolicy.parseIds(BallPolicy.formatIds(ids)))
    }

    @Test fun `an id with a quote and a backslash survives saving`() {
        val ids = listOf("a\"b", "c\\d")
        assertEquals(ids, BallPolicy.parseIds(BallPolicy.formatIds(ids)))
    }

    @Test fun `nothing saved or junk saved reads as no tasks`() {
        for (raw in listOf(null, "", "   ", "not json", "{}", "{\"a\":1}", "\"just a string\"")) {
            assertEquals("for: $raw", emptyList<String>(), BallPolicy.parseIds(raw))
        }
    }

    @Test fun `numbers and nested values in the saved list are ignored`() {
        assertEquals(listOf("ok"), BallPolicy.parseIds("[1, null, [\"x\"], {\"k\":\"v\"}, \"ok\", true]"))
    }

    @Test fun `blank repeated and over long ids are dropped and the list is capped`() {
        val tooLong = "x".repeat(BallPolicy.MAX_ID_LENGTH + 1)
        val raw = "[\"a\", \" \", \"a\", \"$tooLong\", \"b\", \"c\", \"d\"]"
        assertEquals(listOf("a", "b", "c"), BallPolicy.parseIds(raw))
    }

    @Test fun `saving cleans the list the same way reading does`() {
        assertEquals("[\"a\",\"b\"]", BallPolicy.formatIds(listOf(" a ", "", "a", "b")))
    }

    // ---- what the Settings card says ----

    @Test fun `status follows the switch first and the service second`() {
        assertEquals(BallPolicy.Status.OFF, BallPolicy.status(enabled = false, serviceConnected = false))
        assertEquals(BallPolicy.Status.OFF, BallPolicy.status(enabled = false, serviceConnected = true))
        assertEquals(BallPolicy.Status.WAITING_FOR_SERVICE, BallPolicy.status(enabled = true, serviceConnected = false))
        assertEquals(BallPolicy.Status.SHOWING, BallPolicy.status(enabled = true, serviceConnected = true))
    }

    // ---- where the ball is (a 1080 x 2400 screen with 80 px of status bar and 120 px of navigation bar) ----

    private val area = Area(width = 1080, height = 2400, top = 80, bottom = 120)
    private val ball = 144
    private val panelWidth = 480
    private val panelHeight = 700
    private val gap = 16

    @Test fun `the first spot is the right edge two fifths of the way down`() {
        assertEquals(Spot(936, 902), BallPolicy.defaultSpot(ball, area))
    }

    @Test fun `a ball let go on the left half rests on the left edge`() {
        assertEquals(Spot(0, 500), BallPolicy.snap(100, 500, ball, area))
    }

    @Test fun `a ball let go on the right half rests on the right edge`() {
        assertEquals(Spot(936, 500), BallPolicy.snap(800, 500, ball, area))
    }

    @Test fun `a ball whose centre is exactly in the middle goes right and one pixel less goes left`() {
        assertEquals(936, BallPolicy.snap(468, 500, ball, area).x)
        assertEquals(0, BallPolicy.snap(467, 500, ball, area).x)
    }

    @Test fun `a ball dragged over the status bar or the navigation bar is brought back`() {
        assertEquals(80, BallPolicy.snap(0, -50, ball, area).y)
        assertEquals(2136, BallPolicy.snap(0, 5000, ball, area).y)
    }

    @Test fun `a screen smaller than the ball does not crash and puts it in the corner`() {
        assertEquals(Spot(0, 0), BallPolicy.snap(10, 10, 144, Area(width = 100, height = 100)))
    }

    @Test fun `the panel opens to the right of a ball on the left edge`() {
        assertEquals(Spot(160, 500), BallPolicy.panelSpot(Spot(0, 500), ball, panelWidth, panelHeight, area, gap))
    }

    @Test fun `the panel opens to the left of a ball on the right edge`() {
        assertEquals(Spot(440, 500), BallPolicy.panelSpot(Spot(936, 500), ball, panelWidth, panelHeight, area, gap))
    }

    @Test fun `on a screen too narrow for both the panel is pushed to the left edge`() {
        val narrow = Area(width = 500, height = 2400, top = 80, bottom = 120)
        assertEquals(Spot(20, 500), BallPolicy.panelSpot(Spot(356, 500), ball, panelWidth, panelHeight, narrow, gap))
    }

    @Test fun `a panel near the bottom is lifted so that it stays on the screen`() {
        assertEquals(1580, BallPolicy.panelSpot(Spot(0, 2000), ball, panelWidth, panelHeight, area, gap).y)
    }

    @Test fun `a panel taller than the screen sits at the top`() {
        assertEquals(80, BallPolicy.panelSpot(Spot(0, 500), ball, panelWidth, 3000, area, gap).y)
    }

    // ---- the way back during a pick (INT-B4) ----

    @Test fun `without the accessibility service nothing is shown whatever else is true`() {
        for (enabled in listOf(false, true)) for (waiting in listOf(false, true)) for (front in listOf(false, true)) {
            assertEquals(
                "enabled=$enabled waiting=$waiting front=$front",
                BallPolicy.Mode.HIDDEN,
                BallPolicy.mode(enabled, serviceConnected = false, awaitingReturn = waiting, autoHostInFront = front),
            )
        }
    }

    @Test fun `with nothing waiting the switch decides between the full ball and nothing`() {
        assertEquals(BallPolicy.Mode.FULL, BallPolicy.mode(true, true, awaitingReturn = false, autoHostInFront = false))
        assertEquals(BallPolicy.Mode.FULL, BallPolicy.mode(true, true, awaitingReturn = false, autoHostInFront = true))
        assertEquals(BallPolicy.Mode.HIDDEN, BallPolicy.mode(false, true, awaitingReturn = false, autoHostInFront = false))
        assertEquals(BallPolicy.Mode.HIDDEN, BallPolicy.mode(false, true, awaitingReturn = false, autoHostInFront = true))
    }

    @Test fun `a pick waiting in another app brings the way back even when the ball is switched off`() {
        assertEquals(BallPolicy.Mode.BACK, BallPolicy.mode(false, true, awaitingReturn = true, autoHostInFront = false))
    }

    @Test fun `a pick waiting turns the switched-on ball into the way back too`() {
        assertEquals(BallPolicy.Mode.BACK, BallPolicy.mode(true, true, awaitingReturn = true, autoHostInFront = false))
    }

    @Test fun `once AutoHost is in front again the way back goes and the switch decides`() {
        assertEquals(BallPolicy.Mode.HIDDEN, BallPolicy.mode(false, true, awaitingReturn = true, autoHostInFront = true))
        assertEquals(BallPolicy.Mode.FULL, BallPolicy.mode(true, true, awaitingReturn = true, autoHostInFront = true))
    }

    @Test fun `the way back offers one row and a hidden ball offers none`() {
        assertEquals(
            listOf(Action.BackToAutoHost),
            BallPolicy.actions(running = true, quick = listOf(daily), mode = BallPolicy.Mode.BACK),
        )
        assertEquals(emptyList<Action>(), BallPolicy.actions(running = false, quick = listOf(daily), mode = BallPolicy.Mode.HIDDEN))
        assertEquals(
            BallPolicy.actions(running = true, quick = listOf(daily)),
            BallPolicy.actions(running = true, quick = listOf(daily), mode = BallPolicy.Mode.FULL),
        )
    }

    @Test fun `a ball that offers one thing does it on a tap and a fuller one opens its panel`() {
        assertEquals(Action.BackToAutoHost, BallPolicy.tapDoes(listOf(Action.BackToAutoHost)))
        assertNull(BallPolicy.tapDoes(BallPolicy.actions(running = false, quick = emptyList())))
        assertNull(BallPolicy.tapDoes(emptyList()))
    }
}
