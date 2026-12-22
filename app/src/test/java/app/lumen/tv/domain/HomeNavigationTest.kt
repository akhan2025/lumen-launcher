package app.lumen.tv.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeNavigationTest {
    private val apps = (1..12).map { AppTile("app$it", "App $it", "app$it/.Main") }
    private val appTargets = apps.map { FocusTarget.App(it.id) } + FocusTarget.AllApps
    private val programs = (1L..15L).map {
        WatchNextItem(it, "test", "Program $it", null, null, 0L, 0L, "", 0L)
    }
    private val programTargets = programs.map { FocusTarget.Program(it.id) }
    private val scenes = listOf(WallpaperChoice.Alpine, WallpaperChoice.Monet, WallpaperChoice.Dolomites)
    private val sceneTargets = scenes.map { FocusTarget.Scene(it) }
    private val more = listOf(AppTile("other1", "Other 1", "other1/.Main"), AppTile("other2", "Other 2", "other2/.Main"))
    private val inputs = listOf(HdmiInput("hdmi1", "HDMI 1"))

    private fun rows(
        favorites: List<AppTile> = apps,
        media: List<WatchNextItem> = programs,
        photos: List<WallpaperChoice> = emptyList(),
        extraApps: List<AppTile> = emptyList(),
    ) = galleryRows(favorites, media, photos, extraApps, inputs)

    private fun next(current: FocusTarget, direction: HomeDirection,
                     graph: List<HomeNavRow> = rows(),
                     history: Map<HomeSection, FocusTarget> = emptyMap()) =
        homeNavigationTarget(current, direction, graph, history)

    @Test fun galleryFollowsVisualOrderAndOmitsUnavailableContent() {
        assertEquals(listOf(HomeSection.Header, HomeSection.Gallery, HomeSection.Favorites,
            HomeSection.Programs, HomeSection.Scenes, HomeSection.Explore, HomeSection.Quick),
            rows(photos = scenes, extraApps = more).map { it.section })
        assertEquals(listOf(HomeSection.Header, HomeSection.Gallery, HomeSection.Favorites, HomeSection.Quick),
            rows(media = emptyList()).map { it.section })
        assertEquals(FocusTarget.AllApps, next(FocusTarget.ScenePicker, HomeDirection.Down,
            rows(favorites = emptyList(), media = emptyList())))
    }

    @Test fun horizontalStepsReachAllAppsAndLastWatchNextBeyondVisibleItems() {
        var app = appTargets.first()
        repeat(appTargets.size - 1) { app = next(app, HomeDirection.Right)!! }
        assertEquals(FocusTarget.AllApps, app)
        assertNull(next(app, HomeDirection.Right))
        assertEquals(appTargets[appTargets.lastIndex - 1], next(app, HomeDirection.Left))
        var program: FocusTarget = programTargets.first()
        repeat(programTargets.size - 1) { program = next(program, HomeDirection.Right)!! }
        assertEquals(programTargets.last(), program)
        assertNull(next(program, HomeDirection.Right))
    }

    @Test fun headerAndScenePickerAreReachableWithoutChangingFavoritesFocus() {
        val app = appTargets[9]
        assertEquals(FocusTarget.ScenePicker, next(app, HomeDirection.Up))
        assertEquals(FocusTarget.Settings, next(FocusTarget.ScenePicker, HomeDirection.Up))
        assertEquals(FocusTarget.ScenePicker, next(FocusTarget.Hdmi, HomeDirection.Down))
        assertEquals(app, next(FocusTarget.ScenePicker, HomeDirection.Down,
            history = mapOf(HomeSection.Favorites to app)))
    }

    @Test fun verticalNavigationRetainsAppAndProgramRailPositions() {
        val app = appTargets[9]
        val program = programTargets[8]
        assertEquals(program, next(app, HomeDirection.Down,
            history = mapOf(HomeSection.Programs to program)))
        assertEquals(programTargets[9], next(program, HomeDirection.Right))
        assertEquals(app, next(program, HomeDirection.Up, history = mapOf(HomeSection.Favorites to app)))
    }

    @Test fun scenesRestoreTheirOwnHorizontalFocusAndCanSkipMissingPrograms() {
        val graph = rows(photos = scenes, extraApps = more)
        val selected = sceneTargets[1]
        assertEquals(sceneTargets.first(), next(programTargets.last(), HomeDirection.Down, graph))
        assertEquals(sceneTargets.last(), next(selected, HomeDirection.Right, graph))
        assertEquals(FocusTarget.ExploreApp("other1"), next(selected, HomeDirection.Down, graph))
        assertEquals(selected, next(FocusTarget.ExploreApp("other1"), HomeDirection.Up, graph,
            mapOf(HomeSection.Scenes to selected)))
        assertEquals(sceneTargets.first(), next(appTargets.first(), HomeDirection.Down,
            rows(media = emptyList(), photos = scenes)))
    }

    @Test fun missingFocusTargetsFallbackAndEmptyRowsAreSkipped() {
        val graph = rows(media = emptyList(), favorites = emptyList())
        assertEquals(FocusTarget.AllApps, next(FocusTarget.ScenePicker, HomeDirection.Down, graph,
            mapOf(HomeSection.Favorites to FocusTarget.App("removed"))))
        assertEquals(FocusTarget.Input("hdmi1"), next(FocusTarget.AllApps, HomeDirection.Down, graph))
        assertEquals(FocusTarget.QuickWallpaper, next(FocusTarget.Input("hdmi1"), HomeDirection.Right, graph))
        assertNull(next(FocusTarget.QuickWallpaper, HomeDirection.Down, graph))
        assertEquals(FocusTarget.QuickAmbient, next(FocusTarget.QuickWallpaper, HomeDirection.Right, graph))
        assertEquals(FocusTarget.QuickWallpaper, next(FocusTarget.QuickAmbient, HomeDirection.Left, graph))
        assertNull(next(FocusTarget.QuickAmbient, HomeDirection.Right, graph))
    }
}
