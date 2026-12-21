package app.lumen.tv.data

import app.lumen.tv.domain.AppTile
import app.lumen.tv.domain.LaunchPreferences
import app.lumen.tv.domain.WallpaperChoice
import app.lumen.tv.domain.orderApps
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultAppDeclutterTest {
    private val timer = AppTile("com.sony.dtv.timers", "Timers", "timers/Activity")
    private val media = AppTile("com.sony.dtv.smartmediaapp", "Media Player", "media/Activity")
    private val tv = AppTile("com.sony.dtv.tvx", "TV", "tv/Activity")
    private val streaming = AppTile("com.netflix.ninja", "Netflix", "netflix/Activity")
    private val spotify = AppTile("com.spotify.tv.android", "Spotify", "spotify/Activity")
    private val store = AppTile("com.android.vending", "Play Store", "store/Activity")
    private val apps = listOf(timer, media, tv, streaming, spotify, store)

    @Test
    fun preexistingPreferencesHideDefaultUtilitiesButKeepPinnedAndStreamingApps() {
        val old = LaunchPreferences(
            pinned = listOf(timer.id),
            hidden = setOf("already-hidden"),
            wallpaper = WallpaperChoice.Forest,
            onlineArtwork = false,
        )
        val migrated = old.seedDefaultAppDeclutter(applied = false)
        assertEquals(listOf(timer, streaming, spotify, tv), orderApps(apps, null, migrated))
        assertEquals(old.pinned, migrated.pinned)
        assertEquals(WallpaperChoice.Forest, migrated.wallpaper)
        assertEquals(false, migrated.onlineArtwork)
        assertEquals(true, "already-hidden" in migrated.hidden)
    }

    @Test
    fun restoringADefaultAppPersistsAfterMigrationHasBeenApplied() {
        val seeded = LaunchPreferences(emptyList(), emptySet()).seedDefaultAppDeclutter(applied = false)
        val restored = seeded.withUnhiddenApp(media.id)
        assertEquals(restored, restored.seedDefaultAppDeclutter(applied = true))
        assertEquals(listOf(media, streaming, spotify, tv), orderApps(apps, null, restored))
    }
}
