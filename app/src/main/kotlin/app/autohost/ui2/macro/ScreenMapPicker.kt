package app.autohost.ui2.macro

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.autohost.core.model.Bounds
import app.autohost.core.model.UiNode
import kotlin.math.roundToInt

/** What the map is called to a screen reader, and to the test that taps it. */
internal const val SCREEN_MAP_NAME = "Map of the captured screen"

/**
 * "Pick it from the screen", second half: the captured screen drawn as it was, every thing an outline with its words at its
 * real place. A tap selects what is under the finger and "Use this one" picks it; the same things are also there as a list.
 * It takes the whole page, because a map squeezed between other fields cannot be tapped accurately.
 */
@Composable
fun ScreenMapPicker(
    state: PickState,
    onChoose: (ScreenElement) -> Unit,
    onCancel: () -> Unit,
    spotWillDo: Boolean = false,
) {
    BackHandler(onBack = onCancel)
    var asList by rememberSaveable { mutableStateOf(false) }
    var selected by remember(state.nodes) { mutableStateOf<UiNode?>(null) }
    val frame = remember(state.nodes, state.screenWidth, state.screenHeight) {
        ScreenMap.frame(state.nodes, state.screenWidth, state.screenHeight)
    }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Tap the one you mean", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = !asList, onClick = { asList = false }, label = { Text("Screen") })
            FilterChip(selected = asList, onClick = { asList = true }, label = { Text("List") })
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
        if (asList) {
            if (state.note.isNotEmpty()) ErrorNote(state.note)
            Text("Found ${state.rows.size}:", style = MaterialTheme.typography.labelLarge)
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(state.rows, key = { it.node.index }) { row ->
                    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { onChoose(row) }.padding(vertical = 8.dp)) {
                        Text(row.title, style = MaterialTheme.typography.bodyMedium)
                        Text(row.detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                ScreenMapCanvas(state.nodes, frame, selected, constraints.maxWidth, constraints.maxHeight) { x, y ->
                    selected = ScreenMap.hit(state.nodes, frame, x, y)
                }
            }
            Selection(state, frame, selected, spotWillDo, onChoose) { selected = it }
        }
    }
}

@Composable
private fun ErrorNote(note: String) {
    Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** What is selected, in words, with the button that picks it; and a way out when that one cannot be found again. */
@Composable
private fun Selection(
    state: PickState,
    frame: Bounds,
    selected: UiNode?,
    spotWillDo: Boolean,
    onChoose: (ScreenElement) -> Unit,
    onSelect: (UiNode) -> Unit,
) {
    if (selected == null) {
        Text("Outlines and words show where everything was. Tap one.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val element = remember(selected, state.nodes) { ElementPicker.element(selected, state.nodes) }
    val findable = remember(selected, state.nodes) { ElementPicker.describe(selected, state.nodes) != null }
    Text(element.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(element.detail, style = MaterialTheme.typography.bodySmall)
    if (findable) {
        Button(onClick = { onChoose(element) }, modifier = Modifier.fillMaxWidth()) { Text("Use this one") }
        return
    }
    ErrorNote(PickFlow.CANNOT_RECOGNISE)
    val near = remember(selected, state.nodes) { ScreenMap.nearby(state.nodes, frame, selected) }
    if (near != null) {
        val title = remember(near, state.nodes) { ElementPicker.element(near, state.nodes).title }
        OutlinedButton(onClick = { onSelect(near) }, modifier = Modifier.fillMaxWidth()) {
            Text("Select \"$title\" next to it", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    // Last, so a named element next to it is offered first: that one keeps working when the app moves things.
    if (spotWillDo && PickFlow.spotOf(selected, state) != null) {
        OutlinedButton(onClick = { onChoose(element) }, modifier = Modifier.fillMaxWidth()) { Text("Tap this spot anyway") }
    }
}

/** The drawing itself, as large as fits in [maxWidth] by [maxHeight] pixels with the phone's own proportions. */
@Composable
private fun ScreenMapCanvas(
    nodes: List<UiNode>,
    frame: Bounds,
    selected: UiNode?,
    maxWidth: Int,
    maxHeight: Int,
    onTap: (x: Int, y: Int) -> Unit,
) {
    if (frame.width <= 0 || frame.height <= 0 || maxWidth <= 0 || maxHeight <= 0) return
    val scale = minOf(maxWidth.toFloat() / frame.width, maxHeight.toFloat() / frame.height)
    val drawn = remember(nodes, frame) { ScreenMap.drawn(nodes, frame) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val width = with(density) { (frame.width * scale).toDp() }
    val height = with(density) { (frame.height * scale).toDp() }
    Canvas(
        Modifier
            .size(width, height)
            .semantics { contentDescription = SCREEN_MAP_NAME }
            .pointerInput(nodes, frame, scale) {
                detectTapGestures { tap ->
                    onTap((tap.x / scale).roundToInt() + frame.l, (tap.y / scale).roundToInt() + frame.t)
                }
            },
    ) {
        fun topLeft(b: Bounds) = Offset((b.l - frame.l) * scale, (b.t - frame.t) * scale)
        fun sizeOf(b: Bounds) = Size(b.width * scale, b.height * scale)
        drawRect(color = colors.surfaceVariant)
        drawn.forEach { node ->
            drawRect(
                color = if (ScreenMap.meaningful(node)) colors.outline else colors.outlineVariant,
                topLeft = topLeft(node.bounds), size = sizeOf(node.bounds), style = Stroke(width = 1f),
            )
        }
        drawn.forEach { node ->
            val words = ScreenMap.label(node)
            val box = sizeOf(node.bounds)
            // too small to read: the outline says something is there, the list and the line below name it
            if (words.isEmpty() || box.width < MIN_LABEL_WIDTH.toPx() || box.height < MIN_LABEL_HEIGHT.toPx()) return@forEach
            val text = measurer.measure(
                text = words,
                style = TextStyle(color = colors.onSurfaceVariant, fontSize = 10.sp),
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
                maxLines = 1,
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = box.width.roundToInt().coerceAtLeast(1)),
            )
            val at = topLeft(node.bounds)
            drawText(text, topLeft = Offset(at.x + 1f, at.y + ((box.height - text.size.height) / 2f).coerceAtLeast(0f)))
        }
        // last, so nothing covers it
        selected?.let {
            drawRect(color = colors.primary.copy(alpha = 0.30f), topLeft = topLeft(it.bounds), size = sizeOf(it.bounds))
            drawRect(color = colors.primary, topLeft = topLeft(it.bounds), size = sizeOf(it.bounds), style = Stroke(width = 4f))
        }
    }
}

private val MIN_LABEL_WIDTH = 20.dp
private val MIN_LABEL_HEIGHT = 9.dp
