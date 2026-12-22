package app.lumen.tv.domain

/** A gallery session is intentionally independent of the Home wallpaper preference. */
internal data class AmbientGallerySession private constructor(
    val photos: List<WallpaperChoice>,
    val current: WallpaperChoice,
    val playing: Boolean = false,
    private val direction: Int = 1,
) {
    fun step(forward: Boolean): AmbientGallerySession {
        if (photos.size <= 1) return this
        val delta = if (forward) 1 else -1
        val index = (photos.indexOf(current) + delta + photos.size) % photos.size
        return copy(current = photos[index], direction = delta)
    }

    fun togglePlay(): AmbientGallerySession =
        copy(playing = photos.size > 1 && !playing)

    fun pause(): AmbientGallerySession = if (playing) copy(playing = false) else this

    /** Ignore delayed failures for obsolete requests; skip a bad photo once per session. */
    fun unavailable(choice: WallpaperChoice): AmbientGallerySession {
        if (choice != current || choice == WallpaperChoice.Gradient) return this
        val index = photos.indexOf(current)
        val remaining = photos.filterNot { it == choice }
        if (remaining.isEmpty()) return create(emptyList(), WallpaperChoice.Gradient)
        val next = if (direction > 0) index % remaining.size
            else (index - 1 + remaining.size) % remaining.size
        return copy(photos = remaining, current = remaining[next], playing = playing && remaining.size > 1)
    }

    companion object {
        fun create(installed: List<WallpaperChoice>, start: WallpaperChoice): AmbientGallerySession {
            val photos = installed.filterNot { it == WallpaperChoice.Gradient }.distinct()
            return AmbientGallerySession(photos, start.takeIf { it in photos }
                ?: photos.firstOrNull() ?: WallpaperChoice.Gradient)
        }
    }
}

internal const val AmbientCreditMaxBytes = 1024

/** The sidecar is display-only text; reject control characters and long captions. */
internal fun ambientCredit(text: String): String? {
    val credit = text.trim()
    if (credit.isEmpty() || credit.length > 160 || credit.codePoints().anyMatch {
            Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt()
        }) {
        return null
    }
    return credit
}
