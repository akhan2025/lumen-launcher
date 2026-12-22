package app.lumen.tv.ui

import app.lumen.tv.domain.HomePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiPresetLayoutTest {
    private val viewportSizes = listOf(640f to 360f, 960f to 540f, 1280f to 720f, 1920f to 1080f)

    @Test fun minimumAndLargeTvDimensionsLeaveSafeUsableContent() {
        for (preset in HomePreset.values()) {
            for ((width, height) in viewportSizes) {
                for (hasPrograms in listOf(false, true)) {
                    val layout = homeLayout(width, height, hasPrograms, preset)
                    val context = "$preset ${width}x${height} media=$hasPrograms"
                    val contentWidth = width - layout.sidebarWidth
                    val bodyHeight = height - layout.top - layout.headerHeight
                    val railWidth = contentWidth - layout.margin * 2f

                    assertTrue("Sidebar remains within viewport ($context)",
                        layout.sidebarWidth >= 0f && layout.sidebarWidth < width)
                    assertTrue("Margins and gaps remain positive ($context)",
                        layout.margin > 0f && layout.gap > 0f && layout.sectionGap > 0f)
                    assertTrue("Header has a readable touch area ($context)", layout.headerHeight >= 40f)
                    assertTrue("Content body remains usable ($context)", bodyHeight > 100f)
                    assertTrue("App banners are positive and several fit ($context)",
                        layout.appWidth > 0f && layout.appWidth * 3f + 2f * layout.gap <= railWidth + .01f)
                    assertTrue("Artwork isn't compressed below a usable tile width ($context)",
                        layout.videoWidth >= 80f && layout.videoWidth <= railWidth)
                    assertTrue("Hero leaves room for following content ($context)",
                        layout.sceneHeight in 0f..(bodyHeight - 24f))
                }
            }
        }
    }

    @Test fun essentialReservesItsSidebarWithoutAnEmptyWallpaperMasthead() {
        for ((width, height) in viewportSizes) {
            val essential = homeLayout(width, height, true, HomePreset.Essential)
            val gallery = homeLayout(width, height, true, HomePreset.Gallery)
            val cinema = homeLayout(width, height, true, HomePreset.Cinema)
            assertTrue(essential.sidebarWidth in 128f..180f)
            assertEquals(0f, essential.sceneHeight, .01f)
            assertEquals(0f, gallery.sidebarWidth, .01f)
            assertEquals(0f, cinema.sidebarWidth, .01f)
            assertTrue(gallery.sceneHeight >= 90f)
            assertTrue(cinema.sceneHeight >= gallery.sceneHeight)
            val railWidth = width - essential.sidebarWidth - essential.margin * 2f
            assertTrue("Three video cards fit at ${width}x${height}",
                essential.videoWidth * 3f + essential.gap * 2f <= railWidth + .01f)
            val firstAppRailHeight = 38f + essential.appWidth * 9f / 16f
            assertTrue("Favorites and next heading fit at ${width}x${height}",
                essential.top + essential.headerHeight + essential.sectionGap * 1.5f +
                    firstAppRailHeight + 24f <= height)
        }
    }

    @Test fun cinemaWithoutWatchNextFallsBackToTheRealWallpaperMasthead() {
        for ((width, height) in viewportSizes) {
            val emptyCinema = homeLayout(width, height, false, HomePreset.Cinema)
            val emptyGallery = homeLayout(width, height, false, HomePreset.Gallery)
            assertEquals(emptyGallery.sceneHeight, emptyCinema.sceneHeight, .01f)
            assertTrue(emptyCinema.sceneHeight >= 90f)
            assertEquals(0f, emptyCinema.sidebarWidth, .01f)
        }
    }

    @Test fun essentialWithoutWatchNextStillFitsItsAppDeck() {
        for ((width, height) in viewportSizes) {
            val essential = homeLayout(width, height, false, HomePreset.Essential)
            assertEquals(0f, essential.sceneHeight, .01f)
            val firstAppRailHeight = 38f + essential.appWidth * 9f / 16f
            assertTrue(essential.top + essential.headerHeight + essential.sectionGap +
                firstAppRailHeight <= height)
        }
    }
}
