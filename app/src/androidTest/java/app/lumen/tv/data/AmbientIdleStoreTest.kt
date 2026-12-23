package app.lumen.tv.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.test.platform.app.InstrumentationRegistry
import app.lumen.tv.domain.*
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AmbientIdleStoreTest {
    @Test fun unsetUnknownAndMalformedIntervalsAreOffAndExplicitChoicePersistsSeparately() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "lumen-idle-test-").toFile()
        val job = SupervisorJob()
        val raw = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            File(dir, "synthetic.preferences_pb")
        }
        try {
            raw.edit {
                it[stringPreferencesKey("wallpaper")] = "coast"
                it[stringPreferencesKey("ambient_category")] = "fine-art"
                it[stringPreferencesKey("ambient_order")] = "shuffle"
            }
            val store = PreferencesStore(raw)
            val previous = store.state.first()
            assertEquals(AmbientIdleDelay.Off, previous.ambient.idle)
            val key = stringPreferencesKey("ambient_idle_delay")
            raw.edit { it[key] = "unexpected" }
            assertEquals(previous, store.state.first())
            raw.edit {
                it.remove(key)
                it[booleanPreferencesKey("ambient_idle_delay")] = true
            }
            assertEquals(previous, store.state.first())
            store.editAmbient(AmbientPreferenceEdit.Idle(AmbientIdleDelay.FiveMinutes))
            val reloaded = PreferencesStore(raw).state.first()
            assertEquals(previous.withAmbientEdit(AmbientPreferenceEdit.Idle(AmbientIdleDelay.FiveMinutes)), reloaded)
            assertEquals("5m", raw.data.first()[key])
            store.setWallpaperRotation(WallpaperRotation.Off)
            assertEquals("5m", raw.data.first()[key])
            val withRotationOff = previous.copy(wallpaperRotation = WallpaperRotation.Off)
            assertEquals(withRotationOff.withAmbientEdit(AmbientPreferenceEdit.Idle(AmbientIdleDelay.FiveMinutes)),
                store.state.first())
            // Disabling idle must retain the *new* explicit Home rotation,
            // not the previously observed Hourly default.
            store.editAmbient(AmbientPreferenceEdit.Idle(AmbientIdleDelay.Off))
            assertEquals(withRotationOff, store.state.first())
        } finally {
            job.cancelAndJoin()
            dir.deleteRecursively()
        }
    }
}
