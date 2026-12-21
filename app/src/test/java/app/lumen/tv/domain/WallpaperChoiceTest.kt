package app.lumen.tv.domain

import app.lumen.tv.data.withHiddenApp
import app.lumen.tv.data.withNoPins
import app.lumen.tv.data.withPinnedApp
import app.lumen.tv.data.withWallpaper
import app.lumen.tv.data.withWallpaperRotation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WallpaperChoiceTest {
    @Test
    fun storedIdsRoundTripAndUnknownOrMissingValuesDefaultToGradient() {
        WallpaperChoice.values().forEach { choice -> assertEquals(choice, WallpaperChoice.fromId(choice.id)) }
        assertEquals(WallpaperChoice.Gradient, WallpaperChoice.fromId(null))
        assertEquals(WallpaperChoice.Gradient, WallpaperChoice.fromId("removed"))
        assertEquals(WallpaperChoice.Gradient, WallpaperChoice.fromId("oil-mountain"))
        assertEquals(WallpaperChoice.Alpine, WallpaperChoice.fromId("alpine"))
        assertEquals(WallpaperChoice.Gradient, LaunchPreferences(emptyList(), emptySet()).wallpaper)
        assertNull(WallpaperChoice.Gradient.filePath)
    }

    @Test
    fun libraryUsesOnlyApprovedExternalFilePaths() {
        val files = WallpaperChoice.values().mapNotNull { it.filePath }
        assertEquals(listOf(
            "wallpapers/alpine.jpg",
            "wallpapers/coast.jpg",
            "wallpapers/forest.jpg",
            "wallpapers/fox.jpg",
            "wallpapers/wolf.jpg",
            "wallpapers/new-york.jpg",
            "wallpapers/tokyo.jpg",
            "wallpapers/turner.jpg",
            "wallpapers/monet.jpg",
            "wallpapers/cole.jpg",
            "wallpapers/aurora.jpg",
            "wallpapers/desert.jpg",
            "wallpapers/dolomites.jpg",
            "wallpapers/waterfall.jpg",
            "wallpapers/banff.jpg",
            "wallpapers/napali.jpg",
            "wallpapers/kyoto.jpg",
            "wallpapers/amsterdam.jpg",
            "wallpapers/paris.jpg",
            "wallpapers/elephant.jpg",
            "wallpapers/owl.jpg",
            "wallpapers/hokusai.jpg",
            "wallpapers/van-gogh.jpg",
            "wallpapers/bierstadt.jpg",
        ), files)
        assertEquals(files.map { "wallpapers/thumbs/${it.substringAfterLast('/')}" },
            WallpaperChoice.values().mapNotNull { it.thumbnailPath })
        assertNull(WallpaperChoice.Gradient.thumbnailPath)
    }

    @Test
    fun appPreferenceEditsCannotResetWallpaper() {
        val existing = LaunchPreferences(listOf("a"), setOf("b"), WallpaperChoice.Coast,
            wallpaperRotation = WallpaperRotation.Daily, wallpaperSelectionRevision = 4L)
        assertEquals(WallpaperChoice.Coast, existing.withPinnedApp("c").wallpaper)
        assertEquals(WallpaperChoice.Coast, existing.withHiddenApp("a").wallpaper)
        assertEquals(WallpaperChoice.Coast, existing.withNoPins().wallpaper)
        assertEquals(WallpaperRotation.Daily, existing.withPinnedApp("c").wallpaperRotation)
        assertEquals(4L, existing.withNoPins().wallpaperSelectionRevision)
    }

    @Test fun rotationModesHaveStableIdsAndDefaultHourly() {
        WallpaperRotation.values().forEach { mode -> assertEquals(mode, WallpaperRotation.fromId(mode.id)) }
        assertEquals(WallpaperRotation.Hourly, WallpaperRotation.fromId(null))
        assertEquals(WallpaperRotation.Hourly, WallpaperRotation.fromId("obsolete"))
        assertEquals(0L, WallpaperRotation.Off.intervalMillis)
        assertEquals(900_000L, WallpaperRotation.FifteenMinutes.intervalMillis)
        assertEquals(3_600_000L, WallpaperRotation.Hourly.intervalMillis)
        assertEquals(86_400_000L, WallpaperRotation.Daily.intervalMillis)
    }

    @Test fun explicitManualSelectionRestartsRotationAndGradientStopsIt() {
        val saved = LaunchPreferences(emptyList(), emptySet(), WallpaperChoice.Alpine)
            .withWallpaperRotation(WallpaperRotation.Daily)
        val same = saved.withWallpaper(WallpaperChoice.Alpine)
        assertEquals(1L, same.wallpaperSelectionRevision)
        assertEquals(WallpaperRotation.Daily, same.wallpaperRotation)
        val gradient = same.withWallpaper(WallpaperChoice.Gradient)
        assertEquals(2L, gradient.wallpaperSelectionRevision)
        assertEquals(WallpaperRotation.Off, gradient.wallpaperRotation)
        assertEquals(WallpaperChoice.Gradient, gradient.wallpaper)
        assertEquals(WallpaperChoice.Gradient, gradient.withWallpaperRotation(WallpaperRotation.Hourly).wallpaper)
    }
}
