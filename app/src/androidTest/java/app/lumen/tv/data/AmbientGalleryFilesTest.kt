package app.lumen.tv.data

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import app.lumen.tv.domain.*
import java.security.MessageDigest
import org.json.JSONObject
import org.json.JSONArray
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

    @Test fun expandedCatalogValidatesIdentityBeforeAttributionAndFitsPreview() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = requireNotNull(context.getExternalFilesDir(null))
        val folder = File(root, "ambient")
        assumeTrue(!folder.exists())
        check(folder.mkdir())
        try {
            val photo = File(folder, "fixture.jpg")
            val bitmap = Bitmap.createBitmap(2048, 1024, Bitmap.Config.ARGB_8888)
            try {
                photo.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            } finally { bitmap.recycle() }
            val original = photo.readBytes()
            val hash = MessageDigest.getInstance("SHA-256").digest(original)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val entry = JSONObject().put("id", "fixture").put("title", "Synthetic landscape")
                .put("creator", "Fixture artist").put("category", "landscapes")
                .put("credit", "Synthetic test only").put("bytes", original.size).put("sha256", hash)
            val manifest = File(folder, "catalog.json")
            fun publish(vararg records: JSONObject) {
                manifest.writeText(JSONObject().put("version", 1)
                    .put("entries", JSONArray(records.toList())).toString())
            }
            val missing = JSONObject(entry.toString()).put("id", "missing")
            val unsafe = JSONObject(entry.toString()).put("id", "../outside")
            publish(missing, unsafe, entry)
            val catalog = AmbientGalleryFiles.installed(context).filterIsInstance<AmbientCatalogEntry>()
            val custom = catalog.single()
            assertEquals("local:fixture", custom.id)
            assertEquals(AmbientCategory.Landscapes, custom.ambientCategory())
            assertEquals(WallpaperChoice.Gradient, WallpaperChoice.fromId(custom.id))
            val image = requireNotNull(AmbientGalleryFiles.load(context, custom))
            assertEquals("Synthetic test only", image.credit)
            assertEquals(1920, image.image.width)
            assertEquals(960, image.image.height)
            val thumbnail = requireNotNull(AmbientGalleryFiles.thumbnail(context, custom))
            assertEquals(320, thumbnail.width)
            assertEquals(160, thumbnail.height)

            // The same filename and byte count must not re-use previous
            // creator/credit for replacement bytes.
            photo.writeBytes(original.copyOf().apply { this[lastIndex - 2] = (this[lastIndex - 2].toInt() xor 1).toByte() })
            assertNull(AmbientGalleryFiles.load(context, custom))
            assertNull(AmbientGalleryFiles.thumbnail(context, custom))
            photo.writeBytes(original)
            publish(entry, entry)
            assertTrue(AmbientGalleryFiles.installed(context).none { it is AmbientCatalogEntry })
            publish(entry)
            photo.delete()
            assertTrue(AmbientGalleryFiles.installed(context).none { it is AmbientCatalogEntry })
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun legacyDiscoveryHandlesMissingDirectoryAndChecksCurrentJpegHeaders() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File.createTempFile("legacy-discovery", ".fixture", context.cacheDir)
        check(root.delete() && root.mkdir())
        try {
            assertEquals(listOf(WallpaperChoice.Gradient), WallpaperFiles.available(null))
            assertEquals(listOf(WallpaperChoice.Gradient), WallpaperFiles.available(root))
            val folder = File(root, "wallpapers")
            folder.writeText("not a directory")
            assertEquals(listOf(WallpaperChoice.Gradient), WallpaperFiles.available(root))
            check(folder.delete() && folder.mkdir())
            assertEquals(listOf(WallpaperChoice.Gradient), WallpaperFiles.available(root))
            val file = File(root, requireNotNull(WallpaperChoice.Alpine.filePath))
            file.writeText("not a JPEG")
            assertEquals(listOf(WallpaperChoice.Gradient), WallpaperFiles.available(root))
            val bitmap = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
            try {
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 90, it)) }
                assertEquals(listOf(WallpaperChoice.Gradient), WallpaperFiles.available(root))
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            } finally { bitmap.recycle() }
            assertEquals(listOf(WallpaperChoice.Gradient, WallpaperChoice.Alpine), WallpaperFiles.available(root))
            check(file.delete())
            assertEquals(listOf(WallpaperChoice.Gradient), WallpaperFiles.available(root))
            check(folder.delete())
            assertEquals(listOf(WallpaperChoice.Gradient), WallpaperFiles.available(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun catalogParserRejectsOversizeDepthInvalidUtf8AndUnknownVersion() {
        assertTrue(AmbientCatalogFiles.decode(ByteArray(AmbientCatalogMaxBytes + 1)).isEmpty())
        assertTrue(AmbientCatalogFiles.decode(byteArrayOf(0xff.toByte())).isEmpty())
        assertTrue(AmbientCatalogFiles.decode(
            ("{\"version\":1,\"entries\":" + "[".repeat(20) + "]".repeat(20) + "}").toByteArray()).isEmpty())
        assertTrue(AmbientCatalogFiles.decode("""{"version":99,"entries":[]}""".toByteArray()).isEmpty())
    }
}
