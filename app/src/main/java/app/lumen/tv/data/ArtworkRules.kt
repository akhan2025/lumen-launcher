package app.lumen.tv.data

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/** Only use provider-published image references, never resolve a title through an external API. */
@Suppress("DEPRECATION") // Keep the pure rules compatible with the offline host test compiler.
internal fun publishedArtworkUris(poster: String?, thumbnail: String?, allowOnline: Boolean): List<String> {
    val parsed = listOfNotNull(poster, thumbnail).distinct().mapNotNull { raw ->
        if (raw.length > 8_192) return@mapNotNull null
        val uri = try { URI(raw) } catch (_: URISyntaxException) { return@mapNotNull null }
        if (uri.isOpaque || uri.rawUserInfo != null || uri.rawAuthority?.contains('@') == true) return@mapNotNull null
        when (uri.scheme?.toLowerCase(Locale.ROOT)) {
            "content", "android.resource" -> raw.takeIf { !uri.rawAuthority.isNullOrBlank() }?.let { it to 0 }
            "https" -> raw.takeIf { allowOnline && isAllowedHttpsArtwork(uri) }?.let { it to 1 }
            else -> null
        }
    }
    // Prefer local references whenever possible. Preserve poster-before-thumbnail order within each group.
    return parsed.sortedBy { it.second }.map { it.first }
}

@Suppress("DEPRECATION")
private fun isAllowedHttpsArtwork(uri: URI): Boolean {
    val host = uri.host?.toLowerCase(Locale.ROOT)?.trimEnd('.') ?: return false
    return uri.port in listOf(-1, 443) && uri.rawFragment == null &&
        host.contains('.') && host.any { it in 'a'..'z' } &&
        !host.endsWith(".local") && !host.endsWith(".localhost") && !host.endsWith(".internal") &&
        !host.endsWith(".home.arpa") && ':' !in host && '[' !in host
}

internal fun failureStillCached(now: Long, retryAt: Long): Boolean = now < retryAt
