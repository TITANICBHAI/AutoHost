package app.autohost.ui2.macro

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * S10-04: how a picture step gets its picture. The person takes a screenshot with the phone's own buttons, chooses it here and
 * drags a box round the button; only that box is kept, inside the macro. The screenshot itself is neither copied nor kept.
 * [screen] is the size of this phone's screen, to say when a screenshot is from somewhere else.
 */
@Composable
fun PicturePicker(image: String, screen: Pair<Int, Int>, onPicked: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    var note by remember { mutableStateOf("") }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val opened = withContext(Dispatchers.IO) { readPicture(context.contentResolver, uri) }
                shot = opened
                note = if (opened == null) "That file could not be opened as a picture." else ""
            }
        }
    }
    val kept = remember(image) { decoded(image) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (kept != null) {
            Text("Looking for this:", style = MaterialTheme.typography.labelMedium)
            Image(
                bitmap = kept.asImageBitmap(),
                contentDescription = "The picture this step looks for",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(72.dp),
                alignment = Alignment.CenterStart,
            )
        }
        OutlinedButton(onClick = { chooser.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text(if (kept == null) "Choose a screenshot" else "Choose another screenshot")
        }
        Text(
            "First take a screenshot of the app with the phone's own buttons, then choose it here and mark the button.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    val open = shot
    if (open != null) {
        CropDialog(
            shot = open,
            fromThisScreen = PictureCrop.isThisScreen(open.width, open.height, screen),
            onCancel = { shot = null },
            onPicked = {
                shot = null
                onPicked(it)
            },
        )
    }
}

/** The screenshot, as large as it fits, with a box dragged on it. */
@Composable
private fun CropDialog(shot: Bitmap, fromThisScreen: Boolean, onCancel: () -> Unit, onPicked: (String) -> Unit) {
    var view by remember { mutableStateOf(IntSize.Zero) }
    var from by remember { mutableStateOf<Offset?>(null) }
    var to by remember { mutableStateOf<Offset?>(null) }
    var problem by remember { mutableStateOf("") }
    val picture = remember(shot) { shot.asImageBitmap() }
    val outline = MaterialTheme.colorScheme.error
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Drag a box round the button", style = MaterialTheme.typography.titleMedium)
                if (!fromThisScreen) {
                    Text(
                        "This picture is not the size of this phone's screen, so the button may never be found. " +
                            "Use a screenshot taken on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    // the box has the picture's own shape, so a place on it is the same share of the way across both
                    Box(
                        Modifier
                            .aspectRatio(shot.width.toFloat() / shot.height)
                            .onSizeChanged { view = it }
                            .pointerInput(shot) {
                                detectDragGestures(
                                    onDragStart = {
                                        from = it
                                        to = it
                                        problem = ""
                                    },
                                ) { change, _ ->
                                    change.consume()
                                    to = change.position
                                }
                            },
                    ) {
                        Image(
                            bitmap = picture,
                            contentDescription = "Your screenshot",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Canvas(Modifier.fillMaxSize()) {
                            val a = from
                            val b = to
                            if (a != null && b != null) {
                                drawRect(
                                    color = outline,
                                    topLeft = Offset(minOf(a.x, b.x), minOf(a.y, b.y)),
                                    size = Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y)),
                                    style = Stroke(width = 3.dp.toPx()),
                                )
                            }
                        }
                    }
                }
                if (problem.isNotEmpty()) {
                    Text(problem, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = from != null,
                        onClick = {
                            val a = from ?: return@Button
                            val b = to ?: return@Button
                            val area = PictureCrop.area(
                                a.x, a.y, b.x, b.y, view.width.toFloat(), view.height.toFloat(), shot.width, shot.height,
                            ) ?: return@Button
                            val cut = cut(shot, area)
                            if (cut.problem != null) problem = cut.problem else onPicked(cut.image)
                        },
                    ) { Text("Use this") }
                    TextButton(onClick = onCancel) { Text("Cancel") }
                }
            }
        }
    }
}

private class Cut(val image: String = "", val problem: String? = null)

/** The marked part of [shot] as a PNG in base64, or why it cannot be used. */
private fun cut(shot: Bitmap, area: PictureCrop.Area): Cut {
    if (area.width <= 0 || area.height <= 0) return Cut(problem = "Mark a bigger area: drag right round the button.")
    val pixels = IntArray(area.width * area.height)
    shot.getPixels(pixels, 0, area.width, area.left, area.top, area.width, area.height)
    PictureCrop.problem(area.width, area.height, pixels)?.let { return Cut(problem = it) }
    val png = ByteArrayOutputStream()
    Bitmap.createBitmap(pixels, area.width, area.height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, png)
    val text = Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP)
    if (text.length > MAX_PICTURE_CHARS) return Cut(problem = "That area is too big. Mark just the button.")
    return Cut(image = text)
}

private fun readPicture(resolver: ContentResolver, uri: Uri): Bitmap? = runCatching {
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
}.getOrNull()

private fun decoded(image: String): Bitmap? {
    if (image.isBlank()) return null
    return runCatching {
        val bytes = Base64.decode(image, Base64.NO_WRAP)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()
}

private const val MAX_PICTURE_CHARS = app.autohost.capabilities.vision.VisionPolicy.MAX_NEEDLE_BYTES
