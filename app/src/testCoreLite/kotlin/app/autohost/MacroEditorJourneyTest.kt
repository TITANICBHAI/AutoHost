package app.autohost

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.autohost.ui2.macro.MacroSteps
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Composes the real quick-macro editor (opened from the Build tab) the way a person would use it, in small tests so a
 * failure names the part that broke: the editor itself, the two drop-down menus, the app picker, the task picker, every
 * step kind, and Save on an unfinished macro. A layout-time crash in any of the new fields or lists fails here, not on
 * a phone (UiJourneyTest explains why). The window is 3600 dp tall so the editor and the 25-item step menu fit without
 * scrolling: this checks that the screens draw and react, not that they fit a small phone (still unverified).
 * Every wait and click names itself in its failure message, because the first CI run of this file failed with "Compose
 * did not get idle" and nothing said where. It turned out to be the pop-up dialogs the pickers first used (CI run 40:
 * both drop-down menus were fine); the pickers now open as an inline list and no test here opens a dialog.
 * SDK 35 for the same reason as [LaunchSmokeTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h3600dp")
class MacroEditorJourneyTest {

    @get:Rule val compose = createEmptyComposeRule()

    private fun <T> at(what: String, block: () -> T): T =
        try {
            block()
        } catch (t: Throwable) {
            throw AssertionError("$what -> ${t.javaClass.simpleName}: ${(t.message ?: "").take(110)}", t)
        }

    private fun shown(text: String, substring: Boolean = false): Boolean =
        compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    private fun waitForText(text: String, substring: Boolean = false) = at("wait for [$text]") {
        compose.waitUntil(timeoutMillis = 40_000) { shown(text, substring) }
    }

    private fun waitUntilGone(text: String) = at("wait until gone [$text]") {
        compose.waitUntil(timeoutMillis = 40_000) { !shown(text) }
    }

    private fun clickText(text: String) = at("click [$text]") {
        compose.onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick()
    }

    private fun waitForTabBar() = at("wait for the tab bar") {
        compose.waitUntil(timeoutMillis = 40_000) {
            compose.onAllNodes(hasText("Build") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun markOnboarded() {
        val app = ApplicationProvider.getApplicationContext<AutoHostApp>()
        runBlocking { app.graph.setOnboarded(true) }
    }

    /** Launches the app as a returning person, goes Build, Quick macro, and runs [body] with the editor open. */
    private fun withEditor(body: (ActivityScenario<MainActivity>) -> Unit) {
        markOnboarded()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitForTabBar()
            clickText("Build")
            waitForText("Quick macro")
            clickText("Quick macro")
            waitForText("+ Add step")
            body(scenario)
            scenario.onActivity { assertFalse("the editor must not close by itself", it.isFinishing) }
        }
    }

    private fun chooseWhen(current: String, wanted: String) {
        clickText(current)
        waitForText(wanted)
        clickText(wanted)
    }

    private fun addStep(label: String) {
        clickText("+ Add step")
        waitForText(label)
        clickText(label)
    }

    /** Opens a picker list by the text on its button, checks it drew its search box, and closes it without choosing. */
    private fun openAndClosePicker(buttonText: String) {
        clickText(buttonText)
        waitForText("Search")
        waitForText("Close")
        clickText("Close")
        waitUntilGone("Search")
    }

    @Test fun `the editor opens from the Build tab and shows its sections`() = withEditor {
        waitForText("Every day at a time")
        waitForText("VALUES IT CAN BE GIVEN") // SectionHeader shows its text in capitals
        waitForText("Save")
    }

    @Test fun `the when menu opens and a when that needs an app shows an app button`() = withEditor {
        chooseWhen("Every day at a time", "An app is opened")
        waitForText("App: choose an app")
        assertFalse("no package names for ordinary people", shown("package", substring = true))
    }

    @Test fun `the step menu adds a step that needs no app`() = withEditor {
        addStep("Write to the run log")
        waitForText("Message")
    }

    @Test fun `the app picker opens with a search box and closes`() = withEditor {
        chooseWhen("Every day at a time", "An app is opened")
        waitForText("App: choose an app")
        openAndClosePicker("App: choose an app")
    }

    @Test fun `the task picker opens with a search box and closes`() = withEditor {
        addStep("Run another task")
        waitForText("Task to run: choose a task")
        openAndClosePicker("Task to run: choose a task")
    }

    @Test fun `an optional app starts on any app and its list can clear the choice`() = withEditor {
        chooseWhen("Every day at a time", "A notification arrives")
        waitForText("From app (optional): Any app")
        clickText("From app (optional): Any app")
        waitForText("Search")
        waitForText("Any app")
        clickText("Any app")
        waitUntilGone("Search")
    }

    @Test fun `several times a day is in the when menu and asks for its times in words`() = withEditor {
        chooseWhen("Every day at a time", "Several times a day")
        waitForText("Times (24 h, with commas)")
        assertFalse("the box is for times, not for a rule name", shown("time.daily", substring = true))
    }

    // Several tests, not one: run 40 added all eleven steps in one editor and the eleventh "+ Add step" click missed, most
    // likely because the page had grown taller than the 3600 dp window (a click below the window hits nothing). The menu
    // now has twenty-nine kinds, so they are split into groups of at most six, named here, and the last test of this block
    // fails when a kind is added to the menu without joining a group.
    private val firstSix = listOf("Open app", "Wait for text", "Tap a button", "Type text", "Scroll", "Press a key")
    private val readRunFinish = listOf("Read text from the screen", "Run another task", "Finish with a result")
    private val speaking = listOf("Show notification", "Ask me to confirm", "Write to the run log")
    private val byTheScreen = listOf("Check the screen", "Press and hold", "Clear a field")
    private val moreScreen = listOf("Scroll until you see it", "Hide the keyboard")
    private val links = listOf("Open a web link")
    private val waiting = listOf("Wait for a notification", "Wait")
    private val phoneControls = listOf(
        "Copy to the clipboard", "Read the clipboard", "Clear an app's notifications", "Set the volume", "Set the ringer mode", "Flashlight",
    )
    private val music = listOf("Play, pause or skip")
    private val gestures = listOf("Swipe", "Tap a spot on the screen")
    private val theLock = listOf("Wake the screen", "Unlock the phone", "Lock the phone")
    private val soundAndBuzz = listOf("Say text out loud", "Vibrate")
    private val enter = listOf("Press Enter on the keyboard")
    private val seenWords = listOf("Tap words seen on screen", "Wait for words seen on screen")
    private val seenPictures = listOf("Tap a picture seen on screen", "Wait for a picture on screen")

    /** The text field whose label is [label] holds [value]. */
    private fun fieldShows(label: String, value: String) = at("field [$label] shows [$value]") {
        compose.waitUntil(timeoutMillis = 40_000) {
            compose.onAllNodes(hasText(label) and hasText(value)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun `every kind of step the menu offers is added by one of the tests of this block`() {
        val covered = firstSix + readRunFinish + speaking + byTheScreen + moreScreen + links + waiting + phoneControls + music +
            gestures + theLock + soundAndBuzz + enter + seenWords + seenPictures
        assertEquals(covered.size, covered.toSet().size)
        assertEquals(MacroSteps.menu().map { it.label }.toSet(), covered.toSet())
    }

    @Test fun `the steps that read words from the screen can be added and draw their fields`() = withEditor {
        for (label in seenWords) addStep(label)
        waitForText("Words to tap")
        waitForText("Words to wait for")
    }

    @Test fun `the steps that look for a picture can be added and ask for a screenshot`() = withEditor {
        for (label in seenPictures) addStep(label)
        waitForText("Choose a screenshot")
        waitForText("How close a match", substring = true)
    }

    @Test fun `the first six kinds of step can be added and draw their fields`() = withEditor {
        for (label in firstSix) addStep(label)
        waitForText("App: choose an app")
        waitForText("Text to wait for")
        waitForText("Button text")
        waitForText("Field label (blank: the field you just tapped)")
        waitForText("Direction: Down")
        waitForText("Key: Back")
        fieldShows("Look for it for up to (seconds, 0-600)", "10") // INT-M1g: the tap and the typing steps show it
    }

    @Test fun `reading text running another task and finishing can be added and draw their fields`() = withEditor {
        clickText("+ Add a value")
        waitForText("Default value")
        for (label in readRunFinish) addStep(label)
        waitForText("Words on the element to read")
        waitForText("Keep the text as (a name)")
        waitForText("Task to run: choose a task")
        waitForText("Values to hand over")
        waitForText("Wait up to (seconds, 1-600)")
        waitForText("Keep its answer as (optional name)")
        waitForText("Result word, for example DONE")
        waitForText("Values to return")
    }

    @Test fun `the notification the confirmation and the log steps can be added and draw their fields`() = withEditor {
        for (label in speaking) addStep(label)
        waitForText("Title")
        waitForText("Text")
        waitForText("Message")
    }

    @Test fun `checking pressing and holding and clearing look for an element and draw their fields`() = withEditor {
        for (label in byTheScreen) addStep(label)
        waitForText("Text to look for")
        waitForText("The macro stops with a message if it is not on the screen right now.", substring = true)
        waitForText("Text of what to press and hold")
        waitForText("Field label (blank: the field you just tapped)")
        waitForText("Pick it from the screen")
    }

    @Test fun `scrolling until you see something and hiding the keyboard draw their fields`() = withEditor {
        for (label in moreScreen) addStep(label)
        waitForText("Text to scroll to")
        waitForText("Direction: Down")
        waitForText("Does nothing when the keyboard is already hidden.")
    }

    @Test fun `opening a web link draws its fields and does not offer to pick from the screen`() = withEditor {
        for (label in links) addStep(label)
        waitForText("Web address (starts with https://)")
        waitForText("App to open it in (optional): Let the phone choose")
        waitForText("AutoHost does not wait for the page to load.", substring = true)
        assertFalse("a link looks for nothing on the screen", shown("Pick it from the screen"))
        assertFalse("no package names for ordinary people", shown("package", substring = true))
    }

    @Test fun `waiting for a notification draws its fields and does not offer to pick from the screen`() = withEditor {
        for (label in waiting) addStep(label)
        waitForText("App: choose an app")
        waitForText("Words in it (optional)")
        waitForText("Wait up to (seconds, 1-3600)")
        waitForText("Put this right after the step that makes the app send it.", substring = true)
        waitForText("Wait for (seconds)")
        fieldShows("Pause between steps (seconds)", "1") // INT-M1i: a new macro rests a second between steps
        assertFalse("waiting for a notification looks for nothing on the screen", shown("Pick it from the screen"))
        assertFalse("no package names for ordinary people", shown("package", substring = true))
    }

    @Test fun `the phone controls can be added and draw their fields`() = withEditor {
        for (label in phoneControls) addStep(label)
        waitForText("Text to copy")
        waitForText("Keep the text as (a name)")
        waitForText("AutoHost's keyboard has to be switched on first.", substring = true)
        waitForText("App: choose an app")
        waitForText("Sound: Media (music and video)")
        waitForText("Volume (0-100)")
        waitForText("Mode: Vibrate only")
        waitForText("Do not disturb access", substring = true)
        waitForText("Flashlight: Turn it on")
        assertFalse("no package names for ordinary people", shown("package", substring = true))
    }

    @Test fun `the wake, unlock and lock steps can be added and say what they need`() = withEditor {
        for (label in theLock) addStep(label)
        waitForText("The lock stays as it is.", substring = true)
        // S09-17: the PIN is saved right here in the step, not on a Settings screen
        waitForText("Save PIN or password")
        waitForText("Lock again when the macro ends")
        waitForText("Locks the phone now.", substring = true)
        assertFalse("no package names for ordinary people", shown("package", substring = true))
    }

    @Test fun `the Enter step can be added and says where it presses`() = withEditor {
        for (label in enter) addStep(label)
        waitForText("App: choose an app")
        waitForText("Put it after Type text.", substring = true)
    }

    @Test fun `the say and vibrate steps can be added and draw their fields`() = withEditor {
        for (label in soundAndBuzz) addStep(label)
        waitForText("What to say")
        waitForText("still speaking", substring = true)
        waitForText("Vibrate for (seconds)")
    }

    @Test fun `the swipe and tap a spot steps can be added and draw their fields`() = withEditor {
        for (label in gestures) addStep(label)
        waitForText("Ready-made swipe: Scroll down (finger moves up)")
        waitForText("Speed: Normal")
        waitForText("Time it takes (milliseconds)")
        waitForText("From: across %")
        waitForText("To: down %")
        waitForText("What to do: Tap")
        waitForText("Place markers on the screen")
        clickText("Where: Markers I place on the screen")
        waitForText("X and Y numbers")
        clickText("X and Y numbers")
        waitForText("Spot: across %")
        waitForText("Tap a button is steadier.", substring = true)
        assertFalse("a gesture looks for nothing on the screen", shown("Pick it from the screen"))
        assertFalse("no package names for ordinary people", shown("package", substring = true))
    }

    @Test fun `a ready-made swipe and press and hold change what the step shows`() = withEditor {
        addStep("Swipe")
        clickText("Ready-made swipe: Scroll down (finger moves up)")
        waitForText("Pull to refresh")
        clickText("Pull to refresh")
        waitForText("Ready-made swipe: Pull to refresh")
        fieldShows("To: down %", "80")
        waitForText("Speed: Own (600 ms)")
        addStep("Tap a spot on the screen")
        assertFalse("the hold time shows for a hold only", shown("Hold for (milliseconds)"))
        clickText("What to do: Tap")
        waitForText("Press and hold")
        clickText("Press and hold")
        waitForText("Hold for (milliseconds)")
    }

    @Test fun `dragging on the little screen sets where a swipe starts and ends`() = withEditor {
        addStep("Swipe")
        at("drag on the little screen") {
            compose.onNodeWithContentDescription("Screen pad").performTouchInput {
                down(Offset(width * 0.2f, height * 0.8f))
                moveTo(Offset(width * 0.8f, height * 0.2f))
                up()
            }
        }
        waitForText("Ready-made swipe: choose")
        fieldShows("From: across %", "20")
        fieldShows("From: down %", "80")
        fieldShows("To: across %", "80")
        fieldShows("To: down %", "20")
    }

    @Test fun `the media button step can be added and draws its field`() = withEditor {
        for (label in music) addStep(label)
        waitForText("Button: Pause")
        waitForText("Presses that button for whichever player", substring = true)
        assertFalse("no package names for ordinary people", shown("package", substring = true))
    }

    @Test fun `the app a link opens in is optional and its list can clear the choice`() = withEditor {
        addStep("Open a web link")
        waitForText("App to open it in (optional): Let the phone choose")
        clickText("App to open it in (optional): Let the phone choose")
        waitForText("Search")
        waitForText("Let the phone choose")
        clickText("Let the phone choose")
        waitUntilGone("Search")
    }

    @Test fun `a check can be turned round from its more ways to find it`() = withEditor {
        addStep("Check the screen")
        waitForText("Text to look for")
        assertFalse("closed until asked for", shown("Stop if it IS on the screen instead"))
        clickText("More ways to find it")
        waitForText("Stop if it IS on the screen instead")
        waitForText("Find it by: Words on it")
    }

    @Test fun `a step that looks for something on the screen offers more ways to find it`() = withEditor {
        addStep("Tap a button")
        waitForText("Button text")
        assertFalse("closed until asked for", shown("Find it by: Words on it"))
        clickText("More ways to find it")
        waitForText("Find it by: Words on it")
        waitForText("Part of the words is enough")
        waitForText("If several match, use number (1 = the first)")
        waitForText("Skip this step if it is not on the screen")
        clickText("Find it by: Words on it")
        waitForText("Its description")
        clickText("Its description")
        waitForText("Find it by: Its description")
        waitForText("Button description")
        waitForText("Part of the description is enough")
    }

    @Test fun `only the steps that look for something offer to pick it from the screen`() = withEditor {
        addStep("Open app")
        addStep("Scroll")
        addStep("Hide the keyboard")
        assertFalse("opening an app, scrolling or hiding the keyboard looks for nothing", shown("Pick it from the screen"))
        addStep("Tap a button")
        waitForText("Pick it from the screen")
    }

    @Test fun `picking from the screen asks for the app first and starts nothing without one`() = withEditor {
        addStep("Tap a button")
        waitForText("Pick it from the screen")
        assertFalse("nothing is being picked yet", shown("Show what AutoHost saw"))
        clickText("Pick it from the screen")
        waitForText("Choose the app first.")
        assertFalse("no app, so no waiting step", shown("Show what AutoHost saw"))
    }

    @Test fun `saving an unfinished macro says what is missing in plain words`() = withEditor {
        addStep("Open app")
        clickText("Save")
        waitForText("Give the macro a name.")
        waitForText("needs an app: choose one from the list.", substring = true)
        assertFalse("no package names for ordinary people", shown("package", substring = true))
        assertFalse("no package names for ordinary people", shown("com.android", substring = true))
    }
}
