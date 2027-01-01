package app.autohost.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.autohost.MainActivity
import app.autohost.Routes
import app.autohost.R
import app.autohost.core.common.AhLog
import app.autohost.core.designsystem.components.EmptyState
import app.autohost.core.designsystem.components.SectionHeader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Wave-1 shell: Tasks + Setup tabs, hand-rolled navigation into the Run screen. */
@Composable
fun AppNavHost(
    activity: MainActivity,
    route: Routes,
    runId: String?,
    onNavigate: (Routes, String?) -> Unit,
) {
    // The tab the person was on, so Back from a detail screen lands on it: Agent chat -> "Open details" -> Back is the chat.
    var lastTab by rememberSaveable { mutableStateOf(0) }
    when (route) {
        Routes.LIBRARY -> MainTabs(
            activity, onNavigate,
            initialTab = lastTab,
            onTabChanged = { lastTab = it },
            requestedTab = activity.requestedTab,
            onTabRequestHandled = { activity.requestedTab = null },
        )
        Routes.SETUP -> {
            // "What this phone allows": reached from Settings and from a task that needs something. Not a tab, not onboarding.
            androidx.compose.material3.Surface {
                Column(Modifier.fillMaxSize()) {
                    TextButton(onClick = { onNavigate(Routes.LIBRARY, null) }) { Text("\u2190 Back") }
                    app.autohost.ui2.PhoneScreen(activity, onNavigate, onAddTask = { onNavigate(Routes.TEMPLATES, null) })
                }
            }
        }
        Routes.SCHEDULES -> {
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            androidx.compose.material3.Surface {
                Column(Modifier.fillMaxSize()) {
                    TextButton(onClick = { onNavigate(Routes.LIBRARY, null) }) { Text("\u2190 Tasks") }
                    ScheduleScreen(graph)
                }
            }
        }
        Routes.MACRO -> {
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            // with a task id the editor opens that macro to change it; without one it starts a new macro
            val editing = remember(runId) {
                runId?.let { id ->
                    graph.refreshDevTasks()
                    graph.devTasks.tasks.value.firstOrNull { it.taskId == id }
                        ?.let { app.autohost.ui2.macro.SavedMacro.open(id, it.dir) }
                }
            }
            androidx.compose.material3.Surface {
                app.autohost.ui2.macro.MacroEditorScreen(
                    graph = graph,
                    devRoot = activity.getExternalFilesDir("dev"),
                    onDone = { taskId ->
                        val target = taskId ?: runId
                        if (target != null) onNavigate(Routes.TASK_DETAIL, target) else onNavigate(Routes.LIBRARY, null)
                    },
                    editing = editing,
                )
            }
        }
        Routes.TEMPLATES -> {
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            androidx.compose.material3.Surface {
                NewFromTemplateScreen(
                    graph = graph,
                    onOpenTask = { taskId -> onNavigate(Routes.TASK_DETAIL, taskId) },
                    onBack = { onNavigate(Routes.LIBRARY, null) },
                )
            }
        }
        Routes.RUN -> RunScreen(activity, runId = runId, onBack = { onNavigate(Routes.LIBRARY, null) })
        Routes.RUNS_HISTORY -> RunsHistoryScreen(
            activity,
            onOpenRun = { runIdArg -> onNavigate(Routes.RUN, runIdArg) },
            onBack = { onNavigate(Routes.LIBRARY, null) },
        )
        Routes.TASK_DETAIL -> {
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            val taskId = runId ?: return
            androidx.compose.material3.Surface {
                TaskDetailScreen(
                    graph,
                    taskId = taskId,
                    onBack = { onNavigate(Routes.LIBRARY, null) },
                    onOpenRun = { openedRun -> onNavigate(Routes.RUN, openedRun) },
                    onEdit = { edited ->
                        val script = edited.startsWith(app.autohost.ui2.script.ScriptTasks.ID_PREFIX)
                        onNavigate(if (script) Routes.SCRIPT else Routes.MACRO, edited)
                    },
                )
            }
        }
        Routes.HEALTH -> {
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            androidx.compose.material3.Surface {
                // P8-14: Fix buttons launch their flow through the FixHub (system screens,
                // runtime-permission request activity); in-app routes navigate from here.
                HealthScreen(graph, onOpenFix = { action ->
                    if (action in app.autohost.fix.FixHub.IN_APP_ROUTES) {
                        when (action) {
                            "OPEN_INSECURE_SWITCH", "OPEN_DEV_API_SETTINGS" -> onNavigate(Routes.SETTINGS, null)
                            "OPEN_PERMISSION_REVIEW" -> onNavigate(Routes.SETTINGS, null)
                            "OPEN_SURFACES" -> onNavigate(Routes.SURFACES, null)
                        }
                    } else {
                        app.autohost.fix.FixHub.launch(activity, action)
                    }
                })
            }
        }
        Routes.SETTINGS -> {
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            androidx.compose.material3.Surface {
                SettingsScreen(
                    graph,
                    onOpenHealth = { onNavigate(Routes.HEALTH, null) },
                    onOpenSurfaces = { onNavigate(Routes.SURFACES, null) },
                    onOpenAiSettings = { onNavigate(Routes.AI_SETTINGS, null) },
                )
            }
        }
        Routes.AI_SETTINGS -> {
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            androidx.compose.material3.Surface {
                // Back means "where I came from": the Settings list, the Agent tab or the developer screen. It used to
                // jump to the developer screen, which the Settings list no longer routes through.
                AiSettingsHost(graph, onBack = { activity.goBack() })
            }
        }
        Routes.ASK -> {
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            androidx.compose.material3.Surface {
                AskSheetHost(
                    graph,
                    onBack = { onNavigate(Routes.LIBRARY, null) },
                    onOpenRun = { runId -> onNavigate(Routes.RUN, runId) },
                )
            }
        }
        Routes.SURFACES -> {
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            androidx.compose.material3.Surface {
                SurfacesScreen(graph, onBack = { activity.goBack() }, onOpenSetup = { onNavigate(Routes.SETUP, null) })
            }
        }
        Routes.SCRIPT -> {
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            // with a task id the screen opens that script to change it; without one it starts a new script
            val editing = remember(runId) {
                runId?.let { id ->
                    graph.refreshDevTasks()
                    graph.devTasks.tasks.value.firstOrNull { it.taskId == id }
                }
            }
            androidx.compose.material3.Surface {
                app.autohost.ui2.script.ScriptScreen(
                    graph = graph,
                    devRoot = activity.getExternalFilesDir("dev"),
                    pythonInBuild = app.autohost.BuildConfig.FLAVOR.contains("py", ignoreCase = true),
                    editing = editing,
                    onBack = { activity.goBack() },
                    onSaved = { taskId -> onNavigate(Routes.TASK_DETAIL, taskId) },
                )
            }
        }
        Routes.UNLOCK -> {
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            androidx.compose.material3.Surface {
                app.autohost.ui2.UnlockScreen(graph, onBack = { activity.goBack() })
            }
        }
        Routes.RECORDER_REVIEW -> {
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            androidx.compose.material3.Surface {
                RecorderReviewScreen(
                    controller = graph.recorder,
                    onBack = {
                        onNavigate(Routes.LIBRARY, null)
                        graph.refreshDevTasks() // a saved flow task appears after the refresh
                    },
                )
            }
        }
        Routes.STUDIO -> {
            // P11-05 (ADR-083): the in-app Task Studio (dev-folder drafts + the repo tab).
            val graph = (activity.application as app.autohost.AutoHostApp).graph
            androidx.compose.material3.Surface {
                app.autohost.ui.studio.TaskStudioScreen(graph, onBack = { onNavigate(Routes.LIBRARY, null) })
            }
        }
    }
}

