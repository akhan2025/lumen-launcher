package app.lumen.tv.domain

/** Rotation is always limited to installed photos: skip Gradient, the current photo, and duplicates. */
internal fun wallpaperRotationCandidates(
    current: WallpaperChoice,
    installed: List<WallpaperChoice>,
): List<WallpaperChoice> {
    val photos = installed.filter { it != WallpaperChoice.Gradient }.distinct()
    val index = photos.indexOf(current)
    return if (index < 0) photos else photos.drop(index + 1) + photos.take(index)
}

internal const val WallpaperIdleMillis = 10_000L

/** All timestamps come from one monotonic elapsed-realtime clock. */
internal fun wallpaperRotationAllowed(
    now: Long,
    lastInteraction: Long,
    foreground: Boolean,
    paused: Boolean,
): Boolean = foreground && !paused && now >= lastInteraction && now - lastInteraction >= WallpaperIdleMillis
