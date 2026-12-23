package app.lumen.tv.ui

import app.lumen.tv.domain.HomePreset

internal data class HomeLayout(
    val margin: Float,
    val gap: Float,
    val appWidth: Float,
    val videoWidth: Float,
    val sectionGap: Float,
    val top: Float,
    val headerHeight: Float,
    val sceneHeight: Float,
    val sidebarWidth: Float = 0f,
)

// Layout metrics are preset-specific and independent of focus/art load.
internal fun homeLayout(
    width: Float, height: Float, hasPrograms: Boolean = true,
    preset: HomePreset = HomePreset.Gallery,
): HomeLayout {
    val essential = preset == HomePreset.Essential
    val sidebarWidth = if (essential) (width * .20f).coerceIn(128f, 180f) else 0f
    val contentWidth = (width - sidebarWidth).coerceAtLeast(100f)
    val margin = (contentWidth * .05f).coerceAtMost(96f)
    val gap = (contentWidth * .014f).coerceIn(8f, 20f)
    val appColumns = if (essential) if (contentWidth < 720f) 4 else 5 else 6
    val mediaColumns = if (essential) 3 else 4
    val appWidth = ((contentWidth - margin * 2 - gap * (appColumns - 1)) / appColumns).coerceAtLeast(1f)
    val videoWidth = minOf((contentWidth - margin * 2 - gap * (mediaColumns - 1)) / mediaColumns,
        height * (if (essential) .43f else .37f)).coerceAtLeast(1f)
    val top = (height * .018f).coerceIn(6f, 18f)
    val sectionGap = (height * (if (essential) .024f else .029f)).coerceIn(9f, 26f)
    val headerHeight = (height * .105f).coerceIn(48f, 76f)
    val appRail = 38f + appWidth * 9f / 16f
    val nextHeading = if (hasPrograms) 24f + sectionGap else 0f
    val galleryRoom = height - top - headerHeight - appRail - sectionGap / 2 - nextHeading
    val sceneHeight = when {
        essential -> 0f
        preset == HomePreset.Cinema && hasPrograms ->
            minOf(height * .46f, height - top - headerHeight - sectionGap - 24f).coerceIn(100f, 490f)
        else -> minOf(height * (if (hasPrograms) .35f else .42f), galleryRoom).coerceIn(90f, 380f)
    }
    return HomeLayout(margin, gap, appWidth, videoWidth, sectionGap, top, headerHeight, sceneHeight, sidebarWidth)
}

/**
 * Minimum movement needed to show a measured target interval. Coordinates
 * are content-space pixels; a completely visible card or row never scrolls.
 * If the target itself exceeds the viewport, align its beginning.
 */
internal fun revealScrollOffset(
    current: Int,
    targetStart: Int,
    targetEnd: Int,
    viewportSize: Int,
    maxScroll: Int,
): Int {
    if (viewportSize <= 0) return current
    val desired = when {
        targetEnd - targetStart >= viewportSize -> targetStart
        targetStart < current -> targetStart
        targetEnd > current + viewportSize -> targetEnd - viewportSize
        else -> current
    }
    return desired.coerceIn(0, maxScroll.coerceAtLeast(0))
}

/**
 * A partial vertical reveal should not keep the destination focus waiting
 * for a full-page animation. Preserve eased movement, bounded to 90–140 ms
 * for any nonzero distance, independent of screen pixel density.
 */
internal fun pageRevealDurationMs(current: Int, destination: Int, viewportSize: Int): Int {
    if (current == destination) return 0
    val viewport = viewportSize.coerceAtLeast(1).toLong()
    val distance = kotlin.math.abs(destination.toLong() - current.toLong()).coerceAtMost(viewport)
    return 90 + (50L * distance / viewport).toInt()
}
