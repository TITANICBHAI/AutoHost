package app.autohost.surfaces

import android.content.Intent
import app.autohost.AppGraph
import app.autohost.MainActivity
import app.autohost.capabilities.a11y.A11yBridge
import app.autohost.core.engine.surfaces.BallPolicy
import app.autohost.ui.TaskCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * INT-B2 (ADR-107): owns the floating ball. The ball is shown when the person's switch is on and the accessibility service is
 * connected ([BallPolicy.status]); it goes with the service (its windows are the service's) and comes back with it.
 *
 * What a tap on a row does, and why each goes where it goes (AGENTS.md rule 8, one action path):
 * - Stop everything: [AppGraph.globalStop], the same kill switch as the notification, the strip and the volume key.
 * - Run a chosen task: [SurfaceRuns.start], the path tiles, shortcuts and widgets use, so every check a run normally gets
 *   (policy, grants, consent) still happens; the ball adds no way to run anything the Run button cannot.
 * - Ask the agent, Open AutoHost: start AutoHost's own activity (the first with the route that opens the Agent tab).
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

    fun start() {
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

    /** Main thread. Brings the overlay in line with the switch and the service. */
    private fun reconcile() {
        val status = BallPolicy.status(prefs.ballEnabled(), A11yBridge.connected)
        if (status != BallPolicy.Status.SHOWING) {
            overlay?.hide()
            return
        }
        val ball = overlay ?: BallOverlay(
            savedSpot = { prefs.ballSpot() },
            onSpot = { prefs.setBallSpot(it) },
            rows = { BallPolicy.actions(running, BallPolicy.resolve(prefs.ballTaskIds(), catalog)) },
            onAction = { handle(it) },
        )
        overlay = ball
        if (!ball.showing) ball.show()
        ball.setRunning(running)
    }

    private fun handle(action: BallPolicy.Action) {
        when (action) {
            BallPolicy.Action.StopAll -> graph.globalStop("ball")
            is BallPolicy.Action.RunTask -> scope.launch { graph.surfaceRuns.start(taskId = action.taskId, source = "ball") }
            BallPolicy.Action.AskAgent -> open(MainActivity.ROUTE_AGENT)
            BallPolicy.Action.OpenApp -> open(null)
            BallPolicy.Action.HideBall -> {
                prefs.setBallEnabled(false)
                reconcile()
            }
        }
    }

    /**
     * Brings AutoHost forward, on the Agent tab when [route] names it. A route needs the app's own activity to be told again
     * (it may already be open), hence CLEAR_TOP + SINGLE_TOP: the open activity gets `onNewIntent`. Started from the
     * accessibility service first, which is allowed to show windows; if that throws, from the app context.
     */
    private fun open(route: String?) {
        val intent = Intent(graph.appContext, MainActivity::class.java)
        if (route == null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            intent.putExtra(MainActivity.EXTRA_ROUTE, route)
        }
        val service = A11yBridge.service.value
        val started = service != null && runCatching { service.startActivity(intent) }.isSuccess
        if (!started) runCatching { graph.appContext.startActivity(intent) }
    }
}
