package app.lumen.tv.data

import android.graphics.BitmapFactory
import app.lumen.tv.domain.*
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.json.JSONException

/** Only retained by an active gallery experience; never a process-wide
 * cache. Bytes are immutable to callers and exact equality is required before
 * reusing the parsed metadata. Discovery of photo files is a separate check. */
internal class AmbientManifestSnapshot private constructor(
    private val manifestBytes: ByteArray,
    val entries: List<AmbientCatalogEntry>,
) {
    companion object {
        fun fromBytes(bytes: ByteArray, previous: AmbientManifestSnapshot?): AmbientManifestSnapshot {
            require(bytes.size in 1..AmbientCatalogMaxBytes)
            return previous?.takeIf { it.manifestBytes.contentEquals(bytes) }
                ?: AmbientManifestSnapshot(bytes.copyOf(), AmbientCatalogFiles.decode(bytes))
        }
    }
}

internal data class AmbientCatalogScan(
    val entries: List<AmbientCatalogEntry> = emptyList(),
    val manifest: AmbientManifestSnapshot? = null,
)

/** Private app-scoped manifest and JPEGs only. No arbitrary paths or URLs.
 * Discovery uses size and header checks; selected images must additionally
 * match their digest before any pixels or manifest attribution are presented. */
internal object AmbientCatalogFiles {
    fun installed(root: File): List<AmbientCatalogEntry> = scan(root).entries

    fun scan(root: File, previous: AmbientManifestSnapshot? = null): AmbientCatalogScan {
        val base = try { root.canonicalFile } catch (_: IOException) { return AmbientCatalogScan() }
            catch (_: SecurityException) { return AmbientCatalogScan() }
        val manifest = ambientTrace("lumen.ambient.manifest") {
            val file = sourceFromBase(base, "ambient/catalog.json") ?: return AmbientCatalogScan()
            val bytes = readBounded(file, AmbientCatalogMaxBytes) ?: return AmbientCatalogScan()
            AmbientManifestSnapshot.fromBytes(bytes, previous)
        }
        // Never cache this result: even an unchanged manifest can lose files
        // or have their content replaced. Every scan visits current headers.
        val entries = ambientTrace("lumen.ambient.headers") {
            manifest.entries.filter { entry ->
                val photo = sourceFromBase(base, entry.filePath) ?: return@filter false
                photo.length() == entry.byteSize.toLong() && jpegHeader(photo, entry.byteSize, false)
            }
        }
        return AmbientCatalogScan(entries, manifest)
    }

    /** Use exactly the hashed bytes as the decoder source, rather than opening
     * a path again after verification. Reject replaced or partially imported art. */
    fun verifiedPhoto(root: File, entry: AmbientCatalogEntry): ByteArray? =
        verified(root, entry.filePath, entry.byteSize, entry.sha256, AmbientJpegMaxBytes)

    fun verifiedThumbnail(root: File, entry: AmbientCatalogEntry): ByteArray? {
        val bytes = entry.thumbnailByteSize ?: return null
        val hash = entry.thumbnailSha256 ?: return null
        return verified(root, entry.thumbnailPath, bytes, hash, AmbientThumbnailMaxBytes)
    }

    private fun verified(root: File, path: String, expectedBytes: Int, hash: String, limit: Int): ByteArray? {
        if (expectedBytes !in 1 until limit) return null
        val file = source(root, path) ?: return null
        val bytes = readExact(file, expectedBytes) ?: return null
        if (bytes.size < 4 ||
            bytes[0] != 0xff.toByte() || bytes[1] != 0xd8.toByte() ||
            bytes[bytes.lastIndex - 1] != 0xff.toByte() || bytes.last() != 0xd9.toByte()) return null
        // Compare each digest nibble directly to the validated manifest hex.
        // Avoid 32 allocations/locale-formatting calls on every verification.
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return bytes.takeIf { sha256HexMatches(digest, hash) }
    }

