package app.autohost.surfaces

import android.content.Intent
import app.autohost.AppGraph
import app.autohost.MainActivity
import app.autohost.capabilities.a11y.A11yBridge
import app.autohost.core.common.ForegroundTracker
import app.autohost.core.engine.surfaces.BallPolicy
import app.autohost.ui.TaskCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * INT-B2 (ADR-107): owns the floating ball. The ball is shown when the person's switch is on and the accessibility service is
 * connected ([BallPolicy.status]); it goes with the service (its windows are the service's) and comes back with it.
 *
 * INT-B4: while the person is away from AutoHost with a pick from another app's screen waiting for them to come back
 * ([app.autohost.ui2.macro.ScreenPeek.awaitingReturn]), the ball is only the way back ([BallPolicy.mode]), switch or no
 * switch, until AutoHost's own screen is showing again ([appShowing]).
 *
 * What a tap on a row does, and why each goes where it goes (AGENTS.md rule 8, one action path):
 * - Stop everything: [AppGraph.globalStop], the same kill switch as the notification, the strip and the volume key.
 * - Run a chosen task: [SurfaceRuns.start], the path tiles, shortcuts and widgets use, so every check a run normally gets
 *   (policy, grants, consent) still happens; the ball adds no way to run anything the Run button cannot.
 * - Ask the agent, Open AutoHost, Back to AutoHost: start AutoHost's own activity (the first with the route that opens the
 *   Agent tab, the others without one).
 * - Ask about this screen (INT-B5): the same as Ask the agent, after telling the chat, in memory, which app was in front
 *   ([app.autohost.ui2.chat.ScreenQuestion]). The chat then lists that app and turns the pictures switch on for the one
 *   message if the model allows it; it sends nothing, so the person still types the question and taps Send.
 * - Hide the ball: turns the switch off; Settings turns it back on.
 */
class BallController(
    private val graph: AppGraph,
    private val prefs: SurfacesPrefs,
    private val scope: CoroutineScope,
) {

    private var overlay: BallOverlay? = null

    /** True while any run is active (the ring, and whether the open ball offers Stop). */
    @Volatile
    private var running = false

    /** Every task the person could choose, with its name; the open ball offers the chosen ones that still exist. */
    @Volatile
    private var catalog: List<BallPolicy.QuickTask> = emptyList()

    /** INT-B4: a pick from another app's screen is waiting for the person to come back. */
    @Volatile
    private var awaiting = false

    /** INT-B4: AutoHost's own screen is showing, so a way back to it would only be in the way. */
    @Volatile
    private var autoHostInFront = false

    fun start() {
        scope.launch {
            graph.screenPeek.awaitingReturn.collect { waiting ->
                awaiting = waiting
                refresh()
            }
        }
        scope.launch {
            graph.runStore.runs.collect { runs ->
                val now = runs.any { it.active }
                running = now
                MainThread.post { overlay?.setRunning(now) }
            }
        }
        scope.launch {
            TaskCatalog.observe(graph.data.tasks.observeActive(), graph.devTasks.tasks).collect { entries ->
                catalog = entries.map { BallPolicy.QuickTask(it.taskId, it.name) }
            }
        }
        scope.launch {
            // The ball's windows are the service's: they die with it, so a fresh overlay is built when it comes back.
            A11yBridge.service.collect { service ->
                MainThread.post {
                    if (service == null) {
                        overlay?.hide()
                        overlay = null
                    } else {
                        reconcile()
                    }
                }
            }
        }
    }

    /** Settings calls this after the switch or the chosen tasks changed. */
    fun refresh() {
        MainThread.post { reconcile() }
    }

    /** Settings: "Reset position". Forgets the saved spot and puts the ball back at its first place. */
    fun resetPosition() {
        prefs.setBallSpot(null)
        MainThread.post {
            overlay?.hide()
            reconcile()
        }
    }

    /**
     * INT-B4: MainActivity says whether AutoHost's own screen is showing (started and not yet stopped). The way back is not
     * wanted over AutoHost itself. The activity's own lifecycle is used rather than the accessibility service's "app in
     * front", because the service may also report AutoHost's own overlay windows and hide the way back by mistake.
     */
    fun appShowing(showing: Boolean) {
        if (autoHostInFront == showing) return
        autoHostInFront = showing
        if (awaiting) refresh()
    }

    private fun currentMode(): BallPolicy.Mode =
        BallPolicy.mode(prefs.ballEnabled(), A11yBridge.connected, awaiting, autoHostInFront)

    /** Main thread. Brings the overlay in line with the switch, the service and a pick that waits for the person's return. */
    private fun reconcile() {
        if (currentMode() == BallPolicy.Mode.HIDDEN) {
            overlay?.hide()
            return
        }
        val ball = overlay ?: BallOverlay(
            savedSpot = { prefs.ballSpot() },
            onSpot = { prefs.setBallSpot(it) },
            rows = { BallPolicy.actions(running, BallPolicy.resolve(prefs.ballTaskIds(), catalog), currentMode()) },
            onAction = { handle(it) },
        )
        overlay = ball
        if (!ball.showing) ball.show()
        ball.setRunning(running)
        ball.refresh()
    }

    private fun handle(action: BallPolicy.Action) {
        when (action) {
            BallPolicy.Action.StopAll -> graph.globalStop("ball")
            is BallPolicy.Action.RunTask -> scope.launch { graph.surfaceRuns.start(taskId = action.taskId, source = "ball") }
            BallPolicy.Action.AskAgent -> open(MainActivity.ROUTE_AGENT)
            BallPolicy.Action.AskAboutScreen -> {
                // the app in front is told to the chat in memory (never as an intent extra another app could send); the chat
                // only prefills its setup from it and sends nothing
                graph.screenQuestion.offer(ForegroundTracker.state.value?.pkg.orEmpty())
                open(MainActivity.ROUTE_AGENT)
            }
            BallPolicy.Action.OpenApp, BallPolicy.Action.BackToAutoHost -> open(null)
            BallPolicy.Action.HideBall -> {
                prefs.setBallEnabled(false)
                reconcile()
            }
        }
    }

    /**
     * Brings AutoHost forward, on the Agent tab when [route] names it. AutoHost may already be open, so the open one is
     * asked again (CLEAR_TOP + SINGLE_TOP: it gets `onNewIntent`) instead of a second copy being started on top of it. A
     * plain NEW_TASK start of an intent that is not the launcher's can start a second copy (reasoned from Android's task
     * rules, not seen on a phone), and a pick waiting in the open editor would then be left behind it. Started from the
     * accessibility service first, which is allowed to show windows; if that throws, from the app context.
     */
    private fun open(route: String?) {
        val intent = Intent(graph.appContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (route != null) intent.putExtra(MainActivity.EXTRA_ROUTE, route)
        val service = A11yBridge.service.value
        val started = service != null && runCatching { service.startActivity(intent) }.isSuccess
        if (!started) runCatching { graph.appContext.startActivity(intent) }
    }
}