private data class TabSpec(val labelRes: Int, val iconRes: Int)

/** Where the Agent tab sits in [MAIN_TABS]. The floating ball opens it (INT-B2a); a journey test checks that this index shows the chat. */
internal const val AGENT_TAB = 1

private val MAIN_TABS = listOf(
    TabSpec(R.string.tab_tasks, R.drawable.ic_nav_tasks),
    TabSpec(R.string.tab_agent, R.drawable.ic_nav_agent),
    TabSpec(R.string.tab_build, R.drawable.ic_nav_build),
    TabSpec(R.string.tab_activity, R.drawable.ic_nav_activity),
    TabSpec(R.string.tab_settings, R.drawable.ic_nav_settings),
)

/**
 * The shell (UI v3): first run shows the full-screen onboarding, never a tab; after that a bottom bar with five icons:
 * Tasks, Agent, Build, Activity, Settings. What each tab shows comes from the ui2 models.
 */
@Composable
private fun MainTabs(
    activity: MainActivity,
    onNavigate: (Routes, String?) -> Unit,
    initialTab: Int,
    onTabChanged: (Int) -> Unit = {},
    requestedTab: Int? = null,
    onTabRequestHandled: () -> Unit = {},
) {
    val graph = (activity.application as app.autohost.AutoHostApp).graph
    var tab by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(initialTab) }
    androidx.compose.runtime.LaunchedEffect(tab) { onTabChanged(tab) }
    // INT-B2a: another surface (the floating ball) asked for a tab: show it once, then clear the request.
    androidx.compose.runtime.LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            tab = requestedTab
            onTabRequestHandled()
        }
    }
    var addOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var loaded by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val onboarded by graph.onboarded.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Read the saved flag before drawing anything, so a returning person never sees the welcome flash by.
    LaunchedEffect(Unit) {
        graph.loadOnboarded()
        loaded = true
    }
    if (addOpen) {
        app.autohost.ui2.AddTaskDialog(
            graph = graph,
            onTemplates = { addOpen = false; onNavigate(Routes.TEMPLATES, null) },
            onMacro = { addOpen = false; onNavigate(Routes.MACRO, null) },
            onScript = { addOpen = false; onNavigate(Routes.SCRIPT, null) },
            onInstalled = { taskId -> addOpen = false; onNavigate(Routes.TASK_DETAIL, taskId) },
            onDismiss = { addOpen = false },
        )
    }
    if (!loaded) {
        Box(Modifier.fillMaxSize())
    } else if (!onboarded) {
        app.autohost.ui2.OnboardingFlow(
            activity = activity,
            onNavigate = onNavigate,
            onAddTask = { addOpen = true },
            onFinished = { scope.launch { graph.setOnboarded(true) } },
        )
    } else {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    // INT-S3: with the system text at 1.3 times on a 320 dp screen "Settings" broke into "Setting" and "s". When the
                    // text is large only the open tab keeps its name (on one line) and the icons, which then say their name, carry the rest.
                    val bigText = LocalDensity.current.fontScale > 1.15f
                    MAIN_TABS.forEachIndexed { i, spec ->
                        val name = stringResource(spec.labelRes)
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = { Icon(painterResource(spec.iconRes), contentDescription = if (bigText) name else null) },
                            label = {
                                Text(
                                    name,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    style = if (bigText) MaterialTheme.typography.labelSmall else LocalTextStyle.current,
                                )
                            },
                            alwaysShowLabel = !bigText,
                        )
                    }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when (tab) {
                    0 -> LibraryScreen(
                        activity, onNavigate,
                        onAddTask = { addOpen = true },
                        onOpenSetup = { onNavigate(Routes.SETUP, null) },
                    )
                    1 -> app.autohost.ui2.chat.AgentChatHost(
                        graph,
                        onOpenRun = { runId -> onNavigate(Routes.RUN, runId) },
                        onOpenAiSettings = { onNavigate(Routes.AI_SETTINGS, null) },
                        onFix = { target ->
                            when (target) {
                                app.autohost.ui2.chat.FixTarget.AiSettings -> onNavigate(Routes.AI_SETTINGS, null)
                                app.autohost.ui2.chat.FixTarget.ReviewPermissions -> onNavigate(Routes.SETTINGS, null)
                                is app.autohost.ui2.chat.FixTarget.SystemScreen -> app.autohost.fix.FixHub.launch(activity, target.action)
                            }
                        },
                    )
                    2 -> app.autohost.ui2.BuildScreen(activity, onNavigate, onAddTask = { addOpen = true })
                    3 -> app.autohost.ui2.ActivityScreen(activity, onNavigate)
                    else -> app.autohost.ui2.SettingsHub(activity, onNavigate, onAddTask = { addOpen = true })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    activity: MainActivity,
    onNavigate: (Routes, String?) -> Unit,
    onAddTask: () -> Unit = {},
    onOpenSetup: () -> Unit = {},
) {
    val graph = (activity.application as app.autohost.AutoHostApp).graph
    // U-01: installed tasks (templates, examples, imports) and dev-folder tasks in ONE list.
    val entries by remember(graph) {
        TaskCatalog.observe(graph.data.tasks.observeActive(), graph.devTasks.tasks)
    }.collectAsState(initial = emptyList())
    val runs by remember(graph) { graph.data.runs.observeRecent(200) }.collectAsState(initial = emptyList())
    val labs by graph.labsEnabled.collectAsState()
    val rows = remember(entries, runs) { TaskListModel.rows(entries, runs) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    val visible = remember(rows, query) { TaskListModel.search(rows, query) }
    val readiness = app.autohost.ui2.rememberTaskReadiness(activity, graph, entries)
    val rules by remember(graph) { graph.data.triggers.observeAll() }.collectAsState(initial = emptyList())
    val schedules by remember(graph) { graph.data.schedules.observeAll() }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var problem by remember { mutableStateOf<String?>(null) }
    // one thing done to a task from its card; a failure is said in words and never from the exception
    fun cardJob(failedText: Int, name: String, job: suspend () -> Boolean) {
        scope.launch {
            problem = null
            val done = try {
                job()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AhLog.w("app", "a task card action failed", buildJsonObject { put("type", e.javaClass.simpleName) })
                false
            }
            if (!done) problem = context.getString(failedText, name)
        }
    }

    LaunchedEffect(Unit) {
        graph.loadLabsEnabled()
        graph.refreshDevTasks()
        // P7-08: keep dynamic shortcuts aligned with the installed dev-folder tasks (long-press menu).
        graph.devTasks.tasks.value.take(4).let { tasks ->
            app.autohost.surfaces.Shortcuts.syncDynamicShortcuts(activity, tasks.map { it.taskId to it.name })
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        // INT-S3: a flowing row, so on a 320 dp screen with large text the buttons move under the name instead of "+ Add" being
        // squeezed into three lines (and the menu button pushed off the screen)
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                app.autohost.ui2.BrandMark(32.dp)
                androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 10.dp))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    searching = !searching
                    if (!searching) query = ""
                }) { Text(stringResource(R.string.library_search), maxLines = 1, softWrap = false) }
                TextButton(onClick = onAddTask) { Text("+ " + stringResource(R.string.library_add), maxLines = 1, softWrap = false) }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Text("\u22EE") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Quick macro") },
                            onClick = {
                                menuOpen = false
                                onNavigate(Routes.MACRO, null)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_refresh)) },
                            onClick = {
                                menuOpen = false
                                graph.refreshDevTasks()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_history)) },
                            onClick = {
                                menuOpen = false
                                onNavigate(Routes.RUNS_HISTORY, null)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_settings)) },
                            onClick = {
                                menuOpen = false
                                onNavigate(Routes.SETTINGS, null)
                            },
                        )
                        if (labs) {
                            // Labs (Settings): unfinished tools stay out of the way until the person asks for them.
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.library_ask)) },
                                onClick = {
                                    menuOpen = false
                                    onNavigate(Routes.ASK, null)
                                },
                            )
                            // P6-09: record a flow — arms the a11y tap; the REC overlay stays visible over other apps and
                            // its Stop parks the session. Android 10+ blocks background activity launches, so returning
                            // happens through this entry, which flips to "Review" once a session is waiting.
                            val recorderState by graph.recorder.state.collectAsState()
                            when {
                                recorderState.recording -> DropdownMenuItem(
                                    text = { Text("\u25CF REC (${recorderState.stepCount})") },
                                    onClick = {},
                                    enabled = false,
                                )
                                recorderState.result != null -> DropdownMenuItem(
                                    text = { Text("\u2713 Review") },
                                    onClick = {
                                        menuOpen = false
                                        onNavigate(Routes.RECORDER_REVIEW, null)
                                    },
                                )
                                else -> DropdownMenuItem(
                                    text = { Text("\u25CF " + stringResource(R.string.library_record)) },
                                    onClick = {
                                        menuOpen = false
                                        val started = graph.recorder.start(graph.recorderOverlay())
                                        if (started) onNavigate(Routes.RECORDER_REVIEW, null)
                                    },
                                )
                            }
                            // P11-05 (ADR-083): the in-app Task Studio.
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.library_studio)) },
                                onClick = {
                                    menuOpen = false
                                    onNavigate(Routes.STUDIO, null)
                                },
                            )
                        }
                    }
                }
            }
        }
        if (searching) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.library_search_hint)) },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
        app.autohost.ui2.TasksAttention(activity, graph, entries, runs, onNavigate, onOpenSetup)
        SectionHeader(stringResource(R.string.library_section_title))
        problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        when {
            entries.isEmpty() -> {
                EmptyState(
                    title = stringResource(R.string.library_empty_title),
                    body = stringResource(R.string.library_empty_body),
                )
                Button(onClick = onAddTask, modifier = Modifier.padding(horizontal = 24.dp)) {
                    Text(stringResource(R.string.library_empty_action))
                }
            }
            visible.isEmpty() -> Text(
                stringResource(R.string.library_no_match, query.trim()),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 16.dp),
            )
            else -> {
                val nowMs = remember(rows) { graph.clock.nowMs() }
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(visible, key = { it.entry.taskId }) { row ->
                        val entry = row.entry
                        val dev = entry.dev
                        val own = dev?.let { TaskCardModel.ownKind(it.dir.name, it.taskId) }
                        // a macro saved before the editor kept its own copy cannot be opened for changes
                        val editable = remember(dev) {
                            when (own) {
                                TaskCardModel.OwnKind.MACRO ->
                                    dev != null && app.autohost.ui2.macro.SavedMacro.open(dev.taskId, dev.dir) != null
                                TaskCardModel.OwnKind.SCRIPT -> true
                                null -> false
                            }
                        }
                        val actions = TaskCardActions(
                            onOpen = { onNavigate(Routes.TASK_DETAIL, entry.taskId) },
                            onRun = dev?.let { task ->
                                {
                                    // X-19: dev-folder starts go through the facade — the inline StartRequest bypassed the
                                    // packs injection (ADR-089 prediction, fixed by the DevTaskStarter extraction)
                                    val record = graph.devTaskStarter.start(
                                        task.taskId, task.name, task.manifest, task.config, task.dir.absolutePath,
                                    ).getOrNull()
                                    if (record != null) onNavigate(Routes.RUN, record.runId)
                                }
                            },
                            onEdit = if (editable) {
                                {
                                    val script = own == TaskCardModel.OwnKind.SCRIPT
                                    onNavigate(if (script) Routes.SCRIPT else Routes.MACRO, entry.taskId)
                                }
                            } else {
                                null
                            },
                            onCopy = if (editable) {
                                {
                                    cardJob(R.string.library_copy_failed, entry.name) {
                                        val root = activity.getExternalFilesDir("dev")
                                        root != null && TaskActions.copy(graph, root, entry, rows.map { it.entry.name })
                                    }
                                }
                            } else {
                                null
                            },
                            // other folders here are someone's own files: the card leaves them alone
                            onDelete = if (dev == null || own != null) {
                                {
                                    cardJob(R.string.library_delete_failed, entry.name) {
                                        TaskActions.delete(graph, entry)
                                        true
                                    }
                                }
                            } else {
                                null
                            },
                            onAutomatic = { on ->
                                cardJob(R.string.library_switch_failed, entry.name) {
                                    TaskActions.setAutomatic(graph, entry.taskId, on)
                                    true
                                }
                            },
                        )
                        val states = rules.filter { it.taskId == entry.taskId }.map { it.enabled } +
                            schedules.filter { it.taskId == entry.taskId }.map { it.enabled }
                        TaskCard(row, nowMs, TaskCardModel.automatic(states), actions, readiness[entry.taskId], onOpenSetup)
                    }
                }
            }
        }
    }
}

