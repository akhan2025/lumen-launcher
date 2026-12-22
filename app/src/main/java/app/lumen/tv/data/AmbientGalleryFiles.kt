package app.lumen.tv.data

import android.content.Context
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.lumen.tv.domain.AmbientCreditMaxBytes
import app.lumen.tv.domain.WallpaperChoice
import app.lumen.tv.domain.ambientCredit
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class AmbientPhoto(val choice: WallpaperChoice, val image: ImageBitmap, val credit: String?)

/** Separate from the graded Home backdrop: present the original JPEG in a fitted frame. */
internal object AmbientGalleryFiles {
    // Keep all scrubbing and dialog re-entry requests serialized, even if a
    // native decode cannot cancel immediately. Do not retain a photo cache.
    private val decoder = Mutex()
    private const val MAX_JPEG_BYTES = 3 * 1024 * 1024
    private const val MAX_SOURCE_PIXELS = 24_000_000L

    suspend fun installed(context: Context): List<WallpaperChoice> = withContext(Dispatchers.IO) {
        WallpaperFiles.available(context).filterNot { it == WallpaperChoice.Gradient }
    }

    suspend fun load(context: Context, choice: WallpaperChoice): AmbientPhoto? =
        decoder.withLock {
            withContext(Dispatchers.IO) {
                val file = WallpaperFiles.source(context, choice) ?: return@withContext null
                if (file.length() !in 1L until MAX_JPEG_BYTES.toLong()) return@withContext null
                val bitmap = try {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { imageDecoder, info, _ ->
                        val width = info.size.width
                        val height = info.size.height
                        require(info.mimeType == "image/jpeg" && width > 0 && height > 0 &&
                            width.toLong() * height <= MAX_SOURCE_PIXELS)
                        // Limit the ungraded image to 1080p, 8-bit sRGB. The
                        // exact pixel aspect ratio survives via ContentScale.Fit.
                        val scale = minOf(1.0, 1920.0 / width, 1080.0 / height)
                        imageDecoder.setTargetSize((width * scale).roundToInt().coerceAtLeast(1),
                            (height * scale).roundToInt().coerceAtLeast(1))
                        imageDecoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        imageDecoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                    }
                } catch (_: IOException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                } catch (_: SecurityException) {
                    null
                } ?: return@withContext null
                // If a newer key event cancelled this request, dispose of its
                // unpublished allocation instead of waiting for GC.
                try {
                    val attribution = credit(context, choice)
                    currentCoroutineContext().ensureActive()
                    AmbientPhoto(choice, bitmap.asImageBitmap(), attribution)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    bitmap.recycle()
                    throw cancelled
                }
            }
        }

    private fun credit(context: Context, choice: WallpaperChoice): String? {
        return try {
            val root = context.getExternalFilesDir(null)?.canonicalFile ?: return null
            val file = File(root, "wallpapers/${choice.id}.credit.txt").canonicalFile
            if (!file.path.startsWith(root.path + File.separator) || !file.isFile ||
                file.length() !in 1L..AmbientCreditMaxBytes.toLong()) return null
            val bytes = ByteArray(AmbientCreditMaxBytes + 1)
            val size = file.inputStream().use { input ->
                var n = 0
                while (n < bytes.size) {
                    val read = input.read(bytes, n, bytes.size - n)
                    if (read <= 0) break
                    n += read
                }
                n
            }
            if (size > AmbientCreditMaxBytes) return null
            val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, 0, size)).toString()
            ambientCredit(text)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }
}
