package app.lumen.tv.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomePresentationTest {
    private val news = AppTile("news", "News", "news/.Main")
    private val films = AppTile("films", "Films", "films/.Main")
    private val first = program(1, news.id)
    private val second = program(2, news.id)
    private val state = HomeUiState(apps = listOf(news, films), programs = listOf(first, second))

    @Test
    fun featuredUsesMostRecentEngagementAndLowestIdOnTies() {
        val newest = second.copy(lastEngagementMs = 100)
        assertEquals(newest, featuredProgram(state.copy(programs = listOf(first, newest))))
        assertEquals(first, featuredProgram(state.copy(programs = listOf(second, first))))
        assertNull(featuredProgram(state.copy(programs = emptyList())))
    }

    @Test
    fun appAndControlFocusKeepTheFeaturedProgram() {
        for (target in listOf(
            FocusTarget.App(news.id), FocusTarget.App(films.id), FocusTarget.Featured,
            FocusTarget.AllApps, FocusTarget.Hdmi, FocusTarget.Settings,
        )) {
            assertEquals(ShelfContent.Program(first), selectShelf(state, target))
        }
    }

    @Test
    fun focusingAnotherProgramPreviewsItAndReturningToAppsRestoresFeatured() {
        assertEquals(ShelfContent.Program(second), selectShelf(state, FocusTarget.Program(second.id)))
        assertEquals(ShelfContent.Program(first), selectShelf(state, FocusTarget.App(films.id)))
    }

    @Test
    fun removedProgramFallsBackToFeatured() {
        assertEquals(ShelfContent.Program(first), selectShelf(state.copy(apps = listOf(films)), FocusTarget.Program(3)))
        assertEquals(ShelfContent.Program(first), selectShelf(HomeUiState(programs = listOf(first)), FocusTarget.Program(3)))
    }

    @Test
    fun noProgramsFallsBackToFocusedAppOrEmpty() {
        val appsOnly = state.copy(programs = emptyList())
        assertEquals(ShelfContent.App(films), selectShelf(appsOnly, FocusTarget.App(films.id)))
        assertEquals(ShelfContent.App(news), selectShelf(appsOnly, FocusTarget.Featured))
        assertEquals(ShelfContent.Empty, selectShelf(HomeUiState(), FocusTarget.AllApps))
    }

    @Test
    fun initialFocusUsesAllAppsWhenAppRailIsEmpty() {
        assertEquals(FocusTarget.AllApps, initialHomeFocus(HomeUiState(programs = listOf(first))))
    }

    @Test
    fun initialFocusUsesFirstVisibleFavorite() {
        assertEquals(FocusTarget.App(news.id), initialHomeFocus(state))
    }

    @Test
    fun artworkForOldShelfIsDiscardedAfterFocusChanges() {
        val oldArtwork = ShelfArtwork(ShelfContent.Program(first), "old poster")
        assertNull(oldArtwork.forShelf(ShelfContent.Program(second)))
        assertEquals("old poster", oldArtwork.forShelf(ShelfContent.Program(first)))
        assertEquals("old poster", oldArtwork.forShelf(ShelfContent.Program(first.copy(positionMs = 10))))
        assertNull(oldArtwork.forShelf(ShelfContent.Program(first.copy(posterUri = "https://example.com/new.jpg"))))
    }

    private fun program(id: Long, owner: String) =
        WatchNextItem(id, owner, "Title $id", null, null, 0, 0, "content://program/$id", 0)
}
