package app.lumen.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    @Test fun sixBannersFitInsideTheSonySafeArea() {
        val layout = homeLayout(960f, 540f)
        assertEquals(62.4f, layout.margin, .01f)
        assertEquals(960f - 2f * layout.margin, layout.appWidth * 6 + layout.gap * 5, .01f)
        assertTrue(layout.shelfHeight in 210f..230f)
    }

    @Test fun emptyWatchNextLeavesAnAmbientWindowInsteadOfAnEmptyFeature() {
        val populated = homeLayout(960f, 540f, hasPrograms = true)
        val empty = homeLayout(960f, 540f, hasPrograms = false)
        assertTrue(empty.shelfHeight < populated.shelfHeight)
        assertTrue(empty.shelfHeight in 95f..110f)
    }

    @Test fun launchDeckAndFeatureFitWhileNextRailInvitesScrolling() {
        for ((width, height) in listOf(640f to 360f, 960f to 540f, 1280f to 720f, 1920f to 1080f)) {
            val layout = homeLayout(width, height)
            val appRail = 38f + layout.appWidth * 9 / 16
            val videoRail = 64f + layout.videoWidth * 9 / 16
            val featureBottom = layout.top + 48f + 1.5f * layout.sectionGap + appRail + layout.shelfHeight
            val programStart = featureBottom + layout.sectionGap
            val bottom = programStart + videoRail
            assertTrue("featureBottom=$featureBottom, viewport=$height", featureBottom <= height)
            assertTrue("next heading should be visible: $programStart, height=$height", programStart + 24f <= height)
            assertTrue(layout.shelfHeight >= 84f)
            // The page scrolls rather than shrinking cards into a cramped upper screen.
            assertTrue(bottom > featureBottom)
        }
    }
    @Test fun fullyVisibleRowsNeverChangeViewport() {
        assertEquals(0, revealScrollOffset(0, 120, 300, 450, 700))
        assertEquals(130, revealScrollOffset(130, 210, 300, 450, 700))
        assertEquals(130, revealScrollOffset(130, 130, 580, 450, 700))
    }

    @Test fun rowTransitionsRevealOnlyClippedContent() {
        assertEquals(90, revealScrollOffset(0, 390, 540, 450, 700))
        assertEquals(390, revealScrollOffset(490, 390, 540, 450, 700))
        assertEquals(700, revealScrollOffset(620, 1000, 1160, 450, 700))
        assertEquals(120, revealScrollOffset(0, 120, 750, 450, 700))
    }
}
