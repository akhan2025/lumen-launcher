package app.lumen.tv.ui

import org.junit.Assert.*
import org.junit.Test

class CinemaBackdropPlanTest {
    @Test fun rasterIsBoundedAndRetainsViewportAspect() {
        assertEquals(CinemaBackdropSize(960, 300), cinemaBackdropSize(960, 300))
        assertEquals(CinemaBackdropSize(1280, 400), cinemaBackdropSize(1920, 600))
        assertEquals(CinemaBackdropSize(360, 720), cinemaBackdropSize(600, 1200))
        assertNull(cinemaBackdropSize(0, 300))
        assertNull(cinemaBackdropSize(960, Int.MAX_VALUE))
    }

    @Test fun landscapeAndPosterFitWithoutCroppingOrStretching() {
        val size = CinemaBackdropSize(1000, 400)
        val landscape = cinemaArtBounds(size, 1600, 400, false)
        assertEquals(320f, landscape.left, .01f)
        assertEquals(115f, landscape.top, .01f)
        assertEquals(1000f, landscape.right, .01f)
        assertEquals(285f, landscape.bottom, .01f)

        val poster = cinemaArtBounds(size, 200, 400, false)
        assertEquals(CinemaArtBounds(800f, 0f, 1000f, 400f), poster)
        assertEquals(CinemaArtBounds(0f, 0f, 200f, 400f),
            cinemaArtBounds(size, 200, 400, true))
    }
}
