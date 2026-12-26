package app.autohost.ui2.macro

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * A small picture of a phone screen to point at. With [to] null a touch puts the one spot there; otherwise dragging draws a
 * swipe from where the finger starts to where it lifts. It takes the touches itself, so dragging on it does not scroll the
 * page. [onChange] gets the start and the end (the same spot twice without [to]). INT-M1.
 */
@Composable
internal fun SpotPad(from: Spot, to: Spot?, onChange: (Spot, Spot) -> Unit) {
    val report by rememberUpdatedState(onChange)
    val single = to == null
    val ink = MaterialTheme.colorScheme.primary
    val edge = MaterialTheme.colorScheme.outline
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .size(width = 135.dp, height = 240.dp)
                .border(1.dp, edge, RoundedCornerShape(12.dp))
                .semantics { contentDescription = "Screen pad" }
                .pointerInput(single) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val start = SwipeSetup.spotAt(down.position.x, down.position.y, size.width, size.height)
                        if (single) report(start, start)
                        drag(down.id) { change ->
                            change.consume()
                            val now = SwipeSetup.spotAt(change.position.x, change.position.y, size.width, size.height)
                            if (single) report(now, now) else if (now != start) report(start, now)
                        }
                    }
                },
        ) {
            fun at(spot: Spot) = Offset(spot.xPercent / 100f * size.width, spot.yPercent / 100f * size.height)
            if (to == null) {
                drawCircle(ink, radius = 9.dp.toPx(), center = at(from))
            } else {
                drawLine(ink, at(from), at(to), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(ink, radius = 8.dp.toPx(), center = at(from), style = Stroke(width = 2.dp.toPx()))
                drawCircle(ink, radius = 8.dp.toPx(), center = at(to))
            }
        }
    }
}

/** The two numbers of a spot, for anyone who would rather type than point. */
@Composable
internal fun SpotFields(name: String, spot: Spot, onChange: (Spot) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = spot.x.toString(),
            onValueChange = { onChange(spot.copy(x = it.toIntOrNull() ?: 0, xFine = 0)) },
            label = { Text("$name: across %") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = spot.y.toString(),
            onValueChange = { onChange(spot.copy(y = it.toIntOrNull() ?: 0, yFine = 0)) },
            label = { Text("$name: down %") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }
}

/** The same spot as X and Y in this phone's pixels, counted from the top left corner. */
@Composable
internal fun PixelFields(spot: Spot, screen: Pair<Int, Int>, onChange: (Spot) -> Unit) {
    val (width, height) = screen
    val px = spot.pixelX(width)
    val py = spot.pixelY(height)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = px.toString(),
            onValueChange = { onChange(Spot.ofPixels(it.toIntOrNull() ?: 0, py, width, height)) },
            label = { Text("X (0-${width - 1})") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = py.toString(),
            onValueChange = { onChange(Spot.ofPixels(px, it.toIntOrNull() ?: 0, width, height)) },
            label = { Text("Y (0-${height - 1})") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }
}
