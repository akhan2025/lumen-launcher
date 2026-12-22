package app.lumen.tv.data

import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class WallpaperThumbnailKey(
    val path: String,
    val modifiedMillis: Long,
    val bytes: Long,
)

/**
 * Scene cards and the wallpaper picker share one small cache and decoder.
 * Serialize cache misses: simultaneous requests for the same thumbnail
 * reuse the published result, and rapid scrolling cannot start a burst of
 * native decodes. The caller supplies a containment-checked source resolver.
 */
internal class WallpaperThumbnailLoader<T : Any>(
    private val cached: (WallpaperThumbnailKey) -> T?,
    private val store: (WallpaperThumbnailKey, T) -> Unit,
    private val decode: suspend (File) -> T?,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val gate = Mutex()

    suspend fun load(resolveSource: () -> File?): T? = withContext(dispatcher) {
        gate.withLock {
            currentCoroutineContext().ensureActive()
            // Resolve after acquiring the gate: a file may have disappeared or
            // been replaced while this request was waiting.
            val file = resolveSource() ?: return@withLock null
            val key = identity(file) ?: return@withLock null
            cached(key)?.let { return@withLock it }
            val decoded = decode(file) ?: return@withLock null
            currentCoroutineContext().ensureActive()
            if (resolveSource()?.let(::identity) != key) return@withLock null
            store(key, decoded)
            decoded
        }
    }

    private fun identity(file: File): WallpaperThumbnailKey? = try {
        val bytes = file.length()
        if (bytes > 0L) WallpaperThumbnailKey(file.path, file.lastModified(), bytes) else null
    } catch (_: SecurityException) {
        null
    }
}