    // Canonical equality (not only prefix containment) rejects aliases and
    // symlinked intermediates, even when they point into the app's own files.
    internal fun source(root: File, path: String): File? = try {
        sourceFromBase(root.canonicalFile, path)
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private fun sourceFromBase(base: File, path: String): File? = try {
        val expected = File(base, path).absoluteFile
        val actual = expected.canonicalFile
        actual.takeIf { actual == expected && actual.path.startsWith(base.path + File.separator) &&
            actual.isFile && actual.length() > 0 }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    /** Manifest-bound bytes have a known length: allocate once, read exactly
     * that many bytes, then probe EOF. A concurrent truncation or growth is
     * rejected, even if the observed file length matched just before open. */
    private fun readExact(file: File, expectedBytes: Int): ByteArray? {
        return try {
            if (file.length() != expectedBytes.toLong()) return null
            val bytes = ByteArray(expectedBytes)
            file.inputStream().use { stream ->
                var count = 0
                while (count < bytes.size) {
                    val n = stream.read(bytes, count, bytes.size - count)
                    if (n <= 0) return null
                    count += n
                }
                if (stream.read() != -1) return null
            }
            bytes
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    internal fun readBounded(file: File, maxBytes: Int): ByteArray? = try {
        if (file.length() !in 1L..maxBytes.toLong()) null
        else {
            val bytes = ByteArray(maxBytes + 1)
            val read = file.inputStream().use { stream ->
                var count = 0
                while (count < bytes.size) {
                    val n = stream.read(bytes, count, bytes.size - count)
                    if (n <= 0) break
                    count += n
                }
                count
            }
            if (read !in 1..maxBytes) null else bytes.copyOf(read)
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    /** Cap header I/O independently of the size observed before opening. */
    private fun jpegHeader(file: File, byteLimit: Int, thumbnail: Boolean): Boolean = try {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        file.inputStream().use { input ->
            BitmapFactory.decodeStream(LimitedInput(input, byteLimit), null, options)
        }
        options.outMimeType == "image/jpeg" && validDimensions(options.outWidth, options.outHeight, thumbnail)
    } catch (_: IOException) {
        false
    } catch (_: RuntimeException) {
        false
    }

    internal fun validDimensions(width: Int, height: Int, thumbnail: Boolean): Boolean =
        width > 0 && height > 0 && width.toLong() * height <= AmbientJpegMaxPixels &&
            (!thumbnail || (width <= 320 && height <= 320))

    private class LimitedInput(input: InputStream, private var remaining: Int) : FilterInputStream(input) {
        override fun read(): Int =
            if (remaining <= 0) -1 else super.read().also { if (it >= 0) remaining-- }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (remaining <= 0) return -1
            return super.read(buffer, offset, minOf(length, remaining)).also {
                if (it > 0) remaining -= it
            }
        }

        override fun skip(count: Long): Long = super.skip(minOf(count, remaining.toLong())).also {
            remaining -= it.toInt()
        }

        override fun available(): Int = minOf(super.available(), remaining)
        override fun markSupported(): Boolean = false
    }

    internal fun decode(bytes: ByteArray): List<AmbientCatalogEntry> {
        if (bytes.size !in 1..AmbientCatalogMaxBytes) return emptyList()
        val text = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: IOException) {
            return emptyList()
        }
        // Bound recursive JSON parsing (even ignored fields) before org.json
        // allocates a nested tree. This is not a substitute for JSON parsing.
        if (!boundedJson(text)) return emptyList()
        return try {
            val tokenizer = JSONTokener(text)
            val document = tokenizer.nextValue() as? JSONObject ?: return emptyList()
            if (tokenizer.nextClean() != '\u0000' || document.opt("version") != 1) return emptyList()
            val entries = document.opt("entries") as? JSONArray ?: return emptyList()
            if (entries.length() > AmbientCatalogMaxEntries) return emptyList()
            val records = (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
            val repeatedIds = records.mapNotNull { it.opt("id") as? String }.groupingBy { it }
                .eachCount().filterValues { it > 1 }.keys
            records.mapNotNull { record ->
                val slug = record.opt("id") as? String ?: return@mapNotNull null
                if (slug in repeatedIds) return@mapNotNull null
                val title = record.opt("title") as? String ?: return@mapNotNull null
                val category = record.opt("category") as? String ?: return@mapNotNull null
                val byteSize = record.opt("bytes") as? Int ?: return@mapNotNull null
                val hash = record.opt("sha256") as? String ?: return@mapNotNull null
                // Optional fields must have their declared types when present.
                val creator = if (record.has("creator")) record.opt("creator") as? String
                    ?: return@mapNotNull null else null
                val credit = if (record.has("credit")) record.opt("credit") as? String
                    ?: return@mapNotNull null else null
                val thumbSize = if (record.has("thumbnailBytes")) record.opt("thumbnailBytes") as? Int
                    ?: return@mapNotNull null else null
                val thumbHash = if (record.has("thumbnailSha256")) record.opt("thumbnailSha256") as? String
                    ?: return@mapNotNull null else null
                ambientCatalogEntry(slug, title, creator, category, credit, byteSize, hash, thumbSize, thumbHash)
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    private fun boundedJson(text: String): Boolean {
        var depth = 0
        var quoted = false
        var escaped = false
        for (char in text) {
            if (quoted) {
                if (escaped) escaped = false
                else if (char == '\\') escaped = true
                else if (char == '"') quoted = false
            } else when (char) {
                '"' -> quoted = true
                // Android's JSON parser accepts single-quoted strings and
                // comments; deny them here to keep depth checks unambiguous.
                '\'', '/', '#' -> return false
                '{', '[' -> if (++depth > 6) return false
                '}', ']' -> if (--depth < 0) return false
            }
        }
        return !quoted && depth == 0
    }
}
