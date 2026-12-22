package app.lumen.tv.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.roundToInt

// A single, bounded raster for the static Cinema hero. The source artwork loader
// already bounds its images to 640×360; 1280×720 retains the gradients and gives
// the fitted artwork room to breathe without allocating a full TV-sized layer.
internal data class CinemaBackdropSize(val width: Int, val height: Int)
internal data class CinemaArtBounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

internal fun cinemaBackdropSize(width: Int, height: Int): CinemaBackdropSize? {
    if (width <= 0 || height <= 0 || width == Int.MAX_VALUE || height == Int.MAX_VALUE) return null
    val scale = minOf(1.0, 1280.0 / width, 720.0 / height)
    return CinemaBackdropSize(
        (width * scale).roundToInt().coerceAtLeast(1),
        (height * scale).roundToInt().coerceAtLeast(1),
    )
}

/** Match the original 68%-wide, center-end, ContentScale.Fit image exactly. */
internal fun cinemaArtBounds(
    size: CinemaBackdropSize,
    artworkWidth: Int,
    artworkHeight: Int,
    rtl: Boolean,
): CinemaArtBounds {
    val scale = minOf(size.width * .68f / artworkWidth, size.height.toFloat() / artworkHeight)
    val width = artworkWidth * scale
    val height = artworkHeight * scale
    val left = if (rtl) 0f else size.width - width
    val top = (size.height - height) / 2f
    return CinemaArtBounds(left, top, left + width, top + height)
}

/**
 * Called off the main thread, only when the actual artwork or raster geometry
 * changes. Draw the same base, fit and contrast stops that Compose used to
 * draw as separate layers. Never mutate or recycle the shared provider art.
 * The caller keeps the ordinary layered backdrop until this raster is ready.
 */
internal fun renderCinemaBackdrop(
    artwork: Bitmap,
    size: CinemaBackdropSize,
    textWidth: Float,
    rtl: Boolean,
): Bitmap? {
    if (size.width !in 1..1280 || size.height !in 1..720) return null
    // The ordinary GPU draw path is preferable for unusual wide-gamut/HDR or
    // hardware-backed provider images; do not flatten their color/precision.
    if (artwork.isRecycled || artwork.config == Bitmap.Config.HARDWARE ||
        artwork.config == Bitmap.Config.RGBA_F16 || artwork.colorSpace?.isWideGamut == true
    ) return null
    return try {
        val result = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val w = size.width.toFloat()
        val h = size.height.toFloat()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        paint.shader = LinearGradient(0f, 0f, w, 0f,
            intArrayOf(0xFF0E161F.toInt(), 0xFF14202C.toInt(), 0xFF213446.toInt()),
            null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        val bounds = cinemaArtBounds(size, artwork.width, artwork.height, rtl)
        canvas.drawBitmap(artwork, null, RectF(bounds.left, bounds.top, bounds.right, bounds.bottom), paint)

        // Preserve contrast and the full fit of provider posters/landscapes.
        // These stops match the original horizontal and vertical Compose brushes.
        paint.shader = LinearGradient(0f, 0f, w, 0f,
            intArrayOf(0xFF0E161F.toInt(), 0xFF0E161F.toInt(), 0xDE0E161F.toInt(),
                0x5C0E161F, 0x000E161F),
            floatArrayOf(0f, textWidth - .19f, textWidth, textWidth + (1f - textWidth) * .48f, 1f),
            Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = LinearGradient(0f, 0f, 0f, h,
            intArrayOf(0x00000000, 0x00000000, 0xB00E161F.toInt()),
            floatArrayOf(0f, .61f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        result.setHasAlpha(false)
        result
    } catch (_: IllegalArgumentException) {
        // A provider may supply an unexpected format; retain the original draw path.
        null
    } catch (_: IllegalStateException) {
        null
    } catch (_: OutOfMemoryError) {
        // This buffer is optional. On a memory-constrained TV the original
        // layered draw is still functional if the bounded allocation fails.
        null
    }
}
