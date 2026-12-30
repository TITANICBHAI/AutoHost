package app.autohost.ui2.macro

import app.autohost.core.common.AhJson
import app.autohost.core.model.FlowStep
import app.autohost.core.model.TaskManifest
import app.autohost.runtime.flow.FlowParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Try up to N times" and "carry on if it fails", from the editor's rows to the compiled flow and back from the file. */
class StepFailureTest {

    private val pkg = "com.example.app"

    private fun macro(steps: List<MacroStep>, onFail: List<OnFail> = emptyList()) =
        Macro("Try it", "daily", mapOf("time" to "07:30"), steps, onFail = onFail)

    private fun compiled(m: Macro): CompiledMacro = (MacroCompiler.compile(m, 123456L) as MacroResult.Ok).compiled

    private fun flow(step: MacroStep, onFail: OnFail): FlowStep =
        FlowParser.parse(compiled(macro(listOf(step), listOf(onFail))).flowJson).steps.single()

    private fun manifest(m: Macro): TaskManifest = AhJson.json.decodeFromString(TaskManifest.serializer(), compiled(m).taskJson)

    @Test fun `a step with nothing set compiles as before`() {
        val step = flow(MacroStep.Tap(pkg, "OK"), OnFail())
        assertEquals("tapOn", step.command)
        assertFalse(step.optional)
    }

    @Test fun `carry on marks the step itself`() {
        val step = flow(MacroStep.OpenApp(pkg), OnFail(carryOn = true))
        assertEquals("launchApp", step.command)
        assertTrue(step.optional)
    }

    @Test fun `several tries wrap the step and retry any failure`() {
        val step = flow(MacroStep.Tap(pkg, "OK"), OnFail(tries = 3))
        assertEquals("retry", step.command)
        assertEquals(2, step.times)
        assertEquals("true", step.body.getValue("anyFailure").toString())
        assertFalse(step.optional)
        assertEquals(listOf("tapOn"), step.steps.map { it.command })
    }

    @Test fun `a step that may be skipped is skipped only after its last try`() {
        for (step in listOf(
            flow(MacroStep.Tap(pkg, "OK", optional = true), OnFail(tries = 2)),
            flow(MacroStep.Tap(pkg, "OK"), OnFail(tries = 2, carryOn = true)),
        )) {
            assertTrue("the retry is what may be skipped", step.optional)
            assertFalse("a skipped first try would look like success", step.steps.single().optional)
        }
    }

    @Test fun `unlocking is never tried again or carried past`() {
        val step = flow(MacroStep.UnlockPhone(), OnFail(tries = 5, carryOn = true))
        assertEquals("unlockScreen", step.command)
        assertFalse(step.optional)
    }

    @Test fun `steps that cannot fail or that ask a question take no setting`() {
        assertFalse(StepRows.canHandleFailure(MacroStep.Wait("1")))
        assertFalse(StepRows.canHandleFailure(MacroStep.Ask("Go on?", "")))
        assertFalse(StepRows.canHandleFailure(MacroStep.UnlockPhone()))
        assertTrue(StepRows.canHandleFailure(MacroStep.Tap(pkg, "OK")))
    }

    @Test fun `each extra try makes the run time limit longer`() {
        val tap = listOf(MacroStep.Tap(pkg, "OK", findSeconds = 60))
        val once = manifest(macro(tap)).execution.idleTimeoutSeconds
        val thrice = manifest(macro(tap, listOf(OnFail(tries = 3)))).execution.idleTimeoutSeconds
        assertEquals(once + 2 * 61, thrice)
    }

    @Test fun `more than ten tries is refused`() {
        val result = MacroCompiler.compile(macro(listOf(MacroStep.Tap(pkg, "OK")), listOf(OnFail(tries = 11))), 1L)
        assertTrue(result is MacroResult.Invalid)
    }

    @Test fun `the setting is kept in the macro file`() {
        val m = macro(listOf(MacroStep.Tap(pkg, "OK"), MacroStep.OpenApp(pkg)), listOf(OnFail(tries = 3), OnFail(carryOn = true)))
        assertEquals(m, MacroFile.read(MacroFile.write(m)))
    }

    @Test fun `a macro without settings reads back without them`() {
        val m = macro(listOf(MacroStep.Tap(pkg, "OK")))
        assertEquals(m, MacroFile.read(MacroFile.write(m)))
        assertFalse(MacroFile.write(m).contains("tries"))
    }

    @Test fun `rows give back an empty list when no step has a setting`() {
        val rows = StepRows.of(macro(listOf(MacroStep.Tap(pkg, "OK"))))
        assertEquals(emptyList<OnFail>(), StepRows.onFail(rows))
    }

    @Test fun `markers placed on a tap give each new copy the setting of that step`() {
        val rows = listOf(
            StepRow(MacroStep.OpenApp(pkg)),
            StepRow(MacroStep.TapSpot(pkg), OnFail(tries = 2)),
            StepRow(MacroStep.Notify("t", "x"), OnFail(carryOn = true)),
        )
        val placed = StepRows.placed(rows, 1, listOf(Spot(10, 10), Spot(20, 20)))
        assertEquals(listOf(OnFail(), OnFail(tries = 2), OnFail(tries = 2), OnFail(carryOn = true)), placed.map { it.onFail })
        assertEquals(rows, StepRows.placed(rows, -1, listOf(Spot(1, 1))))
    }
}
