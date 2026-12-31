package app.autohost.ui2.macro

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.autohost.AppGraph
import app.autohost.ScreenSize
import app.autohost.core.data.db.TriggerRuleEntity
import app.autohost.core.designsystem.components.SectionHeader
import app.autohost.ui2.pickers.AppChoice
import app.autohost.ui2.pickers.AppPickerButton
import app.autohost.ui2.pickers.TaskChoice
import app.autohost.ui2.pickers.TaskPickerButton
import app.autohost.ui2.pickers.rememberInstalledApps
import app.autohost.ui2.pickers.rememberTaskChoices
import java.io.File
import kotlinx.coroutines.launch

/**
 * Quick macro editor (docs/UI_V2.md §6): name, one "when", a short list of steps, Save. Saving writes a dev-folder task
 * (task.json + flow.json, and the editor's own copy in [MacroFile]) and its trigger rules; the rules and the file format
 * live in [MacroCompiler] (unit-tested). With [editing] the same macro is opened and saved over itself.
 * Concept credit: OpenTasker (MIT, SysAdminDoc) — no code taken.
 */
@Composable
fun MacroEditorScreen(graph: AppGraph, devRoot: File?, onDone: (taskId: String?) -> Unit, editing: SavedMacro? = null) {
    val start = editing?.macro
    var name by remember { mutableStateOf(start?.name.orEmpty()) }
    var whenId by remember { mutableStateOf(start?.whenId ?: WhenKinds.all.first().id) }
    val whenValues = remember { mutableStateMapOf<String, String>().apply { start?.let { putAll(it.whenValues) } } }
    // each row is a step with what to do if it fails, so Up and Remove move both
    val rows = remember { mutableStateListOf<StepRow>().apply { start?.let { addAll(StepRows.of(it)) } } }
    val steps = StepRows.steps(rows)
    val inputs = remember { mutableStateListOf<NamedValue>().apply { start?.let { addAll(it.inputs) } } }
    // INT-M1i: steps run back to back get ahead of the app, so rest a second
    var pause by remember { mutableStateOf(start?.pauseSeconds ?: "1") }
    var openFirst by remember { mutableStateOf(start?.openFirst ?: true) }
    var problems by remember { mutableStateOf(emptyList<String>()) }
    var saving by remember { mutableStateOf(false) }
    var whenMenu by remember { mutableStateOf(false) }
    var stepMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // People pick an app or a task by name from a list; the package name or id is only what gets stored.
    val apps = rememberInstalledApps(graph)
    val myTasks = rememberTaskChoices(graph)
    val ownPackage = graph.application.packageName
    val kind = WhenKinds.byId(whenId)!!
    // INT-N2: "Pick it from the screen" works on one step at a time; the watcher lives in the graph and stops when the editor goes away.
    val peek = graph.screenPeek
    var pick by remember { mutableStateOf(PickState()) }
    DisposableEffect(Unit) { onDispose { peek.stop() } }
    // A timed capture brings the list up by itself.
    val captureCount by peek.captureCount.collectAsState()
    LaunchedEffect(captureCount) { if (captureCount > 0) pick = PickFlow.show(peek, pick) }
    val context = androidx.compose.ui.platform.LocalContext.current
    // "Place markers on the screen" also works on one step at a time; the spots come back when the person taps Done.
    val markers = graph.spotMarkers
    var placingFor by remember { mutableStateOf(-1) }
    var placingNote by remember { mutableStateOf("") }
    val placed by markers.placed.collectAsState()
    val screen = remember { ScreenSize.of(graph.application) }
    DisposableEffect(Unit) { onDispose { markers.cancel() } }
    LaunchedEffect(placed) {
        val spots = placed ?: return@LaunchedEffect
        val updated = StepRows.placed(rows.toList(), placingFor, spots)
        rows.clear()
        rows.addAll(updated)
        placingFor = -1
        markers.consume()
    }
    fun stopPlacing() {
        placingFor = -1
        markers.cancel()
    }

    // held here so the editor is where the person left it after the screen map below took its place
    val scroll = rememberScrollState()
    // The captured screen needs the whole page to be tapped accurately, so it stands in for the editor until a pick or Cancel.
    if (pick.phase == PickPhase.LISTING) {
        ScreenMapPicker(
            state = pick,
            onChoose = { element ->
                val step = pick.step
                val current = steps[step]
                val chosen = PickFlow.choose(peek, pick, element, MacroSteps.takesSpot(current))
                pick = chosen.state
                val found = chosen.picked
                if (found != null) {
                    val named = MacroSteps.withTarget(current, found.value, found.find)
                    rows[step] = rows[step].copy(step = MacroSteps.withBackup(named, chosen.spot))
                } else if (chosen.spot != null) {
                    // nothing names it: the step becomes a spot step, which has no place for the note, so say it here
                    val how = if (current is MacroStep.LongPress) "hold" else "tap"
                    rows[step] = rows[step].copy(step = MacroStep.TapSpot(MacroSteps.packageOf(current).orEmpty(), at = chosen.spot, how = how))
                    android.widget.Toast.makeText(context, chosen.state.note, android.widget.Toast.LENGTH_LONG).show()
                }
            },
            onCancel = { pick = PickFlow.cancel(peek) },
            spotWillDo = steps.getOrNull(pick.step)?.let { MacroSteps.takesSpot(it) } == true,
        )
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(if (editing == null) "Quick macro" else "Change macro", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = name, onValueChange = { name = it }, label = { Text("Name") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )

        SectionHeader("When")
        Box {
            OutlinedButton(onClick = { whenMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(kind.label) }
            DropdownMenu(expanded = whenMenu, onDismissRequest = { whenMenu = false }) {
                WhenKinds.all.forEach { k ->
                    DropdownMenuItem(text = { Text(k.label) }, onClick = { whenId = k.id; whenValues.clear(); whenMenu = false })
                }
            }
        }
        kind.params.forEach { p ->
            if (p.kind == ParamKind.PACKAGE) {
                AppPickerButton(
                    label = p.label, pkg = whenValues[p.key].orEmpty(), apps = apps, hide = ownPackage,
                    noneLabel = if (p.required) null else "Any app",
                ) { whenValues[p.key] = it }
            } else if (p.kind == ParamKind.DAYS) {
                DayPicker(whenValues[p.key].orEmpty()) { whenValues[p.key] = it }
            } else {
                OutlinedTextField(
                    value = whenValues[p.key].orEmpty(), onValueChange = { whenValues[p.key] = it },
                    label = { Text(p.label) }, placeholder = { if (p.hint.isNotEmpty()) Text(p.hint) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                val written = whenValues[p.key].orEmpty()
                if (p.kind == ParamKind.TIME) {
                    ClockButton("Pick the time on a clock", written) { whenValues[p.key] = it }
                } else if (p.kind == ParamKind.TIMES) {
                    ClockButton("Add a time from a clock", written) { whenValues[p.key] = TimeEntry.added(written, it) }
                }
            }
        }

        SectionHeader("Values it can be given")
        Text(
            "Optional. A script or another task can hand your macro values. Each one has a default; use it in any step as {name}.",
            style = MaterialTheme.typography.bodySmall,
        )
        PairsEditor(inputs, "+ Add a value", valueLabel = "Default value") { inputs.clear(); inputs.addAll(it) }

        SectionHeader("Then")
        MacroSteps.appToOpenFirst(steps)?.let { pkg ->
            Toggle("Open ${apps.firstOrNull { it.pkg == pkg }?.label ?: "the app"} first", openFirst) { openFirst = it }
            Text("Turn this off if the macro should act on whatever is already on the screen.", style = MaterialTheme.typography.bodySmall)
        }
        steps.forEachIndexed { i, step ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${i + 1}. ${step.label}", style = MaterialTheme.typography.titleSmall)
                    StepFields(
                        step, apps, myTasks, ownPackage,
                        pick = {
                            PickFromScreen(
                                state = pick,
                                index = i,
                                onStart = { seconds ->
                                    pick = PickFlow.start(peek, i, MacroSteps.packageOf(steps[i]).orEmpty(), seconds)
                                    if (pick.phase == PickPhase.WAITING && seconds > 0) {
                                        // shows over the other app, where the note in the editor cannot be seen
                                        android.widget.Toast.makeText(
                                            context, "AutoHost captures the screen in $seconds seconds.",
                                            android.widget.Toast.LENGTH_LONG,
                                        ).show()
                                    }
                                },
                                onShow = { pick = PickFlow.show(peek, pick) },
                                onCancel = { pick = PickFlow.cancel(peek) },
                            )
                        },
                        screen = screen,
                        place = {
                            OutlinedButton(
                                onClick = {
                                    val max = if (steps[i] is MacroStep.Swipe) 2 else TapMethods.MAX_MARKERS
                                    val started = markers.start(MacroSteps.packageOf(steps[i]).orEmpty(), max)
                                    placingFor = i
                                    placingNote = when (started) {
                                        PeekStart.NO_APP -> PickFlow.CHOOSE_THE_APP
                                        PeekStart.NEEDS_ACCESSIBILITY -> PickFlow.TURN_ON_ACCESSIBILITY
                                        PeekStart.OPENED -> ""
                                        PeekStart.OPEN_IT_YOURSELF -> "Open the app yourself; the markers bar stays on top."
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Place markers on the screen") }
                            if (placingFor == i && placingNote.isNotEmpty()) {
                                Text(placingNote, style = MaterialTheme.typography.bodySmall)
                            }
                        },
                    ) { changed ->
                        pick = PickFlow.edited(peek, pick, i, MacroSteps.packageOf(changed) != MacroSteps.packageOf(step))
                        rows[i] = rows[i].copy(step = changed)
                    }
                    if (StepRows.canHandleFailure(step)) {
                        OnFailFields(step, rows[i].onFail) { rows[i] = rows[i].copy(onFail = it) }
                    }
                    Row {
                        if (i > 0) {
                            TextButton(onClick = { pick = PickFlow.cancel(peek); stopPlacing(); val row = rows.removeAt(i); rows.add(i - 1, row) }) { Text("Up") }
                        }
                        TextButton(onClick = { pick = PickFlow.cancel(peek); stopPlacing(); rows.removeAt(i) }) { Text("Remove") }
                    }
                }
            }
        }
        Box {
            OutlinedButton(onClick = { stepMenu = true }) { Text("+ Add step") }
            DropdownMenu(expanded = stepMenu, onDismissRequest = { stepMenu = false }) {
                MacroSteps.menuGroups().forEach { (heading, offered) ->
                    Text(
                        heading,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    offered.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(s.label) },
                            onClick = {
                                // A new step starts with the app the last step used, so the person types it once.
                                val pkg = MacroSteps.lastPackage(steps)
                                rows.add(StepRow(if (pkg.isNotBlank()) MacroSteps.withPackage(s, pkg) else s))
                                stepMenu = false
                            },
                        )
                    }
                }
            }
        }
        OutlinedTextField(
            value = pause, onValueChange = { pause = it }, label = { Text("Pause between steps (seconds)") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Text("0 for none. A Wait step sets its own time.", style = MaterialTheme.typography.bodySmall)

        problems.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !saving, onClick = {
                val macro = Macro(name, whenId, whenValues.toMap(), steps, inputs.toList(), pause, openFirst, StepRows.onFail(rows))
                val now = System.currentTimeMillis()
                when (val result = MacroCompiler.compile(macro, now, editing?.taskId)) {
                    is MacroResult.Invalid -> problems = result.problems
                    is MacroResult.Ok -> {
                        val c = result.compiled
                        if (devRoot == null) {
                            problems = listOf("This phone has no app storage available for tasks right now.")
                        } else {
                            saving = true
                            scope.launch {
                                runCatching {
                                    val dir = (editing?.dir ?: File(devRoot, c.folderName)).apply { mkdirs() }
                                    File(dir, "task.json").writeText(c.taskJson)
                                    File(dir, "flow.json").writeText(c.flowJson)
                                    File(dir, MacroFile.NAME).writeText(MacroFile.write(macro))
                                    // a macro saved again must not keep the times it had before as well
                                    graph.data.triggers.ofTask(c.taskId).forEach { graph.data.triggers.delete(it.ruleId) }
                                    // INT-M1: "Several times a day" is one rule per time; every other start is a single rule
                                    c.rules.forEach { rule ->
                                        graph.data.triggers.upsert(
                                            TriggerRuleEntity(
                                                ruleId = app.autohost.core.common.Ids.ulid(now),
                                                taskId = c.taskId,
                                                source = rule.source,
                                                paramsJson = rule.params.toString(),
                                                cooldownSeconds = rule.cooldownSeconds,
                                                debounceMs = rule.debounceMs,
                                                busyPolicy = rule.busyPolicy,
                                                queueMax = 5,
                                                enabled = true,
                                                armed = false,
                                                createdAt = now,
                                                updatedAt = now,
                                            ),
                                        )
                                    }
                                    graph.refreshDevTasks()
                                    // Without these two the trigger is only stored: no grant drops the event, no reconcile
                                    // leaves a time unarmed until the app is next started.
                                    graph.data.grants.replaceAll(
                                        c.taskId,
                                        MacroTriggerGrants.records(c.rules.map { it.source }, graph.grantService::fingerprint),
                                        granted = true,
                                    )
                                    graph.triggerController.reconcile("macro_saved")
                                }.onSuccess { onDone(c.taskId) }
                                    .onFailure { problems = listOf("The macro could not be saved. Check that the phone has free space, then try again."); saving = false }
                            }
                        }
                    }
                }
            }) { Text("Save") }
            TextButton(onClick = { onDone(null) }) { Text("Cancel") }
        }
    }
}

/** The seven days as chips, in two rows so that they fit a narrow phone. */
@Composable
private fun DayPicker(written: String, onChange: (String) -> Unit) {
    val chosen = Weekdays.parse(written)
    (1..7).chunked(4).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { day ->
                FilterChip(
                    selected = day in chosen,
                    onClick = { onChange(Weekdays.toggled(written, day)) },
                    label = { Text(Weekdays.names[day - 1]) },
                )
            }
        }
    }
}

/** Says that the step has a spot to fall back on, with the way to drop it. */
@Composable
private fun SavedSpot(onRemove: () -> Unit) {
    Text("If it cannot be found, the spot where it was is tapped instead.", style = MaterialTheme.typography.bodySmall)
    TextButton(onClick = onRemove) { Text("Do not use the saved spot") }
}

@Composable
private fun StepFields(
    step: MacroStep,
    apps: List<AppChoice>,
    tasks: List<TaskChoice>,
    ownPackage: String,
    pick: @Composable () -> Unit,
    screen: Pair<Int, Int>,
    place: @Composable () -> Unit,
    onChange: (MacroStep) -> Unit,
) {
    // Markers and numbers make the same step; which of the two is shown is only a matter of this screen.
    var typing by remember { mutableStateOf(false) }
    @Composable
    fun method() {
        val current = if (step !is MacroStep.TapSpot) TapMethods.BUTTON else if (typing) TapMethods.NUMBERS else TapMethods.MARKERS
        Choice("Where", current, TapMethods.CHOICES) { chosen ->
            typing = chosen == TapMethods.NUMBERS
            val next = TapMethods.switched(step, chosen)
            if (next != step) onChange(next)
        }
    }
    @Composable
    fun field(label: String, value: String, set: (String) -> Unit) = OutlinedTextField(
        value = value, onValueChange = set, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    @Composable
    fun app(pkg: String, set: (String) -> Unit) = AppPickerButton("App", pkg, apps, ownPackage, onPick = set)
    // INT-M1g: how long the phone keeps looking for the button or field before the step gives up.
    @Composable
    fun lookFor(seconds: Int, set: (Int) -> Unit) =
        field("Look for it for up to (seconds, 0-600)", seconds.toString()) { set(it.toIntOrNull() ?: 0) }
    when (step) {
        is MacroStep.Notify -> {
            field("Title", step.title) { onChange(step.copy(title = it)) }
            field("Text", step.text) { onChange(step.copy(text = it)) }
        }
        is MacroStep.OpenApp -> app(step.pkg) { onChange(step.copy(pkg = it)) }
        is MacroStep.OpenLink -> {
            field("Web address (starts with https://)", step.url) { onChange(step.copy(url = it)) }
            AppPickerButton(
                label = "App to open it in (optional)", pkg = step.pkg, apps = apps, hide = ownPackage, noneLabel = "Let the phone choose",
            ) { onChange(step.copy(pkg = it)) }
            Text(
                "AutoHost does not wait for the page to load. Follow this step with Wait for text.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        // A change to what is looked for makes the saved spot someone else's, so it is dropped with the change.
        is MacroStep.Tap -> {
            app(step.pkg) { onChange(MacroSteps.withPackage(step, it)) }
            method()
            field(FindLabels.target(step, step.find.by), step.text) { onChange(step.copy(text = it, backup = null)) }
            pick()
            if (step.usesBackup) SavedSpot { onChange(step.copy(backup = null)) }
            lookFor(step.findSeconds) { onChange(step.copy(findSeconds = it)) }
            FindMore(MacroSteps.defaultFind(step), step.find, step.optional, { onChange(step.copy(find = it, backup = null)) }) {
                Toggle("Skip this step if it is not on the screen", step.optional) { onChange(step.copy(optional = it)) }
            }
        }
        is MacroStep.WaitFor -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            field(FindLabels.target(step, step.find.by), step.text) { onChange(step.copy(text = it)) }
            pick()
            field("Seconds (1-120)", step.seconds.toString()) { onChange(step.copy(seconds = it.toIntOrNull() ?: 0)) }
            FindMore(MacroSteps.defaultFind(step), step.find, step.gone || step.optional, { onChange(step.copy(find = it)) }) {
                Toggle("Wait for it to go away instead", step.gone) { onChange(step.copy(gone = it)) }
                Toggle("Carry on if the time runs out", step.optional) { onChange(step.copy(optional = it)) }
            }
        }
        is MacroStep.TapSeen -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            field("Words to tap", step.text) { onChange(step.copy(text = it)) }
            lookFor(step.seconds) { onChange(step.copy(seconds = it)) }
            field("Which one (1 is the first)", step.nth.toString()) { onChange(step.copy(nth = it.toIntOrNull() ?: 0)) }
            Toggle("Part of a word is enough", step.part) { onChange(step.copy(part = it)) }
            Toggle("Skip this step if the words are not there", step.optional) { onChange(step.copy(optional = it)) }
            Text(
                "Reads the screen as a picture, for buttons with no name. Use Tap a button where it works: it is faster and surer.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        is MacroStep.WaitSeen -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            field("Words to wait for", step.text) { onChange(step.copy(text = it)) }
            field("Seconds (1-120)", step.seconds.toString()) { onChange(step.copy(seconds = it.toIntOrNull() ?: 0)) }
            Toggle("Part of a word is enough", step.part) { onChange(step.copy(part = it)) }
            Toggle("Carry on if the time runs out", step.optional) { onChange(step.copy(optional = it)) }
        }
        // INT-N6c: a signal only. The phone waits for a notification newer than any the app already showed (ADR-104).
        is MacroStep.WaitNotification -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            field("Words in it (optional)", step.words) { onChange(step.copy(words = it)) }
            field("Wait up to (seconds, 1-3600)", step.seconds.toString()) { onChange(step.copy(seconds = it.toIntOrNull() ?: 0)) }
            Text(
                "Put this right after the step that makes the app send it. A notification the app already showed does not " +
                    "count, and what it says is not kept. Needs \"Allow notification access\" to be on in the setup list.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        is MacroStep.Ask -> {
            field("Title", step.title) { onChange(step.copy(title = it)) }
            field("Message", step.message) { onChange(step.copy(message = it)) }
        }
        is MacroStep.Log -> field("Message", step.message) { onChange(step.copy(message = it)) }
        is MacroStep.TypeText -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            field(FindLabels.target(step, step.find.by), step.field) { onChange(step.copy(field = it)) }
            pick()
            field("Text to type", step.text) { onChange(step.copy(text = it)) }
            lookFor(step.findSeconds) { onChange(step.copy(findSeconds = it)) }
            FindMore(MacroSteps.defaultFind(step), step.find, false, { onChange(step.copy(find = it)) }) { }
        }
        is MacroStep.Scroll -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            Choice("Direction", step.direction, MacroSteps.DIRECTIONS.map { it to titleCase(it) }) { onChange(step.copy(direction = it)) }
        }
        is MacroStep.PressKey -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            Choice("Key", step.key, MacroSteps.KEYS.map { it to MacroSteps.keyLabel(it) }) { onChange(step.copy(key = it)) }
        }
        is MacroStep.PressEnter -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            Text(
                "Presses Enter (search, send, go or done) in the box you are typing in. Put it after Type text. " +
                    "Needs Android 11 or newer.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        is MacroStep.ReadText -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            field(FindLabels.target(step, step.find.by), step.target) { onChange(step.copy(target = it)) }
            pick()
            field("Keep the text as (a name)", step.into) { onChange(step.copy(into = it)) }
            if (step.into.isNotBlank()) {
                Text(
                    "Later steps can use {" + step.into.trim() + "}, and Finish can hand it to a script or another macro.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            FindMore(MacroSteps.defaultFind(step), step.find, false, { onChange(step.copy(find = it)) }) { }
        }
        is MacroStep.LongPress -> {
            app(step.pkg) { onChange(MacroSteps.withPackage(step, it)) }
            method()
            field(FindLabels.target(step, step.find.by), step.text) { onChange(step.copy(text = it, backup = null)) }
            pick()
            if (step.usesBackup) SavedSpot { onChange(step.copy(backup = null)) }
            lookFor(step.findSeconds) { onChange(step.copy(findSeconds = it)) }
            FindMore(MacroSteps.defaultFind(step), step.find, step.optional, { onChange(step.copy(find = it, backup = null)) }) {
                Toggle("Skip this step if it is not on the screen", step.optional) { onChange(step.copy(optional = it)) }
            }
        }
        is MacroStep.ScrollTo -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            field(FindLabels.target(step, step.find.by), step.text) { onChange(step.copy(text = it)) }
            pick()
            Choice("Direction", step.direction, MacroSteps.DIRECTIONS.map { it to titleCase(it) }) { onChange(step.copy(direction = it)) }
            FindMore(MacroSteps.defaultFind(step), step.find, step.optional, { onChange(step.copy(find = it)) }) {
                Toggle("Carry on if it never shows up", step.optional) { onChange(step.copy(optional = it)) }
            }
        }
        is MacroStep.ClearField -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            field(FindLabels.target(step, step.find.by), step.field) { onChange(step.copy(field = it)) }
            pick()
            lookFor(step.findSeconds) { onChange(step.copy(findSeconds = it)) }
            FindMore(MacroSteps.defaultFind(step), step.find, false, { onChange(step.copy(find = it)) }) { }
        }
        is MacroStep.Check -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            field(FindLabels.target(step, step.find.by), step.text) { onChange(step.copy(text = it)) }
            pick()
            Text(
                if (step.absent) {
                    "The macro stops with a message if it is on the screen right now."
                } else {
                    "The macro stops with a message if it is not on the screen right now. To wait for it, use Wait for text."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            FindMore(MacroSteps.defaultFind(step), step.find, step.absent, { onChange(step.copy(find = it)) }) {
                Toggle("Stop if it IS on the screen instead", step.absent) { onChange(step.copy(absent = it)) }
            }
        }
        is MacroStep.HideKeyboard -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            Text("Does nothing when the keyboard is already hidden.", style = MaterialTheme.typography.bodySmall)
        }
        is MacroStep.Speak -> {
            field("What to say", step.text) { onChange(step.copy(text = it)) }
            Text(
                "Your phone's speech engine says it, at the media volume. Use {name} to say a value an earlier step kept. " +
                    "The next step starts while it is still speaking.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        is MacroStep.Vibrate -> {
            field("Vibrate for (seconds)", step.seconds) { onChange(step.copy(seconds = it)) }
            Text("From 0.1 to 10 seconds.", style = MaterialTheme.typography.bodySmall)
        }
        // S06-04: the lock. None of these names an app.
        is MacroStep.WakeScreen -> Text(
            "Turns the screen on. The lock stays as it is.",
            style = MaterialTheme.typography.bodySmall,
        )
        is MacroStep.UnlockPhone -> {
            Text(
                "Turns the screen on and gets past the lock. If your phone has a PIN or password, save it first under Settings, " +
                    "Unlock for timed runs. Works when the macro runs at a time, after a delay, or when you press Run.",
                style = MaterialTheme.typography.bodySmall,
            )
            Toggle("Lock again when the macro ends", step.lockAgain) { onChange(step.copy(lockAgain = it)) }
            Text(
                "A phone that was already open is left open. Anyone who can change or run this macro can open your phone with it.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        is MacroStep.LockPhone -> Text(
            "Locks the phone now. Needs AutoHost switched on under Accessibility.",
            style = MaterialTheme.typography.bodySmall,
        )
        // INT-G1: the phone controls.
        is MacroStep.CopyToClipboard -> {
            field("Text to copy", step.text) { onChange(step.copy(text = it)) }
            Text(
                "Use {name} to put in a value an earlier step kept. Needs no extra setup.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        is MacroStep.ReadClipboard -> {
            field("Keep the text as (a name)", step.into) { onChange(step.copy(into = it)) }
            Text(
                "Reads what was copied last, even while another app is in front. Android only lets the keyboard do that, " +
                    "so AutoHost's keyboard has to be switched on first.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (step.into.isNotBlank()) {
                Text(
                    "Later steps can use {" + step.into.trim() + "}, and Finish can hand it to a script or another macro.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        is MacroStep.SetVolume -> {
            Choice("Sound", step.stream, MacroSteps.STREAMS.map { it to MacroSteps.streamLabel(it) }) { onChange(step.copy(stream = it)) }
            field("Volume (0-100)", step.percent.toString()) { onChange(step.copy(percent = it.toIntOrNull() ?: -1)) }
            Text("0 is the quietest and 100 the loudest the phone allows for that sound.", style = MaterialTheme.typography.bodySmall)
        }
        is MacroStep.SetRinger -> {
            Choice("Mode", step.mode, MacroSteps.RINGER_MODES.map { it to MacroSteps.ringerLabel(it) }) { onChange(step.copy(mode = it)) }
            Text(
                "On many phones, Vibrate only and Silent need \"Do not disturb access\" to be on for AutoHost. " +
                    "The macro stops with a message when the phone says no.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        is MacroStep.Flashlight -> {
            Choice("Flashlight", if (step.on) "on" else "off", listOf("on" to "Turn it on", "off" to "Turn it off")) {
                onChange(step.copy(on = it == "on"))
            }
        }
        is MacroStep.Wait -> {
            field("Wait for (seconds)", step.seconds) { onChange(step.copy(seconds = it)) }
            Text(
                "0.5 is half a second. During a long wait the screen can switch off, and then steps that use the screen fail.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        is MacroStep.MediaKey -> {
            Choice("Button", step.key, MacroSteps.MEDIA_KEYS.map { it to MacroSteps.mediaKeyLabel(it) }) { onChange(step.copy(key = it)) }
            Text(
                "Presses that button for whichever player the phone is using now: music, a podcast or a video. " +
                    "AutoHost can only send the press; it cannot see whether a player reacted.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        is MacroStep.Swipe -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            Choice("Ready-made swipe", SwipeSetup.presetOf(step), SwipeSetup.PRESETS.map { it.id to it.label }) {
                onChange(SwipeSetup.withPreset(step, it))
            }
            Text(
                "Or drag on the little screen below, from where the finger starts to where it lifts.",
                style = MaterialTheme.typography.bodySmall,
            )
            SpotPad(step.from, step.to) { from, to -> onChange(step.copy(from = from, to = to)) }
            place()
            SpotFields("From", step.from) { onChange(step.copy(from = it)) }
            SpotFields("To", step.to) { onChange(step.copy(to = it)) }
            Choice("Speed", SwipeSetup.speedOf(step.millis), SwipeSetup.speedOptions(step.millis)) {
                onChange(SwipeSetup.withSpeed(step, it))
            }
            field("Time it takes (milliseconds)", step.millis.toString()) { onChange(step.copy(millis = it.toIntOrNull() ?: 0)) }
        }
        is MacroStep.TapSpot -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            method()
            Choice("What to do", step.how, MacroSteps.TAP_KINDS.map { it to MacroSteps.tapKindLabel(it) }) {
                onChange(step.copy(how = it))
            }
            if (typing) {
                PixelFields(step.at, screen) { onChange(step.copy(at = it)) }
                Text("Or in percent, or by touching the little screen below.", style = MaterialTheme.typography.bodySmall)
                SpotFields("Spot", step.at) { onChange(step.copy(at = it)) }
                SpotPad(step.at, null) { _, spot -> onChange(step.copy(at = spot)) }
            } else {
                place()
                Text(
                    "At X ${step.at.pixelX(screen.first)}, Y ${step.at.pixelY(screen.second)}. " +
                        "Several markers make one tap step each.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (step.how == "hold") {
                field("Hold for (milliseconds)", step.holdMillis.toString()) { onChange(step.copy(holdMillis = it.toIntOrNull() ?: 0)) }
            }
            Text(
                "For a button with words on it, Tap a button is steadier. Use this for pictures and games that name nothing.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        is MacroStep.ClearNotifications -> {
            app(step.pkg) { onChange(step.copy(pkg = it)) }
            Text(
                "Clears the notifications of that app which can be swiped away. Ones the phone keeps, like a playing song, " +
                    "stay. AutoHost does not read what they say. Needs \"Allow notification access\" to be on in the setup list.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        is MacroStep.RunTask -> {
            TaskPickerButton("Task to run", step.task, tasks) { onChange(step.copy(task = it)) }
            Text("Values to hand over", style = MaterialTheme.typography.labelLarge)
            PairsEditor(step.inputs, "+ Add a value", valueLabel = "Value") { onChange(step.copy(inputs = it)) }
            field("Wait up to (seconds, 1-600)", step.waitSeconds.toString()) { onChange(step.copy(waitSeconds = it.toIntOrNull() ?: 0)) }
            field("Keep its answer as (optional name)", step.into) { onChange(step.copy(into = it)) }
            if (step.into.isNotBlank()) {
                val n = step.into.trim()
                Text(
                    "Later steps can use {" + n + ".code} or {" + n + ".data.name}.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        is MacroStep.Finish -> {
            field("Result word, for example DONE", step.code) { onChange(step.copy(code = it)) }
            Text("Values to return", style = MaterialTheme.typography.labelLarge)
            PairsEditor(step.values, "+ Add a value", valueLabel = "Value") { onChange(step.copy(values = it)) }
        }
    }
}

private fun titleCase(word: String): String = word.replaceFirstChar { it.uppercase() }

/**
 * The closed-by-default "More ways to find it" part of a step that looks for an element on the screen (INT-N1b): what to look
 * at (the words, the description, or the name the app itself gives the element), whether part of it is enough, and which
 * match to use when the screen shows several. It starts open when [find] already differs from [start] or when [extraSet]
 * says one of the step's own switches in [extra] is on, so nothing a person chose is ever hidden.
 */
@Composable
private fun FindMore(
    start: FindOptions,
    find: FindOptions,
    extraSet: Boolean,
    onChange: (FindOptions) -> Unit,
    extra: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(find != start || extraSet) }
    TextButton(onClick = { open = !open }) { Text(if (open) "Fewer ways to find it" else "More ways to find it") }
    if (open) {
        Choice("Find it by", find.by.name, FindBy.entries.map { it.name to it.label }) { name ->
            FindBy.entries.firstOrNull { it.name == name }?.let { onChange(find.copy(by = it)) }
        }
        // an element name is matched whole (or by its last part), so "part of it" only means something for words and descriptions
        if (find.by != FindBy.ID) {
            Toggle(
                if (find.by == FindBy.WORDS) "Part of the words is enough" else "Part of the description is enough",
                find.part,
            ) { onChange(find.copy(part = it)) }
        }
        OutlinedTextField(
            value = find.nth.toString(),
            onValueChange = { onChange(find.copy(nth = it.toIntOrNull() ?: 0)) },
            label = { Text("If several match, use number (1 = the first)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        extra()
    }
}

/** How often the step is tried, and whether the macro goes on when it still fails. */
@Composable
private fun OnFailFields(step: MacroStep, onFail: OnFail, onChange: (OnFail) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { menu = true }) {
            Text(if (onFail.tries <= 1) "If it fails: try once" else "If it fails: try up to ${onFail.tries} times")
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            StepRows.TRY_CHOICES.forEach { tries ->
                DropdownMenuItem(
                    text = { Text(if (tries == 1) "Try once" else "Try up to $tries times") },
                    onClick = { onChange(onFail.copy(tries = tries)); menu = false },
                )
            }
        }
    }
    // some steps already have a switch of their own for this, under More ways to find it
    if (!StepRows.hasOwnSkipSwitch(step)) {
        Toggle("Carry on if it still fails", onFail.carryOn) { onChange(onFail.copy(carryOn = it)) }
    }
}

/** One switch with its words, laid out so a long label wraps instead of pushing the switch off a narrow screen. */
@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A short list of name + value pairs: one name field, one value field and Remove per pair, stacked so it fits a narrow screen. */
@Composable
private fun PairsEditor(items: List<NamedValue>, addLabel: String, valueLabel: String, onChange: (List<NamedValue>) -> Unit) {
    items.forEachIndexed { i, item ->
        OutlinedTextField(
            value = item.name,
            onValueChange = { v -> onChange(items.toMutableList().also { list -> list[i] = item.copy(name = v) }) },
            label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = item.value,
            onValueChange = { v -> onChange(items.toMutableList().also { list -> list[i] = item.copy(value = v) }) },
            label = { Text(valueLabel) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { onChange(items.filterIndexed { j, _ -> j != i }) }) { Text("Remove") }
    }
    OutlinedButton(onClick = { onChange(items + NamedValue("")) }) { Text(addLabel) }
}

/** A drop-down of fixed choices; [options] are (value, label) pairs and [onPick] gets the value. */
@Composable
private fun Choice(label: String, current: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(label + ": " + (options.firstOrNull { it.first == current }?.second ?: "choose"))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(option.second) }, onClick = { onPick(option.first); open = false })
            }
        }
    }
}
