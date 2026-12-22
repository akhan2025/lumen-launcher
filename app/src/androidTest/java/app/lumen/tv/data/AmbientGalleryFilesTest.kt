package app.lumen.tv.data

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import app.lumen.tv.domain.WallpaperChoice
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class AmbientGalleryFilesTest {
    @Test fun invalidOrWrongFormatRejectedAndLargeJpegDownsampled() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = requireNotNull(context.getExternalFilesDir(null))
        val choice = WallpaperChoice.Bierstadt
        val photo = File(root, requireNotNull(choice.filePath))
        val sidecar = File(root, "wallpapers/${choice.id}.credit.txt")
        assumeTrue(!photo.exists() && !sidecar.exists())
        try {
            requireNotNull(photo.parentFile).mkdirs()
            photo.writeText("not an image")
            assertFalse(choice in AmbientGalleryFiles.installed(context))
            assertNull(AmbientGalleryFiles.load(context, choice))
            val bitmap = Bitmap.createBitmap(2048, 1024, Bitmap.Config.ARGB_8888)
            try {
                photo.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 90, it)) }
                assertNull(AmbientGalleryFiles.load(context, choice))
                photo.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            } finally { bitmap.recycle() }
            sidecar.writeText("Local artist")
            val frame = requireNotNull(AmbientGalleryFiles.load(context, choice))
            assertEquals(1920, frame.image.width)
            assertEquals(960, frame.image.height)
            assertEquals("Local artist", frame.credit)
            assertTrue(choice in AmbientGalleryFiles.installed(context))
        } finally {
            photo.delete()
            sidecar.delete()
        }
    }
}
