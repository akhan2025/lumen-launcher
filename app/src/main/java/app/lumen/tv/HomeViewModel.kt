package app.lumen.tv

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.lumen.tv.data.AppsSource
import app.lumen.tv.data.HdmiSource
import app.lumen.tv.data.PreferencesStore
import app.lumen.tv.data.UsageResult
import app.lumen.tv.data.UsageSource
import app.lumen.tv.data.WatchNextSource
import app.lumen.tv.domain.AppTile
import app.lumen.tv.domain.AmbientPreferenceEdit
import app.lumen.tv.domain.AmbientEntry
import app.lumen.tv.domain.AmbientExhibitionEdit
import app.lumen.tv.domain.CollectionEdit
import app.lumen.tv.domain.ReorderDirection
import app.lumen.tv.domain.HdmiInput
import app.lumen.tv.domain.HomePreset
import app.lumen.tv.domain.HomeUiState
import app.lumen.tv.domain.LaunchPreferences
import app.lumen.tv.domain.WallpaperChoice
import app.lumen.tv.domain.WallpaperRotation
import app.lumen.tv.domain.WatchNextItem
import app.lumen.tv.domain.favoriteApps
import app.lumen.tv.domain.orderApps
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed class HomePreference {
    data class Pin(val id: String) : HomePreference()
    data class Unpin(val id: String) : HomePreference()
    data class Hide(val id: String) : HomePreference()
    data class Unhide(val id: String) : HomePreference()
    data class Wallpaper(val choice: WallpaperChoice) : HomePreference()
    data class Rotation(val value: WallpaperRotation) : HomePreference()
    data class Preset(val preset: HomePreset) : HomePreference()
    data class OnlineArtwork(val enabled: Boolean) : HomePreference()
    data class Favorite(val id: String, val favorite: Boolean, val fallbackIds: List<String>) : HomePreference()
    data class MoveFavorite(val id: String, val direction: ReorderDirection, val fallbackIds: List<String>) : HomePreference()
    data class EditCollection(val edit: CollectionEdit, val availableIds: Set<String>) : HomePreference()
    data class Ambient(val edit: AmbientPreferenceEdit) : HomePreference()
    data class EditAmbientExhibition(val edit: AmbientExhibitionEdit, val installed: List<AmbientEntry>) : HomePreference()
    object ResetFavorites : HomePreference()
    object ResetPins : HomePreference()
}

internal class HomeSources(
    val apps: suspend () -> List<AppTile>,
    val usage: suspend () -> UsageResult,
    val programs: suspend () -> List<WatchNextItem>,
    val inputs: suspend () -> List<HdmiInput>,
    val preferences: Flow<LaunchPreferences>,
    val watchNextChanges: Flow<Unit>,
    val writePreference: suspend (HomePreference) -> Unit,
)

