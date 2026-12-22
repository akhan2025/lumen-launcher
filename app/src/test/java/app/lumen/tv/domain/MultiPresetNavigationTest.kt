package app.lumen.tv.domain

import java.util.ArrayDeque
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercise the logical graph independently of attached/measured Compose items. */
class MultiPresetNavigationTest {
    private val apps = (1..12).map { AppTile("app$it", "App $it", "app$it/.Main") }
    private val programs = (1L..15L).map { id ->
        WatchNextItem(id, "test", "Program $id", null, null, 0L, 0L, "", id)
    }
    private val scenes = listOf(WallpaperChoice.Alpine, WallpaperChoice.Monet)
    private val moreApps = (1..3).map { AppTile("more$it", "More $it", "more$it/.Main") }
    private val inputs = listOf(HdmiInput("hdmi1", "HDMI 1"), HdmiInput("hdmi2", "HDMI 2"))
    private val firstApp = FocusTarget.App(apps.first().id)
    private val firstProgram = FocusTarget.Program(programs.first().id)
    private val firstScene = FocusTarget.Scene(scenes.first())
    private val firstMoreApp = FocusTarget.ExploreApp(moreApps.first().id)
    private val firstInput = FocusTarget.Input(inputs.first().id)

    private fun rows(
        preset: HomePreset,
        favorites: List<AppTile> = apps,
        media: List<WatchNextItem> = programs,
        photos: List<WallpaperChoice> = scenes,
        extraApps: List<AppTile> = moreApps,
        hdmi: List<HdmiInput> = inputs,
    ) = homeRows(preset, favorites, media, photos, extraApps, hdmi)

    private fun next(
        current: FocusTarget,
        direction: HomeDirection,
        graph: List<HomeNavRow>,
        history: Map<HomeSection, FocusTarget> = emptyMap(),
    ) = homeNavigationTarget(current, direction, graph, history)

    @Test fun allPresetsOrderTheirRowsAccordingToTheRenderedLayout() {
        val sharedTail = listOf(HomeSection.Scenes, HomeSection.Explore, HomeSection.Quick)
        assertEquals(listOf(HomeSection.Header, HomeSection.Gallery, HomeSection.Favorites,
            HomeSection.Programs) + sharedTail, rows(HomePreset.Gallery).map { it.section })
        assertEquals(listOf(HomeSection.Header, HomeSection.Featured, HomeSection.Programs,
            HomeSection.Favorites) + sharedTail, rows(HomePreset.Cinema).map { it.section })
        assertEquals(listOf(HomeSection.Header, HomeSection.Sidebar, HomeSection.Favorites,
            HomeSection.Programs) + sharedTail, rows(HomePreset.Essential).map { it.section })
    }

    @Test fun cinemaUsesTwoFeaturedActionsAndSkipsUnavailableProviderSections() {
        val full = rows(HomePreset.Cinema)
        val featured = full.single { it.section == HomeSection.Featured }
        assertEquals(listOf(FocusTarget.Featured, FocusTarget.FeaturedDetails), featured.targets)
        assertEquals(FocusTarget.Featured, next(FocusTarget.Settings, HomeDirection.Down, full))
        assertEquals(FocusTarget.FeaturedDetails, next(FocusTarget.Featured, HomeDirection.Right, full))
        assertNull(next(FocusTarget.FeaturedDetails, HomeDirection.Right, full))
        assertEquals(firstProgram, next(FocusTarget.FeaturedDetails, HomeDirection.Down, full))
        assertEquals(firstApp, next(firstProgram, HomeDirection.Down, full))
        assertEquals(FocusTarget.FeaturedDetails, next(firstProgram, HomeDirection.Up, full,
            mapOf(HomeSection.Featured to FocusTarget.FeaturedDetails)))

        val empty = rows(HomePreset.Cinema, favorites = emptyList(), media = emptyList(),
            photos = emptyList(), extraApps = emptyList(), hdmi = emptyList())
        assertEquals(listOf(HomeSection.Header, HomeSection.Gallery, HomeSection.Favorites,
            HomeSection.Quick), empty.map { it.section })
        assertEquals(FocusTarget.ScenePicker, next(FocusTarget.Settings, HomeDirection.Down, empty))
        assertEquals(FocusTarget.AllApps, next(FocusTarget.ScenePicker, HomeDirection.Down, empty))
        assertEquals(FocusTarget.QuickWallpaper, next(FocusTarget.AllApps, HomeDirection.Down, empty))
        assertNull(next(FocusTarget.Featured, HomeDirection.Down, empty))
    }

