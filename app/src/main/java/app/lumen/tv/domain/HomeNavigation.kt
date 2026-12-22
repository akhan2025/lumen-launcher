package app.lumen.tv.domain

/** The visual order of the scrollable body. Header and Sidebar never scroll. */
internal sealed interface HomeSection {
    object Header : HomeSection
    object Sidebar : HomeSection
    object Gallery : HomeSection
    object Favorites : HomeSection
    object Featured : HomeSection
    object Programs : HomeSection
    object Scenes : HomeSection
    object Explore : HomeSection
    object Quick : HomeSection
    data class Collection(val id: String) : HomeSection
}

internal data class HomeNavRow(val section: HomeSection, val targets: List<FocusTarget>)

internal enum class HomeDirection { Left, Right, Up, Down }

private fun HomeNavRow.preferred(history: Map<HomeSection, FocusTarget>): FocusTarget? =
    history[section]?.takeIf { it in targets }
        ?: FocusTarget.Settings.takeIf { section == HomeSection.Header && it in targets }
        ?: targets.firstOrNull()

/** The D-pad graph is independent of clipping, scrolling and lazy composition.
 * Essential's vertical sidebar is a separate fixed lane, not a body row. */
internal fun homeNavigationTarget(
    current: FocusTarget,
    direction: HomeDirection,
    rows: List<HomeNavRow>,
    lastFocus: Map<HomeSection, FocusTarget>,
): FocusTarget? {
    val rowIndex = rows.indexOfFirst { current in it.targets }
    if (rowIndex == -1) return null
    val row = rows[rowIndex]
    val sidebar = rows.firstOrNull { it.section == HomeSection.Sidebar }
    fun preferred(section: HomeSection) = rows.firstOrNull { it.section == section }?.preferred(lastFocus)
    fun favorite() = preferred(HomeSection.Favorites)

    if (row.section == HomeSection.Sidebar) {
        val index = row.targets.indexOf(current)
        return when (direction) {
            HomeDirection.Up -> row.targets.getOrNull(index - 1) ?: preferred(HomeSection.Header)
            HomeDirection.Down -> row.targets.getOrNull(index + 1)
            HomeDirection.Left -> null
            HomeDirection.Right -> when (current) {
                FocusTarget.EssentialApps -> preferred(HomeSection.Explore) ?: favorite()
                FocusTarget.EssentialWatchNext -> preferred(HomeSection.Programs) ?: favorite()
                FocusTarget.EssentialPersonalize -> preferred(HomeSection.Quick) ?: favorite()
                else -> favorite()
            }
        }
    }
    if (direction == HomeDirection.Left || direction == HomeDirection.Right) {
        val index = row.targets.indexOf(current) + if (direction == HomeDirection.Right) 1 else -1
        row.targets.getOrNull(index)?.let { return it }
        if (direction == HomeDirection.Left && index < 0 && sidebar != null) {
            val target = when (row.section) {
                HomeSection.Programs -> FocusTarget.EssentialWatchNext
                HomeSection.Explore, is HomeSection.Collection -> FocusTarget.EssentialApps
                HomeSection.Scenes, HomeSection.Quick -> FocusTarget.EssentialPersonalize
                else -> FocusTarget.EssentialHome
            }
            return target.takeIf { it in sidebar.targets }
        }
        return null
    }
    val step = if (direction == HomeDirection.Down) 1 else -1
    var next = rowIndex + step
    while (next in rows.indices) {
        val candidate = rows[next]
        if (candidate.section != HomeSection.Sidebar) {
            candidate.preferred(lastFocus)?.let { return it }
        }
        next += step
    }
    return null
}

/** The same graph drives both visual order and remote navigation. No fake
 * placeholder targets are introduced when content is missing. */
internal fun homeRows(
    preset: HomePreset,
    favorites: List<AppTile>,
    programs: List<WatchNextItem>,
    scenes: List<WallpaperChoice>,
    moreApps: List<AppTile>,
    inputs: List<HdmiInput>,
    collectionShelves: List<HomeCollectionShelf> = emptyList(),
): List<HomeNavRow> {
    val header = HomeNavRow(HomeSection.Header, listOf(FocusTarget.Hdmi, FocusTarget.Settings))
    val sidebar = HomeNavRow(HomeSection.Sidebar, listOf(FocusTarget.EssentialHome,
        FocusTarget.EssentialApps, FocusTarget.EssentialWatchNext, FocusTarget.EssentialPersonalize))
    val gallery = HomeNavRow(HomeSection.Gallery, listOf(FocusTarget.ScenePicker))
    val featured = HomeNavRow(HomeSection.Featured, listOf(FocusTarget.Featured, FocusTarget.FeaturedDetails))
    val apps = HomeNavRow(HomeSection.Favorites, favorites.map { FocusTarget.App(it.id) } + FocusTarget.AllApps)
    val watching = HomeNavRow(HomeSection.Programs, programs.map { FocusTarget.Program(it.id) })
    return mutableListOf<HomeNavRow>().apply {
        add(header)
        when (preset) {
            HomePreset.Gallery -> { add(gallery); add(apps); if (programs.isNotEmpty()) add(watching) }
            HomePreset.Cinema -> {
                if (programs.isNotEmpty()) { add(featured); add(watching); add(apps) }
                else { add(gallery); add(apps) }
            }
            HomePreset.Essential -> { add(sidebar); add(apps); if (programs.isNotEmpty()) add(watching) }
        }
        for (shelf in collectionShelves) {
            if (shelf.apps.isNotEmpty()) {
                add(HomeNavRow(HomeSection.Collection(shelf.id),
                    shelf.apps.map { FocusTarget.CollectionApp(shelf.id, it.id) } + FocusTarget.CollectionOpen(shelf.id)))
            }
        }
        if (scenes.isNotEmpty()) add(HomeNavRow(HomeSection.Scenes, scenes.map { FocusTarget.Scene(it) }))
        if (moreApps.isNotEmpty()) add(HomeNavRow(HomeSection.Explore, moreApps.map { FocusTarget.ExploreApp(it.id) }))
        add(HomeNavRow(HomeSection.Quick, inputs.map { FocusTarget.Input(it.id) } +
            listOf(FocusTarget.QuickWallpaper, FocusTarget.QuickAmbient)))
    }
}

internal fun galleryRows(
    favorites: List<AppTile>,
    programs: List<WatchNextItem>,
    scenes: List<WallpaperChoice>,
    moreApps: List<AppTile>,
    inputs: List<HdmiInput>,
): List<HomeNavRow> = homeRows(HomePreset.Gallery, favorites, programs, scenes, moreApps, inputs)
