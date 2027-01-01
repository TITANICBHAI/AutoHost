package app.autohost.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.autohost.ai.AiSettingsState
import app.autohost.ai.AppProfileStore
import app.autohost.core.llm.ProviderProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The wiring host: builds the [AppProfileStore] over the app graph's settings + secrets, hydrates
 * the state once, and persists every change back (the S32 switches and the profile array).
 */
@Composable
fun AiSettingsHost(graph: app.autohost.AppGraph, onBack: () -> Unit) {
    val store = remember {
        AppProfileStore(graph.data.settings, graph.secrets, graph.secretRegistry)
    }
    val keys = remember {
        object : AiSettingsState.KeyStore {
            override suspend fun put(profileId: String, value: String) = store.putApiKey(profileId, value)
            override suspend fun delete(profileId: String) = store.deleteApiKey(profileId)
            override suspend fun has(profileId: String): Boolean = store.hasApiKey(profileId)
        }
    }
    val state = remember { AiSettingsState(keys = keys, tester = app.autohost.ai.TestConnection.seam(store, graph)) }
    val model by state.changes.collectAsState()

    // Load once, then save each later change (the store is the single source of truth; the state is the mirror).
    // One effect, in this order: saving while the load was still running wrote the blank starting values over the saved ones.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        // INT-T6: the store waits for the database with runBlocking, so neither reading nor writing may run on the UI
        // thread; and under the Compose test rule an effect carries on on the thread that finished its last suspend call,
        // which is one of Room's four threads (CI runs 47-51 hung that way). Both run whole on the IO dispatcher.
        withContext(graph.dispatchers.io) {
            val profiles = store.load()
            state.hydrate(
                enabled = graph.data.settings.bool(AppProfileStore.SETTING_ENABLED),
                profiles = profiles,
                keepTranscripts = graph.data.settings.bool(AppProfileStore.SETTING_KEEP_TRANSCRIPTS),
                cleartextLoopback = graph.loopbackCleartextAllowed(), // X-14: the audited switch is the truth
                keyPresence = profiles.associate { it.id to store.hasApiKey(it.id) },
                nowMs = graph.clock.nowMs(),
            )
        }
        state.changes.drop(1).collect { changed -> // the first value is what was just loaded
            withContext(graph.dispatchers.io + NonCancellable) { // leaving the screen must not cut a save in half
                graph.data.settings.setBool(AppProfileStore.SETTING_ENABLED, changed.enabled)
                graph.data.settings.setBool(AppProfileStore.SETTING_KEEP_TRANSCRIPTS, changed.keepTranscripts)
                // X-14: the loopback switch persists through the AUDITED InsecureFeatures machinery —
                // the screen toggle drives it; the enable/disable is audited by the existing path
                if (changed.cleartextLoopback != graph.loopbackCleartextAllowed()) {
                    graph.insecureSwitches.setFeature("ai_cleartext_loopback", changed.cleartextLoopback)
                }
                store.save(changed.profiles) // INT-V3: each profile carries its own pictures switch (sendScreenshots)
                graph.refreshAiFacts(changed.enabled, changed.profiles, changed.cleartextLoopback)
            }
        }
    }

    AiSettingsScreen(state = state, model = model, onBack = onBack)
}

/**
 * P14-06 (S32, UI_SPEC §10): Settings → AI features. The master switch (OFF by default) gates on
 * the data-egress disclosure; profiles are CRUD with the key entered ONCE and never shown again
 * (presence only); the screenshot and keep-transcripts switches are OFF by default; the
 * cleartext-loopback switch sits under advanced. All rules live in [AiSettingsState] (tested).
 */
