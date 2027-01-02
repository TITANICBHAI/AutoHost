package app.autohost.ui2.macro

import app.autohost.core.common.FakeClock
import app.autohost.core.model.Bounds
import app.autohost.core.model.UiNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INT-N2: the steps of picking an element from the screen, from the first tap on "Pick it from the screen" to the sentence
 * that confirms the pick. The watcher is the real [ScreenPeek] over a fake phone, so each state is what a person would see.
 */
class PickFlowTest {

    private val video = "com.example.video"

    private class Phone {
        var accessibilityOn = true
        var front = ""
        var screen: List<UiNode> = emptyList()
        var canOpen = true
    }

    private val phone = Phone()
    private val clock = FakeClock()
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)

    @After fun stopLooking() {
        scope.cancel()
    }

    private fun watcher() = ScreenPeek(
        clock = clock,
        scope = scope,
        ready = { phone.accessibilityOn },
        foreground = { phone.front },
        read = { _ -> phone.screen },
        openApp = { _ -> phone.canOpen },
        pollMs = 3_600_000L,
    )

    /** A screen with one button that has a name from the app, and one tappable icon that nothing names. */
    private val screen = listOf(
        UiNode(0, -1, 0, video, "android.widget.FrameLayout", "", "", "", Bounds(0, 0, 1000, 1000), setOf("visible")),
        UiNode(
            1, 0, 1, video, "android.widget.Button", "com.example.video:id/create", "Create", "",
            Bounds(0, 100, 1000, 190), setOf("visible", "clickable"),
        ),
        UiNode(
            2, 0, 1, video, "android.widget.ImageButton", "", "", "",
            Bounds(0, 200, 1000, 290), setOf("visible", "clickable"),
        ),
    )

    /** The editor's state after the person went to the screen and came back: waiting, with [screen] already seen. */
    private fun waitingWithScreen(peek: ScreenPeek): PickState {
        val waiting = PickFlow.start(peek, 2, video)
        phone.front = video
        phone.screen = screen
        peek.sample()
        return waiting
    }

    @Test fun `given a timer when looking starts then the note says how long there is`() {
        val state = PickFlow.start(watcher(), 0, video, 8)
        assertEquals(PickPhase.WAITING, state.phase)
        assertEquals(PickFlow.timedNote("The app is open.", 8), state.note)
    }

    @Test fun `no app chosen says to choose one first`() {
        val peek = watcher()
        assertEquals(PickState(step = 3, note = PickFlow.CHOOSE_THE_APP), PickFlow.start(peek, 3, ""))
        assertEquals("", peek.watching)
    }

    @Test fun `accessibility off says to turn it on and looks at nothing`() {
        phone.accessibilityOn = false
        val peek = watcher()
        assertEquals(PickState(step = 0, note = PickFlow.TURN_ON_ACCESSIBILITY), PickFlow.start(peek, 0, video))
        assertEquals("", peek.watching)
    }

    @Test fun `starting opens the app and waits for the person to come back`() {
        val peek = watcher()
        val state = PickFlow.start(peek, 1, video)
        assertEquals(PickState(step = 1, phase = PickPhase.WAITING, note = PickFlow.APP_IS_OPEN), state)
        assertEquals(video, peek.watching)
    }

    @Test fun `an app that cannot be opened from here asks the person to open it`() {
        phone.canOpen = false
        val state = PickFlow.start(watcher(), 1, video)
        assertEquals(PickPhase.WAITING, state.phase)
        assertEquals(PickFlow.OPEN_THE_APP_YOURSELF, state.note)
    }

    @Test fun `starting for another step ends the watch of the earlier one`() {
        val peek = watcher()
        PickFlow.start(peek, 0, video)
        assertEquals(video, peek.watching)
        val second = PickFlow.start(peek, 1, "")
        assertEquals(1, second.step)
        assertEquals("", peek.watching)
    }

    @Test fun `showing lists what was seen`() {
        val peek = watcher()
        val listing = PickFlow.show(peek, waitingWithScreen(peek))
        assertEquals(PickPhase.LISTING, listing.phase)
        assertEquals(2, listing.step)
        assertEquals("", listing.note)
        assertEquals(listOf(1, 2), listing.rows.map { it.node.index })
        assertEquals(screen, listing.nodes)
    }

    @Test fun `given a screen size when showing then the map is told how big the screen was`() {
        val peek = ScreenPeek(
            clock = clock,
            scope = scope,
            ready = { true },
            foreground = { phone.front },
            read = { _ -> phone.screen },
            openApp = { _ -> true },
            pollMs = 3_600_000L,
            screenSize = { 1080 to 2400 },
        )
        val listing = PickFlow.show(peek, waitingWithScreen(peek))
        assertEquals(1080, listing.screenWidth)
        assertEquals(2400, listing.screenHeight)
    }

    @Test fun `showing before anything was seen keeps waiting and says what to do`() {
        val peek = watcher()
        val waiting = PickFlow.start(peek, 0, video)
        val state = PickFlow.show(peek, waiting)
        assertEquals(PickPhase.WAITING, state.phase)
        assertEquals(PickFlow.NOTHING_SEEN_YET, state.note)
        assertTrue(state.rows.isEmpty())
    }

    @Test fun `listing what was seen ends the wait for the person to come back`() {
        val peek = watcher()
        val waiting = waitingWithScreen(peek)
        assertTrue("away from AutoHost, so a way back is wanted", peek.awaitingReturn.value)
        PickFlow.show(peek, waiting)
        assertFalse("back with the list in front of them", peek.awaitingReturn.value)
        assertEquals("the watch itself goes on until a row is chosen", video, peek.watching)
    }

    @Test fun `showing before anything was seen keeps waiting for the person to come back`() {
        val peek = watcher()
        PickFlow.show(peek, PickFlow.start(peek, 0, video))
        assertTrue(peek.awaitingReturn.value)
    }

    @Test fun `showing after the watch ran out says it stopped`() {
        val peek = watcher()
        val waiting = PickFlow.start(peek, 0, video)
        clock.advance(ScreenPeek.MAX_WATCH_MS)
        peek.sample()
        val state = PickFlow.show(peek, waiting)
        assertEquals(PickPhase.IDLE, state.phase)
        assertEquals(PickFlow.STOPPED_LOOKING, state.note)
    }

    @Test fun `showing when nothing is waiting changes nothing`() {
        val peek = watcher()
        val idle = PickState(step = 0, note = "Picked something.")
        assertSame(idle, PickFlow.show(peek, idle))
    }

    @Test fun `choosing a row gives the pick and forgets what was seen`() {
        val peek = watcher()
        val listing = PickFlow.show(peek, waitingWithScreen(peek))
        val choice = PickFlow.choose(peek, listing, listing.rows.first { it.node.index == 1 })
        val picked = choice.picked
        assertNotNull(picked)
        assertEquals("create", picked!!.value)
        assertEquals(FindOptions(by = FindBy.ID), picked.find)
        assertEquals(PickPhase.IDLE, choice.state.phase)
        assertEquals(2, choice.state.step)
        assertEquals(ElementPicker.confirmation(picked), choice.state.note)
        assertTrue("the list is gone", choice.state.rows.isEmpty())
        assertTrue("and so is the snapshot", choice.state.nodes.isEmpty())
        assertEquals("the watch ended", "", peek.watching)
        assertTrue(peek.latest().isEmpty())
    }

    @Test fun `choosing an element nothing steady identifies keeps the list and says so`() {
        val peek = watcher()
        val listing = PickFlow.show(peek, waitingWithScreen(peek))
        val choice = PickFlow.choose(peek, listing, listing.rows.first { it.node.index == 2 })
        assertNull(choice.picked)
        assertEquals(PickPhase.LISTING, choice.state.phase)
        assertEquals(listing.rows, choice.state.rows)
        assertEquals(PickFlow.CANNOT_RECOGNISE, choice.state.note)
        assertEquals("the person can pick another one", video, peek.watching)
    }

    @Test fun `when only the place is needed an element nothing identifies is picked by its spot`() {
        val peek = watcher()
        val listing = PickFlow.show(peek, waitingWithScreen(peek)).copy(screenWidth = 1000, screenHeight = 1000)
        val choice = PickFlow.choose(peek, listing, listing.rows.first { it.node.index == 2 }, spotWillDo = true)
        assertNull(choice.picked)
        assertEquals(Spot.ofPixels(500, 245, 1000, 1000), choice.spot)
        assertEquals(PickFlow.SPOT_ONLY, choice.state.note)
        assertEquals(PickPhase.IDLE, choice.state.phase)
        assertEquals("the watch ended", "", peek.watching)
    }

    @Test fun `a recognised element also gives the spot it was at`() {
        val peek = watcher()
        val listing = PickFlow.show(peek, waitingWithScreen(peek)).copy(screenWidth = 1000, screenHeight = 1000)
        val choice = PickFlow.choose(peek, listing, listing.rows.first { it.node.index == 1 })
        assertNotNull(choice.picked)
        assertEquals(Spot.ofPixels(500, 145, 1000, 1000), choice.spot)
    }

    @Test fun `a spot is not made up when the screen size is unknown or the element is off the screen`() {
        val button = screen[2]
        assertNull(PickFlow.spotOf(button, PickState()))
        assertNull(PickFlow.spotOf(button, PickState(screenWidth = 1000, screenHeight = 200)))
    }

    @Test fun `choosing when no list is showing does nothing`() {
        val peek = watcher()
        val waiting = waitingWithScreen(peek)
        val row = ElementPicker.rows(screen).first()
        val choice = PickFlow.choose(peek, waiting, row)
        assertNull(choice.picked)
        assertSame(waiting, choice.state)
    }

    @Test fun `cancelling stops looking and clears everything`() {
        val peek = watcher()
        val listing = PickFlow.show(peek, waitingWithScreen(peek))
        assertTrue(listing.rows.isNotEmpty())
        assertEquals(PickState(), PickFlow.cancel(peek))
        assertEquals("", peek.watching)
        assertTrue(peek.latest().isEmpty())
    }

    @Test fun `choosing another app for the step ends the pick`() {
        val peek = watcher()
        val waiting = PickFlow.start(peek, 1, video)
        assertEquals(PickState(), PickFlow.edited(peek, waiting, 1, appChanged = true))
        assertEquals("", peek.watching)
    }

    @Test fun `typing in the step hides the old confirmation but not a pick in progress`() {
        val peek = watcher()
        val confirmed = PickState(step = 1, note = "Picked \"Create\". AutoHost will find it by its name in the app.")
        assertEquals(PickState(step = 1), PickFlow.edited(peek, confirmed, 1, appChanged = false))
        val waiting = PickFlow.start(peek, 1, video)
        assertSame(waiting, PickFlow.edited(peek, waiting, 1, appChanged = false))
        assertEquals(video, peek.watching)
    }

    @Test fun `editing a different step changes nothing`() {
        val peek = watcher()
        val waiting = PickFlow.start(peek, 1, video)
        assertSame(waiting, PickFlow.edited(peek, waiting, 0, appChanged = true))
        assertEquals(video, peek.watching)
    }
}
