package app.lumen.tv.domain

/** The visual order of independently scrollable sections. */
internal enum class HomeSection { Header, Gallery, Favorites, Featured, Programs, Scenes, Explore, Quick }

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

/** Gallery follows the visual order; empty rows have no navigation targets.
 * Artwork load and focus changes do not affect this graph. */
internal fun galleryRows(
    favorites: List<AppTile>,
    programs: List<WatchNextItem>,
    scenes: List<WallpaperChoice>,
    moreApps: List<AppTile>,
    inputs: List<HdmiInput>,
): List<HomeNavRow> = mutableListOf<HomeNavRow>().apply {
    add(HomeNavRow(HomeSection.Header, listOf(FocusTarget.Hdmi, FocusTarget.Settings)))
    add(HomeNavRow(HomeSection.Gallery, listOf(FocusTarget.ScenePicker)))
    add(HomeNavRow(HomeSection.Favorites, favorites.map { FocusTarget.App(it.id) } + FocusTarget.AllApps))
    if (programs.isNotEmpty()) add(HomeNavRow(HomeSection.Programs, programs.map { FocusTarget.Program(it.id) }))
    if (scenes.isNotEmpty()) add(HomeNavRow(HomeSection.Scenes, scenes.map { FocusTarget.Scene(it) }))
    if (moreApps.isNotEmpty()) add(HomeNavRow(HomeSection.Explore, moreApps.map { FocusTarget.ExploreApp(it.id) }))
    add(HomeNavRow(HomeSection.Quick, inputs.map { FocusTarget.Input(it.id) } + FocusTarget.QuickWallpaper))
}
