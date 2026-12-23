package app.lumen.tv.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class AmbientExhibitionPreferencesTest {
    @Test fun exhibitionEditRetainsIndependentHomeAndAmbientSettings() {
        val initial = LaunchPreferences(
            pinned = listOf("news"), hidden = setOf("hidden"),
            wallpaper = WallpaperChoice.Coast,
            wallpaperRotation = WallpaperRotation.Daily,
            wallpaperSelectionRevision = 31,
            homePreset = HomePreset.Essential,
            ambient = AmbientPreferences(category = AmbientCategory.FineArt, order = AmbientOrder.Shuffle),
            collections = listOf(AppCollection("media", "Movies", listOf("news"))),
        )
        val installed = listOf(WallpaperChoice.Alpine, WallpaperChoice.Coast)
        val updated = initial.withAmbientExhibitionEdit(AmbientExhibitionEdit.Create("weekend", "Weekend"), installed)
            .withAmbientExhibitionEdit(AmbientExhibitionEdit.Membership("weekend", "coast", true), installed)
            .withAmbientExhibitionEdit(AmbientExhibitionEdit.Membership("weekend", "alpine", true), installed)
            .withAmbientExhibitionEdit(AmbientExhibitionEdit.Membership("weekend", "forest", true), installed)
        assertEquals(initial.copy(ambient = initial.ambient.copy(exhibitions = listOf(
            AmbientExhibition("weekend", "Weekend", listOf("coast", "alpine"))
        ))), updated)
        // The pack can change; existing unavailable members are retained
        // instead of rewriting the user's saved list on ordinary edits.
        val renamed = updated.withAmbientExhibitionEdit(AmbientExhibitionEdit.Rename("weekend", "Mountains"), emptyList())
        assertEquals(updated.copy(ambient = updated.ambient.copy(exhibitions = listOf(
            AmbientExhibition("weekend", "Mountains", listOf("coast", "alpine"))
        ))), renamed)
    }
}
