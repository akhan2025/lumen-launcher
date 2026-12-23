package app.lumen.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    @Test fun sixBannersFitInsideTheGallerySafeArea() {
        val layout = homeLayout(960f, 540f)
        assertEquals(48f, layout.margin, .01f)
        assertEquals(960f - 2f * layout.margin, layout.appWidth * 6 + layout.gap * 5, .01f)
        assertTrue(layout.sceneHeight in 170f..200f)
    }

    @Test fun gallerySceneRemainsProminentWithoutWatchNext() {
        val populated = homeLayout(960f, 540f, hasPrograms = true)
        val empty = homeLayout(960f, 540f, hasPrograms = false)
        assertTrue(empty.sceneHeight >= populated.sceneHeight)
        assertTrue(empty.sceneHeight >= 170f)
    }

    @Test fun gallerySceneAndFavoritesFitWithRoomForUpNext() {
        for ((width, height) in listOf(640f to 360f, 960f to 540f, 1280f to 720f, 1920f to 1080f)) {
            val layout = homeLayout(width, height)
            val appRail = 38f + layout.appWidth * 9 / 16
            val favoritesBottom = layout.top + layout.headerHeight + layout.sceneHeight + layout.sectionGap / 2 + appRail
            val programStart = favoritesBottom + layout.sectionGap
            assertTrue("favoritesBottom=$favoritesBottom, viewport=$height", favoritesBottom <= height)
            assertTrue("next heading should be visible: $programStart, height=$height", programStart + 24f <= height)
            assertTrue(layout.sceneHeight >= 90f)
        }
    }

    @Test fun fullyVisibleRowsNeverChangeViewport() {
        assertEquals(0, revealScrollOffset(0, 120, 300, 450, 700))
        assertEquals(130, revealScrollOffset(130, 210, 300, 450, 700))
        assertEquals(130, revealScrollOffset(130, 130, 580, 450, 700))
    }

    @Test fun verticalRevealUsesAViewportRelativeMotionBudget() {
        assertEquals(0, pageRevealDurationMs(130, 130, 600))
        val short = pageRevealDurationMs(130, 190, 600)
        val medium = pageRevealDurationMs(130, 430, 600)
        val full = pageRevealDurationMs(130, 730, 600)
        assertTrue(short in 90..100)
        assertTrue(medium > short)
        assertTrue(full > medium)
        assertTrue(full <= 140)
        assertEquals(full, pageRevealDurationMs(130, 1330, 600))
        assertEquals(medium, pageRevealDurationMs(430, 130, 600))
        assertEquals(medium, pageRevealDurationMs(260, 860, 1200))
        assertTrue(pageRevealDurationMs(0, 100, 0) in 90..140)
    }

    @Test fun rowTransitionsRevealOnlyClippedContent() {
        assertEquals(90, revealScrollOffset(0, 390, 540, 450, 700))
        assertEquals(390, revealScrollOffset(490, 390, 540, 450, 700))
        assertEquals(700, revealScrollOffset(620, 1000, 1160, 450, 700))
        assertEquals(120, revealScrollOffset(0, 120, 750, 450, 700))
    }
}
