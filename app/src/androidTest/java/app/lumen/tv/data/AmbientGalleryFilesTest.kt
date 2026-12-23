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

    @Test fun representativeReuseReverifiesBothSourcesAndCompleteMetadata() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = requireNotNull(context.getExternalFilesDir(null))
        val folder = File(root, "ambient")
        assumeTrue(!folder.exists())
        check(folder.mkdir())
        try {
            val photo = File(folder, "reuse-fixture.jpg")
            val thumbs = File(folder, "thumbs")
            check(thumbs.mkdir())
            val thumbnail = File(thumbs, photo.name)
            fun jpeg(file: File, width: Int, height: Int, color: Int): ByteArray {
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(color)
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
                    return file.readBytes()
                } finally { bitmap.recycle() }
            }
            fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val originalBytes = jpeg(photo, 640, 360, 0xff334455.toInt())
            val thumbnailBytes = jpeg(thumbnail, 160, 90, 0xff667788.toInt())
            val entry = requireNotNull(ambientCatalogEntry("reuse-fixture", "Synthetic fixture", "Fixture",
                "landscapes", "Initial caption", originalBytes.size, hash(originalBytes),
                thumbnailBytes.size, hash(thumbnailBytes)))
            val first = requireNotNull(AmbientGalleryFiles.representative(context, entry))
            assertTrue(first.sourceIsThumbnail)
            assertSame(first, AmbientGalleryFiles.representative(context, entry, first))

            // A different manifest record, even with identical image bytes,
            // must not silently reuse the old artwork identity or attribution.
            val editedCredit = entry.copy(credit = "New caption")
            val updated = requireNotNull(AmbientGalleryFiles.representative(context, editedCredit, first))
            assertNotSame(first, updated)
            assertEquals(editedCredit, updated.entry)

            fun corruptSameSize(file: File, bytes: ByteArray) {
                val modified = file.lastModified()
                file.writeBytes(bytes.copyOf().apply {
                    this[lastIndex - 2] = (this[lastIndex - 2].toInt() xor 1).toByte()
                })
                // Preserve mtime where supported; no verification relies on it.
                file.setLastModified(modified)
                assertEquals(bytes.size.toLong(), file.length())
            }

            corruptSameSize(photo, originalBytes)
            assertNull(AmbientGalleryFiles.representative(context, entry, first))
            assertNull(AmbientGalleryFiles.load(context, entry))
            photo.writeBytes(originalBytes)
            // Neither actual pixels nor an old preview should survive a
            // thumbnail replacement whose bytes no longer match its digest.
            corruptSameSize(thumbnail, thumbnailBytes)
            val fallback = requireNotNull(AmbientGalleryFiles.representative(context, entry, first))
            assertFalse(fallback.sourceIsThumbnail)
            assertNotSame(first, fallback)
            assertEquals(320, fallback.image.width)
            assertSame(fallback, AmbientGalleryFiles.representative(context, entry, fallback))
            thumbnail.writeBytes(thumbnailBytes)
            val recovered = requireNotNull(AmbientGalleryFiles.representative(context, entry, fallback))
            assertTrue(recovered.sourceIsThumbnail)
            assertNotSame(fallback, recovered)
            photo.delete()
            assertNull(AmbientGalleryFiles.representative(context, entry, recovered))
        } finally {
            folder.deleteRecursively()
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
