package app.autohost.ui2.macro

import app.autohost.core.model.UiNode

/** Where "Pick it from the screen" is for the step being filled in. */
enum class PickPhase {
    /** Nothing in progress: the button is shown, with a note under it when there is one (a refusal, or what was just picked). */
    IDLE,

    /** Another app is being watched; the person goes there, opens the screen they mean and comes back. */
    WAITING,

    /** The list of what was seen is shown, and one row is to be chosen. */
    LISTING,
}

/**
 * Everything the "Pick it from the screen" part of the quick macro editor shows. [step] is the position of the step being
 * filled in (-1 when none); [rows] are what the list shows and [nodes] is the snapshot they came from, which the screen map
 * draws (outlines and words, no picture; [screenWidth] by [screenHeight] is the screen it was read on). Both are dropped as
 * soon as the pick ends.
 */
data class PickState(
    val step: Int = -1,
    val phase: PickPhase = PickPhase.IDLE,
    val note: String = "",
    val rows: List<ScreenElement> = emptyList(),
    val nodes: List<UiNode> = emptyList(),
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
)

/**
 * The outcome of choosing a row: the new [state]; [picked] when the element could be recognised again (null when it could
 * not); and [spot], where it was on the screen. A spot without a pick means only its place can be used.
 */
data class PickChoice(val state: PickState, val picked: PickedElement?, val spot: Spot? = null)

/**
 * INT-N2: the steps of picking an element from the screen, as plain functions from one [PickState] to the next so they are
 * tested on the JVM without a phone. The only thing they touch besides the state is the [ScreenPeek] that does the looking;
 * the editor keeps the state and writes the picked element into the step.
 */
object PickFlow {

    /** Starts looking at [pkg] for step [index]; the answer is either a waiting state (the person goes and looks) or an idle one saying why not. */
    fun start(peek: ScreenPeek, index: Int, pkg: String, captureSeconds: Int = 0): PickState {
        // a watch for another step ends here, whatever the new one turns out to be
        peek.stop()
        val timed = captureSeconds > 0
        return when (peek.start(pkg, captureSeconds * 1000L)) {
            PeekStart.NO_APP -> PickState(step = index, note = CHOOSE_THE_APP)
            PeekStart.NEEDS_ACCESSIBILITY -> PickState(step = index, note = TURN_ON_ACCESSIBILITY)
            PeekStart.OPENED -> PickState(
                step = index, phase = PickPhase.WAITING,
                note = if (timed) timedNote("The app is open.", captureSeconds) else APP_IS_OPEN,
            )
            PeekStart.OPEN_IT_YOURSELF -> PickState(
                step = index, phase = PickPhase.WAITING,
                note = if (timed) timedNote("Open the app yourself.", captureSeconds) else OPEN_THE_APP_YOURSELF,
            )
        }
    }

    /** What is said when the screen will be captured on a timer. */
    internal fun timedNote(opening: String, seconds: Int): String =
        "$opening Go to the screen you want. AutoHost captures it after $seconds seconds and brings the list back." + BALL_HINT

    /** The person is back and asks to see what was seen: the list when there is one, else a note saying what to do. */
    fun show(peek: ScreenPeek, state: PickState): PickState {
        if (state.phase != PickPhase.WAITING) return state
        if (peek.watching.isEmpty()) return state.copy(phase = PickPhase.IDLE, note = STOPPED_LOOKING)
        val seen = peek.latest()
        val rows = ElementPicker.rows(seen)
        if (rows.isEmpty()) return state.copy(note = NOTHING_SEEN_YET)
        // the person is back with the list in front of them: nothing needs to bring them back now (INT-B4)
        peek.returned()
        val (width, height) = peek.latestScreenSize()
        return state.copy(
            phase = PickPhase.LISTING, note = "", rows = rows, nodes = seen, screenWidth = width, screenHeight = height,
        )
    }

    /**
     * The person tapped [row]: it becomes the pick when a way of finding it again exists. When none does and [spotWillDo]
     * (the step only has to tap the place), its spot is the pick; otherwise the list stays and a note says so.
     */
    fun choose(peek: ScreenPeek, state: PickState, row: ScreenElement, spotWillDo: Boolean = false): PickChoice {
        if (state.phase != PickPhase.LISTING) return PickChoice(state, null)
        val spot = spotOf(row.node, state)
        val picked = ElementPicker.describe(row.node, state.nodes)
        if (picked == null && (!spotWillDo || spot == null)) return PickChoice(state.copy(note = CANNOT_RECOGNISE), null)
        peek.stop()
        val note = if (picked == null) SPOT_ONLY else ElementPicker.confirmation(picked)
        return PickChoice(PickState(step = state.step, note = note), picked, spot)
    }

    /** The middle of [node] as a share of the screen, or null when the screen size or the element's place is not usable. */
    fun spotOf(node: UiNode, state: PickState): Spot? {
        val box = node.bounds
        if (state.screenWidth <= 0 || state.screenHeight <= 0 || box.width <= 0 || box.height <= 0) return null
        val x = box.l + box.width / 2
        val y = box.t + box.height / 2
        if (x !in 0 until state.screenWidth || y !in 0 until state.screenHeight) return null
        return Spot.ofPixels(x, y, state.screenWidth, state.screenHeight)
    }

    /** Stops looking and forgets everything that was seen. */
    fun cancel(peek: ScreenPeek): PickState {
        peek.stop()
        return PickState()
    }

    /**
     * The person changed step [index]. Another app ends the pick (what was seen belongs to the old one); any other change only
     * hides the sentence that confirmed an earlier pick, since that sentence may not be true any more.
     */
    fun edited(peek: ScreenPeek, state: PickState, index: Int, appChanged: Boolean): PickState = when {
        state.step != index -> state
        appChanged -> cancel(peek)
        state.phase == PickPhase.IDLE -> state.copy(note = "")
        else -> state
    }

    /** Said wherever the person is sent away (INT-B4). The ball only appears when the accessibility service allows it, hence "if". */
    private const val BALL_HINT = " If a round AutoHost button is at the edge of the screen, tap it to come back."

    internal const val CHOOSE_THE_APP = "Choose the app first."
    internal const val TURN_ON_ACCESSIBILITY =
        "AutoHost cannot read other apps until you turn on its accessibility service. Turn it on, then tap this again."
    internal const val APP_IS_OPEN =
        "The app is open. Go to the screen you want, give it a second, then come back to AutoHost and tap Show what AutoHost saw." +
            BALL_HINT
    internal const val OPEN_THE_APP_YOURSELF =
        "Open the app yourself and go to the screen you want, give it a second, then come back to AutoHost and tap Show what AutoHost saw." +
            BALL_HINT
    internal const val STOPPED_LOOKING = "AutoHost stopped looking after a few minutes. Tap Pick it from the screen to start again."
    internal const val NOTHING_SEEN_YET =
        "AutoHost has not seen that app yet. Open the screen you want in it, give it a second, then come back and tap Show what AutoHost saw again." +
            BALL_HINT
    internal const val SPOT_ONLY =
        "Nothing names that one, so this step taps the spot where it was. If the app moves it, the tap will miss."
    internal const val CANNOT_RECOGNISE =
        "AutoHost cannot find a steady way to recognise that one. Pick another one, or type its words yourself."
}
