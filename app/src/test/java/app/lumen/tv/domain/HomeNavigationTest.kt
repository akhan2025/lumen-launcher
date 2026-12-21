package app.lumen.tv.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeNavigationTest {
    private val apps = (1..12).map { FocusTarget.App("app$it") } + FocusTarget.AllApps
    private val programs = (1L..15L).map { FocusTarget.Program(it) }
    private fun next(
        current: FocusTarget,
        direction: HomeDirection,
        lastApp: FocusTarget? = null,
        lastProgram: FocusTarget? = null,
        hasFeatured: Boolean = true,
        appTargets: List<FocusTarget> = apps,
        programTargets: List<FocusTarget> = programs,
        exploreTargets: List<FocusTarget> = emptyList(),
        quickTargets: List<FocusTarget> = emptyList(),
        lastExplore: FocusTarget? = null,
        lastQuick: FocusTarget? = null,
    ) = homeNavigationTarget(current, direction, listOf(
        HomeNavRow(HomeSection.Header, listOf(FocusTarget.Hdmi, FocusTarget.Settings)),
        HomeNavRow(HomeSection.Favorites, appTargets),
        HomeNavRow(HomeSection.Featured, if (hasFeatured) listOf(FocusTarget.Featured) else emptyList()),
        HomeNavRow(HomeSection.Programs, programTargets),
        HomeNavRow(HomeSection.Explore, exploreTargets),
        HomeNavRow(HomeSection.Quick, quickTargets),
    ), mutableMapOf<HomeSection, FocusTarget>().apply {
        lastApp?.let { put(HomeSection.Favorites, it) }
        lastProgram?.let { put(HomeSection.Programs, it) }
        lastExplore?.let { put(HomeSection.Explore, it) }
        lastQuick?.let { put(HomeSection.Quick, it) }
    })

    @Test
    fun horizontalStepsReachAllAppsAndLastWatchNextBeyondVisibleItems() {
        var app = apps.first()
        repeat(apps.size - 1) { app = next(app, HomeDirection.Right)!! }
        assertEquals(FocusTarget.AllApps, app)
        assertNull(next(app, HomeDirection.Right))
        assertEquals(apps[apps.lastIndex - 1], next(app, HomeDirection.Left))

        var program = programs.first() as FocusTarget
        repeat(programs.size - 1) { program = next(program, HomeDirection.Right)!! }
        assertEquals(programs.last(), program)
        assertNull(next(program, HomeDirection.Right))
        assertEquals(programs[programs.lastIndex - 1], next(program, HomeDirection.Left))
    }

    @Test
    fun verticalNavigationRetainsBothRailPositionsAndAllowsHorizontalMoves() {
        val app = apps[9]
        val program = programs[8]
        assertEquals(FocusTarget.Featured, next(app, HomeDirection.Down))
        assertEquals(program, next(FocusTarget.Featured, HomeDirection.Down, lastProgram = program))
        assertEquals(programs[9], next(program, HomeDirection.Right))
        assertEquals(FocusTarget.Featured, next(program, HomeDirection.Up))
        assertEquals(app, next(FocusTarget.Featured, HomeDirection.Up, lastApp = app))
        assertEquals(apps[10], next(app, HomeDirection.Right))
        assertEquals(FocusTarget.Settings, next(app, HomeDirection.Up))
        assertEquals(app, next(FocusTarget.Settings, HomeDirection.Down, lastApp = app))
    }

    @Test
    fun removedRailTargetsAndMissingFeaturedContentFallBackSafely() {
        val removed = FocusTarget.App("removed")
        assertEquals(FocusTarget.Settings, next(FocusTarget.AllApps, HomeDirection.Up, hasFeatured = false))
        assertEquals(FocusTarget.AllApps, next(FocusTarget.Settings, HomeDirection.Down,
            lastApp = removed, hasFeatured = false, appTargets = listOf(FocusTarget.AllApps)))
        assertEquals(programs.first(), next(FocusTarget.Featured, HomeDirection.Down, lastProgram = FocusTarget.Program(-1)))
        assertNull(next(apps.first(), HomeDirection.Down, hasFeatured = false, programTargets = emptyList()))
        assertEquals(FocusTarget.AllApps, next(FocusTarget.Featured, HomeDirection.Up,
            lastApp = removed, appTargets = listOf(FocusTarget.AllApps)))
        assertEquals(FocusTarget.AllApps, next(programs.first(), HomeDirection.Up,
            hasFeatured = false, lastApp = removed, appTargets = listOf(FocusTarget.AllApps)))
    }
    @Test
    fun headerImmediatelyPrecedesFavoritesAndMissingFeatureIsSkipped() {
        val app = apps[4]
        assertEquals(FocusTarget.Settings, next(app, HomeDirection.Up))
        assertEquals(app, next(FocusTarget.Settings, HomeDirection.Down, lastApp = app))
        assertEquals(FocusTarget.Featured, next(app, HomeDirection.Down))
        assertEquals(app, next(FocusTarget.Featured, HomeDirection.Up, lastApp = app))
        assertEquals(programs.first(), next(app, HomeDirection.Down, hasFeatured = false))
        assertEquals(app, next(programs.first(), HomeDirection.Up, hasFeatured = false, lastApp = app))
    }

    @Test
    fun newRailsAreIndependentAndEmptyRailsAreSkipped() {
        val explore = listOf(FocusTarget.ExploreApp("other1"), FocusTarget.ExploreApp("other2"))
        val quick = listOf(FocusTarget.Input("hdmi1"), FocusTarget.QuickWallpaper)
        assertEquals(explore.first(), next(programs.last(), HomeDirection.Down,
            exploreTargets = explore, quickTargets = quick))
        assertEquals(explore.last(), next(explore.first(), HomeDirection.Right,
            exploreTargets = explore, quickTargets = quick))
        assertEquals(quick.last(), next(explore.last(), HomeDirection.Down,
            exploreTargets = explore, quickTargets = quick, lastQuick = quick.last()))
        assertEquals(explore.last(), next(quick.last(), HomeDirection.Up,
            exploreTargets = explore, quickTargets = quick, lastExplore = explore.last()))
        assertEquals(quick.first(), next(apps.first(), HomeDirection.Down,
            hasFeatured = false, programTargets = emptyList(), quickTargets = quick))
        assertEquals(apps.last(), next(quick.first(), HomeDirection.Up,
            lastApp = apps.last(), hasFeatured = false, programTargets = emptyList(), quickTargets = quick))
        assertNull(next(quick.last(), HomeDirection.Down, quickTargets = quick))
    }

}
