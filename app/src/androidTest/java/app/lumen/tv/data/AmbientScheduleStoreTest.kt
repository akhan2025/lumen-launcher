package app.lumen.tv.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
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

class AmbientScheduleStoreTest {
    private val key = stringPreferencesKey("ambient_schedule")
    private val one = AmbientScheduleRule("one", WeekdayAmbientScheduleDays, 22 * 60, 6 * 60,
        AmbientScheduleTarget.Category(AmbientCategory.FineArt))
    private val two = AmbientScheduleRule("two", WeekendAmbientScheduleDays, 0, 0,
        AmbientScheduleTarget.Exhibition("salon"))

    private suspend fun temporary(test: suspend (DataStore<Preferences>, PreferencesStore) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "lumen-schedule-test-").toFile()
        val job = SupervisorJob()
        val raw = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            File(dir, "synthetic.preferences_pb")
        }
        try {
            test(raw, PreferencesStore(raw))
        } finally {
            job.cancelAndJoin()
            dir.deleteRecursively()
        }
    }

    @Test fun codecMigratesMissingPreservesPriorityAndRejectsMalformedTypedDocuments() {
        assertEquals(AmbientScheduleDocument(), decodeAmbientSchedule(null))
        val valid = AmbientSchedule(true, listOf(one, two))
        assertEquals(AmbientScheduleDocument(valid), decodeAmbientSchedule(encodeAmbientSchedule(valid)))
        val wrong = listOf(
            """{"version":1,"enabled":true,"rules":[],"unknown":[]}""",
            """{"version":1,"enabled":"true","rules":[]}""",
            """{"version":1,"enabled":true,"enabled":false,"rules":[]}""",
            """{"version":1.0,"enabled":true,"rules":[]}""",
            """{"version":1,"enabled":true,"rules":[{"id":"a","days":127,"startMinute":0,"endMinute":1,"category":"unknown"}]}""",
            """{"version":1,"enabled":true,"rules":[{"id":"a","days":0,"startMinute":0,"endMinute":1,"category":"all"}]}""",
            """{"version":1,"enabled":true,"rules":[{"id":"a","days":127,"startMinute":0,"endMinute":1440,"category":"all"}]}""",
            """{"version":1,"enabled":true,"rules":[{"id":"a","days":127,"startMinute":0,"endMinute":1,"category":"all","exhibition":"salon"}]}""",
            """{"version":1,"enabled":true,"rules":[{"id":"../unsafe","days":127,"startMinute":0,"endMinute":1,"exhibition":"salon"}]}""",
            """{"version":1,"enabled":true,"rules":[{"id":"a","days":127,"startMinute":0,"endMinute":1,"category":"all"},{"id":"a","days":127,"startMinute":0,"endMinute":1,"category":"all"}]}""",
            """{"version":1,"enabled":true,"rules":[]} trailing""",
        )
        wrong.forEach { bad ->
            assertEquals(bad, AmbientScheduleStorageStatus.Malformed, decodeAmbientSchedule(bad).status)
        }
        assertEquals(AmbientScheduleStorageStatus.UnsupportedVersion,
            decodeAmbientSchedule("""{"version":2,"enabled":true,"rules":[]}""").status)
        assertEquals(AmbientScheduleStorageStatus.Oversized, decodeAmbientSchedule("é".repeat(8193)).status)
        val overLimit = """{"version":1,"enabled":true,"rules":[""" + (0..MaxAmbientScheduleRules).joinToString(",") {
            """{"id":"r$it","days":127,"startMinute":0,"endMinute":1,"category":"all"}"""
        } + "]}"
        assertEquals(AmbientScheduleStorageStatus.Oversized, decodeAmbientSchedule(overLimit).status)
    }

    @Test fun independentTransactionsPreserveOldPreferencesAndStableScheduleAcrossReload() = runBlocking {
        temporary { raw, prefs ->
            raw.edit {
                it[stringPreferencesKey("ambient_category")] = "wildlife"
                it[stringPreferencesKey("wallpaper")] = "monet"
                it[stringPreferencesKey("ambient_order")] = "shuffle"
            }
            val initial = prefs.state.first()
            assertEquals(AmbientSchedule(), initial.ambient.schedule)
            prefs.setHomePreset(HomePreset.Gallery)
            assertNull(raw.data.first()[key])
            coroutineScope {
                launch { prefs.editAmbient(AmbientPreferenceEdit.Schedule(AmbientScheduleEdit.Create(one))) }
                launch { prefs.editAmbient(AmbientPreferenceEdit.Schedule(AmbientScheduleEdit.Create(two))) }
                launch { prefs.editAmbient(AmbientPreferenceEdit.Schedule(AmbientScheduleEdit.Enable(true))) }
                launch { prefs.editAmbient(AmbientPreferenceEdit.Caption(AmbientCaption.Hidden)) }
                launch { prefs.editAmbientExhibition(AmbientExhibitionEdit.Create("salon", "Salon"), emptyList()) }
            }
            val reloaded = PreferencesStore(raw).state.first()
            assertTrue(reloaded.ambient.schedule.enabled)
            assertEquals(setOf(one, two), reloaded.ambient.schedule.rules.toSet())
            assertEquals("salon", reloaded.ambient.exhibitions.single().id)
            assertEquals(AmbientCategory.Wildlife, reloaded.ambient.category)
            assertEquals(AmbientCaption.Hidden, reloaded.ambient.caption)
            assertEquals(AmbientOrder.Shuffle, reloaded.ambient.order)
            assertEquals(WallpaperChoice.Monet, reloaded.wallpaper)
            val stored = raw.data.first()[key]
            prefs.setWallpaperRotation(WallpaperRotation.Daily)
            assertEquals(stored, raw.data.first()[key])
        }
    }

    @Test fun corruptionFutureVersionAndWrongTypeAreNotOverwrittenByOtherEdits() = runBlocking {
        temporary { raw, prefs ->
            val invalid = listOf("broken", """{"version":99,"enabled":true,"rules":[]}""", "x".repeat(16385))
            for (original in invalid) {
                raw.edit { it[key] = original }
                val read = prefs.state.first().ambient
                assertFalse(read.schedule.enabled)
                assertNotEquals(AmbientScheduleStorageStatus.Ready, read.scheduleStorageStatus)
                prefs.editAmbient(AmbientPreferenceEdit.Order(AmbientOrder.Ordered))
                assertEquals(original, raw.data.first()[key])
                try {
                    prefs.editAmbient(AmbientPreferenceEdit.Schedule(AmbientScheduleEdit.Enable(true)))
                    fail("Unrecognized schedule must not be overwritten")
                } catch (_: IllegalStateException) { }
                assertEquals(original, raw.data.first()[key])
            }
            val wrongType = booleanPreferencesKey("ambient_schedule")
            raw.edit {
                it.remove(key)
                it[wrongType] = true
            }
            assertEquals(AmbientScheduleStorageStatus.Malformed, prefs.state.first().ambient.scheduleStorageStatus)
            prefs.setHomePreset(HomePreset.Cinema)
            assertEquals(true, raw.data.first()[wrongType])
        }
    }
}
