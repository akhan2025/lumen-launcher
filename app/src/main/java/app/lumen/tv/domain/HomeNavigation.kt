package app.lumen.tv.domain

/** The visual order of independently scrollable sections. */
internal enum class HomeSection { Header, Favorites, Featured, Programs, Explore, Quick }

internal data class HomeNavRow(val section: HomeSection, val targets: List<FocusTarget>)

internal enum class HomeDirection { Left, Right, Up, Down }

/** The D-pad graph is independent of clipping, scrolling and lazy composition. */
internal fun homeNavigationTarget(
    current: FocusTarget,
    direction: HomeDirection,
    rows: List<HomeNavRow>,
    lastFocus: Map<HomeSection, FocusTarget>,
): FocusTarget? {
    val rowIndex = rows.indexOfFirst { current in it.targets }
    if (rowIndex == -1) return null
    val row = rows[rowIndex]
    if (direction == HomeDirection.Left || direction == HomeDirection.Right) {
        val index = row.targets.indexOf(current) + if (direction == HomeDirection.Right) 1 else -1
        return row.targets.getOrNull(index)
    }
    val step = if (direction == HomeDirection.Down) 1 else -1
    var next = rowIndex + step
    while (next in rows.indices) {
        val candidate = rows[next]
        if (candidate.targets.isNotEmpty()) {
            // The header defaults to Settings when no prior target is available.
            return lastFocus[candidate.section]?.takeIf { it in candidate.targets }
                ?: (FocusTarget.Settings.takeIf { candidate.section == HomeSection.Header && it in candidate.targets })
                ?: candidate.targets.first()
        }
        next += step
    }
    return null
}
