package app.autohost.ui2.macro

/** What a macro does when one step fails. The default is what it always did: the macro stops. */
data class OnFail(val tries: Int = 1, val carryOn: Boolean = false)

/** One step in the editor with its failure setting, so moving or removing the step takes the setting with it. */
data class StepRow(val step: MacroStep, val onFail: OnFail = OnFail())

/** The pure rules behind "Try up to N times" and "Carry on if it fails". */
object StepRows {

    /** What the editor offers; [MAX_TRIES] is the most a saved macro may hold. */
    val TRY_CHOICES = listOf(1, 2, 3, 5, 10)
    const val MAX_TRIES = 10

    /**
     * Unlocking is never repeated or carried past (every wrong saved PIN counts against the phone), a Wait and a Finish cannot
     * fail, and carrying on after a "No" would defeat a question.
     */
    fun canHandleFailure(step: MacroStep): Boolean = when (step) {
        is MacroStep.Wait, is MacroStep.Finish, is MacroStep.Ask, is MacroStep.UnlockPhone -> false
        else -> true
    }

    /** Steps whose own fields already offer skipping them, so the editor does not offer it twice. */
    fun hasOwnSkipSwitch(step: MacroStep): Boolean =
        step is MacroStep.Tap || step is MacroStep.WaitFor || step is MacroStep.LongPress || step is MacroStep.ScrollTo ||
            step is MacroStep.TapSeen || step is MacroStep.WaitSeen || step is MacroStep.TapPicture || step is MacroStep.WaitPicture

    /** The setting that counts for the step at [index]: the default when none is kept or the step takes none. */
    fun onFailOf(macro: Macro, index: Int): OnFail =
        macro.onFail.getOrNull(index)?.takeIf { canHandleFailure(macro.steps[index]) } ?: OnFail()

    fun of(macro: Macro): List<StepRow> = macro.steps.mapIndexed { i, step -> StepRow(step, onFailOf(macro, i)) }

    fun steps(rows: List<StepRow>): List<MacroStep> = rows.map { it.step }

    /** The list a [Macro] keeps: empty when no step has a setting, so such a macro reads and writes as it always did. */
    fun onFail(rows: List<StepRow>): List<OnFail> =
        rows.map { it.onFail }.takeIf { list -> list.any { it != OnFail() } }.orEmpty()

    /** [TapMethods.placed] for rows: the copies a marker tap adds take the setting of the step they came from. */
    fun placed(rows: List<StepRow>, index: Int, spots: List<Spot>): List<StepRow> {
        val from = rows.getOrNull(index) ?: return rows
        val updated = TapMethods.placed(steps(rows), index, spots)
        val added = updated.size - rows.size
        val replaced = updated.subList(index, index + added + 1).map { StepRow(it, from.onFail) }
        return rows.subList(0, index) + replaced + rows.subList(index + 1, rows.size)
    }
}
