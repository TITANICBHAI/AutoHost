package app.autohost.ui2.macro

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.autohost.schedule.RepeatTimes

/**
 * The two ways "Repeat every" goes on after the day's last time, with the times they give for what is typed so far
 * ([start], [gapMinutes]). Nothing chosen means the first one.
 */
@Composable
fun RepeatModePicker(label: String, mode: String, start: String, gapMinutes: Int, onPick: (String) -> Unit) {
    val nonstop = mode == RepeatTimes.NONSTOP
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Choice("Start again every day at the start time", !nonstop) { onPick(RepeatTimes.DAILY) }
        Choice("Keep counting through the night", nonstop) { onPick(RepeatTimes.NONSTOP) }
        val preview = RepeatTimes.preview(start, gapMinutes, daily = !nonstop)
        if (preview.isNotEmpty()) Text(preview, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Choice(text: String, chosen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = chosen, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = chosen, onClick = null)
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 12.dp))
    }
}
