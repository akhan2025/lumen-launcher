package app.lumen.tv.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.lumen.tv.data.WallpaperFiles
import app.lumen.tv.domain.WallpaperChoice
import app.lumen.tv.domain.WallpaperRotation
import app.lumen.tv.domain.WallpaperIdleMillis
import app.lumen.tv.domain.wallpaperRotationAllowed
import app.lumen.tv.domain.wallpaperRotationCandidates
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Actual visible backdrop; the saved anchor is deliberately a separate preference. */
internal data class WallpaperBackdropState(val choice: WallpaperChoice, val image: ImageBitmap?)

private class AnchorTracker {
    var selection: Pair<WallpaperChoice, Long>? = null
}

// The bitmap remains stable across re-keyed effects and while the next file is
// decoded. Auto-rotation is idle-only, foreground-only, and never writes the
// saved manual choice. A single atomic bitmap swap avoids focus-time fades.
@Composable
internal fun rememberWallpaper(
    choice: WallpaperChoice?,
    rotation: WallpaperRotation = WallpaperRotation.Off,
    lastInteractionAtMillis: State<Long>? = null,
    rotationPaused: Boolean = false,
    selectionRevision: Long = 0L,
): WallpaperBackdropState {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val windowInfo = LocalWindowInfo.current
    val paused by rememberUpdatedState(rotationPaused)
    val lastInteraction by rememberUpdatedState(lastInteractionAtMillis)
    var backdrop by remember(context) { mutableStateOf(WallpaperBackdropState(WallpaperChoice.Gradient, null)) }
    val anchors = remember(context) { AnchorTracker() }

    LaunchedEffect(context, choice, selectionRevision, rotation, lifecycle, windowInfo) {
        if (choice == null) return@LaunchedEffect
        val anchor = choice to selectionRevision
        if (anchors.selection != anchor || rotation == WallpaperRotation.Off) {
            if (choice == WallpaperChoice.Gradient) {
                backdrop = WallpaperBackdropState(choice, null)
            } else if (backdrop.choice != choice || backdrop.image == null) {
                val decoded = withContext(Dispatchers.IO) { decodeWallpaper(context, choice) }
                // Corrupt/missing files never make a previously valid photo flash away.
                // A fresh launch with no valid bitmap naturally displays the gradient.
                if (decoded != null) backdrop = WallpaperBackdropState(choice, decoded)
            }
            anchors.selection = anchor
        }
        if (rotation == WallpaperRotation.Off || choice == WallpaperChoice.Gradient) return@LaunchedEffect

        val startedAt = SystemClock.elapsedRealtime()
        suspend fun awaitIdle() {
            // If an interval elapses while another app or a modal is visible,
            // wait a fresh idle period after returning before starting IO.
            var lastUnavailable = startedAt - WallpaperIdleMillis
            while (true) {
                val now = SystemClock.elapsedRealtime()
                val foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && windowInfo.isWindowFocused
                if (!foreground || paused) lastUnavailable = now
                val interaction = maxOf(lastUnavailable, lastInteraction?.value ?: startedAt)
                if (wallpaperRotationAllowed(now, interaction, foreground, paused)) return
                delay(1_000L)
            }
        }

        // An enabled rotation with a missing saved photo may start with the
        // first valid installed photo once Home is idle. Gradient is explicit
        // and intentionally never participates in rotation.
        if (backdrop.image != null) delay(rotation.intervalMillis)
        while (true) {
            awaitIdle()
            val current = backdrop.choice
            val candidates = withContext(Dispatchers.IO) {
                wallpaperRotationCandidates(current, WallpaperFiles.available(context))
            }
            // Decode one at a time; damaged files are skipped. Recheck the idle
            // gate between failures and after decode to avoid swapping mid-input.
            for (candidate in candidates) {
                awaitIdle()
                val decoded = withContext(Dispatchers.IO) { decodeWallpaper(context, candidate) } ?: continue
                awaitIdle()
                backdrop = WallpaperBackdropState(candidate, decoded)
                break
            }
            delay(rotation.intervalMillis)
        }
    }
    return backdrop
}

private fun decodeWallpaper(context: Context, choice: WallpaperChoice): ImageBitmap? {
    val file = WallpaperFiles.source(context, choice) ?: return null
    return try {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            val scale = minOf(1.0, 1280.0 / width, 720.0 / height)
            decoder.setTargetSize((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setMemorySizePolicy(ImageDecoder.MEMORY_POLICY_LOW_RAM)
            decoder.isMutableRequired = true
        }
        // Locally supplied photographs and paintings are opaque JPEGs. Composite their static dimming
        // gradient into the bitmap once on IO, rather than blending a full-screen
        // scrim over the wallpaper on every focus-animation frame.
        val paint = Paint(Paint.DITHER_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, bitmap.height.toFloat(),
                intArrayOf(0x73080F19, 0x57080F19, 0x76081019, 0xC905090E.toInt()),
                floatArrayOf(0f, .36f, .61f, 1f), Shader.TileMode.CLAMP)
        }
        val canvas = Canvas(bitmap)
        canvas.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), paint)
        // The open editorial text sits to the right of media art. Grade that
        // edge into cool charcoal once at decode time, keeping the photo alive
        // on the left instead of placing generic dark rectangles over it.
        paint.shader = LinearGradient(0f, 0f, bitmap.width.toFloat(), 0f,
            intArrayOf(0x00070D16, 0x00070D16, 0x32070D16, 0x84070D16.toInt()),
            floatArrayOf(0f, .40f, .68f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), paint)
        bitmap.setHasAlpha(false)
        bitmap.asImageBitmap()
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

@Composable
internal fun WallpaperBackdrop(image: ImageBitmap, modifier: Modifier = Modifier) {
    // The opaque bitmap already includes the contrast gradient.
    Image(image, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
}
