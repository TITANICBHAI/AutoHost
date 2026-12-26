package app.autohost.ui2.macro

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** Seconds the person has to reach the screen before it is captured; 0 waits for them to come back. */
private val CAPTURE_CHOICES = listOf(5, 8, 12, 0)
private const val DEFAULT_CAPTURE_SECONDS = 8

/**
 * INT-N2: the "Pick it from the screen" part of a step that looks for an element. It only draws what [state] says for step
 * [index] and reports taps; the quick macro editor owns the state (see [PickFlow]) and writes the chosen element into the step.
 * Rows are plain text, no ids or package names: the title is what a person recognises and the detail says what kind of thing
 * it is and where on the screen.
 */
@Composable
fun PickFromScreen(
    state: PickState,
    index: Int,
    onStart: (captureSeconds: Int) -> Unit,
    onShow: () -> Unit,
    onChoose: (ScreenElement) -> Unit,
    onCancel: () -> Unit,
) {
    // Only the step being picked for shows more than its button.
    val mine = state.step == index
    val phase = if (mine) state.phase else PickPhase.IDLE
    val note = if (mine) state.note else ""
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (phase) {
            PickPhase.IDLE -> {
                var seconds by rememberSaveable { mutableStateOf(DEFAULT_CAPTURE_SECONDS) }
                OutlinedButton(onClick = { onStart(seconds) }, modifier = Modifier.fillMaxWidth()) { Text("Pick it from the screen") }
                Text("Capture after", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CAPTURE_CHOICES.forEach { choice ->
                        FilterChip(
                            selected = seconds == choice,
                            onClick = { seconds = choice },
                            label = { Text(if (choice == 0) "No timer" else "$choice s") },
                        )
                    }
                }
                if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall)
            }
            PickPhase.WAITING -> {
                if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall)
                Button(onClick = onShow, modifier = Modifier.fillMaxWidth()) { Text("Show what AutoHost saw") }
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
            PickPhase.LISTING -> {
                if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Text("Found ${state.rows.size}. Tap the one you mean:", style = MaterialTheme.typography.labelLarge)
                state.rows.forEach { row ->
                    Column(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { onChoose(row) }.padding(vertical = 8.dp),
                    ) {
                        Text(row.title, style = MaterialTheme.typography.bodyMedium)
                        Text(row.detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        }
    }
}
