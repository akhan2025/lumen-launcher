package app.lumen.tv.ui

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class CinemaBackdropRasterTest {
    @Test fun staticRasterPreservesPosterAndDarkTextSideWithoutMutatingArtwork() {
        val source = Bitmap.createBitmap(20, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.RED)
        }
        try {
            assertNull(renderCinemaBackdrop(source, CinemaBackdropSize(1281, 120), .55f, false))
            val raster = checkNotNull(renderCinemaBackdrop(source, CinemaBackdropSize(240, 120), .55f, false))
            try {
                assertEquals(240, raster.width)
                assertEquals(120, raster.height)
                assertFalse(raster.hasAlpha())
                // The left side stays opaque Cinema ink even with a bright poster.
                assertEquals(Color.rgb(14, 22, 31), raster.getPixel(12, 48))
                // The full 60px-wide poster image stays at the right edge;
                // above the vertical scrim its red source remains recognizable.
                assertTrue(Color.red(raster.getPixel(236, 48)) > 210)
                // Immediately outside the fitted poster, art is never stretched.
                assertTrue(Color.red(raster.getPixel(168, 48)) < 70)
                assertEquals(Color.RED, source.getPixel(10, 20))
            } finally {
                raster.recycle()
            }
        } finally {
            source.recycle()
        }
    }
}
