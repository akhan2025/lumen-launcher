package app.lumen.tv.data

import app.lumen.tv.domain.ShelfContent
import app.lumen.tv.domain.WatchNextItem
import app.lumen.tv.domain.artworkKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkRulesTest {
    private val poster = "https://media.example.com/poster.jpg?published=token"
    private val thumbnail = "content://tv.example/thumb/10"

    @Test fun localArtworkPrecedesOnlineAndOnlineCanBeTurnedOff() {
        assertEquals(listOf(thumbnail, poster), publishedArtworkUris(poster, thumbnail, true))
        assertEquals(listOf(thumbnail), publishedArtworkUris(poster, thumbnail, false))
        assertEquals(emptyList<String>(), publishedArtworkUris(poster, null, false))
    }

    @Test fun validProviderReferencesAreDeduplicatedAndRetainExactQuery() {
        assertEquals(listOf(poster), publishedArtworkUris(poster, poster, true))
        assertEquals(listOf(poster, "https://cdn.example.com:443/thumb.jpg"),
            publishedArtworkUris(poster, "https://cdn.example.com:443/thumb.jpg", true))
        assertEquals(listOf("android.resource://publisher.example/42"),
            publishedArtworkUris("android.resource://publisher.example/42", null, false))
    }

    @Test fun malformedCleartextCredentialedNonstandardAndLocalNetworkHostsAreRejected() {
        val disallowed = listOf("http://media.example.com/poster.jpg", "file:///etc/host", "data:image/png;base64,test",
            "https://user:secret@media.example.com/p.jpg", "https://media.example.com:8443/p.jpg",
            "https://127.0.0.1/p.jpg", "https://[::1]/p.jpg", "https://localhost/p.jpg",
            "https://tv.local/p.jpg", "https://host.home.arpa/p.jpg", "https:/nohost.jpg",
            "https://media.example.com/space here.jpg", "content://10@publisher.example/a")
        for (uri in disallowed) assertEquals(uri, emptyList<String>(), publishedArtworkUris(uri, null, true))
    }

    @Test fun failedImagesCanRetryAfterTheirShortCacheWindow() {
        assertTrue(failureStillCached(59_999, 60_000))
        assertFalse(failureStillCached(60_000, 60_000))
        assertFalse(failureStillCached(60_001, 60_000))
    }

    @Test fun imageIdentitySurvivesProgressRefreshButNotUriChanges() {
        val item = WatchNextItem(1, "publisher", "Title", null, poster, 100, 0, "app://watch", 0, thumbnail)
        val refreshed = item.copy(positionMs = 50, lastEngagementMs = 1, title = "New title")
        assertEquals(item.artworkKey(), refreshed.artworkKey())
        assertEquals(ShelfContent.Program(item).artworkKey(), ShelfContent.Program(refreshed).artworkKey())
        assertNotEquals(item.artworkKey(), item.copy(posterUri = "https://media.example.com/change.jpg").artworkKey())
        assertNotEquals(item.artworkKey(), item.copy(thumbnailUri = null).artworkKey())
    }
}
