package app.lumen.tv.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WallpaperDecodeCacheTest {
    private val alpine = WallpaperDecodeKey("/synthetic/alpine.jpg", 10L, 100L, false)
    private val coast = WallpaperDecodeKey("/synthetic/coast.jpg", 20L, 200L, false)

    @Test fun retainsOnlyThePreviousDecodeAndConsumesOnHit() {
        val cache = PreviousWallpaperCache<String>()
        cache.replace(alpine, "alpine")
        cache.replace(coast, "coast")
        assertEquals("coast", cache.take(coast))
        assertNull(cache.take(coast))
        assertNull(cache.take(alpine))
    }

    @Test fun aMissReleasesThePreviousDecodeBeforeLoadingAnother() {
        val cache = PreviousWallpaperCache<String>()
        cache.replace(alpine, "alpine")
        assertNull(cache.take(coast))
        assertNull(cache.take(alpine))
    }

    @Test fun replacedFilesAndDifferentGradesNeverReusePixels() {
        val cache = PreviousWallpaperCache<String>()
        for (changed in listOf(
            alpine.copy(modifiedMillis = 11L),
            alpine.copy(bytes = 101L),
            alpine.copy(path = "/synthetic/replacement.jpg"),
            alpine.copy(dimForEssential = true),
        )) {
            cache.replace(alpine, "alpine")
            assertNull(cache.take(changed))
        }
    }

    @Test fun aGradientOrUnavailablePreviousFrameHoldsNoBitmap() {
        val cache = PreviousWallpaperCache<String>()
        cache.replace(alpine, "alpine")
        cache.replace(null, null)
        assertNull(cache.take(alpine))
    }
}