    @Test fun initialFocusPrefersRealMediaOnlyForCinema() {
        for (preset in HomePreset.values()) {
            val state = HomeUiState(apps = apps, programs = programs,
                prefs = LaunchPreferences(emptyList(), emptySet(), homePreset = preset))
            assertEquals(if (preset == HomePreset.Cinema) FocusTarget.Featured else firstApp,
                initialHomeFocus(state))
            assertEquals(firstApp, initialHomeFocus(state.copy(programs = emptyList())))
            assertEquals(FocusTarget.AllApps,
                initialHomeFocus(state.copy(apps = emptyList(), programs = emptyList())))
        }
    }

    @Test fun essentialSidebarHasDirectionalOrientationAndContentShortcuts() {
        val graph = rows(HomePreset.Essential)
        val sidebar = listOf(FocusTarget.EssentialHome, FocusTarget.EssentialApps,
            FocusTarget.EssentialWatchNext, FocusTarget.EssentialPersonalize)
        assertEquals(sidebar, graph.single { it.section == HomeSection.Sidebar }.targets)
        assertEquals(firstApp, next(FocusTarget.Settings, HomeDirection.Down, graph))
        assertEquals(FocusTarget.Settings, next(firstApp, HomeDirection.Up, graph))
        assertEquals(FocusTarget.Settings, next(sidebar.first(), HomeDirection.Up, graph))
        assertEquals(FocusTarget.Hdmi, next(sidebar.first(), HomeDirection.Up, graph,
            mapOf(HomeSection.Header to FocusTarget.Hdmi)))
        sidebar.zipWithNext().forEach { (above, below) ->
            assertEquals(below, next(above, HomeDirection.Down, graph))
            assertEquals(above, next(below, HomeDirection.Up, graph))
        }
        assertNull(next(sidebar.last(), HomeDirection.Down, graph))
        for (shortcut in sidebar) assertNull(next(shortcut, HomeDirection.Left, graph))

        val pairs = listOf(firstApp to FocusTarget.EssentialHome,
            firstProgram to FocusTarget.EssentialWatchNext,
            firstMoreApp to FocusTarget.EssentialApps,
            firstScene to FocusTarget.EssentialPersonalize,
            firstInput to FocusTarget.EssentialPersonalize)
        for ((target, shortcut) in pairs) {
            assertEquals(shortcut, next(target, HomeDirection.Left, graph))
        }
        assertEquals(firstApp, next(FocusTarget.EssentialHome, HomeDirection.Right, graph))
        assertEquals(firstProgram, next(FocusTarget.EssentialWatchNext, HomeDirection.Right, graph))
        assertEquals(firstMoreApp, next(FocusTarget.EssentialApps, HomeDirection.Right, graph))
        assertEquals(firstInput, next(FocusTarget.EssentialPersonalize, HomeDirection.Right, graph))
    }

    @Test fun essentialSidebarRightRestoresValidHistoryAndIgnoresStaleTargets() {
        val graph = rows(HomePreset.Essential)
        val laterApp = FocusTarget.App(apps.last().id)
        val laterProgram = FocusTarget.Program(programs.last().id)
        val laterMore = FocusTarget.ExploreApp(moreApps.last().id)
        val history = mapOf(HomeSection.Favorites to laterApp,
            HomeSection.Programs to laterProgram, HomeSection.Explore to laterMore,
            HomeSection.Quick to FocusTarget.QuickWallpaper)
        assertEquals(laterApp, next(FocusTarget.EssentialHome, HomeDirection.Right, graph, history))
        assertEquals(laterProgram, next(FocusTarget.EssentialWatchNext, HomeDirection.Right, graph, history))
        assertEquals(laterMore, next(FocusTarget.EssentialApps, HomeDirection.Right, graph, history))
        assertEquals(FocusTarget.QuickWallpaper,
            next(FocusTarget.EssentialPersonalize, HomeDirection.Right, graph, history))
        assertEquals(firstProgram, next(FocusTarget.AllApps, HomeDirection.Down, graph,
            mapOf(HomeSection.Programs to FocusTarget.Program(-1L), HomeSection.Favorites to laterApp)))
        assertEquals(firstProgram, next(laterApp, HomeDirection.Down, graph,
            mapOf(HomeSection.Programs to FocusTarget.Program(-1L))))
        assertEquals(firstApp, next(FocusTarget.EssentialHome, HomeDirection.Right, graph,
            mapOf(HomeSection.Favorites to FocusTarget.App("removed"))))

        val empty = rows(HomePreset.Essential, favorites = emptyList(), media = emptyList(),
            photos = emptyList(), extraApps = emptyList(), hdmi = emptyList())
        assertEquals(listOf(HomeSection.Header, HomeSection.Sidebar, HomeSection.Favorites,
            HomeSection.Quick), empty.map { it.section })
        for (shortcut in listOf(FocusTarget.EssentialHome, FocusTarget.EssentialApps,
            FocusTarget.EssentialWatchNext)) {
            assertEquals(FocusTarget.AllApps, next(shortcut, HomeDirection.Right, empty, history))
        }
        assertEquals(FocusTarget.QuickWallpaper,
            next(FocusTarget.EssentialPersonalize, HomeDirection.Right, empty, history))
        assertEquals(FocusTarget.EssentialHome, next(FocusTarget.AllApps, HomeDirection.Left, empty))
        assertEquals(FocusTarget.QuickWallpaper, next(FocusTarget.AllApps, HomeDirection.Down, empty))
        assertNull(next(FocusTarget.QuickWallpaper, HomeDirection.Down, empty))
    }

