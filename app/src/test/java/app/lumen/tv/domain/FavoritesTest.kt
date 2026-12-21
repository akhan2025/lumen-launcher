package app.lumen.tv.domain

import app.lumen.tv.data.withAutomaticFavorites
import app.lumen.tv.data.withFavorite
import app.lumen.tv.data.withHiddenApp
import app.lumen.tv.data.withUnhiddenApp
import org.junit.Assert.assertEquals
import org.junit.Test

class FavoritesTest {
    private val apps = (1..8).map { AppTile("app$it", "App $it", "app$it/.Main") }
    private val prefs = LaunchPreferences(emptyList(), emptySet())

    @Test
    fun newPreferencesKeepOnlineArtworkOptIn() {
        assertEquals(false, prefs.onlineArtwork)
    }

    @Test
    fun automaticFavoritesUseFirstFiveVisibleAppsAndPrioritizeExistingPins() {
        val ordered = apps.reversed()
        assertEquals(ordered.take(5), favoriteApps(ordered, prefs))
        assertEquals(listOf(apps[1], apps[0], apps[7], apps[6], apps[5]),
            favoriteApps(ordered, prefs.copy(pinned = listOf(apps[1].id, apps[0].id))))
    }

    @Test
    fun automaticFavoritesRetainEveryVisibleLegacyPinEvenAboveFive() {
        val pinned = apps.drop(1).map { it.id }
        assertEquals(apps.drop(1), favoriteApps(apps, prefs.copy(pinned = pinned)))
    }

    @Test
    fun firstEditRetainsSuggestionsAndExplicitOrderSurvivesUsageChanges() {
        val initialIds = favoriteApps(apps, prefs).map { it.id }
        val added = prefs.withFavorite(apps[7].id, true, initialIds)
        assertEquals(apps.take(5) + apps[7], favoriteApps(apps.reversed(), added))
        val removed = prefs.withFavorite(apps[2].id, false, initialIds)
        assertEquals(listOf(apps[0], apps[1], apps[3], apps[4]), favoriteApps(apps.reversed(), removed))
    }

    @Test
    fun laterEditUsesExplicitMembershipRatherThanStaleSuggestions() {
        val suggestions = apps.take(5).map { it.id }
        val added = prefs.withFavorite(apps[7].id, true, suggestions)
        val removed = added.withFavorite(apps[0].id, false, suggestions)
        assertEquals(apps.subList(1, 5) + apps[7], favoriteApps(apps, removed))
    }

    @Test
    fun explicitEmptyListDoesNotFallBackToSuggestions() {
        val one = prefs.copy(favorites = listOf(apps[0].id))
        val empty = one.withFavorite(apps[0].id, false, listOf(apps[0].id))
        assertEquals(emptyList<String>(), empty.favorites)
        assertEquals(emptyList<AppTile>(), favoriteApps(apps, empty))
    }

    @Test
    fun hideRemovesExplicitMembershipAndRestoreDoesNotRefavorite() {
        val initial = prefs.copy(
            pinned = listOf(apps.first().id),
            favorites = apps.take(2).map { it.id },
            wallpaper = WallpaperChoice.Forest,
            onlineArtwork = false,
        )
        val restored = initial.withHiddenApp(apps.first().id).withUnhiddenApp(apps.first().id)
        assertEquals(listOf(apps[1]), favoriteApps(apps, restored))
        assertEquals(initial.copy(pinned = emptyList(), favorites = listOf(apps[1].id)), restored)
    }

    @Test
    fun resetReturnsToSuggestionsWithoutChangingOtherPreferences() {
        val explicit = prefs.copy(
            pinned = listOf(apps[6].id),
            hidden = setOf(apps[0].id),
            wallpaper = WallpaperChoice.Coast,
            onlineArtwork = false,
            favorites = emptyList(),
        )
        val reset = explicit.withAutomaticFavorites()
        assertEquals(explicit.copy(favorites = null), reset)
        assertEquals(listOf(apps[6], apps[1], apps[2], apps[3], apps[4]), favoriteApps(apps, reset))
    }

    @Test
    fun unavailableHiddenAndDuplicateEntriesDoNotBecomeTiles() {
        val hidden = apps[0].id
        val visible = apps[1].id
        val explicit = prefs.copy(
            hidden = setOf(hidden),
            favorites = listOf(hidden, visible, "missing", visible),
        )
        assertEquals(listOf(apps[1]), favoriteApps(apps, explicit))
        assertEquals(listOf(apps[1]), favoriteApps(apps, explicit.withFavorite(hidden, true, emptyList())))
    }
}
