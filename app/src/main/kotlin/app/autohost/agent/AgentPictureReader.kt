package app.autohost.agent

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import app.autohost.core.llm.ChatImage
import app.autohost.runtime.agent.ToolPipeline
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * INT-V3 (ADR-106): turns the file the phone's screenshot capture wrote into the picture the model is sent.
 *
 * It touches only a capture file straight inside [captureFolder] ([PictureRules.isCaptureFile]); any other path gives null and
 * nothing is read or deleted. For a capture file it ALWAYS deletes the file when it is done, whether the picture could be made
 * or not, so no picture of the person's screen is left on the phone. The picture is shrunk to a long side of at most
 * [PictureRules.MAX_LONG_SIDE] pixels and written as JPEG; null also means the picture could not be decoded or is still too
 * big to send. It never logs, stores or returns the file's path or contents anywhere but in the one [ChatImage] it returns.
 */
class AgentPictureReader(
    private val captureFolder: File,
    private val io: CoroutineDispatcher,
) : ToolPipeline.PictureReader {

    override suspend fun take(path: String): ChatImage? = withContext(io) {
        if (!PictureRules.isCaptureFile(captureFolder, path)) return@withContext null
        val file = File(path)
        val image: ChatImage? = try {
            shrink(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        } finally {
            file.delete()
        }
        image
    }

    private fun shrink(file: File): ChatImage? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply { inSampleSize = PictureRules.sampleSize(bounds.outWidth, bounds.outHeight) }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null
        try {
            val size = PictureRules.target(decoded.width, decoded.height) ?: return null
            val scaled =
                if (size.first == decoded.width && size.second == decoded.height) decoded
                else Bitmap.createScaledBitmap(decoded, size.first, size.second, true)
            try {
                for (quality in PictureRules.JPEG_QUALITIES) {
                    val out = ByteArrayOutputStream()
                    if (!scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)) return null
                    val text = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    if (PictureRules.fits(text.length)) return ChatImage("image/jpeg", text)
                }
                return null
            } finally {
                if (scaled !== decoded) scaled.recycle()
            }
        } finally {
            decoded.recycle()
        }
    }
}
