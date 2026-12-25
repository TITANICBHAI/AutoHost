package app.autohost.ui2.macro

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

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
    onStart: () -> Unit,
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
                OutlinedButton(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text("Pick it from the screen") }
                if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall)
            }
            PickPhase.WAITING -> {
                if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall)
                Button(onClick = onShow, modifier = Modifier.fillMaxWidth()) { Text("Show what AutoHost saw") }
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
            PickPhase.LISTING -> {
                if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Text("Tap the one you mean:", style = MaterialTheme.typography.labelLarge)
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
