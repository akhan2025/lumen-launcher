package app.lumen.tv.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import app.lumen.tv.domain.WallpaperChoice
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WallpaperBackgroundTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun essentialBakesTheSameDarkWashIntoAnOpaquePhoto() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val jpeg = File.createTempFile("synthetic-wallpaper-", ".jpg", context.cacheDir)
        try {
            val source = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
            source.eraseColor(Color.rgb(190, 150, 120))
            jpeg.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            source.recycle()

            val normal = checkNotNull(decodeWallpaper(jpeg, false)).asAndroidBitmap()
            val dimmed = checkNotNull(decodeWallpaper(jpeg, true)).asAndroidBitmap()
            assertEquals(normal.width, dimmed.width)
            assertEquals(normal.height, dimmed.height)
            assertFalse(dimmed.hasAlpha())
            assertEquals(Bitmap.Config.ARGB_8888, dimmed.config)
            val color = normal.getPixel(45, 10)
            val result = dimmed.getPixel(45, 10)
            // Compare the prior two gradients followed by the same 82% wash.
            // Allow RGB565 quantization in the normal (low-RAM) decoder.
            fun expected(channel: Int, tint: Int) = (channel * .18f + tint * .82f).roundToInt()
            assertTrue(abs(Color.red(result) - expected(Color.red(color), 0x0B)) <= 5)
            assertTrue(abs(Color.green(result) - expected(Color.green(color), 0x10)) <= 5)
            assertTrue(abs(Color.blue(result) - expected(Color.blue(color), 0x15)) <= 5)
        } finally {
            jpeg.delete()
        }
    }

    @Test fun firstDrawObserverReportsOnlyEachVisibleImageRevision() {
        val image = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).asImageBitmap()
        val frame = mutableStateOf(WallpaperBackdropState(WallpaperChoice.Alpine, image, selectionRevision = 1L))
        val size = mutableStateOf(96.dp)
        val events = ConcurrentLinkedQueue<Pair<WallpaperChoice, Long>>()
        val observer: (WallpaperChoice, Long) -> Unit = { choice, revision -> events.add(choice to revision); Unit }
        ui.setContent {
            CompositionLocalProvider(LocalWallpaperDrawObserver provides observer) {
                WallpaperBackdrop(frame.value, Modifier.size(size.value))
            }
        }
        ui.waitUntil(5_000L) { events.size == 1 }
        ui.runOnIdle { size.value = 112.dp }
        ui.waitForIdle()
        assertEquals(listOf(WallpaperChoice.Alpine to 1L), events.toList())

        // Re-selecting from the bounded previous-image cache can reuse the
        // exact bitmap but still needs a distinct measured request revision.
        ui.runOnIdle { frame.value = frame.value.copy(selectionRevision = 2L) }
        ui.waitUntil(5_000L) { events.size == 2 }
        assertEquals(listOf(WallpaperChoice.Alpine to 1L, WallpaperChoice.Alpine to 2L), events.toList())
    }
}
