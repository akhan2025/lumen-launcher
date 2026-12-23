package app.lumen.tv.data

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.lumen.tv.domain.HomePreset
import app.lumen.tv.domain.AmbientPreferenceEdit
import app.lumen.tv.domain.AmbientEntry
import app.lumen.tv.domain.AmbientExhibitionEdit
import app.lumen.tv.domain.AmbientExhibitionStorageStatus
import app.lumen.tv.domain.editAmbientExhibitions
import app.lumen.tv.domain.AmbientScheduleStorageStatus
import app.lumen.tv.domain.editAmbientSchedule
import app.lumen.tv.domain.AmbientPreferences
import app.lumen.tv.domain.AmbientIdleDelay
import app.lumen.tv.domain.withAmbientEdit
import app.lumen.tv.domain.AppCollection
import app.lumen.tv.domain.CollectionEdit
import app.lumen.tv.domain.ReorderDirection
import app.lumen.tv.domain.normalizeCollections
import app.lumen.tv.domain.withCollectionEdit
import app.lumen.tv.domain.withMovedFavorite
import app.lumen.tv.domain.LaunchPreferences
import app.lumen.tv.domain.WallpaperChoice
import app.lumen.tv.domain.WallpaperRotation
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private val PinnedApps = stringPreferencesKey("pinned_apps")
private val FavoriteApps = stringPreferencesKey("favorite_apps")
private val Collections = stringPreferencesKey("app_collections")
private val HiddenApps = stringSetPreferencesKey("hidden_apps")
private val Wallpaper = stringPreferencesKey("wallpaper")
private val Rotation = stringPreferencesKey("wallpaper_rotation")
private val WallpaperRevision = longPreferencesKey("wallpaper_selection_revision")
private val OnlineArtwork = booleanPreferencesKey("online_artwork")
private val Preset = stringPreferencesKey("home_preset")
private val AmbientCategory = stringPreferencesKey("ambient_category")
private val AmbientOrder = stringPreferencesKey("ambient_order")
private val AmbientInterval = stringPreferencesKey("ambient_interval")
private val AmbientFraming = stringPreferencesKey("ambient_framing")
private val AmbientCaption = stringPreferencesKey("ambient_caption")
private val AmbientIdle = stringPreferencesKey("ambient_idle_delay")
private val AmbientExhibitions = stringPreferencesKey("ambient_exhibitions")
private val AmbientScheduleKey = stringPreferencesKey("ambient_schedule")
private val DefaultAppDeclutterApplied = booleanPreferencesKey("default_apps_decluttered")

private object DefaultAppDeclutterMigration : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        currentData[DefaultAppDeclutterApplied] != true

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply {
            val updated = currentData.toLaunchPreferences()
                .seedDefaultAppDeclutter(applied = currentData[DefaultAppDeclutterApplied] == true)
            this[HiddenApps] = updated.hidden
            this[DefaultAppDeclutterApplied] = true
        }

    override suspend fun cleanUp() = Unit
}

private val Context.launchPreferencesDataStore by preferencesDataStore(
    name = "launcher",
    produceMigrations = { listOf(DefaultAppDeclutterMigration) },
)

class PreferencesStore internal constructor(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.launchPreferencesDataStore)

    val state: Flow<LaunchPreferences> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { it.toLaunchPreferences() }

    suspend fun pin(id: String) = update { it.withPinnedApp(id) }

    suspend fun unpin(id: String) = update { it.withUnpinnedApp(id) }

    suspend fun hide(id: String) = update { it.withHiddenApp(id) }

    suspend fun unhide(id: String) = update { it.withUnhiddenApp(id) }

    suspend fun resetPins() = update { it.withNoPins() }

    suspend fun setFavorite(id: String, favorite: Boolean, fallbackIds: List<String>) =
        update { it.withFavorite(id, favorite, fallbackIds) }

    suspend fun resetFavorites() = update { it.withAutomaticFavorites() }

    suspend fun moveFavorite(id: String, direction: ReorderDirection, fallbackIds: List<String>) =
        update { it.withMovedFavorite(id, direction, fallbackIds) }

    suspend fun editCollection(change: CollectionEdit, availableIds: Set<String>) =
        update { it.withCollectionEdit(change, availableIds) }

    suspend fun editAmbient(change: AmbientPreferenceEdit) {
        if (change is AmbientPreferenceEdit.Schedule) {
            dataStore.edit { stored ->
                val document = stored.scheduleDocument()
                check(document.status == AmbientScheduleStorageStatus.Ready) { "Schedule data requires recovery" }
                val edited = editAmbientSchedule(document.schedule, change.change)
                if (edited != document.schedule) stored[AmbientScheduleKey] = encodeAmbientSchedule(edited)
            }
        } else update { it.withAmbientEdit(change) }
    }

    /** Only this explicit edit may touch the versioned exhibition key. A
     * newer/corrupt document remains intact, and unrelated preference writes
     * must not serialize a fallback empty list back over it. */
    suspend fun editAmbientExhibition(change: AmbientExhibitionEdit, installed: List<AmbientEntry>) {
        val snapshot = installed.toList()
        dataStore.edit { stored ->
            val document = stored.exhibitionDocument()
            check(document.status == AmbientExhibitionStorageStatus.Ready) { "Exhibition data requires recovery" }
            val edited = editAmbientExhibitions(document.exhibitions, change, snapshot)
            if (edited != document.exhibitions) stored[AmbientExhibitions] = encodeAmbientExhibitions(edited)
        }
    }

    suspend fun setWallpaper(choice: WallpaperChoice) = update { it.withWallpaper(choice) }
    suspend fun setWallpaperRotation(rotation: WallpaperRotation) = update { it.withWallpaperRotation(rotation) }
    suspend fun setOnlineArtwork(enabled: Boolean) = update { it.copy(onlineArtwork = enabled) }
    suspend fun setHomePreset(preset: HomePreset) = update { it.withHomePreset(preset) }

    private suspend fun update(change: (LaunchPreferences) -> LaunchPreferences) {
        dataStore.edit { stored ->
            val updated = change(stored.toLaunchPreferences())
            stored[PinnedApps] = JSONArray(updated.pinned).toString()
            val favorites = updated.favorites
            if (favorites == null) stored.remove(FavoriteApps)
            else stored[FavoriteApps] = JSONArray(favorites).toString()
            stored[Collections] = encodeCollections(updated.collections)
            stored[AmbientCategory] = updated.ambient.category.id
            stored[AmbientOrder] = updated.ambient.order.id
            stored[AmbientInterval] = updated.ambient.interval.id
            stored[AmbientFraming] = updated.ambient.framing.id
            stored[AmbientCaption] = updated.ambient.caption.id
            stored[AmbientIdle] = updated.ambient.idle.id
            stored[HiddenApps] = updated.hidden
            stored[Wallpaper] = updated.wallpaper.id
            stored[Rotation] = updated.wallpaperRotation.id
            stored[WallpaperRevision] = updated.wallpaperSelectionRevision
            stored[OnlineArtwork] = updated.onlineArtwork
            stored[Preset] = updated.homePreset.id
        }
    }
}

