package app.autohost.ui2.macro

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

/** Opens the phone's own clock; [onPick] gets the chosen time as "07:30". [start] is what the box holds now. */
@Composable
fun ClockButton(label: String, start: String, onPick: (String) -> Unit) {
    val context = LocalContext.current
    OutlinedButton(
        onClick = {
            val (hour, minute) = TimeEntry.start(start)
            TimePickerDialog(
                context,
                { _, pickedHour, pickedMinute -> onPick(TimeEntry.format(pickedHour, pickedMinute)) },
                hour,
                minute,
                DateFormat.is24HourFormat(context),
            ).show()
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(label) }
}
