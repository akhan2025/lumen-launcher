package app.lumen.tv.domain

/** Shared identity for curated Home wallpapers and optional ambient-only artwork.
 * The latter deliberately cannot be selected as a Home wallpaper. */
sealed interface AmbientEntry {
    val id: String
    val label: String
    val artist: String?
}

internal const val AmbientCatalogMaxEntries = 512
internal const val AmbientCatalogMaxBytes = 256 * 1024
internal const val AmbientJpegMaxBytes = 3 * 1024 * 1024
internal const val AmbientThumbnailMaxBytes = 256 * 1024
internal const val AmbientJpegMaxPixels = 24_000_000L

internal data class AmbientCatalogEntry(
    val slug: String,
    override val label: String,
    override val artist: String?,
    val category: AmbientCategory,
    val credit: String?,
    val byteSize: Int,
    val sha256: String,
    val thumbnailByteSize: Int?,
    val thumbnailSha256: String?,
) : AmbientEntry {
    override val id: String get() = "local:$slug"
    val filePath: String get() = "ambient/$slug.jpg"
    val thumbnailPath: String get() = "ambient/thumbs/$slug.jpg"
}

private val slugPattern = Regex("[a-z0-9][a-z0-9-]{0,63}")
private val hashPattern = Regex("[a-f0-9]{64}")

private fun catalogText(text: String, maxLength: Int): String? {
    val trimmed = text.trim()
    return trimmed.takeIf {
        it.isNotEmpty() && it.length <= maxLength &&
            it.codePoints().noneMatch { cp ->
                Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT.toInt() ||
                    Character.getType(cp) == Character.SURROGATE.toInt()
            }
    }
}

/** Metadata from a private manifest is still untrusted. Paths are derived only
 * from a validated slug, not supplied by the manifest. Both preview fields or
 * neither must be present. A hash binds attribution to the actual JPEG bytes. */
internal fun ambientCatalogEntry(
    slug: String,
    title: String,
    creator: String?,
    categoryId: String,
    credit: String?,
    bytes: Int,
    sha256: String,
    thumbnailBytes: Int?,
    thumbnailSha256: String?,
): AmbientCatalogEntry? {
    if (!slugPattern.matches(slug) || !hashPattern.matches(sha256) ||
        bytes !in 1 until AmbientJpegMaxBytes) return null
    val category = AmbientCategory.values().firstOrNull { it.id == categoryId && it != AmbientCategory.All }
        ?: return null
    val label = catalogText(title, 120) ?: return null
    val artist = creator?.let { catalogText(it, 120) ?: return null }
    val safeCredit = credit?.let { catalogText(it, 160) ?: return null }
    if ((thumbnailBytes == null) != (thumbnailSha256 == null)) return null
    if (thumbnailBytes != null && (thumbnailBytes !in 1 until AmbientThumbnailMaxBytes ||
            !hashPattern.matches(requireNotNull(thumbnailSha256)))) return null
    return AmbientCatalogEntry(slug, label, artist, category, safeCredit, bytes, sha256,
        thumbnailBytes, thumbnailSha256)
}

/** Compare a SHA-256 digest with canonical lowercase hex, without allocating
 * a formatted hex string. Every byte (including leading zeroes) is checked. */
internal fun sha256HexMatches(digest: ByteArray, expected: String): Boolean {
    if (digest.size != 32 || expected.length != 64) return false
    val hex = "0123456789abcdef"
    for (index in digest.indices) {
        val value = digest[index].toInt() and 0xff
        if (hex[value ushr 4] != expected[index * 2] ||
            hex[value and 0x0f] != expected[index * 2 + 1]) return false
    }
    return true
}
