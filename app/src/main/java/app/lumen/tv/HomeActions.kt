package app.lumen.tv

import app.lumen.tv.data.Artwork
import app.lumen.tv.domain.DeviceControl
import app.lumen.tv.domain.AmbientPreferenceEdit
import app.lumen.tv.domain.AmbientEntry
import app.lumen.tv.domain.AmbientExhibitionEdit
import app.lumen.tv.domain.CollectionEdit
import app.lumen.tv.domain.ReorderDirection
import app.lumen.tv.domain.AppTile
import app.lumen.tv.domain.HdmiInput
import app.lumen.tv.domain.HomePreset
import app.lumen.tv.domain.ShelfArtwork
import app.lumen.tv.domain.ShelfContent
import app.lumen.tv.domain.WatchNextItem
import app.lumen.tv.domain.WallpaperChoice
import app.lumen.tv.domain.WallpaperRotation
import kotlinx.coroutines.flow.Flow

enum class LaunchKind { App, Program, Hdmi, DeviceSettings }

sealed class HomeEvent {
    data class LaunchResult(val kind: LaunchKind, val successful: Boolean) : HomeEvent()
    object PreferenceWriteFailed : HomeEvent()
}

interface HomeActions {
    val events: Flow<HomeEvent>

    fun launchApp(tile: AppTile)
    fun launchProgram(item: WatchNextItem)
    fun launchHdmi(input: HdmiInput)
    fun openDeviceSettings(control: DeviceControl)

    fun pin(id: String)
    fun unpin(id: String)
    fun hide(id: String)
    fun unhide(id: String)
    fun resetPins()
    fun setFavorite(id: String, favorite: Boolean)
    fun resetFavorites()
    fun moveFavorite(id: String, direction: ReorderDirection)
    fun editCollection(change: CollectionEdit)
    fun editAmbient(change: AmbientPreferenceEdit)
    fun editAmbientExhibition(change: AmbientExhibitionEdit, installed: List<AmbientEntry>)
    fun setWallpaper(choice: WallpaperChoice)
    fun setWallpaperRotation(rotation: WallpaperRotation)
    fun setOnlineArtwork(enabled: Boolean)
    fun setHomePreset(preset: HomePreset)
    fun refresh()

    suspend fun appArtwork(tile: AppTile): Artwork?
    suspend fun programArtwork(item: WatchNextItem, allowOnline: Boolean): Artwork?
    suspend fun shelfArtwork(shelf: ShelfContent, allowOnline: Boolean): ShelfArtwork<Artwork>? {
        val artwork = when (shelf) {
            is ShelfContent.App -> appArtwork(shelf.tile)
            is ShelfContent.Program -> programArtwork(shelf.item, allowOnline)
            ShelfContent.Empty -> null
        }
        return artwork?.let { ShelfArtwork(shelf, it) }
    }
}
