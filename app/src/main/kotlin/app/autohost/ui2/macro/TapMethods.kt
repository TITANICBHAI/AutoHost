package app.autohost.ui2.macro

/** The ways a person can say where to tap, and how a step moves between them. Pure, so the editor only draws the choice. */
object TapMethods {

    /** A button, found by what it is (picked from the screen or typed). */
    const val BUTTON = "button"

    /** A place, shown with markers on the real screen. */
    const val MARKERS = "markers"

    /** A place, typed as X and Y. */
    const val NUMBERS = "numbers"

    val CHOICES = listOf(
        BUTTON to "A button on the screen",
        MARKERS to "Markers I place on the screen",
        NUMBERS to "X and Y numbers",
    )

    /** The most markers one placing gives; each one past the first becomes its own step. */
    const val MAX_MARKERS = 10

    /** Whether the step offers the choice at all. */
    fun applies(step: MacroStep): Boolean = step is MacroStep.Tap || step is MacroStep.LongPress || step is MacroStep.TapSpot

    /**
     * [step] changed to what [method] needs: a button step for [BUTTON], a spot step for the other two. The app stays, and a
     * press and hold stays a press and hold.
     */
    fun switched(step: MacroStep, method: String): MacroStep = when {
        method == BUTTON && step is MacroStep.TapSpot ->
            if (step.how == "hold") MacroStep.LongPress(step.pkg, "") else MacroStep.Tap(step.pkg, "")
        // where the button was when it was picked is the obvious place to start from
        method != BUTTON && step is MacroStep.Tap -> MacroStep.TapSpot(step.pkg, at = step.backup ?: Spot(50, 50))
        method != BUTTON && step is MacroStep.LongPress ->
            MacroStep.TapSpot(step.pkg, at = step.backup ?: Spot(50, 50), how = "hold")
        else -> step
    }

    /**
     * [steps] after markers were placed for the step at [index]. A spot step takes the first marker and each further one adds
     * a copy of the step after it; a swipe goes from the first marker to the second.
     */
    fun placed(steps: List<MacroStep>, index: Int, spots: List<Spot>): List<MacroStep> {
        val step = steps.getOrNull(index)
        if (spots.isEmpty() || step == null) return steps
        val replacement: List<MacroStep> = when (step) {
            is MacroStep.TapSpot -> spots.map { step.copy(at = it) }
            is MacroStep.Swipe -> listOf(step.copy(from = spots[0], to = spots.getOrNull(1) ?: step.to))
            else -> return steps
        }
        return steps.subList(0, index) + replacement + steps.subList(index + 1, steps.size)
    }
}
