package app.lumen.tv

import app.lumen.tv.data.UsageResult
import app.lumen.tv.data.withAutomaticFavorites
import app.lumen.tv.data.withFavorite
import app.lumen.tv.data.withHiddenApp
import app.lumen.tv.data.withHomePreset
import app.lumen.tv.data.withUnhiddenApp
import app.lumen.tv.data.withWallpaper
import app.lumen.tv.data.withWallpaperRotation
import app.lumen.tv.domain.AppTile
import app.lumen.tv.domain.AppCollection
import app.lumen.tv.domain.CollectionEdit
import app.lumen.tv.domain.withAmbientEdit
import app.lumen.tv.domain.AmbientCategory
import app.lumen.tv.domain.AmbientOrder
import app.lumen.tv.domain.AmbientInterval
import app.lumen.tv.domain.AmbientPreferences
import app.lumen.tv.domain.AmbientPreferenceEdit
import app.lumen.tv.domain.AmbientEntry
import app.lumen.tv.domain.AmbientExhibition
import app.lumen.tv.domain.AmbientExhibitionEdit
import app.lumen.tv.domain.withAmbientExhibitionEdit
import app.lumen.tv.domain.ReorderDirection
import app.lumen.tv.domain.withMovedFavorite
import app.lumen.tv.domain.withCollectionEdit
import app.lumen.tv.domain.HdmiInput
import app.lumen.tv.domain.HomePreset
import app.lumen.tv.domain.LaunchPreferences
import app.lumen.tv.domain.WallpaperChoice
import app.lumen.tv.domain.WallpaperRotation
import app.lumen.tv.domain.WatchNextItem
import app.lumen.tv.domain.favoriteApps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val tile = AppTile("news", "News", "news/.Main")
    private val input = HdmiInput("hdmi", "HDMI 1")
    private val program = WatchNextItem(1, "news", "News", null, null, 0, 0, "app://watch", 0)
    private val preferences = MutableStateFlow(LaunchPreferences(emptyList(), emptySet()))
    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    @Test
    fun failedRefreshPreservesAppsWhileOtherSourcesUpdate() = runTest {
        var unavailable = false
        val model = HomeViewModel(
            sources(apps = {
                if (unavailable) error("Apps temporarily unavailable")
                listOf(tile)
            }, programs = { if (unavailable) listOf(program) else emptyList() }),
            backgroundScope,
        )
        model.refresh()
        runCurrent()

        unavailable = true
        model.refresh()
        runCurrent()

        assertEquals(listOf(tile), model.state.value.apps)
        assertEquals(listOf(program), model.state.value.programs)
        assertEquals(listOf(input), model.state.value.inputs)
        assertTrue(model.state.value.loaded)
    }

    @Test
    fun preferencesUpdateWhileARefreshSourceWaits() = runTest {
        var waitForPrograms = false
        val programs = CompletableDeferred<List<WatchNextItem>>()
        val model = HomeViewModel(
            sources(programs = { if (waitForPrograms) programs.await() else emptyList() }),
            backgroundScope,
        )
        model.refresh()
        runCurrent()

        waitForPrograms = true
        model.refresh()
        runCurrent()
        model.changePreference(HomePreference.Hide(tile.id))
        runCurrent()

        assertEquals(emptyList<AppTile>(), model.state.value.apps)
        assertEquals(listOf(tile), model.state.value.hiddenApps)
    }

    @Test
    fun cancelledReadDoesNotApplyItsLateResult() = runTest {
        var cancelled = false
        var loadCount = 0
        val late = CompletableDeferred<List<WatchNextItem>>()
        val model = HomeViewModel(
            sources(programs = {
                if (++loadCount == 1) {
                    try {
                        late.await()
                    } catch (_: CancellationException) {
                        cancelled = true
                        listOf(program)
                    }
                } else {
                    emptyList()
                }
            }),
            backgroundScope,
        )
        model.refresh()
        runCurrent()

        model.refresh()
        runCurrent()

        assertTrue(cancelled)
        assertEquals(emptyList<WatchNextItem>(), model.state.value.programs)
    }

    @Test
    fun observerBurstsCoalesceIntoOneProgramRead() = runTest {
        var reads = 0
        val model = HomeViewModel(sources(programs = {
            reads++
            listOf(program)
        }), backgroundScope)
        runCurrent()

        changes.tryEmit(Unit)
        runCurrent()
        advanceTimeBy(50)
        changes.tryEmit(Unit)
        runCurrent()
        advanceTimeBy(200)
        runCurrent()

        assertEquals(1, reads)
        assertEquals(listOf(program), model.state.value.programs)
    }

    @Test
    fun wallpaperSelectionSurvivesPreferenceObservationAndAppRefresh() = runTest {
        preferences.value = LaunchPreferences(listOf(tile.id), setOf("hidden"))
        val model = HomeViewModel(sources(), backgroundScope)
        model.refresh()
        runCurrent()
        model.changePreference(HomePreference.Wallpaper(WallpaperChoice.Forest))
        runCurrent()
        model.refresh()
        runCurrent()
        assertEquals(LaunchPreferences(listOf(tile.id), setOf("hidden"), WallpaperChoice.Forest,
            wallpaperSelectionRevision = 1L), model.state.value.prefs)
        assertEquals(listOf(tile), model.state.value.apps)
    }

    @Test
    fun wallpaperRotationSelectionPreservesSavedPhotoAcrossRefresh() = runTest {
        preferences.value = LaunchPreferences(listOf(tile.id), setOf("hidden"), WallpaperChoice.Wolf)
        val model = HomeViewModel(sources(), backgroundScope)
        model.refresh()
        runCurrent()
        model.changePreference(HomePreference.Rotation(WallpaperRotation.Daily))
        runCurrent()
        model.refresh()
        runCurrent()
        assertEquals(WallpaperRotation.Daily, model.state.value.prefs.wallpaperRotation)
        assertEquals(WallpaperChoice.Wolf, model.state.value.prefs.wallpaper)
        model.changePreference(HomePreference.Wallpaper(WallpaperChoice.Wolf))
        runCurrent()
        assertEquals(1L, model.state.value.prefs.wallpaperSelectionRevision)
        assertEquals(WallpaperRotation.Daily, model.state.value.prefs.wallpaperRotation)
    }

    @Test
    fun onlineArtworkSelectionPreservesExistingPreferences() = runTest {
        preferences.value = LaunchPreferences(listOf(tile.id), setOf("hidden"), WallpaperChoice.Coast, true)
        val model = HomeViewModel(sources(), backgroundScope)
        model.refresh()
        runCurrent()
        model.changePreference(HomePreference.OnlineArtwork(false))
        runCurrent()
        model.refresh()
        runCurrent()
        assertEquals(LaunchPreferences(listOf(tile.id), setOf("hidden"), WallpaperChoice.Coast, false), model.state.value.prefs)
    }

    @Test
    fun presetSelectionSurvivesPreferenceObservationAndRefresh() = runTest {
        val initial = LaunchPreferences(
            pinned = listOf(tile.id),
            hidden = setOf("hidden"),
            wallpaper = WallpaperChoice.Coast,
            onlineArtwork = true,
            favorites = listOf(tile.id),
            wallpaperRotation = WallpaperRotation.Daily,
            wallpaperSelectionRevision = 7L,
        )
        preferences.value = initial
        val model = HomeViewModel(sources(), backgroundScope)
        model.refresh()
        runCurrent()

        model.changePreference(HomePreference.Preset(HomePreset.Cinema))
        runCurrent()
        model.refresh()
        runCurrent()
        assertEquals(initial.copy(homePreset = HomePreset.Cinema), model.state.value.prefs)
        assertEquals(listOf(tile), model.state.value.apps)

        model.changePreference(HomePreference.Preset(HomePreset.Essential))
        runCurrent()
        assertEquals(initial.copy(homePreset = HomePreset.Essential), model.state.value.prefs)

        val recreated = HomeViewModel(sources(), backgroundScope)
        recreated.refresh()
        runCurrent()
        assertEquals(initial.copy(homePreset = HomePreset.Essential), recreated.state.value.prefs)
    }

    @Test
    fun favoriteEditPreservesInitialSuggestionsAndResetRestoresAutomaticSelection() = runTest {
        val apps = (1..7).map { AppTile("app$it", "App $it", "app$it/.Main") }
        val model = HomeViewModel(sources(apps = { apps }), backgroundScope)
        model.refresh()
        runCurrent()

        assertEquals(apps.take(5), favoriteApps(model.state.value))
        model.setFavorite(apps.last().id, true)
        runCurrent()
        assertEquals(apps.take(5) + apps.last(), favoriteApps(model.state.value))

        model.setFavorite(apps.first().id, false)
        runCurrent()
        assertEquals(apps.subList(1, 5) + apps.last(), favoriteApps(model.state.value))

        model.changePreference(HomePreference.Hide(apps.last().id))
        runCurrent()
        model.changePreference(HomePreference.Unhide(apps.last().id))
        runCurrent()
        assertEquals(apps.subList(1, 5), favoriteApps(model.state.value))
        assertEquals(apps, model.state.value.apps)

        model.changePreference(HomePreference.ResetFavorites)
        runCurrent()
        assertEquals(apps.take(5), favoriteApps(model.state.value))
    }

    @Test
    fun collectionAndFavoriteOrderSurviveRecreatingViewModelAndSwitchingPresets() = runTest {
        val apps = (1..3).map { AppTile("app$it", "App $it", "app$it/.Main") }
        val model = HomeViewModel(sources(apps = { apps }), backgroundScope)
        model.refresh(); runCurrent()
        model.editCollection(CollectionEdit.Create("group", "Movies")); runCurrent()
        model.editCollection(CollectionEdit.Membership("group", apps[2].id, true)); runCurrent()
        model.editCollection(CollectionEdit.Membership("group", apps[0].id, true)); runCurrent()
        model.moveFavorite(apps[0].id, ReorderDirection.Later); runCurrent()
        model.changePreference(HomePreference.Preset(HomePreset.Essential)); runCurrent()

        val recreated = HomeViewModel(sources(apps = { apps }), backgroundScope)
        recreated.refresh(); runCurrent()
        assertEquals(listOf(AppCollection("group", "Movies", listOf("app3", "app1"))),
            recreated.state.value.prefs.collections)
        assertEquals(listOf("app2", "app1", "app3"), recreated.state.value.prefs.favorites)
        assertEquals(HomePreset.Essential, recreated.state.value.prefs.homePreset)
    }

    @Test
    fun ambientPreferenceEditsSurviveRecreationAndStaySeparateFromHomeWallpaper() = runTest {
        val initial = LaunchPreferences(emptyList(), emptySet(), wallpaper = WallpaperChoice.Coast,
            wallpaperRotation = WallpaperRotation.Daily, wallpaperSelectionRevision = 21)
        preferences.value = initial
        val model = HomeViewModel(sources(), backgroundScope)
        model.refresh(); runCurrent()
        model.changePreference(HomePreference.Ambient(AmbientPreferenceEdit.Category(AmbientCategory.FineArt)))
        model.changePreference(HomePreference.Ambient(AmbientPreferenceEdit.Order(AmbientOrder.Shuffle)))
        model.changePreference(HomePreference.Ambient(AmbientPreferenceEdit.Interval(AmbientInterval.TwoMinutes)))
        runCurrent()
        val recreated = HomeViewModel(sources(), backgroundScope)
        recreated.refresh(); runCurrent()
        assertEquals(initial.copy(ambient = AmbientPreferences(AmbientCategory.FineArt, AmbientOrder.Shuffle,
            AmbientInterval.TwoMinutes)), recreated.state.value.prefs)
    }

    @Test
    fun exhibitionEditCapturesInstalledSnapshotAndSurvivesPreferenceRecreation() = runTest {
        val initial = LaunchPreferences(emptyList(), emptySet(), wallpaper = WallpaperChoice.Coast,
            ambient = AmbientPreferences(category = AmbientCategory.Landscapes, order = AmbientOrder.Shuffle))
        preferences.value = initial
        val model = HomeViewModel(sources(), backgroundScope)
        model.refresh(); runCurrent()
        val installed = mutableListOf<AmbientEntry>(WallpaperChoice.Alpine)
        model.editAmbientExhibition(AmbientExhibitionEdit.Create("one", "My Gallery"), installed)
        runCurrent()
        model.editAmbientExhibition(AmbientExhibitionEdit.Membership("one", "alpine", true), installed)
        installed.clear() // edit queued before the caller's mutable list changed
        runCurrent()
        model.editAmbientExhibition(AmbientExhibitionEdit.Membership("one", "coast", true), installed)
        runCurrent()
        val recreated = HomeViewModel(sources(), backgroundScope)
        recreated.refresh(); runCurrent()
        assertEquals(initial.copy(ambient = initial.ambient.copy(exhibitions = listOf(
            AmbientExhibition("one", "My Gallery", listOf("alpine"))
        ))), recreated.state.value.prefs)
    }

    private fun sources(
        apps: suspend () -> List<AppTile> = { listOf(tile) },
        programs: suspend () -> List<WatchNextItem> = { emptyList() },
    ) = HomeSources(
        apps = apps,
        usage = { UsageResult(true, mapOf(tile.id to 1L)) },
        programs = programs,
        inputs = { listOf(input) },
        preferences = preferences,
        watchNextChanges = changes,
        writePreference = { change ->
            preferences.value = when (change) {
                is HomePreference.Hide -> preferences.value.withHiddenApp(change.id)
                is HomePreference.Unhide -> preferences.value.withUnhiddenApp(change.id)
                is HomePreference.Favorite -> preferences.value.withFavorite(change.id, change.favorite, change.fallbackIds)
                is HomePreference.MoveFavorite -> preferences.value.withMovedFavorite(change.id, change.direction, change.fallbackIds)
                is HomePreference.EditCollection -> preferences.value.withCollectionEdit(change.edit, change.availableIds)
                is HomePreference.Ambient -> preferences.value.withAmbientEdit(change.edit)
                is HomePreference.EditAmbientExhibition -> preferences.value.withAmbientExhibitionEdit(change.edit, change.installed)
                HomePreference.ResetFavorites -> preferences.value.withAutomaticFavorites()
                is HomePreference.Wallpaper -> preferences.value.withWallpaper(change.choice)
                is HomePreference.Rotation -> preferences.value.withWallpaperRotation(change.value)
                is HomePreference.Preset -> preferences.value.withHomePreset(change.preset)
                is HomePreference.OnlineArtwork -> preferences.value.copy(onlineArtwork = change.enabled)
                else -> error("Unexpected preference: $change")
            }
        },
    )
}
