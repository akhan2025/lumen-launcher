package app.lumen.tv.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import android.os.Trace
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.lumen.tv.data.WallpaperFiles
import app.lumen.tv.domain.PreviousWallpaperCache
import app.lumen.tv.domain.WallpaperChoice
import app.lumen.tv.domain.WallpaperDecodeKey
import app.lumen.tv.domain.WallpaperRotation
import app.lumen.tv.domain.WallpaperIdleMillis
import app.lumen.tv.domain.wallpaperRotationAllowed
import app.lumen.tv.domain.wallpaperRotationCandidates
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Actual visible backdrop; the saved anchor is deliberately a separate preference. */
internal data class WallpaperBackdropState(
    val choice: WallpaperChoice,
    val image: ImageBitmap?,
    val dimForEssential: Boolean = false,
    val selectionRevision: Long = 0L,
    val sourceKey: WallpaperDecodeKey? = null,
)

private class AnchorTracker {
    var selection: Triple<WallpaperChoice, Long, Boolean>? = null
}

private data class WallpaperSource(val file: File, val key: WallpaperDecodeKey)

private fun wallpaperSource(context: Context, choice: WallpaperChoice, dimForEssential: Boolean): WallpaperSource? {
    val file = WallpaperFiles.source(context, choice) ?: return null
    return try {
        val bytes = file.length()
        if (bytes <= 0L) null else WallpaperSource(
            file, WallpaperDecodeKey(file.path, file.lastModified(), bytes, dimForEssential)
        )
    } catch (_: SecurityException) {
        null
    }
}

// Native decoding itself is not suspendable; serialize it across cancelled
// selection effects and preset replacements to avoid overlapping allocations.
private val wallpaperDecodeLock = Mutex()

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
    dimForEssential: Boolean = false,
): WallpaperBackdropState {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val windowInfo = LocalWindowInfo.current
    val paused by rememberUpdatedState(rotationPaused)
    val lastInteraction by rememberUpdatedState(lastInteractionAtMillis)
    var backdrop by remember(context) { mutableStateOf(WallpaperBackdropState(WallpaperChoice.Gradient, null)) }
    val anchors = remember(context) { AnchorTracker() }
    val previous = remember(context) { PreviousWallpaperCache<ImageBitmap>() }

    LaunchedEffect(context, choice, selectionRevision, dimForEssential, rotation, lifecycle, windowInfo) {
        if (choice == null) return@LaunchedEffect

        suspend fun load(candidate: WallpaperChoice): WallpaperBackdropState? {
            // File identity is checked off main even on cache hits. Removed
            // photos cannot be selected from a stale cached image.
            val source = withContext(Dispatchers.IO) {
                wallpaperSource(context, candidate, dimForEssential)
            } ?: return null
            val visible = backdrop
            val image = if (visible.sourceKey == source.key && visible.image != null) {
                visible.image
            } else {
                previous.take(source.key) ?: withContext(Dispatchers.IO) {
                    wallpaperDecodeLock.withLock {
                        currentCoroutineContext().ensureActive()
                        val decoded = decodeWallpaper(source.file, dimForEssential)
                        currentCoroutineContext().ensureActive()
                        // If a local pack was replaced during the decode,
                        // discard rather than publishing mismatched pixels.
                        decoded?.takeIf {
                            wallpaperSource(context, candidate, dimForEssential)?.key == source.key
                        }
                    }
                }
            } ?: return null
            return WallpaperBackdropState(candidate, image, dimForEssential, selectionRevision, source.key)
        }

        fun publish(next: WallpaperBackdropState) {
            if (backdrop.image !== next.image) {
                previous.replace(backdrop.sourceKey, backdrop.image)
            }
            backdrop = next
        }

        val anchor = Triple(choice, selectionRevision, dimForEssential)
        if (anchors.selection != anchor || rotation == WallpaperRotation.Off) {
            if (choice == WallpaperChoice.Gradient) {
                publish(WallpaperBackdropState(choice, null, dimForEssential, selectionRevision))
            } else {
                // Corrupt/missing files never make a previously valid photo flash away.
                // A fresh launch with no valid bitmap naturally displays the gradient.
                load(choice)?.let(::publish)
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
                val decoded = load(candidate) ?: continue
                awaitIdle()
                // A long interaction can delay publication after decoding.
                // Recheck the local pack after waiting, then the idle gate.
                val stillCurrent = withContext(Dispatchers.IO) {
                    wallpaperSource(context, candidate, dimForEssential)?.key == decoded.sourceKey
                }
                if (!stillCurrent) continue
                awaitIdle()
                publish(decoded)
                break
            }
            delay(rotation.intervalMillis)
        }
    }
    return backdrop
}