private fun Preferences.exhibitionDocument(): AmbientExhibitionDocument = try {
    decodeAmbientExhibitionDocument(this[AmbientExhibitions])
} catch (_: ClassCastException) {
    AmbientExhibitionDocument(status = AmbientExhibitionStorageStatus.Malformed)
}

private fun Preferences.scheduleDocument(): AmbientScheduleDocument = try {
    decodeAmbientSchedule(this[AmbientScheduleKey])
} catch (_: ClassCastException) {
    AmbientScheduleDocument(status = AmbientScheduleStorageStatus.Malformed)
}

private fun Preferences.toLaunchPreferences(): LaunchPreferences {
    val hidden = this[HiddenApps].orEmpty()
    val pinned = decodeAppIds(this[PinnedApps]).orEmpty().filterNot { it in hidden }
    val favorites = decodeAppIds(this[FavoriteApps])?.filterNot { it in hidden }
    val exhibitions = exhibitionDocument()
    val schedule = scheduleDocument()
    return LaunchPreferences(
        pinned = pinned,
        hidden = hidden,
        wallpaper = WallpaperChoice.fromId(this[Wallpaper]),
        onlineArtwork = this[OnlineArtwork] ?: false,
        favorites = favorites,
        wallpaperRotation = WallpaperRotation.fromId(this[Rotation]),
        wallpaperSelectionRevision = this[WallpaperRevision] ?: 0L,
        homePreset = HomePreset.fromId(this[Preset]),
        collections = decodeCollections(this[Collections]),
        ambient = AmbientPreferences.fromIds(this[AmbientCategory], this[AmbientOrder],
            this[AmbientInterval], this[AmbientFraming], this[AmbientCaption]).copy(
            exhibitions = exhibitions.exhibitions, exhibitionStorageStatus = exhibitions.status,
            schedule = schedule.schedule, scheduleStorageStatus = schedule.status,
            idle = try { AmbientIdleDelay.fromId(this[AmbientIdle]) } catch (_: ClassCastException) { AmbientIdleDelay.Off }),
    )
}

private fun decodeAppIds(value: String?): List<String>? {
    if (value == null) return null
    return try {
        val entries = JSONArray(value)
        (0 until entries.length())
            .mapNotNull { entries.opt(it) as? String }
            .filter { it.isNotBlank() }
            .distinct()
    } catch (_: JSONException) {
        null
    }
}


/** JSON escapes arbitrary text and app IDs; corrupt entries never strand Home. */
internal fun encodeCollections(collections: List<AppCollection>): String =
    JSONArray(normalizeCollections(collections).map { collection ->
        JSONObject().put("id", collection.id).put("name", collection.name)
            .put("apps", JSONArray(collection.appIds)).put("showOnHome", collection.showOnHome)
    }).toString()

internal fun decodeCollections(value: String?): List<AppCollection> {
    if (value == null) return emptyList()
    return try {
        val entries = JSONArray(value)
        normalizeCollections((0 until entries.length()).mapNotNull { index ->
            val item = entries.optJSONObject(index) ?: return@mapNotNull null
            val id = item.opt("id") as? String ?: return@mapNotNull null
            val name = item.opt("name") as? String ?: return@mapNotNull null
            val apps = item.optJSONArray("apps")
            AppCollection(id, name, if (apps == null) emptyList() else
                (0 until apps.length()).mapNotNull { apps.opt(it) as? String },
                showOnHome = item.opt("showOnHome") == true)
        })
    } catch (_: JSONException) {
        emptyList()
    }
}
