package app.lumen.tv.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperRotationPolicyTest {
    @Test fun rotationTraversesOnlyInstalledPhotosWithoutRepeatingCurrent() {
        val installed = listOf(WallpaperChoice.Gradient, WallpaperChoice.Alpine, WallpaperChoice.Fox,
            WallpaperChoice.Fox, WallpaperChoice.Monet)
        assertEquals(listOf(WallpaperChoice.Fox, WallpaperChoice.Monet),
            wallpaperRotationCandidates(WallpaperChoice.Alpine, installed))
        assertEquals(listOf(WallpaperChoice.Alpine, WallpaperChoice.Fox),
            wallpaperRotationCandidates(WallpaperChoice.Monet, installed))
        assertEquals(listOf(WallpaperChoice.Alpine, WallpaperChoice.Fox, WallpaperChoice.Monet),
            wallpaperRotationCandidates(WallpaperChoice.Gradient, installed))
        assertEquals(emptyList<WallpaperChoice>(), wallpaperRotationCandidates(WallpaperChoice.Fox,
            listOf(WallpaperChoice.Gradient, WallpaperChoice.Fox)))
        assertEquals(emptyList<WallpaperChoice>(), wallpaperRotationCandidates(WallpaperChoice.Alpine, emptyList()))
    }

    @Test fun rotationRequiresForegroundNoModalAndTenSecondIdle() {
        assertFalse(wallpaperRotationAllowed(10_999L, 1_000L, foreground = true, paused = false))
        assertTrue(wallpaperRotationAllowed(11_000L, 1_000L, foreground = true, paused = false))
        assertFalse(wallpaperRotationAllowed(11_000L, 1_000L, foreground = false, paused = false))
        assertFalse(wallpaperRotationAllowed(11_000L, 1_000L, foreground = true, paused = true))
        assertFalse(wallpaperRotationAllowed(10L, 11L, foreground = true, paused = false))
    }
}