internal fun decodeWallpaper(file: File, dimForEssential: Boolean): ImageBitmap? {
    Trace.beginSection("LumenWallpaperDecodeAndGrade")
    return try {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            val scale = minOf(1.0, 1280.0 / width, 720.0 / height)
            decoder.setTargetSize((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            if (dimForEssential) {
                // A deeply dimmed RGB565 source would have visibly coarse
                // color steps. Use 8-bit sRGB output for the baked wash (at
                // most 1280×720×4 bytes), not a wide-color float bitmap.
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                decoder.setMemorySizePolicy(ImageDecoder.MEMORY_POLICY_DEFAULT)
            } else {
                decoder.setMemorySizePolicy(ImageDecoder.MEMORY_POLICY_LOW_RAM)
            }
            decoder.isMutableRequired = true
        }
        // Locally supplied photographs and paintings are opaque JPEGs. Composite their static dimming
        // gradient into the bitmap once on IO, rather than blending a full-screen
        // scrim over the wallpaper on every focus-animation frame.
        val paint = Paint(Paint.DITHER_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, bitmap.height.toFloat(),
                intArrayOf(0x65060A10, 0x20060A10, 0x85060A10.toInt(), 0xFA080C10.toInt(), 0xFF080C10.toInt()),
                floatArrayOf(0f, .25f, .52f, .82f, 1f), Shader.TileMode.CLAMP)
        }
        val canvas = Canvas(bitmap)
        canvas.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), paint)
        // Grade behind the left-aligned editorial scene name. The middle and
        // upper-right retain more of the photograph; no per-frame scrim.
        paint.shader = LinearGradient(0f, 0f, bitmap.width.toFloat(), 0f,
            intArrayOf(0x70070D16, 0x24070D16, 0x00070D16),
            floatArrayOf(0f, .48f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), paint)
        if (dimForEssential) {
            // Fuse Essential's unchanged static wash into this opaque image.
            // No additional full-screen alpha-blended layer during navigation.
            paint.shader = null
            paint.color = EssentialBackground.copy(alpha = .82f).toArgb()
            canvas.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), paint)
        }
        bitmap.setHasAlpha(false)
        bitmap.asImageBitmap()
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SecurityException) {
        null
    } finally {
        Trace.endSection()
    }
}

/** Optional instrumentation only: first draw recording, not GPU presentation. */
internal val LocalWallpaperDrawObserver = staticCompositionLocalOf<((WallpaperChoice, Long) -> Unit)?> { null }

private class FirstWallpaperDraw { var recorded = false }

@Composable
internal fun WallpaperBackdrop(state: WallpaperBackdropState, modifier: Modifier = Modifier) {
    val image = state.image ?: return
    val observer = LocalWallpaperDrawObserver.current
    // Production has no timing callback, draw modifier or per-frame observer
    // unless a local system trace is actively capturing this wallpaper swap.
    val measuredModifier = if (observer == null && !Trace.isEnabled()) modifier else {
        val firstDraw = remember(image, state.choice, state.selectionRevision) { FirstWallpaperDraw() }
        val latestObserver by rememberUpdatedState(observer)
        modifier.drawWithContent {
            if (firstDraw.recorded) {
                drawContent()
            } else {
                Trace.beginSection("LumenWallpaperFirstDraw")
                try {
                    drawContent()
                } finally {
                    Trace.endSection()
                }
                firstDraw.recorded = true
                latestObserver?.invoke(state.choice, state.selectionRevision)
            }
        }
    }
    // The opaque bitmap already includes the contrast gradients and, where
    // applicable, the Essential wash.
    Image(image, contentDescription = null, modifier = measuredModifier, contentScale = ContentScale.Crop)
}
