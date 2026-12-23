package app.lumen.tv.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.lumen.tv.domain.*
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

internal data class AmbientPhoto(val choice: AmbientEntry, val image: ImageBitmap, val credit: String?)

/** Retained only within the open library, never a full-photo cache. A custom
 * preview can be reused only after matching its complete manifest entry AND
 * re-verifying the exact source bytes. Legacy wallpaper previews are not
 * reused across scans because they lack manifest digests. */
internal class AmbientPreview internal constructor(
    val entry: AmbientEntry,
    val image: ImageBitmap,
    val sourceIsThumbnail: Boolean,
)

/** Separate from the graded Home backdrop: present the original JPEG in a fitted frame. */
internal object AmbientGalleryFiles {
    // Keep all scrubbing and dialog re-entry requests serialized, even if a
    // native decode cannot cancel immediately. Do not retain a photo cache.
    private val decoder = Mutex()
    suspend fun installed(context: Context): List<AmbientEntry> = withContext(Dispatchers.IO) {
        val legacy = ambientTrace("lumen.ambient.legacyHeaders") {
            WallpaperFiles.available(context).filterNot { it == WallpaperChoice.Gradient }
        }
        val custom = context.getExternalFilesDir(null)?.let { AmbientCatalogFiles.installed(it) }.orEmpty()
        legacy + custom
    }

    suspend fun load(context: Context, choice: AmbientEntry): AmbientPhoto? =
        decoder.withLock {
            withContext(Dispatchers.IO) {
                val bytes = ambientTrace("lumen.ambient.verifyPhoto") { photoBytes(context, choice) }
                    ?: return@withContext null
                val bitmap = ambientTrace("lumen.ambient.decodePhoto") {
                    decode(bytes, preview = false, sourceIsPreview = false)
                }
                    ?: return@withContext null
                // Dispose of an unpublished allocation if a newer request cancels it.
                try {
                    val attribution = when (choice) {
                        is AmbientCatalogEntry -> choice.credit
                        is WallpaperChoice -> credit(context, choice)
                    }
                    currentCoroutineContext().ensureActive()
                    AmbientPhoto(choice, bitmap.asImageBitmap(), attribution)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    bitmap.recycle()
                    throw cancelled
                }
            }
        }

    /** Load only on demand (e.g. representative cards), never a full thumbnail
     * cache. Re-read and validate both the original and any preview bytes,
     * even when reusing a previously decoded bitmap. */
    suspend fun thumbnail(context: Context, entry: AmbientEntry): ImageBitmap? =
        representative(context, entry)?.image

    suspend fun representative(
        context: Context,
        entry: AmbientEntry,
        previous: AmbientPreview? = null,
    ): AmbientPreview? = decoder.withLock {
        withContext(Dispatchers.IO) {
            val same = previous?.takeIf { entry is AmbientCatalogEntry && it.entry == entry }
            val original = ambientTrace("lumen.ambient.verifyPreviewOriginal") { photoBytes(context, entry) }
                ?: return@withContext null
            if (same == null) {
                // The previous verified bytes for a matching custom entry already
                // passed this header check. Hash equality, not filesystem time or
                // size alone, is the prerequisite for skipping it.
                val validHeader = ambientTrace("lumen.ambient.previewOriginalHeader") {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    try {
                        BitmapFactory.decodeByteArray(original, 0, original.size, bounds)
                        bounds.outMimeType == "image/jpeg" &&
                            AmbientCatalogFiles.validDimensions(bounds.outWidth, bounds.outHeight, false)
                    } catch (_: RuntimeException) { false }
                }
                if (!validHeader) return@withContext null
            }
            val preview = ambientTrace("lumen.ambient.verifyThumbnail") {
                when (entry) {
                    is AmbientCatalogEntry -> context.getExternalFilesDir(null)?.let {
                        AmbientCatalogFiles.verifiedThumbnail(it, entry)
                    }
                    is WallpaperChoice -> WallpaperFiles.source(context, entry, thumbnail = true)?.let {
                        AmbientCatalogFiles.readBounded(it, AmbientThumbnailMaxBytes - 1)
                    }
                }
            }
            if (preview != null) {
                if (same?.sourceIsThumbnail == true) {
                    currentCoroutineContext().ensureActive()
                    return@withContext same
                }
                val thumbnail = ambientTrace("lumen.ambient.decodeThumbnail") {
                    decode(preview, preview = true, sourceIsPreview = true)
                }
                if (thumbnail != null) return@withContext publishPreview(entry, thumbnail, true)
            }
            // Missing/bad thumbnail: fall back only to the verified original;
            // never reuse the previous thumbnail's pixels after a replacement.
            if (same != null && !same.sourceIsThumbnail) {
                currentCoroutineContext().ensureActive()
                return@withContext same
            }
            val bitmap = ambientTrace("lumen.ambient.decodePreviewOriginal") {
                decode(original, preview = true, sourceIsPreview = false)
            } ?: return@withContext null
            publishPreview(entry, bitmap, false)
        }
    }

    private suspend fun publishPreview(entry: AmbientEntry, bitmap: Bitmap, sourceIsThumbnail: Boolean): AmbientPreview {
        try {
            currentCoroutineContext().ensureActive()
            return AmbientPreview(entry, bitmap.asImageBitmap(), sourceIsThumbnail)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            bitmap.recycle()
            throw cancelled
        }
    }

    private fun photoBytes(context: Context, entry: AmbientEntry): ByteArray? = when (entry) {
        is WallpaperChoice -> WallpaperFiles.source(context, entry)?.let {
            AmbientCatalogFiles.readBounded(it, AmbientJpegMaxBytes - 1)
        }
        is AmbientCatalogEntry -> context.getExternalFilesDir(null)?.let {
            AmbientCatalogFiles.verifiedPhoto(it, entry)
        }
    }

    private fun decode(bytes: ByteArray, preview: Boolean, sourceIsPreview: Boolean): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { imageDecoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            require(info.mimeType == "image/jpeg" &&
                AmbientCatalogFiles.validDimensions(width, height, sourceIsPreview))
            // Fit within the destination dimensions, keeping portrait and
            // landscape artwork intact. Both paths use 8-bit sRGB.
            val targetWidth = if (preview) 320.0 else 1920.0
            val targetHeight = if (preview) 180.0 else 1080.0
            val scale = minOf(1.0, targetWidth / width, targetHeight / height)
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
