package app.lumen.tv.data

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.lumen.tv.domain.HomePreset
import app.lumen.tv.domain.LaunchPreferences
import app.lumen.tv.domain.WallpaperChoice
import app.lumen.tv.domain.WallpaperRotation
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException

private val PinnedApps = stringPreferencesKey("pinned_apps")
private val FavoriteApps = stringPreferencesKey("favorite_apps")
private val HiddenApps = stringSetPreferencesKey("hidden_apps")
private val Wallpaper = stringPreferencesKey("wallpaper")
private val Rotation = stringPreferencesKey("wallpaper_rotation")
private val WallpaperRevision = longPreferencesKey("wallpaper_selection_revision")
private val OnlineArtwork = booleanPreferencesKey("online_artwork")
private val Preset = stringPreferencesKey("home_preset")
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

class PreferencesStore(context: Context) {
    private val dataStore = context.applicationContext.launchPreferencesDataStore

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
            stored[HiddenApps] = updated.hidden
            stored[Wallpaper] = updated.wallpaper.id
            stored[Rotation] = updated.wallpaperRotation.id
            stored[WallpaperRevision] = updated.wallpaperSelectionRevision
            stored[OnlineArtwork] = updated.onlineArtwork
            stored[Preset] = updated.homePreset.id
        }
    }
}

private fun Preferences.toLaunchPreferences(): LaunchPreferences {
    val hidden = this[HiddenApps].orEmpty()
    val pinned = decodeAppIds(this[PinnedApps]).orEmpty().filterNot { it in hidden }
    val favorites = decodeAppIds(this[FavoriteApps])?.filterNot { it in hidden }
    return LaunchPreferences(
        pinned = pinned,
        hidden = hidden,
        wallpaper = WallpaperChoice.fromId(this[Wallpaper]),
        onlineArtwork = this[OnlineArtwork] ?: false,
        favorites = favorites,
        wallpaperRotation = WallpaperRotation.fromId(this[Rotation]),
        wallpaperSelectionRevision = this[WallpaperRevision] ?: 0L,
        homePreset = HomePreset.fromId(this[Preset]),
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
