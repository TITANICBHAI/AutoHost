package app.autohost

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.autohost.core.designsystem.theme.AutoHostTheme
import app.autohost.diag.CrashLog
import app.autohost.nav.NavStack
import app.autohost.ui.AGENT_TAB
import app.autohost.ui.AppNavHost
import app.autohost.ui.CrashReportScreen

/**
 * Single activity. Navigation is hand-rolled state (ADR-026: no navigation library until the feature
 * modules need deep links) with three wave-1 screens: Tasks, Run (live log), Setup.
 */
class MainActivity : ComponentActivity() {

    /** U-02: the screens walked through, so Back returns to the previous screen instead of leaving the app. */
    private var stack by mutableStateOf(NavStack())

    internal val route: Routes get() = Routes.valueOf(stack.top.route)

    internal val runIdArg: String? get() = stack.top.arg

    /**
     * INT-B2a: a tab another surface asked for (the floating ball's "Ask the agent"). The shell takes it once and clears it,
     * so a later tap on another tab is not undone by it.
     */
    internal var requestedTab by mutableStateOf<Int?>(null)

    /** One step back: what the phone's Back button does, and what an on-screen back button on a pushed screen should do. */
    internal fun goBack() {
        stack = stack.pop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_STACK, ArrayList(stack.encode()))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        stack = NavStack.decode(savedInstanceState?.getStringArrayList(STATE_STACK)) { name ->
            Routes.entries.any { it.name == name }
        }
        // Crash-fix 1.7: if the object graph could not be built, show why instead of crashing on the first screen.
        val startupFailure = (application as AutoHostApp).startupFailure
        if (startupFailure != null) {
            val failureReport = CrashLog.pending(this) ?: CrashLog.describe(startupFailure)
            setContent {
                AutoHostTheme {
                    CrashReportScreen(title = "AutoHost could not start", report = failureReport, onDismiss = null)
                }
            }
            return
        }
        // Crash-fix 1.7: a report left by the previous run (a crash, or a background failure we survived) shows first.
        val previousReport = CrashLog.pending(this)
        // P7-07: a tile (or a notification deep link) can ask for a specific screen on cold start.
        if (savedInstanceState == null) {
            when (intent?.getStringExtra(EXTRA_ROUTE)) {
                "surfaces" -> stack = stack.navigate(Routes.SURFACES.name)
                ROUTE_AGENT -> requestedTab = AGENT_TAB
            }
            askToShowNotifications()
        }
        setContent {
            AutoHostTheme {
                var crashReport by remember { mutableStateOf(previousReport) }
                val shownReport = crashReport
                if (shownReport != null) {
                    CrashReportScreen(
                        title = "AutoHost recorded a problem on its previous run",
                        report = shownReport,
                        onDismiss = {
                            CrashLog.clearPending(applicationContext)
                            crashReport = null
                        },
                    )
                } else {
                    BackHandler(enabled = stack.canPop) { goBack() }
                    // every screen is drawn on the theme's background: without it a screen that has none of its own shows the
                    // bare window, with text colours meant for a different background
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AppNavHost(
                            activity = this,
                            route = route,
                            runId = runIdArg,
                            onNavigate = { target, runId -> stack = stack.navigate(target.name, runId) },
                        )
                    }
                }
            }
        }
    }

    /** S07-04: Android 13 and newer hide every notification, the status one too, until the person allows them. */
    private fun askToShowNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val permission = android.Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        requestPermissions(arrayOf(permission), 0)
    }

    /** S07-04: redraws the status notification, also right after notifications were allowed. */
    override fun onResume() {
        super.onResume()
        if ((application as AutoHostApp).startupFailure == null) app.autohost.service.RunForegroundService.refresh(this)
    }

    /** INT-B4: the floating ball hides its way back while AutoHost's own screen is showing (started means showing). */
    override fun onStart() {
        super.onStart()
        tellBall(showing = true)
    }

    override fun onStop() {
        super.onStop()
        tellBall(showing = false)
    }

    /** Best effort: the ball is a convenience, so a failure here must never reach the activity's lifecycle. */
    private fun tellBall(showing: Boolean) {
        val app = application as AutoHostApp
        if (app.startupFailure != null) return
        runCatching { app.graph.ball.appShowing(showing) }
    }

    /**
     * INT-B2a: a surface (the floating ball) brought the running app to the front and asked for a screen. Until now the route
     * extra was read only when the activity was created, so an app that was already open ignored it.
     *
     * The new intent is read here and NOT stored with setIntent(): nothing reads the activity's own intent after start-up, and
     * the Android test runner (ActivityScenario) finds its activity by the launch intent, so a replaced intent made a test's
     * close() wait for ever (CI run 116).
     */
    public override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_ROUTE)?.let { openOn(it) }
    }

    /** Used by the surfaces trampoline/tile/ball to open the app (optionally on a specific screen). */
    fun openOn(routeName: String) {
        stack = when (routeName) {
            "surfaces" -> stack.navigate(Routes.SURFACES.name)
            ROUTE_AGENT -> {
                requestedTab = AGENT_TAB
                NavStack()
            }
            else -> NavStack()
        }
    }

    companion object {
        /** Intent extra naming the screen to open (`"surfaces"`, `"agent"`); used by tiles, trampolines and the floating ball. */
        const val EXTRA_ROUTE = "route"

        /** The [EXTRA_ROUTE] value that opens the Agent tab (INT-B2a). */
        const val ROUTE_AGENT = "agent"

        private const val STATE_STACK = "nav_stack"

        fun intent(context: android.content.Context): android.content.Intent =
            android.content.Intent(context, MainActivity::class.java)
    }
}

enum class Routes(val arg: String? = null) {
    LIBRARY,
    RUN,
    RUNS_HISTORY,
    SETUP,
    SCHEDULES,
    TASK_DETAIL,
    HEALTH,
    SETTINGS,
    AI_SETTINGS, // P14-06 (S32): Settings → AI features
    ASK, // P14-07 (S33): the Ask bar/sheet
    SURFACES,
    RECORDER_REVIEW,
    STUDIO, // P11-05 (ADR-083): the in-app Task Studio
    MACRO, // UI v2: the quick macro editor
    TEMPLATES, // UI v2: new task from a template
    UNLOCK, // S04-07: the lock PIN for timed runs
    SCRIPT, // S07-05: write, paste or pick a script
}