    @Test fun allContentAndFixedTargetsRemainReachableEvenWhenOptionalRowsDisappear() {
        // Cover every row-presence combination, including no installed apps, long rails,
        // no Watch Next, no local wallpapers, and no external inputs.
        for (preset in HomePreset.values()) {
            for (mask in 0 until 32) {
                val graph = rows(preset,
                    favorites = apps.takeIf { mask and 1 != 0 }.orEmpty(),
                    media = programs.takeIf { mask and 2 != 0 }.orEmpty(),
                    photos = scenes.takeIf { mask and 4 != 0 }.orEmpty(),
                    extraApps = moreApps.takeIf { mask and 8 != 0 }.orEmpty(),
                    hdmi = inputs.takeIf { mask and 16 != 0 }.orEmpty())
                val targets = graph.flatMap { it.targets }
                val targetSet = targets.toSet()
                val context = "$preset, mask=$mask"
                assertEquals("Every target has one parent row ($context)", targets.size, targetSet.size)
                assertTrue("No empty rows ($context)", graph.all { it.targets.isNotEmpty() })
                for (origin in targets) {
                    val reached = reachableTargets(origin, graph, targetSet, context)
                    assertEquals("Focus can reach every tile from $origin ($context)", targetSet, reached)
                }
            }
        }
    }

    private fun reachableTargets(
        origin: FocusTarget,
        graph: List<HomeNavRow>,
        valid: Set<FocusTarget>,
        context: String,
    ): Set<FocusTarget> {
        val pending = ArrayDeque<FocusTarget>().apply { add(origin) }
        val visited = mutableSetOf(origin)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            for (direction in HomeDirection.values()) {
                val target = next(current, direction, graph) ?: continue
                assertTrue("$current $direction leads to unmounted $target ($context)", target in valid)
                if (visited.add(target)) pending.add(target)
            }
        }
        return visited
    }
    @Test fun contextualShelvesHaveUniqueTargetsAndIndependentHistoryAcrossAllPresets() {
        val shared = AppTile("shared", "Shared", "shared/.Main")
        val second = AppTile("other", "Other", "other/.Main")
        val collections = listOf(HomeCollectionShelf("film", "Film", listOf(shared, second), 2),
            HomeCollectionShelf("music", "Music", listOf(shared, second), 2))
        for (preset in HomePreset.values()) {
            val graph = homeRows(preset, listOf(shared), emptyList(), emptyList(), emptyList(), emptyList(), collections)
            val firstRow = HomeSection.Collection("film")
            val secondRow = HomeSection.Collection("music")
            val filmStart = FocusTarget.CollectionApp("film", shared.id)
            val filmSecond = FocusTarget.CollectionApp("film", second.id)
            val filmOpen = FocusTarget.CollectionOpen("film")
            val musicStart = FocusTarget.CollectionApp("music", shared.id)
            val musicSecond = FocusTarget.CollectionApp("music", second.id)
            assertEquals(listOf(firstRow, secondRow), graph.map { it.section }.filterIsInstance<HomeSection.Collection>())
            assertEquals(graph.flatMap { it.targets }.size, graph.flatMap { it.targets }.toSet().size)
            assertEquals(filmStart, homeNavigationTarget(FocusTarget.App(shared.id), HomeDirection.Down, graph, emptyMap()))
            assertEquals(filmSecond, homeNavigationTarget(filmStart, HomeDirection.Right, graph, emptyMap()))
            assertEquals(filmOpen, homeNavigationTarget(filmSecond, HomeDirection.Right, graph, emptyMap()))
            assertEquals(musicStart, homeNavigationTarget(filmOpen, HomeDirection.Down, graph, emptyMap()))
            assertEquals(filmSecond, homeNavigationTarget(musicSecond, HomeDirection.Up, graph, mapOf(firstRow to filmSecond)))
            assertEquals(musicSecond, homeNavigationTarget(filmSecond, HomeDirection.Down, graph, mapOf(secondRow to musicSecond)))
        }
    }
}
