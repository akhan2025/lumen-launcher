package app.lumen.tv.ui

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import app.lumen.tv.data.AmbientGalleryFiles
import app.lumen.tv.data.AmbientPhoto
import app.lumen.tv.domain.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** Local injection for fake-clock instrumentation, not a user setting. */
internal class AmbientIdleTiming(
    val nowMillis: () -> Long,
    val awaitMillis: suspend (Long) -> Unit,
)

internal val LocalAmbientIdleTiming = staticCompositionLocalOf {
    AmbientIdleTiming(SystemClock::elapsedRealtime) { delay(it) }
}

internal class IdleAmbientReady(
    val category: AmbientCategory,
    val title: String?,
    val photos: List<AmbientEntry>,
    firstFrame: AmbientPhoto,
) {
    val start = firstFrame.choice
    // Transfer ownership once; the idle panel must not retain the initial
    // full-resolution image after later artwork replaces it.
    private var primed: AmbientPhoto? = firstFrame
    fun takeInitialPhoto(): AmbientPhoto? = primed.also { primed = null }
}

/** Snapshot membership at the actual idle entry. Verify a real drawable frame
 * before publishing a dialog, so a missing/corrupt pack leaves Home untouched.
 * Never hold more than the first decoded frame. The serial gallery decoder
 * runs off the UI thread; input and lifecycle transitions cancel the probe. */
internal suspend fun prepareIdleAmbient(
    context: Context,
    preferences: AmbientPreferences,
): IdleAmbientReady? {
    val pack = AmbientGalleryFiles.installed(context)
    // #34 integration seam: resolve the local schedule here, once per entry,
    // falling back to the saved category then All. Never mutate preferences.
    val preferred = ambientPhotos(pack, preferences.category)
    val category = if (preferred.isEmpty()) AmbientCategory.All else preferences.category
    val photos = preferred.ifEmpty { ambientPhotos(pack, AmbientCategory.All) }
    val title: String? = null
    val probe = IdleArtworkProbe(photos, preferences.order)
    while (true) {
        currentCoroutineContext().ensureActive()
        val candidate = probe.next() ?: return null
        val frame = AmbientGalleryFiles.load(context, candidate)
        if (frame != null) return IdleAmbientReady(category, title, probe.remainingPhotos, frame)
        probe.unavailable(candidate)
    }
}

@Composable
internal fun IdleAmbientExperience(ready: IdleAmbientReady, preferences: AmbientPreferences, onClose: () -> Unit) {
    AmbientGalleryPanel(
        start = ready.start, photos = ready.photos, category = ready.category,
        order = preferences.order, interval = preferences.interval, framing = preferences.framing,
        caption = preferences.caption, exitLabel = "Back to Home", exhibitionTitle = ready.title,
        idleMode = true, initialPhoto = ready::takeInitialPhoto, onClose = onClose,
    )
}
