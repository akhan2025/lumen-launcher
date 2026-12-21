package app.lumen.tv.ui

internal data class HomeLayout(
    val margin: Float,
    val gap: Float,
    val appWidth: Float,
    val videoWidth: Float,
    val sectionGap: Float,
    val top: Float,
    val headerHeight: Float,
    val sceneHeight: Float,
)

// The wallpaper is the editorial hero. Fit the full Favorites deck and keep
// the next heading visible, while leaving lower content to D-pad scrolling.
internal fun homeLayout(width: Float, height: Float, hasPrograms: Boolean = true): HomeLayout {
    val margin = (width * .05f).coerceAtMost(96f)
    val gap = (width * .014f).coerceIn(8f, 20f)
    val appWidth = (width - margin * 2 - gap * 5) / 6
    val videoWidth = minOf((width - margin * 2 - gap * 3) / 4, height * .37f)
    val top = (height * .018f).coerceIn(6f, 18f)
    val sectionGap = (height * .029f).coerceIn(9f, 26f)
    val headerHeight = (height * .105f).coerceIn(48f, 76f)
    val appRail = 38f + appWidth * 9f / 16f
    val nextHeading = if (hasPrograms) 24f + sectionGap else 0f
    val room = height - top - headerHeight - appRail - sectionGap / 2 - nextHeading
    val sceneHeight = minOf(height * (if (hasPrograms) .35f else .42f), room)
        .coerceIn(90f, 380f)
    return HomeLayout(margin, gap, appWidth, videoWidth, sectionGap, top, headerHeight, sceneHeight)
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
