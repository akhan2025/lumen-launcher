package app.lumen.tv.data

import app.lumen.tv.domain.HomePreset
import app.lumen.tv.domain.LaunchPreferences
import app.lumen.tv.domain.WallpaperChoice
import app.lumen.tv.domain.WallpaperRotation

// Only known Sony/Google utility launch tiles are hidden by default. The apps
// remain installed and enabled; unknown packages and TV/streaming apps are untouched.
private val defaultHiddenApps = setOf(
    "com.sony.dtv.osat.music",
    "com.sony.dtv.smartmediaapp",
    "com.sony.dtv.timers",
    "com.sony.dtv.ecodashboard",
    "com.sony.dtv.livingfit",
    "com.sony.dtv.notificationcenter",
    "com.sony.dtv.seeds.iot",
    "com.sony.dtv.smarthelp",
    "com.android.vending",
)

internal fun LaunchPreferences.seedDefaultAppDeclutter(applied: Boolean): LaunchPreferences =
    if (applied) this else copy(hidden = hidden + (defaultHiddenApps - pinned.toSet()))

internal fun LaunchPreferences.withPinnedApp(id: String): LaunchPreferences =
    if (id in pinned || id in hidden) this else copy(pinned = pinned + id)

internal fun LaunchPreferences.withUnpinnedApp(id: String): LaunchPreferences =
    copy(pinned = pinned.filterNot { it == id })

internal fun LaunchPreferences.withHiddenApp(id: String): LaunchPreferences =
    withUnpinnedApp(id).copy(hidden = hidden + id, favorites = favorites?.filterNot { it == id })

internal fun LaunchPreferences.withUnhiddenApp(id: String): LaunchPreferences =
    copy(hidden = hidden - id)

internal fun LaunchPreferences.withNoPins(): LaunchPreferences =
    copy(pinned = emptyList())

/** Preserve automatic suggestions on the first edit, then update the stored selection. */
internal fun LaunchPreferences.withFavorite(
    id: String,
    favorite: Boolean,
    fallbackIds: List<String>,
): LaunchPreferences {
    val current = (favorites ?: fallbackIds).distinct().filterNot { it in hidden }
    val updated = if (favorite && id !in hidden && id !in current) current + id
        else if (!favorite) current.filterNot { it == id }
        else current
    return copy(favorites = updated)
}

internal fun LaunchPreferences.withAutomaticFavorites(): LaunchPreferences =
    copy(favorites = null)

/** Selecting even the same wallpaper resets the active rotation to that anchor. */
internal fun LaunchPreferences.withWallpaper(choice: WallpaperChoice): LaunchPreferences =
    copy(
        wallpaper = choice,
        wallpaperRotation = if (choice == WallpaperChoice.Gradient) WallpaperRotation.Off else wallpaperRotation,
        wallpaperSelectionRevision = wallpaperSelectionRevision + 1L,
    )

internal fun LaunchPreferences.withWallpaperRotation(rotation: WallpaperRotation): LaunchPreferences =
    copy(wallpaperRotation = rotation)

/** Presets change presentation only, not the user's saved content or artwork choices. */
internal fun LaunchPreferences.withHomePreset(preset: HomePreset): LaunchPreferences =
    copy(homePreset = preset)