internal class HomeViewModel(
    private val sources: HomeSources,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(HomeUiState())
    val state = mutableState.asStateFlow()
    private val eventChannel = Channel<HomeEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var knownApps = emptyList<AppTile>()
    private var usage = UsageResult(false, emptyMap())
    private var preferences = LaunchPreferences(emptyList(), emptySet())
    private var preferencesRead = false
    private var appsRead = false
    private var refreshJob: Job? = null
    private var programsJob: Job? = null

    init {
        viewModelScope.launch {
            sources.preferences
                .catch { error ->
                    if (error is CancellationException) throw error
                    if (error !is IOException && error !is RuntimeException) throw error
                    emit(preferences)
                }
                .collect { value ->
                    preferences = value.copy(
                        pinned = value.pinned.toList(),
                        hidden = value.hidden.toSet(),
                        favorites = value.favorites?.toList(),
                        collections = value.collections.map { it.copy(appIds = it.appIds.toList()) },
                        ambient = value.ambient.copy(
                            exhibitions = value.ambient.exhibitions.map {
                                it.copy(artworkIds = it.artworkIds.toList())
                            },
                            schedule = value.ambient.schedule.copy(rules = value.ambient.schedule.rules.toList()),
                        ),
                    )
                    preferencesRead = true
                    updateRail()
                }
        }
        viewModelScope.launch {
            sources.watchNextChanges.collectLatest {
                delay(150)
                refreshPrograms()
            }
        }
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            coroutineScope {
                launch {
                    read(sources.apps)?.let { knownApps = it.toList() }
                    appsRead = true
                    updateRail()
                }
                launch {
                    read(sources.usage)?.let { usage = it.copy(foregroundMillis = it.foregroundMillis.toMap()) }
                    updateRail()
                }
                launch {
                    read(sources.inputs)?.let { inputs -> mutableState.update { it.copy(inputs = inputs.toList()) } }
                }
            }
        }
        refreshPrograms()
    }

    private fun refreshPrograms() {
        programsJob?.cancel()
        programsJob = viewModelScope.launch {
            read(sources.programs)?.let { programs -> mutableState.update { it.copy(programs = programs.toList()) } }
        }
    }

    fun changePreference(change: HomePreference) {
        viewModelScope.launch {
            if (read { sources.writePreference(change) } == null) {
                eventChannel.trySend(HomeEvent.PreferenceWriteFailed)
            }
        }
    }

    fun setFavorite(id: String, favorite: Boolean) {
        val current = state.value
        if (current.apps.none { it.id == id }) return
        val fallbackIds = favoriteApps(current).map { it.id }
        changePreference(HomePreference.Favorite(id, favorite, fallbackIds))
    }

    fun moveFavorite(id: String, direction: ReorderDirection) {
        val visible = favoriteApps(state.value).map { it.id }
        if (id !in visible) return
        changePreference(HomePreference.MoveFavorite(id, direction, visible))
    }

    fun editCollection(edit: CollectionEdit) {
        val available = state.value.apps.mapTo(HashSet()) { it.id }
        changePreference(HomePreference.EditCollection(edit, available))
    }

    fun editAmbientExhibition(edit: AmbientExhibitionEdit, installed: List<AmbientEntry>) {
        // Use the scanner's immutable session snapshot, not a stale preference
        // or a synchronous filesystem scan on the remote event thread.
        changePreference(HomePreference.EditAmbientExhibition(edit, installed.toList()))
    }

    fun reportLaunch(kind: LaunchKind, successful: Boolean) {
        eventChannel.trySend(HomeEvent.LaunchResult(kind, successful))
    }

    private fun updateRail() {
        val apps = if (preferencesRead) knownApps else emptyList()
        val visibleApps = orderApps(apps, usage.foregroundMillis.takeIf { usage.granted }, preferences)
        val hiddenApps = apps.filter { it.id in preferences.hidden }
            .sortedWith(compareBy<AppTile, String>(String.CASE_INSENSITIVE_ORDER) { it.label }.thenBy { it.id })
        mutableState.update {
            it.copy(
                apps = visibleApps,
                hiddenApps = hiddenApps,
                usageGranted = usage.granted,
                loaded = appsRead && preferencesRead,
                prefs = preferences,
            )
        }
    }

    private suspend fun <T> read(source: suspend () -> T): T? {
        val value = try {
            source()
        } catch (error: CancellationException) {
            throw error
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        currentCoroutineContext().ensureActive()
        return value
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory {
            val application = context.applicationContext
            return viewModelFactory {
                initializer {
                    val preferences = PreferencesStore(application)
                    val watchNext = WatchNextSource(application)
                    HomeViewModel(
                        HomeSources(
                            apps = AppsSource(application)::load,
                            usage = UsageSource(application)::load,
                            programs = watchNext::load,
                            inputs = HdmiSource(application)::load,
                            preferences = preferences.state,
                            watchNextChanges = watchNext.changes.flowOn(Dispatchers.IO),
                            writePreference = { change ->
                                when (change) {
                                    is HomePreference.Pin -> preferences.pin(change.id)
                                    is HomePreference.Unpin -> preferences.unpin(change.id)
                                    is HomePreference.Hide -> preferences.hide(change.id)
                                    is HomePreference.Unhide -> preferences.unhide(change.id)
                                    is HomePreference.Wallpaper -> preferences.setWallpaper(change.choice)
                                    is HomePreference.Rotation -> preferences.setWallpaperRotation(change.value)
                                    is HomePreference.Preset -> preferences.setHomePreset(change.preset)
                                    is HomePreference.OnlineArtwork -> preferences.setOnlineArtwork(change.enabled)
                                    HomePreference.ResetPins -> preferences.resetPins()
                                    is HomePreference.Favorite -> preferences.setFavorite(change.id, change.favorite, change.fallbackIds)
                                    is HomePreference.MoveFavorite -> preferences.moveFavorite(change.id, change.direction, change.fallbackIds)
                                    is HomePreference.EditCollection -> preferences.editCollection(change.edit, change.availableIds)
                                    is HomePreference.Ambient -> preferences.editAmbient(change.edit)
                                    is HomePreference.EditAmbientExhibition ->
                                        preferences.editAmbientExhibition(change.edit, change.installed)
                                    HomePreference.ResetFavorites -> preferences.resetFavorites()
                                }
                            },
                        ),
                    )
                }
            }
        }
    }
}
