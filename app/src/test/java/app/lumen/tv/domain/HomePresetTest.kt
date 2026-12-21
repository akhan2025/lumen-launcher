package app.lumen.tv.domain

import app.lumen.tv.data.withHiddenApp
import app.lumen.tv.data.withHomePreset
import app.lumen.tv.data.withWallpaper
import app.lumen.tv.data.withWallpaperRotation
import org.junit.Assert.assertEquals
import org.junit.Test

class HomePresetTest {
    @Test
    fun stableIdsRoundTripAndLegacyPreferencesDefaultToGallery() {
        assertEquals(listOf("gallery", "cinema", "essential"), HomePreset.values().map { it.id })
        HomePreset.values().forEach { preset ->
            assertEquals(preset, HomePreset.fromId(preset.id))
        }
        assertEquals(HomePreset.Gallery, HomePreset.fromId(null))
        assertEquals(HomePreset.Gallery, HomePreset.fromId(""))
        assertEquals(HomePreset.Gallery, HomePreset.fromId("removed-preset"))
        assertEquals(HomePreset.Gallery, LaunchPreferences(emptyList(), emptySet()).homePreset)
    }

    @Test
    fun switchingPresetPreservesAllOtherPreferencesAndCanSwitchBack() {
        val original = LaunchPreferences(
            pinned = listOf("news"),
            hidden = setOf("utility"),
            wallpaper = WallpaperChoice.Dolomites,
            onlineArtwork = true,
            favorites = listOf("news", "music"),
            wallpaperRotation = WallpaperRotation.FifteenMinutes,
            wallpaperSelectionRevision = 42L,
        )

        val cinema = original.withHomePreset(HomePreset.Cinema)
        assertEquals(original.copy(homePreset = HomePreset.Cinema), cinema)
        val essential = cinema.withHomePreset(HomePreset.Essential)
        assertEquals(original.copy(homePreset = HomePreset.Essential), essential)
        assertEquals(original, essential.withHomePreset(HomePreset.Gallery))
    }

    @Test
    fun appAndAppearanceEditsPreserveSelectedPreset() {
        val existing = LaunchPreferences(emptyList(), emptySet()).withHomePreset(HomePreset.Essential)
        assertEquals(HomePreset.Essential, existing.withHiddenApp("utility").homePreset)
        assertEquals(HomePreset.Essential, existing.withWallpaper(WallpaperChoice.Alpine).homePreset)
        assertEquals(HomePreset.Essential, existing.withWallpaperRotation(WallpaperRotation.Daily).homePreset)
    }
}