@Composable
fun AiSettingsScreen(
    state: AiSettingsState,
    model: AiSettingsState.Model,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var newLabel by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }
    var newModel by remember { mutableStateOf("") }
    var newKey by remember { mutableStateOf("") }
    // the "Add a provider" form's own key box; never saved with the screen's state
    var addKey by remember { mutableStateOf("") }
    var selectedProfile by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("AI features", style = MaterialTheme.typography.titleLarge)

        // the master switch — OFF by default; ON only through the disclosure
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("AI features on this device", style = MaterialTheme.typography.bodyLarge)
            Switch(
                checked = model.enabled,
                onCheckedChange = { on -> state.setEnabled(on) },
            )
        }

        if (model.disclosurePending) {
            DisclosureCard(
                onAccept = { state.acceptDisclosure(System.currentTimeMillis()) },
                onDecline = { state.declineDisclosure() },
            )
        }

        HorizontalDivider()

        Text("Provider profiles", style = MaterialTheme.typography.titleMedium)
        for (profile in model.profiles) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(profile.label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${profile.model} @ ${profile.baseUrl}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            when {
                                model.keyPresent[profile.id] == true -> "key saved (never shown)"
                                else -> "no key entered"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = { selectedProfile = if (selectedProfile == profile.id) null else profile.id }) {
                        Text(if (selectedProfile == profile.id) "close" else "edit")
                    }
                    OutlinedButton(onClick = { scope.launch { state.deleteProfile(profile.id) } }) {
                        Text("delete")
                    }
                }
                if (selectedProfile == profile.id) {
                    // INT-V3 (ADR-106): off by default. The agent chat has its own switch per message and asks again for each app.
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Let this model see screenshots", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Off unless you turn it on. When you allow it for a message, the agent can send a picture of the screen " +
                                    "to this provider, and it asks you first for each app. Turn it on only for a model that can read pictures.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = profile.sendScreenshots,
                            onCheckedChange = { on -> state.setScreenshots(profile.id, on) },
                        )
                    }
                    // INT-L1 (ADR-113): off by default. Only one model can have it on, so a script never chooses a model.
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Let scripts use this model", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Off unless you turn it on. A Python script you gave the \"Ask your AI model\" permission can then send " +
                                    "one question at a time, with whatever the script puts in it, to this provider and read the answer. " +
                                    "Only one model can have this on. Scripts never see your key and never pick the model.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = profile.allowScripts,
                            onCheckedChange = { on -> state.setScripts(profile.id, on) },
                        )
                    }
                    OutlinedButton(onClick = { scope.launch { state.testConnection(profile.id) } }) {
                        Text("test connection")
                    }
                    model.lastTest[profile.id]?.let { result ->
                        Text(
                            (if (result.ok) "✓ " else "✗ ") + result.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (result.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    }
                    // the key entry: write-only — the field empties and the value is never read back
                    OutlinedTextField(
                        value = newKey,
                        onValueChange = { newKey = it },
                        label = { Text("API key (saved, never shown)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Button(onClick = {
                        if (newKey.isNotBlank()) {
                            scope.launch {
                                state.saveKey(profile.id, newKey)
                                newKey = "" // never echoed back
                            }
                        }
                    }) { Text("save key") }
                }
            }
            HorizontalDivider()
        }

        Text("Add a provider", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value = newLabel, onValueChange = { newLabel = it }, label = { Text("label") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(value = newUrl, onValueChange = { newUrl = it }, label = { Text("base URL (https://…)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(value = newModel, onValueChange = { newModel = it }, label = { Text("model id") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(
            value = addKey,
            onValueChange = { addKey = it },
            label = { Text("API key (saved, never shown again)") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Button(
            onClick = {
                val id = newLabel.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
                    .ifEmpty { "provider" }
                    .take(32)
                scope.launch {
                    try {
                        state.addProfile(
                            ProviderProfile(id = id, label = newLabel, baseUrl = newUrl.trim(), model = newModel.trim()),
                            addKey,
                        )
                        newLabel = ""; newUrl = ""; newModel = ""; addKey = ""
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        state.reportError(e.message ?: "invalid profile")
                    }
                }
            },
            enabled = newLabel.isNotBlank() && newUrl.isNotBlank() && newModel.isNotBlank(),
        ) { Text("add profile") }
        model.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        HorizontalDivider()
        Text("Transcripts", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("keep model transcripts (per run)", Modifier.weight(1f))
            Switch(checked = model.keepTranscripts, onCheckedChange = { state.setKeepTranscripts(it) })
        }

        HorizontalDivider()
        Text("Advanced", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("cleartext loopback (debug endpoints only)")
                Text(
                    "allows http:// to localhost / 127.0.0.1 / 10.0.2.2 for a PC stub model",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = model.cleartextLoopback, onCheckedChange = { state.setCleartextLoopback(it) })
        }

        OutlinedButton(onClick = onBack) { Text("back") }
    }
}

@Composable
private fun DisclosureCard(onAccept: () -> Unit, onDecline: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text("What leaves your device", style = MaterialTheme.typography.titleMedium)
        Text(
            "Sent to the AI provider: your goal, the agent's instructions, the tool list, filtered " +
                "screen observations (element class, id, visible text up to 80 characters, state flags, " +
                "position and size, package names), tool results, and your answers to its questions.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "The agent never sends: screenshots (unless you enable them per provider), password text, API keys " +
                "or secrets, run tokens, clipboard, notification contents, your installed-app list, " +
                "or anything from a blocked app. Logs and audit carry sizes and counts, not content.",
            style = MaterialTheme.typography.bodySmall,
        )
        // INT-L1: a script's question is different: the script writes it, so the list above does not limit it.
        Text(
            "Scripts are separate: if you switch on \"Let scripts use this model\" for a model, a script you allowed sends " +
                "whatever it puts in its question to that provider, and that can include anything the script itself may read.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onAccept) { Text("accept") }
            OutlinedButton(onClick = onDecline) { Text("decline") }
        }
    }
}
