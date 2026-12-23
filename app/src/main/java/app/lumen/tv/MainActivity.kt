package app.lumen.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumen.tv.data.ArtworkLoader
import app.lumen.tv.data.LaunchActions
import app.lumen.tv.domain.DeviceControl
import app.lumen.tv.domain.AppTile
import app.lumen.tv.domain.AmbientPreferenceEdit
import app.lumen.tv.domain.AmbientEntry
import app.lumen.tv.domain.AmbientExhibitionEdit
import app.lumen.tv.domain.CollectionEdit
import app.lumen.tv.domain.ReorderDirection
import app.lumen.tv.domain.HdmiInput
import app.lumen.tv.domain.HomePreset
import app.lumen.tv.domain.WatchNextItem
import app.lumen.tv.domain.WallpaperChoice
import app.lumen.tv.domain.WallpaperRotation
import app.lumen.tv.ui.HomeScreen
import app.lumen.tv.ui.LumenTheme

class MainActivity : ComponentActivity() {
    private val model: HomeViewModel by viewModels { HomeViewModel.factory(applicationContext) }
    private var homeResetToken by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateHomeResetToken(intent)
        val launches = LaunchActions(this)
        val artwork = ArtworkLoader(applicationContext)
        val actions = object : HomeActions {
            override val events = model.events
            override fun launchApp(tile: AppTile) = model.reportLaunch(LaunchKind.App, launches.launchApp(tile))
            override fun launchProgram(item: WatchNextItem) =
                model.reportLaunch(LaunchKind.Program, launches.launchProgram(item))
            override fun launchHdmi(input: HdmiInput) = model.reportLaunch(LaunchKind.Hdmi, launches.launchHdmi(input))
            override fun openDeviceSettings(control: DeviceControl) =
                model.reportLaunch(LaunchKind.DeviceSettings, launches.openDeviceSettings(control))
            override fun pin(id: String) = model.changePreference(HomePreference.Pin(id))
            override fun unpin(id: String) = model.changePreference(HomePreference.Unpin(id))
            override fun hide(id: String) = model.changePreference(HomePreference.Hide(id))
            override fun unhide(id: String) = model.changePreference(HomePreference.Unhide(id))
            override fun resetPins() = model.changePreference(HomePreference.ResetPins)
            override fun setFavorite(id: String, favorite: Boolean) = model.setFavorite(id, favorite)
            override fun resetFavorites() = model.changePreference(HomePreference.ResetFavorites)
            override fun moveFavorite(id: String, direction: ReorderDirection) = model.moveFavorite(id, direction)
            override fun editCollection(change: CollectionEdit) = model.editCollection(change)
            override fun editAmbient(change: AmbientPreferenceEdit) = model.changePreference(HomePreference.Ambient(change))
            override fun editAmbientExhibition(change: AmbientExhibitionEdit, installed: List<AmbientEntry>) =
                model.editAmbientExhibition(change, installed)
            override fun setWallpaper(choice: WallpaperChoice) = model.changePreference(HomePreference.Wallpaper(choice))
            override fun setWallpaperRotation(rotation: WallpaperRotation) =
                model.changePreference(HomePreference.Rotation(rotation))
            override fun setOnlineArtwork(enabled: Boolean) = model.changePreference(HomePreference.OnlineArtwork(enabled))
            override fun setHomePreset(preset: HomePreset) = model.changePreference(HomePreference.Preset(preset))
            override fun refresh() = model.refresh()
            override suspend fun appArtwork(tile: AppTile) = artwork.app(tile)
            override suspend fun programArtwork(item: WatchNextItem, allowOnline: Boolean) = artwork.program(item, allowOnline)
        }
        setContent {
            LumenTheme {
                val state by model.state.collectAsStateWithLifecycle()
                HomeScreen(state, actions, homeResetToken)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        updateHomeResetToken(intent)
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
    }

    private fun updateHomeResetToken(intent: Intent?) {
        if (intent?.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) homeResetToken++
    }
}
