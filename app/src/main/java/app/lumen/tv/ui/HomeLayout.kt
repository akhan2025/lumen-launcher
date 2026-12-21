package app.lumen.tv.ui

internal data class HomeLayout(
    val margin: Float,
    val gap: Float,
    val appWidth: Float,
    val videoWidth: Float,
    val sectionGap: Float,
    val top: Float,
    val shelfHeight: Float,
)

// Gallery layout: the first screen prioritizes the launch deck and large image.
// Up Next previews the next section rather than forcing every rail into one
// crowded viewport; minimum-distance row reveal is unchanged.
internal fun homeLayout(width: Float, height: Float, hasPrograms: Boolean = true): HomeLayout {
    val margin = (width * .065f).coerceAtMost(96f)
    val gap = (width * .014f).coerceIn(8f, 20f)
    val appWidth = (width - margin * 2 - gap * 5) / 6
    val videoWidth = minOf((width - margin * 2 - gap * 3) / 4, height * .37f)
    val top = (height * .018f).coerceIn(6f, 18f)
    val sectionGap = (height * .029f).coerceIn(9f, 26f)
    // At a typical TV viewport, the media stage measures ~220dp high.
    // Fit the artwork to its slot; do not alter geometry when focus moves.
    val shelfHeight = if (hasPrograms) {
        val desired = minOf(height * .41f, (width - margin * 2) * .55f * 9f / 16f)
        // Keep all the feature visible after the launch deck, even on smaller screens.
        val room = height - top - 48f - (appWidth * 9f / 16f + 46f) - sectionGap * 1.5f - 14f
        minOf(desired, room).coerceAtLeast(84f)
    } else {
        (height * .19f).coerceIn(48f, 180f)
    }
    return HomeLayout(margin, gap, appWidth, videoWidth, sectionGap, top, shelfHeight)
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
