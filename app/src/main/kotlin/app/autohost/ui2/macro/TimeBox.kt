package app.autohost.ui2.macro

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

/**
 * The box for one time of day, or for several ([many]). Digits are enough: [TimeEntry.typed] puts in the colons and
 * commas. The clock button changes the time the typing cursor is on, and with [many] a second button adds one.
 */
@Composable
fun TimeBox(label: String, hint: String, value: String, many: Boolean, onChange: (String) -> Unit) {
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    // the text can also change from outside (another way of starting was chosen): then the cursor goes to the end
    val shown = if (field.text == value) field else TextFieldValue(value, TextRange(value.length))

    fun put(next: TextFieldValue) {
        field = next
        onChange(next.text)
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = shown,
            onValueChange = { new ->
                val shaped = TimeEntry.typed(shown.text, new.text, new.selection.start, many)
                put(if (shaped.text == new.text) new else TextFieldValue(shaped.text, TextRange(shaped.cursor)))
            },
            label = { Text(label) },
            placeholder = { if (hint.isNotEmpty()) Text(hint) },
            supportingText = { if (many) Text("Type the digits. Tap a time to change it.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = !many,
            modifier = Modifier.fillMaxWidth(),
        )
        if (many) {
            val onCursor = TimeEntry.timeAt(shown.text, shown.selection.start)
            if (onCursor != null) {
                ClockButton("Change $onCursor on a clock", onCursor) { picked ->
                    val next = TimeEntry.changed(shown.text, shown.selection.start, picked)
                    put(TextFieldValue(next.text, TextRange(next.cursor)))
                }
            }
            ClockButton("Add a time from a clock", shown.text) { picked ->
                val next = TimeEntry.added(shown.text, picked)
                put(TextFieldValue(next, TextRange(next.length)))
            }
        } else {
            ClockButton("Pick the time on a clock", shown.text) { put(TextFieldValue(it, TextRange(it.length))) }
        }
    }
}
