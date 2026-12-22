package app.lumen.tv.domain

/** A replaced local file or a different visual grade must be decoded again. */
internal data class WallpaperDecodeKey(
    val path: String,
    val modifiedMillis: Long,
    val bytes: Long,
    val dimForEssential: Boolean,
)

/**
 * The UI owns the visible bitmap; retain at most one previous decode, scoped
 * to that home lifetime. A cache miss releases it before allocating a new
 * decode. This avoids a growing library-wide cache, but lets back-and-forth
 * scene selections reuse already graded pixels.
 *
 * All access is confined to the wallpaper effect's main coroutine.
 */
internal class PreviousWallpaperCache<T : Any> {
    private var previous: Pair<WallpaperDecodeKey, T>? = null

    fun take(key: WallpaperDecodeKey): T? {
        val entry = previous
        previous = null
        return entry?.takeIf { it.first == key }?.second
    }

    fun replace(key: WallpaperDecodeKey?, value: T?) {
        previous = if (key != null && value != null) key to value else null
    }
}
