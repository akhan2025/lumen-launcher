package app.lumen.tv.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.test.platform.app.InstrumentationRegistry
import app.lumen.tv.domain.*
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Uses only a new, isolated cache-file DataStore, never launcher preferences. */
class AmbientExhibitionStoreTest {
    private val exhibitionsKey = stringPreferencesKey("ambient_exhibitions")

    private suspend fun withTemporaryStore(test: suspend (androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>, PreferencesStore) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "lumen-exhibition-test-").toFile()
        val job = SupervisorJob()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            File(dir, "synthetic.preferences_pb")
        }
        try {
            test(store, PreferencesStore(store))
        } finally {
            job.cancelAndJoin()
            dir.deleteRecursively() // freshly created, dedicated test cache only
        }
    }

    @Test fun legacyPreferencesSurviveCreationAndConcurrentMembershipEdits() = runBlocking {
        withTemporaryStore { raw, prefs ->
            raw.edit {
                it[stringPreferencesKey("wallpaper")] = "coast"
                it[stringPreferencesKey("wallpaper_rotation")] = "daily"
                it[longPreferencesKey("wallpaper_selection_revision")] = 21L
                it[stringPreferencesKey("home_preset")] = "cinema"
                it[stringPreferencesKey("ambient_category")] = "fine-art"
                it[stringPreferencesKey("ambient_order")] = "shuffle"
                it[stringPreferencesKey("ambient_interval")] = "2m"
                it[stringPreferencesKey("ambient_framing")] = "fill"
                it[stringPreferencesKey("ambient_caption")] = "hidden"
                it[booleanPreferencesKey("online_artwork")] = true
            }
            val old = prefs.state.first()
            assertTrue(old.ambient.exhibitions.isEmpty())
            assertEquals(AmbientExhibitionStorageStatus.Ready, old.ambient.exhibitionStorageStatus)
            assertEquals(WallpaperChoice.Coast, old.wallpaper)
            assertEquals(HomePreset.Cinema, old.homePreset)
            assertEquals(AmbientPreferences(AmbientCategory.FineArt, AmbientOrder.Shuffle,
                AmbientInterval.TwoMinutes, AmbientFraming.Fill, AmbientCaption.Hidden), old.ambient)
            // Old/ordinary preference edits do not create or rewrite the key.
            prefs.setHomePreset(HomePreset.Essential)
            assertNull(raw.data.first()[exhibitionsKey])

            val installed = listOf(WallpaperChoice.Alpine, WallpaperChoice.Coast)
            prefs.editAmbientExhibition(AmbientExhibitionEdit.Create("one", "Art"), installed)
            coroutineScope {
                launch { prefs.editAmbientExhibition(AmbientExhibitionEdit.Membership("one", "alpine", true), installed) }
                launch { prefs.editAmbientExhibition(AmbientExhibitionEdit.Membership("one", "coast", true), installed) }
                launch { prefs.editAmbient(AmbientPreferenceEdit.Order(AmbientOrder.Ordered)) }
            }
            // Independent transactions read and update the latest saved data.
            val reloaded = PreferencesStore(raw).state.first()
            val exhibition = reloaded.ambient.exhibitions.single()
            assertEquals(setOf("alpine", "coast"), exhibition.artworkIds.toSet())
            assertEquals(old.copy(homePreset = HomePreset.Essential,
                ambient = old.ambient.copy(order = AmbientOrder.Ordered, exhibitions = listOf(exhibition))), reloaded)
            val encoded = raw.data.first()[exhibitionsKey]
            prefs.setWallpaperRotation(WallpaperRotation.Off)
            assertEquals(encoded, raw.data.first()[exhibitionsKey])
        }
    }

    @Test fun unsupportedOrCorruptStoredValueIsNotSilentlyOverwritten() = runBlocking {
        withTemporaryStore { raw, prefs ->
            val values = listOf("""{"version":9,"exhibitions":[]}""", "malformed", "x".repeat(256 * 1024 + 1))
            for (original in values) {
                raw.edit { it[exhibitionsKey] = original }
                val read = prefs.state.first().ambient
                assertTrue(read.exhibitions.isEmpty())
                val expectedStatus = when {
                    original.startsWith("{") -> AmbientExhibitionStorageStatus.UnsupportedVersion
                    original.length > 256 * 1024 -> AmbientExhibitionStorageStatus.Oversized
                    else -> AmbientExhibitionStorageStatus.Malformed
                }
                assertEquals(expectedStatus, read.exhibitionStorageStatus)
                prefs.setHomePreset(HomePreset.Cinema)
                assertEquals(original, raw.data.first()[exhibitionsKey])
                try {
                    prefs.editAmbientExhibition(AmbientExhibitionEdit.Create("new", "New"), emptyList())
                    fail("Invalid/future document must not be overwritten by an edit")
                } catch (_: IllegalStateException) { }
                assertEquals(original, raw.data.first()[exhibitionsKey])
            }

            // A mismatched stored protobuf value type is fail-closed too.
            val wrongType = booleanPreferencesKey("ambient_exhibitions")
            raw.edit {
                it.remove(exhibitionsKey)
                it[wrongType] = true
            }
            val read = prefs.state.first()
            assertEquals(AmbientExhibitionStorageStatus.Malformed, read.ambient.exhibitionStorageStatus)
            assertTrue(read.ambient.exhibitions.isEmpty())
            prefs.setHomePreset(HomePreset.Gallery)
            assertEquals(true, raw.data.first()[wrongType])
        }
    }
}
