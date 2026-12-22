package app.lumen.tv.domain

data class HomeUiState(
    val apps: List<AppTile> = emptyList(),
    val programs: List<WatchNextItem> = emptyList(),
    val inputs: List<HdmiInput> = emptyList(),
    val hiddenApps: List<AppTile> = emptyList(),
    val usageGranted: Boolean = false,
    val loaded: Boolean = false,
    val prefs: LaunchPreferences = LaunchPreferences(emptyList(), emptySet()),
)

sealed class FocusTarget {
    data class App(val id: String) : FocusTarget()
    data class Program(val id: Long) : FocusTarget()
    data class ExploreApp(val id: String) : FocusTarget()
    data class CollectionApp(val collectionId: String, val appId: String) : FocusTarget()
    data class CollectionOpen(val collectionId: String) : FocusTarget()
    data class Input(val id: String) : FocusTarget()
    object QuickWallpaper : FocusTarget()
    object QuickAmbient : FocusTarget()
    object ScenePicker : FocusTarget()
    data class Scene(val choice: WallpaperChoice) : FocusTarget()
    object Hdmi : FocusTarget()
    object Settings : FocusTarget()
    object Featured : FocusTarget()
    object FeaturedDetails : FocusTarget()
    object EssentialHome : FocusTarget()
    object EssentialApps : FocusTarget()
    object EssentialWatchNext : FocusTarget()
    object EssentialPersonalize : FocusTarget()
    object AllApps : FocusTarget()
}

sealed class ShelfContent {
    data class App(val tile: AppTile) : ShelfContent()
    data class Program(val item: WatchNextItem) : ShelfContent()
    object Empty : ShelfContent()
}

/** Retain in-flight and decoded art across playback metadata refreshes. */
fun ShelfContent.artworkKey(): Any = when (this) {
    is ShelfContent.App -> tile.component
    is ShelfContent.Program -> item.artworkKey()
    ShelfContent.Empty -> ShelfContent.Empty
}

fun initialHomeFocus(state: HomeUiState): FocusTarget =
    if (state.prefs.homePreset == HomePreset.Cinema && featuredProgram(state) != null) FocusTarget.Featured
    else favoriteApps(state).firstOrNull()?.let { FocusTarget.App(it.id) } ?: FocusTarget.AllApps

private val featuredOrder = compareBy<WatchNextItem> { it.lastEngagementMs }.thenByDescending { it.id }

/** The real provider's latest continue-watching item, using its existing tie-break ordering. */
fun featuredProgram(state: HomeUiState): WatchNextItem? = state.programs.maxWithOrNull(featuredOrder)

fun selectShelf(state: HomeUiState, focused: FocusTarget): ShelfContent {
    val preview = (focused as? FocusTarget.Program)?.let { target ->
        state.programs.firstOrNull { it.id == target.id }
    }
    val program = preview ?: featuredProgram(state)
    if (program != null) return ShelfContent.Program(program)

    return when (focused) {
        is FocusTarget.App -> state.apps.firstOrNull { it.id == focused.id }
            ?.let { ShelfContent.App(it) } ?: firstAppShelf(state)
        else -> firstAppShelf(state)
    }
}

private fun firstAppShelf(state: HomeUiState): ShelfContent =
    state.apps.firstOrNull()?.let { ShelfContent.App(it) } ?: ShelfContent.Empty

data class ShelfArtwork<out T>(val shelf: ShelfContent, val value: T) {
    fun forShelf(current: ShelfContent): T? = value.takeIf { current.artworkKey() == shelf.artworkKey() }
}
