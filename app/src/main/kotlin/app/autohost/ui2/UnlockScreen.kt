package app.autohost.ui2

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.autohost.AppGraph
import app.autohost.R
import app.autohost.core.engine.orchestrator.ScreenReady
import app.autohost.schedule.UnlockPinStore

/** S04-07: where the person turns unlocking for timed runs on (by saving the lock PIN or password) and off, and tries it. */
@Composable
fun UnlockScreen(graph: AppGraph, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.unlock_back)) }
        Text(stringResource(R.string.unlock_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.unlock_explain))
        UnlockPinSetup(graph)
    }
}

/**
 * The saved PIN or password: what is saved, a box to save one, remove it and try it. Shown by [UnlockScreen] and inside
 * the "Unlock the phone" step, where [folded] keeps it to one line once something is saved.
 */
@Composable
fun UnlockPinSetup(graph: AppGraph, folded: Boolean = false) {
    var state by remember { mutableStateOf(graph.unlockPin.state()) }
    // Not saveable: the typed PIN must not end up in the screen's saved state.
    var typed by remember { mutableStateOf("") }
    var saveFailed by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }
    val trial by graph.unlockTrial.collectAsState()
    LaunchedEffect(trial) { state = graph.unlockPin.state() }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(
                when (state) {
                    UnlockPinStore.State.NONE -> R.string.unlock_none
                    UnlockPinStore.State.SAVED -> R.string.unlock_saved
                    UnlockPinStore.State.REFUSED -> R.string.unlock_refused
                },
            ),
            style = MaterialTheme.typography.titleSmall,
        )
        if (folded && state == UnlockPinStore.State.SAVED && !opened) {
            TextButton(onClick = { opened = true }) { Text(stringResource(R.string.unlock_change)) }
        } else {
            Text(stringResource(R.string.unlock_limits), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.unlock_warning), color = MaterialTheme.colorScheme.error)
            OutlinedTextField(
                value = typed,
                onValueChange = { new ->
                    typed = new.filter { UnlockPinStore.allowed(it) }.take(UnlockPinStore.MAX_LENGTH)
                    saveFailed = false
                },
                label = { Text(stringResource(R.string.unlock_field)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            if (saveFailed) Text(stringResource(R.string.unlock_save_failed), color = MaterialTheme.colorScheme.error)
            Button(
                enabled = typed.length >= UnlockPinStore.MIN_LENGTH,
                onClick = {
                    saveFailed = !graph.unlockPin.save(typed)
                    if (!saveFailed) typed = ""
                    state = graph.unlockPin.state()
                },
            ) { Text(stringResource(R.string.unlock_save)) }
            if (state != UnlockPinStore.State.NONE) {
                OutlinedButton(
                    onClick = {
                        graph.unlockPin.remove()
                        state = graph.unlockPin.state()
                    },
                ) { Text(stringResource(R.string.unlock_remove)) }
            }
            OutlinedButton(onClick = { graph.tryUnlock() }) { Text(stringResource(R.string.unlock_try)) }
            trial?.let { result ->
                Text(
                    when (result) {
                        ScreenReady.Result.Ready -> stringResource(R.string.unlock_try_ok)
                        is ScreenReady.Result.Blocked ->
                            ReasonCopy.text(result.reason) ?: stringResource(R.string.unlock_try_failed)
                    },
                )
            }
        }
    }
}
