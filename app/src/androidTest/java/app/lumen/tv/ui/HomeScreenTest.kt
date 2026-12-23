package app.lumen.tv.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.lumen.tv.HomeActions
import app.lumen.tv.HomeEvent
import app.lumen.tv.domain.*
import kotlinx.coroutines.flow.emptyFlow
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class HomeScreenTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val alpha = AppTile("a", "Alpha", "a/.Main")
    private val beta = AppTile("b", "Beta", "b/.Main")
    private val item = WatchNextItem(9, "a", "The Voyage", "S1 · E2", null, 600000, 120000, "x", 1)
    private val input = HdmiInput("hdmi-1", "Game console")
    private val state = mutableStateOf(HomeUiState(listOf(alpha, beta), listOf(item), listOf(input), loaded = true))
    private val reset = mutableIntStateOf(0)
    private val calls = mutableListOf<String>()
    private var deferHide = false
    private var pendingHide: String? = null
    private fun applyHide(id: String) {
        val old = state.value
        state.value = old.copy(apps = old.apps.filterNot { it.id == id },
            hiddenApps = old.hiddenApps + old.apps.filter { it.id == id })
    }
    private var deferCollectionCreate = false
    private var pendingCollectionCreate: CollectionEdit.Create? = null
    private val actions = object : HomeActions {
        override val events = emptyFlow<HomeEvent>()
        override fun launchApp(tile: AppTile) { calls += tile.id }
        override fun launchProgram(item: WatchNextItem) { calls += item.title }
        override fun launchHdmi(input: HdmiInput) { calls += input.id }
        override fun openDeviceSettings(control: DeviceControl) { calls += "device:" + control.name }
        override fun pin(id: String) { calls += "pin" }
        override fun unpin(id: String) { calls += "unpin" }
        override fun hide(id: String) {
            if (deferHide) pendingHide = id else applyHide(id)
        }
        override fun unhide(id: String) { calls += "unhide:" + id }
        override fun resetPins() { calls += "reset-pins" }
        override fun setFavorite(id: String, favorite: Boolean) {
            calls += "favorite:$id:$favorite"
            val old = state.value
            val chosen = favoriteApps(old).map { it.id }
            val next = if (favorite) (chosen + id).distinct() else chosen.filterNot { it == id }
            state.value = old.copy(prefs = old.prefs.copy(favorites = next))
        }
        override fun moveFavorite(id: String, direction: ReorderDirection) {
            val old = state.value
            state.value = old.copy(prefs = old.prefs.withMovedFavorite(id, direction, favoriteApps(old).map { it.id }))
        }
        override fun editCollection(change: CollectionEdit) {
            if (deferCollectionCreate && change is CollectionEdit.Create) {
                pendingCollectionCreate = change
                return
            }
            val old = state.value
            state.value = old.copy(prefs = old.prefs.withCollectionEdit(change, old.apps.mapTo(HashSet()) { it.id }))
        }
        override fun resetFavorites() {
            calls += "reset-favorites"
            state.value = state.value.copy(prefs = state.value.prefs.copy(favorites = null))
        }
        override fun editAmbient(change: AmbientPreferenceEdit) {
            val old = state.value
            state.value = old.copy(prefs = old.prefs.withAmbientEdit(change))
        }
        override fun editAmbientExhibition(change: AmbientExhibitionEdit, installed: List<AmbientEntry>) {
            val old = state.value
            state.value = old.copy(prefs = old.prefs.withAmbientExhibitionEdit(change, installed))
        }
        override fun setWallpaper(choice: WallpaperChoice) {
            calls += "wallpaper:" + choice.id
            val prefs = state.value.prefs
            state.value = state.value.copy(prefs = prefs.copy(
                wallpaper = choice,
                wallpaperSelectionRevision = prefs.wallpaperSelectionRevision + 1L,
                wallpaperRotation = if (choice == WallpaperChoice.Gradient) WallpaperRotation.Off else prefs.wallpaperRotation,
            ))
        }
        override fun setWallpaperRotation(rotation: WallpaperRotation) {
            calls += "wallpaper-rotation:" + rotation.id
            state.value = state.value.copy(prefs = state.value.prefs.copy(wallpaperRotation = rotation))
        }
        override fun setHomePreset(preset: HomePreset) {
            calls += "preset:" + preset.id
            state.value = state.value.copy(prefs = state.value.prefs.copy(homePreset = preset))
        }
        override fun setOnlineArtwork(enabled: Boolean) {
            calls += "online-artwork:$enabled"
            state.value = state.value.copy(prefs = state.value.prefs.copy(onlineArtwork = enabled))
        }
        override fun refresh() = Unit
        override suspend fun appArtwork(tile: AppTile) = null
        override suspend fun programArtwork(item: WatchNextItem, allowOnline: Boolean) = null
    }
    private fun start() = ui.setContent { LumenTheme { HomeScreen(state.value, actions, reset.intValue) } }
    private fun key(key: Key) = ui.onRoot().performKeyInput { pressKey(key) }
    private fun dialogKey(code: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        ui.waitForIdle()
    }
    private fun back() {
        // Deliver Android's Back key to the active window (which may be a Dialog),
        // not merely to the underlying activity's dispatcher or Compose node.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
    }
    private fun tile(label: String) = ui.onNodeWithContentDescription(label)
    @Test fun remoteTraversesAppsAndProgramsAndHomeReturnsToFirstApp() {
        start()
        tile("Alpha").assertIsFocused()
        key(Key.DirectionRight)
        tile("Beta").assertIsFocused()
        key(Key.DirectionCenter)
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused()
        ui.onNodeWithTag("gallery-scene-title").assertTextEquals("Original gradient")
        key(Key.DirectionCenter)
        ui.runOnIdle { reset.intValue++ }
        tile("Alpha").assertIsFocused()
        back()
        tile("Alpha").assertIsFocused()
        assertEquals(listOf("b", "The Voyage"), calls)
    }
    @Test fun burstAcrossAttachedFavoritesKeepsLatestFocusAndLaunchesIt() {
        val gamma = AppTile("c", "Gamma", "c/.Main")
        state.value = state.value.copy(apps = listOf(alpha, beta, gamma))
        start()
        tile("Alpha").assertIsFocused()
        val initialHeader = tile("Settings").fetchSemanticsNode().boundsInRoot
        val initialGamma = tile("Gamma").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        ui.onRoot().performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionRight)
        }
        tile("Gamma").assertIsFocused()
        assertEquals(initialGamma, tile("Gamma").fetchSemanticsNode().boundsInRoot)
        assertEquals(initialHeader, tile("Settings").fetchSemanticsNode().boundsInRoot)
        key(Key.DirectionCenter)
        ui.runOnIdle { assertEquals(listOf("c"), calls) }
        ui.onRoot().performKeyInput {
            pressKey(Key.DirectionLeft)
            pressKey(Key.DirectionLeft)
        }
        tile("Alpha").assertIsFocused()
    }

    @Test fun scenePrecedesFavoritesAndBothAreBelowTheFixedHeader() {
        start()
        val appBounds = tile("Alpha").assertIsFocused().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val header = tile("Settings").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val hero = tile("Change scene").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue(header.bottom <= hero.top)
        org.junit.Assert.assertTrue(hero.bottom <= appBounds.top)
        key(Key.DirectionUp)
        tile("Change scene").assertIsFocused()
        key(Key.DirectionUp)
        tile("Settings").assertIsFocused()
        key(Key.DirectionDown)
        tile("Change scene").assertIsFocused()
        key(Key.DirectionDown)
        tile("Alpha").assertIsFocused()
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused()
    }

    @Test fun repeatedFocusChangesKeepTheLatestTileAndShelfInSync() {
        start()
        repeat(5) {
            key(Key.DirectionRight)
            key(Key.DirectionLeft)
        }
        key(Key.DirectionRight)
        tile("Beta").assertIsFocused()
        ui.onNodeWithTag("gallery-scene-title").assertTextEquals("Original gradient")
        key(Key.DirectionLeft)
        tile("Alpha").assertIsFocused()
        ui.onNodeWithTag("gallery-scene-title").assertTextEquals("Original gradient")
    }

    @Test fun homeResetWaitsForWindowFocusThenLetsRemoteNavigate() {
        val redirectedWindowFocused = mutableStateOf(true)
        ui.setContent {
            LumenTheme {
                val real = LocalWindowInfo.current
                val simulated = remember(real) {
                    object : WindowInfo by real {
                        override val isWindowFocused get() = redirectedWindowFocused.value
                    }
                }
                CompositionLocalProvider(LocalWindowInfo provides simulated) {
                    HomeScreen(state.value, actions, reset.intValue)
                }
            }
        }
        tile("Alpha").assertIsFocused()
        key(Key.DirectionRight)
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused()
        ui.runOnIdle {
            redirectedWindowFocused.value = false
            reset.intValue++
        }
        tile("The Voyage").assertIsFocused()
        ui.runOnIdle { redirectedWindowFocused.value = true }
        tile("Alpha").assertIsFocused()
        key(Key.DirectionRight)
        tile("Beta").assertIsFocused()
    }

    @Test fun homeTracksLateUsageOrderUntilTheUserNavigates() {
        val gamma = AppTile("c", "Gamma", "c/.Main")
        state.value = state.value.copy(apps = listOf(alpha, beta, gamma))
        start()
        tile("Alpha").assertIsFocused()
        ui.runOnIdle { state.value = state.value.copy(apps = listOf(beta, alpha, gamma)) }
        tile("Beta").assertIsFocused()

        key(Key.DirectionRight)
        tile("Alpha").assertIsFocused()
        ui.runOnIdle { state.value = state.value.copy(apps = listOf(gamma, beta, alpha)) }
        tile("Alpha").assertIsFocused()

        ui.runOnIdle { reset.intValue++ }
        tile("Gamma").assertIsFocused()
        ui.runOnIdle { state.value = state.value.copy(apps = listOf(beta, gamma, alpha)) }
        tile("Beta").assertIsFocused()
    }

    @Test fun hideRecoversFocusAndSettingsRestoresAnApp() {
        state.value = state.value.copy(apps = listOf(alpha), programs = emptyList())
        start()
        tile("The Voyage").assertDoesNotExist()
        key(Key.DirectionDown)
        tile("Game console").assertIsFocused()
        key(Key.DirectionUp)
        tile("Alpha").assertIsFocused()
        tile("Alpha").performSemanticsAction(SemanticsActions.OnLongClick)
        ui.onNodeWithText("Hide").performSemanticsAction(SemanticsActions.OnClick)
        // Android's dialog dismissal returns window focus asynchronously,
        // independently of Compose idling. Require actual regained Home focus.
        awaitHomeFocus("All apps")
        tile("Alpha").assertDoesNotExist()
        key(Key.DirectionUp)
        tile("Change scene").assertIsFocused()
        key(Key.DirectionUp)
        tile("Settings").assertIsFocused()
        key(Key.DirectionCenter)
        ui.onNodeWithText("Hidden apps (1)").performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Alpha").performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Reset favorites").performSemanticsAction(SemanticsActions.OnClick)
        back()
        awaitHomeFocus("Settings")
        assertEquals(listOf("unhide:a", "reset-favorites"), calls)
    }

    @Test fun hideRestoresAllAppsBeforeAndAfterDelayedPreferenceUpdate() {
        state.value = state.value.copy(apps = listOf(alpha), programs = emptyList())
        deferHide = true
        start()
        tile("Alpha").assertIsFocused()
        tile("Alpha").performSemanticsAction(SemanticsActions.OnLongClick)
        awaitDialogFocus("Remove from Favorites")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        awaitDialogFocus("Hide")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitHomeFocus("All apps")
        tile("Alpha").assertExists()

        // HomeActions.hide writes asynchronously in production. The recovery
        // tile must survive when the last app disappears on a later frame.
        ui.runOnIdle {
            assertEquals(alpha.id, pendingHide)
            applyHide(requireNotNull(pendingHide))
            pendingHide = null
        }
        tile("Alpha").assertDoesNotExist()
        awaitHomeFocus("All apps")
        key(Key.DirectionDown)
        tile("Game console").assertIsFocused()
        key(Key.DirectionUp)
        tile("All apps").assertIsFocused()
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun wallpaperSettingsCanBeNavigatedAndSelectionRestoresHomeFocus() {
        // Provide tiny, test-only JPEG fixtures on a clean emulator; do not
        // alter or remove real wallpapers if a device has an installed pack.
        val root = requireNotNull(ui.activity.getExternalFilesDir(null))
        val created = mutableListOf<File>()
        try {
            listOf(WallpaperChoice.Alpine, WallpaperChoice.Coast).forEach { choice ->
                val file = File(root, requireNotNull(choice.filePath))
                if (!file.exists()) {
                    requireNotNull(file.parentFile).mkdirs()
                    val bitmap = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)
                    try {
                        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it)) }
                    } finally {
                        bitmap.recycle()
                    }
                    created += file
                }
            }
            state.value = state.value.copy(prefs = state.value.prefs.copy(wallpaper = WallpaperChoice.Alpine))
            start()
            key(Key.DirectionUp)
            tile("Change scene").assertIsFocused()
            key(Key.DirectionUp)
            tile("Settings").assertIsFocused()
            key(Key.DirectionCenter)
            ui.onNodeWithText("Wallpaper").performSemanticsAction(SemanticsActions.OnClick)
            ui.waitUntil(timeoutMillis = 5_000) {
                ui.onAllNodes(hasContentDescription("Matterhorn at twilight") and isFocused())
                    .fetchSemanticsNodes().isNotEmpty()
            }
            back()
            ui.onNodeWithText("Reset favorites").assertExists()
            ui.onNodeWithText("Wallpaper").performSemanticsAction(SemanticsActions.OnClick)
            ui.waitUntil(timeoutMillis = 5_000) {
                ui.onAllNodes(hasContentDescription("Matterhorn at twilight") and isFocused())
                    .fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNode(hasContentDescription("Cape Blanco") and hasAnyAncestor(isDialog())).performSemanticsAction(SemanticsActions.OnClick)
            tile("Settings").assertIsFocused()
            ui.runOnIdle {
                assertEquals(WallpaperChoice.Coast, state.value.prefs.wallpaper)
                assertEquals(listOf("wallpaper:coast"), calls)
            }
        } finally {
            created.forEach { it.delete() }
        }
    }
    @Test fun changeSceneDialogBackRestoresMastheadFocus() {
        start()
        key(Key.DirectionUp)
        tile("Change scene").assertIsFocused()
        key(Key.DirectionCenter)
        ui.waitUntil(timeoutMillis = 5_000) {
            ui.onAllNodes(hasContentDescription("Original gradient") and isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
        back()
        tile("Change scene").assertIsFocused()
        key(Key.DirectionDown)
        tile("Alpha").assertIsFocused()
    }

    @Test fun availableSceneCanBeSelectedAndMastheadUpdatesWithoutReorderingFocus() {
        val root = requireNotNull(ui.activity.getExternalFilesDir(null))
        val choice = WallpaperChoice.Dolomites
        val photo = File(root, requireNotNull(choice.filePath))
        val created = !photo.exists()
        try {
            if (created) {
                requireNotNull(photo.parentFile).mkdirs()
                val bitmap = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)
                try {
                    photo.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it)) }
                } finally { bitmap.recycle() }
            }
            start()
            ui.waitUntil(timeoutMillis = 5_000) {
                ui.onAllNodes(hasContentDescription("Scene: The Dolomites")).fetchSemanticsNodes().isNotEmpty()
            }
            key(Key.DirectionDown)
            tile("The Voyage").assertIsFocused()
            key(Key.DirectionDown)
            tile("Scene: The Dolomites").assertIsFocused()
            key(Key.DirectionCenter)
            ui.waitUntil(timeoutMillis = 5_000) {
                ui.onAllNodes(hasTestTag("gallery-scene-title") and hasText("The Dolomites"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            tile("Scene: The Dolomites").assertIsFocused()
            key(Key.DirectionUp)
            tile("The Voyage").assertIsFocused()
            key(Key.DirectionDown)
            tile("Scene: The Dolomites").assertIsFocused()
            ui.runOnIdle { assertEquals(listOf("wallpaper:dolomites"), calls) }
        } finally {
            if (created) photo.delete()
        }
    }

    private fun openDeviceControls() {
        start()
        key(Key.DirectionUp)
        key(Key.DirectionUp)
        tile("Settings").assertIsFocused()
        key(Key.DirectionCenter)
        ui.waitUntil(timeoutMillis = 5_000) {
            ui.onAllNodes(hasContentDescription("Home layout: Gallery") and isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
        repeat(6) { dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        tile("Device controls").assertIsFocused()
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        ui.waitUntil(timeoutMillis = 5_000) {
            ui.onAllNodes(hasContentDescription("System settings") and isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun deviceControlsDispatchesOnlySelectedShortcutAndRestoresFocus() {
        openDeviceControls()
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        tile("Network").assertIsFocused()
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        tile("Settings").assertIsFocused()
        ui.runOnIdle { assertEquals(listOf("device:Network"), calls) }
    }

    @Test fun deviceInformationIsReadOnlyAndBackReturnsThroughSettings() {
        openDeviceControls()
        repeat(7) { dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        tile("Device information").assertIsFocused()
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        ui.onNodeWithText("Android API", substring = true).assertIsDisplayed()
        ui.onNodeWithText("App heap class", substring = true).assertIsDisplayed()
        back()
        ui.onNodeWithText("Device controls").assertIsDisplayed()
        back()
        ui.onNodeWithText("Home layout: Gallery").assertIsDisplayed()
        back()
        tile("Settings").assertIsFocused()
        ui.runOnIdle { assertEquals(emptyList<String>(), calls) }
    }

    @Test fun onlineArtworkCanBeEnabledFromSettings() {
        start()
        key(Key.DirectionUp)
        tile("Change scene").assertIsFocused()
        key(Key.DirectionUp)
        tile("Settings").assertIsFocused()
        key(Key.DirectionCenter)
        ui.onNodeWithText("Online artwork: Off").performSemanticsAction(SemanticsActions.OnClick)
        tile("Settings").assertIsFocused()
        key(Key.DirectionCenter)
        ui.onNodeWithText("Online artwork: On").assertExists()
        back()
        ui.runOnIdle {
            assertEquals(true, state.value.prefs.onlineArtwork)
            assertEquals(listOf("online-artwork:true"), calls)
        }
    }
    @Test fun upAndDownPreserveTheAppAtTheScrolledEndOfTheRail() {
        val apps = (1..16).map { AppTile("p$it", "App $it", "p$it/.Main") }
        state.value = state.value.copy(apps = apps, prefs = state.value.prefs.copy(favorites = apps.map { it.id }))
        start()
        repeat(15) { key(Key.DirectionRight) }
        tile("App 16").assertIsFocused()
        key(Key.DirectionUp)
        tile("Change scene").assertIsFocused()
        key(Key.DirectionUp)
        tile("Settings").assertIsFocused()
        key(Key.DirectionLeft)
        tile("HDMI").assertIsFocused()
        key(Key.DirectionDown)
        tile("Change scene").assertIsFocused()
        key(Key.DirectionDown)
        tile("App 16").assertIsFocused()
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused()
        key(Key.DirectionUp)
        tile("App 16").assertIsFocused()
    }

    @Test fun cancelReturnsToOriginAndInputSelectionDispatchesOnce() {
        start()
        key(Key.DirectionRight)
        tile("Beta").assertIsFocused().performSemanticsAction(SemanticsActions.OnLongClick)
        // Compose composition can be idle before the separate Android dialog
        // window receives focus. Send real Back only once that window owns
        // the remote, then require the origin to regain focus promptly.
        ui.waitUntil(timeoutMillis = 2_000) {
            ui.onAllNodes(hasAnyAncestor(isDialog()) and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        back()
        ui.waitUntil(timeoutMillis = 2_000) {
            ui.onAllNodes(hasContentDescription("Beta") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        tile("Beta").assertIsFocused()
        key(Key.DirectionUp)
        tile("Change scene").assertIsFocused()
        key(Key.DirectionUp)
        tile("Settings").assertIsFocused()
        key(Key.DirectionLeft)
        tile("HDMI").assertIsFocused()
        key(Key.DirectionCenter)
        ui.onNode(hasText("Game console") and hasAnyAncestor(isDialog())).performSemanticsAction(SemanticsActions.OnClick)
        tile("HDMI").assertIsFocused()
        assertEquals(listOf("hdmi-1"), calls)
    }
    @Test fun upNextLaunchUsesPublishedProgramAndReturnsToFavorite() {
        start()
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused()
        key(Key.DirectionCenter)
        key(Key.DirectionUp)
        tile("Alpha").assertIsFocused()
        assertEquals(listOf("The Voyage"), calls)
    }

    @Test fun allAppsContainsNonFavoritesAndCanAddThenRemoveWithRemote() {
        val gamma = AppTile("c", "Gamma", "c/.Main")
        state.value = state.value.copy(apps = listOf(alpha, beta, gamma),
            prefs = state.value.prefs.copy(favorites = listOf(alpha.id)))
        start()
        key(Key.DirectionRight)
        tile("All apps").assertIsFocused()
        key(Key.DirectionCenter)
        ui.onNode(hasContentDescription("Gamma") and hasAnyAncestor(isDialog()))
            .performSemanticsAction(SemanticsActions.OnLongClick)
        ui.onNodeWithText("Add to Favorites").performSemanticsAction(SemanticsActions.OnClick)
        val focusedGamma = ui.onNode(hasContentDescription("Gamma") and isFocused())
        focusedGamma.assertExists()
        back()
        tile("All apps").assertIsFocused()
        key(Key.DirectionLeft)
        tile("Gamma").assertIsFocused()
        tile("Gamma").performSemanticsAction(SemanticsActions.OnLongClick)
        ui.onNodeWithText("Remove from Favorites").performSemanticsAction(SemanticsActions.OnClick)
        // The separate menu window may finish dismissing after Compose is idle.
        // Assert focus restoration only after Android returns focus to Home.
        ui.waitUntil(timeoutMillis = 2_000) {
            ui.onAllNodes(hasContentDescription("Alpha") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        tile("Alpha").assertIsFocused()
        assertEquals(listOf("favorite:c:true", "favorite:c:false"), calls)
    }

    @Test fun lostChildFocusRecoversAndRemoteCanStillMoveBetweenTiles() {
        lateinit var focusManager: FocusManager
        ui.setContent {
            LumenTheme {
                focusManager = LocalFocusManager.current
                HomeScreen(state.value, actions, reset.intValue)
            }
        }
        tile("Alpha").assertIsFocused()
        key(Key.DirectionRight)
        tile("Beta").assertIsFocused()
        // Simulate the focus tree losing its focused child at a window handoff.
        ui.runOnIdle { focusManager.clearFocus(force = true) }
        tile("Beta").assertIsFocused()
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused()
        ui.runOnIdle { focusManager.clearFocus(force = true) }
        tile("The Voyage").assertIsFocused()
        key(Key.DirectionUp)
        tile("Beta").assertIsFocused()
        key(Key.DirectionLeft)
        tile("Alpha").assertIsFocused()
    }

    @Test fun bothRailsCanScrollAfterMovingBetweenRows() {
        val apps = (1..12).map { AppTile("p$it", "App $it", "p$it/.Main") }
        val programs = (1L..12L).map { item.copy(id = it, title = "Program $it") }
        state.value = state.value.copy(apps = apps, programs = programs,
            prefs = state.value.prefs.copy(favorites = apps.map { it.id }))
        start()
        repeat(10) { key(Key.DirectionRight) }
        tile("App 11").assertIsFocused()
        key(Key.DirectionDown)
        tile("Program 1").assertIsFocused()
        repeat(10) { key(Key.DirectionRight) }
        tile("Program 11").assertIsFocused().assertIsDisplayed()
        key(Key.DirectionUp)
        tile("App 11").assertIsFocused().assertIsDisplayed()
        key(Key.DirectionRight)
        tile("App 12").assertIsFocused()
        key(Key.DirectionDown)
        tile("Program 11").assertIsFocused()
        key(Key.DirectionRight)
        tile("Program 12").assertIsFocused().assertIsDisplayed()
        key(Key.DirectionLeft)
        tile("Program 11").assertIsFocused()
        ui.runOnIdle { reset.intValue++ }
        tile("App 1").assertIsFocused().assertIsDisplayed()
    }

    @Test fun rapidRowCrossingAndHorizontalKeysAdvanceThePendingTarget() {
        val programs = (1L..12L).map { item.copy(id = it, title = "Program $it") }
        state.value = state.value.copy(programs = programs)
        start()
        // No idle waits between crossing the vertical viewport and scrolling
        // on the new rail: even if its target has not attached, subsequent
        // events must use its pending logical position.
        ui.onRoot().performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionDown)
            repeat(9) { pressKey(Key.DirectionRight) }
        }
        tile("Program 10").assertIsFocused().assertIsDisplayed()
        ui.onRoot().performKeyInput {
            pressKey(Key.DirectionUp)
            pressKey(Key.DirectionLeft)
        }
        tile("Alpha").assertIsFocused().assertIsDisplayed()
        key(Key.DirectionDown)
        tile("Program 10").assertIsFocused().assertIsDisplayed()
    }

    @Test fun rapidVerticalReversalsNeverSettleOrLaunchAnObsoleteTarget() {
        start()
        tile("Alpha").assertIsFocused()
        val header = tile("Settings").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val clock = ui.onNodeWithTag("home-clock").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        // Reverse across clipped rows before waiting for any reveal to settle.
        ui.onRoot().performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionDown)
            pressKey(Key.DirectionDown)
            pressKey(Key.DirectionUp)
            pressKey(Key.DirectionUp)
        }
        tile("Beta").assertIsFocused().assertIsDisplayed()
        assertEquals(header, tile("Settings").assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        assertEquals(clock, ui.onNodeWithTag("home-clock").assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        key(Key.DirectionCenter)
        ui.runOnIdle { assertEquals(listOf("b"), calls) }
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused().assertIsDisplayed()
        key(Key.DirectionCenter)
        ui.runOnIdle { assertEquals(listOf("b", "The Voyage"), calls) }
    }

    @Test fun headerShortcutsStayVisibleAndPinnedWhenScrollingThePage() {
        start()
        val hdmi = tile("HDMI").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val settings = tile("Settings").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val clock = ui.onNodeWithTag("home-clock").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused().assertIsDisplayed()
        key(Key.DirectionDown)
        tile("Game console").assertIsFocused().assertIsDisplayed()
        assertEquals(hdmi, tile("HDMI").assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        assertEquals(settings, tile("Settings").assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        assertEquals(clock, ui.onNodeWithTag("home-clock").assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        key(Key.DirectionUp)
        tile("The Voyage").assertIsFocused()
        key(Key.DirectionUp)
        tile("Alpha").assertIsFocused()
        key(Key.DirectionUp)
        tile("Change scene").assertIsFocused()
        key(Key.DirectionUp)
        tile("Settings").assertIsFocused().assertIsDisplayed()
        assertEquals(settings, tile("Settings").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun horizontalNavigationDoesNotMoveThePageOrSwapTheHero() {
        val recent = item.copy(id = 100, title = "Most recent", lastEngagementMs = 100L)
        val older = item.copy(id = 101, title = "Another episode", lastEngagementMs = 50L)
        state.value = state.value.copy(programs = listOf(recent, older))
        start()
        val appBounds = tile("Beta").fetchSemanticsNode().boundsInRoot
        val initialHero = ui.onNodeWithTag("gallery-scene-title").fetchSemanticsNode().boundsInRoot
        key(Key.DirectionRight)
        tile("Beta").assertIsFocused()
        assertEquals(appBounds, tile("Beta").fetchSemanticsNode().boundsInRoot)
        assertEquals(initialHero, ui.onNodeWithTag("gallery-scene-title").fetchSemanticsNode().boundsInRoot)
        ui.onNodeWithTag("gallery-scene-title").assertTextEquals("Original gradient")

        key(Key.DirectionDown)
        tile("Most recent").assertIsFocused()
        val nextTop = tile("Another episode").fetchSemanticsNode().boundsInRoot.top
        val hdmiBounds = tile("HDMI").fetchSemanticsNode().boundsInRoot
        key(Key.DirectionRight)
        tile("Another episode").assertIsFocused().assertIsDisplayed()
        assertEquals(nextTop, tile("Another episode").fetchSemanticsNode().boundsInRoot.top, .01f)
        assertEquals(hdmiBounds, tile("HDMI").fetchSemanticsNode().boundsInRoot)
        key(Key.DirectionUp)
        tile("Beta").assertIsFocused()
        ui.onNodeWithTag("gallery-scene-title").assertTextEquals("Original gradient")
    }

    @Test fun newRailsRestoreTheirOwnFocusAcrossSeveralSectionTransitions() {
        val gamma = AppTile("c", "Gamma", "c/.Main")
        val delta = AppTile("d", "Delta", "d/.Main")
        state.value = state.value.copy(apps = listOf(alpha, beta, gamma, delta),
            prefs = state.value.prefs.copy(favorites = listOf(alpha.id, beta.id)))
        start()
        key(Key.DirectionRight)
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused()
        key(Key.DirectionDown)
        tile("Gamma").assertIsFocused()
        key(Key.DirectionRight)
        tile("Delta").assertIsFocused()
        key(Key.DirectionDown)
        tile("Game console").assertIsFocused()
        key(Key.DirectionRight)
        tile("Wallpapers").assertIsFocused()
        key(Key.DirectionUp)
        tile("Delta").assertIsFocused()
        key(Key.DirectionDown)
        tile("Wallpapers").assertIsFocused()
        key(Key.DirectionUp)
        tile("Delta").assertIsFocused()
        key(Key.DirectionUp)
        tile("The Voyage").assertIsFocused()
        key(Key.DirectionUp)
        tile("Beta").assertIsFocused().assertIsDisplayed()
    }


    @Test fun selectingCinemaFromSettingsRestoresFocusToRealFeaturedProgram() {
        start()
        key(Key.DirectionUp)
        tile("Change scene").assertIsFocused()
        key(Key.DirectionUp)
        tile("Settings").assertIsFocused()
        key(Key.DirectionCenter)
        ui.onNodeWithText("Home layout: Gallery").performSemanticsAction(SemanticsActions.OnClick)
        tile("Gallery").assertIsFocused()
        tile("Cinema").performSemanticsAction(SemanticsActions.OnClick)
        tile("Resume featured").assertIsFocused().assertIsDisplayed()
        ui.onNodeWithTag("cinema-feature-title").assertTextEquals("The Voyage")
        val settings = tile("Settings").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        key(Key.DirectionRight)
        tile("Details featured").assertIsFocused()
        key(Key.DirectionCenter)
        ui.onNode(hasContentDescription("Close") and hasAnyAncestor(isDialog())).performSemanticsAction(SemanticsActions.OnClick)
        tile("Details featured").assertIsFocused()
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused().assertIsDisplayed()
        key(Key.DirectionDown)
        tile("Alpha").assertIsFocused().assertIsDisplayed()
        assertEquals(settings, tile("Settings").fetchSemanticsNode().boundsInRoot)
        assertEquals(listOf("preset:cinema"), calls)
    }

    @Test fun cinemaFallsBackToFavoritesWhenProviderContentDisappears() {
        state.value = state.value.copy(prefs = state.value.prefs.copy(homePreset = HomePreset.Cinema))
        start()
        tile("Resume featured").assertIsFocused()
        ui.runOnIdle { state.value = state.value.copy(programs = emptyList()) }
        tile("Alpha").assertIsFocused().assertIsDisplayed()
        tile("Change scene").assertExists()
        tile("Resume featured").assertDoesNotExist()
        key(Key.DirectionRight)
        tile("Beta").assertIsFocused()
    }

    @Test fun essentialSidebarShortcutsAndRowsShareTheSameFocusGraph() {
        state.value = state.value.copy(prefs = state.value.prefs.copy(homePreset = HomePreset.Essential))
        start()
        tile("Alpha").assertIsFocused()
        val header = tile("HDMI").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val sidebar = tile("Home").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val favorite = tile("Alpha").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        key(Key.DirectionLeft)
        tile("Home").assertIsFocused()
        key(Key.DirectionDown)
        tile("All apps shortcut").assertIsFocused()
        key(Key.DirectionDown)
        tile("Watch next").assertIsFocused()
        // A sidebar-only vertical traversal must never move the body viewport.
        key(Key.DirectionDown)
        tile("Personalize").assertIsFocused()
        assertEquals(favorite, tile("Alpha").fetchSemanticsNode().boundsInRoot)
        assertEquals(sidebar, tile("Home").fetchSemanticsNode().boundsInRoot)
        assertEquals(header, tile("HDMI").fetchSemanticsNode().boundsInRoot)
        key(Key.DirectionUp)
        tile("Watch next").assertIsFocused()
        key(Key.DirectionCenter)
        tile("The Voyage").assertIsFocused()
        key(Key.DirectionLeft)
        tile("Watch next").assertIsFocused()
        key(Key.DirectionRight)
        tile("The Voyage").assertIsFocused()
        key(Key.DirectionUp)
        tile("Alpha").assertIsFocused()
        assertEquals(header, tile("HDMI").fetchSemanticsNode().boundsInRoot)
        assertEquals(sidebar, tile("Home").fetchSemanticsNode().boundsInRoot)
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun essentialEmptyWatchNextShortcutCanReturnToItsOrigin() {
        state.value = state.value.copy(programs = emptyList(),
            prefs = state.value.prefs.copy(homePreset = HomePreset.Essential))
        start()
        key(Key.DirectionLeft)
        key(Key.DirectionDown)
        key(Key.DirectionDown)
        tile("Watch next").assertIsFocused()
        key(Key.DirectionCenter)
        ui.onNodeWithText("Your apps have not published any continue-watching items.").assertExists()
        ui.onNode(hasContentDescription("Close") and hasAnyAncestor(isDialog())).performSemanticsAction(SemanticsActions.OnClick)
        tile("Watch next").assertIsFocused()
        key(Key.DirectionRight)
        tile("Alpha").assertIsFocused()
    }

    @Test fun essentialPersonalizeCanReturnToGalleryWithoutChangingFavorites() {
        state.value = state.value.copy(prefs = state.value.prefs.copy(homePreset = HomePreset.Essential,
            favorites = listOf(beta.id)))
        start()
        tile("Beta").assertIsFocused()
        key(Key.DirectionLeft)
        repeat(3) { key(Key.DirectionDown) }
        tile("Personalize").assertIsFocused()
        key(Key.DirectionCenter)
        ui.onNodeWithText("Home layout: Essential").performSemanticsAction(SemanticsActions.OnClick)
        tile("Essential").assertIsFocused()
        tile("Gallery").performSemanticsAction(SemanticsActions.OnClick)
        tile("Beta").assertIsFocused()
        tile("Change scene").assertExists()
        tile("Personalize").assertDoesNotExist()
        assertEquals(listOf(beta.id), state.value.prefs.favorites)
        assertEquals(listOf("preset:gallery"), calls)
    }

    @Test fun watchNextLongPressShowsDetailsAndResumeStillUsesProvider() {
        start()
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused()
        tile("The Voyage").performSemanticsAction(SemanticsActions.OnLongClick)
        ui.onNode(hasContentDescription("Resume") and hasAnyAncestor(isDialog())).performSemanticsAction(SemanticsActions.OnClick)
        tile("The Voyage").assertIsFocused()
        assertEquals(listOf("The Voyage"), calls)
    }

    private fun awaitDialogFocus(label: String) {
        ui.waitUntil(5_000) {
            ui.onAllNodes(hasContentDescription(label) and isFocused() and hasAnyAncestor(isDialog()))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun awaitHomeFocus(label: String) {
        ui.waitUntil(5_000) {
            ui.runOnUiThread { ui.activity.hasWindowFocus() } &&
                ui.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() &&
                ui.onAllNodes(hasContentDescription(label) and isFocused())
                    .fetchSemanticsNodes().isNotEmpty()
        }
        tile(label).assertIsFocused().assertIsDisplayed()
    }

    private fun openCollectionsViaAllApps() {
        repeat(favoriteApps(state.value).size) { key(Key.DirectionRight) }
        tile("All apps").assertIsFocused()
        key(Key.DirectionCenter)
        awaitDialogFocus("Alpha")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
        awaitDialogFocus("Collections")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
    }

    @Test fun appGridRetainsSurvivingFocusAndRecoversWhenFocusedAppDisappears() {
        val gamma = AppTile("c", "Gamma", "c/.Main")
        val delta = AppTile("d", "Delta", "d/.Main")
        state.value = state.value.copy(apps = listOf(alpha, beta, gamma, delta),
            prefs = state.value.prefs.copy(favorites = listOf(alpha.id)))
        start()
        key(Key.DirectionRight)
        tile("All apps").assertIsFocused()
        key(Key.DirectionCenter)
        awaitDialogFocus("Alpha")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        awaitDialogFocus("Beta")

        // Removing the grid's initial app must not reset focus to the refreshed
        // first app or header when the viewer has already navigated elsewhere.
        ui.runOnIdle { state.value = state.value.copy(apps = listOf(beta, gamma, delta)) }
        awaitDialogFocus("Beta")
        ui.runOnIdle { state.value = state.value.copy(apps = listOf(alpha, beta, gamma, delta)) }
        awaitDialogFocus("Beta")

        // Remove the focused noninitial cell. A valid remaining cell (or the
        // header, if native focus chooses it) must become focused.
        ui.runOnIdle { state.value = state.value.copy(apps = listOf(alpha, gamma, delta)) }
        ui.waitUntil(5_000) {
            ui.onAllNodes((hasContentDescription("Alpha") or hasContentDescription("Gamma") or
                hasContentDescription("Delta") or hasContentDescription("Collections")) and
                isFocused() and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty()
        }
        ui.runOnIdle { state.value = state.value.copy(apps = emptyList()) }
        ui.waitUntil(5_000) {
            ui.onAllNodes((hasContentDescription("Collections") or hasContentDescription("Close")) and
                isFocused() and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty()
        }
        back()
        tile("All apps").assertIsFocused()
    }

    @Test fun remoteCreatesCollectionAddsMembersReordersAndReturnsToInvokingTile() {
        // Simulate DataStore taking longer than a dialog transition to publish
        // the saved collection. Until confirmed, no stale grid may open.
        deferCollectionCreate = true
        start()
        openCollectionsViaAllApps()
        awaitDialogFocus("New collection")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("A")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        ui.onNodeWithTag("collection-name-preview").assertTextEquals("A")
        repeat(4) { dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        awaitDialogFocus("Change letter case")
        repeat(5) { dialogKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT) }
        awaitDialogFocus("Save")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        // Verify submission independently of focus in the successor dialog.
        // A stale click callback must fail here, not masquerade as a timeout.
        ui.runOnIdle {
            assertEquals(emptyList<AppCollection>(), state.value.prefs.collections)
            val pending = requireNotNull(pendingCollectionCreate) {
                "Remote Save did not submit a collection"
            }
            assertEquals("A", pending.name)
        }
        ui.onNodeWithText("Creating collection").assertIsDisplayed()
        awaitDialogFocus("Back")
        ui.runOnIdle {
            assertEquals(emptyList<AppCollection>(), state.value.prefs.collections)
            val pending = requireNotNull(pendingCollectionCreate)
            assertEquals("A", pending.name)
            deferCollectionCreate = false
            pendingCollectionCreate = null
            actions.editCollection(pending)
        }
        // Confirmed creates open their empty grid with Manage focused, ready
        // to choose apps, rather than forcing another visit to the library.
        awaitDialogFocus("Manage")
        ui.onNode(hasText("A") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("Choose apps")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("Alpha")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        awaitDialogFocus("Beta")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("a", "b"), state.value.prefs.collections.single().appIds)
        back()
        back()
        awaitDialogFocus("Manage")
        ui.onNode(hasContentDescription("Beta") and hasAnyAncestor(isDialog()))
            .performSemanticsAction(SemanticsActions.OnLongClick)
        awaitDialogFocus("Move earlier")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("b", "a"), state.value.prefs.collections.single().appIds)
        back()
        awaitDialogFocus("Beta")
        back()
        back()
        awaitDialogFocus("Collections")
        back()
        tile("All apps").assertIsFocused()
    }

    @Test fun remoteFavoritesOrderUpdatesHomeAndIsSharedAcrossPresets() {
        start()
        openCollectionsViaAllApps()
        awaitDialogFocus("New collection")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        awaitDialogFocus("Favorites order")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("Alpha")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("Move later")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("b", "a"), state.value.prefs.favorites)
        back(); back(); back(); back()
        tile("All apps").assertIsFocused()
        ui.runOnIdle { state.value = state.value.copy(prefs = state.value.prefs.copy(homePreset = HomePreset.Essential)) }
        tile("Beta").assertIsFocused()
    }

    @Test fun contextualShelvesKeepIndependentRemoteFocusAcrossAllPresets() {
        state.value = state.value.copy(programs = emptyList(), prefs = state.value.prefs.copy(
            favorites = listOf(alpha.id, beta.id),
            collections = listOf(
                AppCollection("film", "Film", listOf(beta.id, alpha.id), showOnHome = true),
                AppCollection("music", "Music", listOf(beta.id, alpha.id), showOnHome = true),
                AppCollection("disabled", "Disabled", listOf(alpha.id)),
                AppCollection("missing", "Unavailable", listOf("missing"), showOnHome = true),
            ),
        ))
        start()
        for (preset in HomePreset.values()) {
            ui.runOnIdle { state.value = state.value.copy(prefs = state.value.prefs.copy(homePreset = preset)) }
            tile("Alpha").assertIsFocused()
            val header = tile("Settings").fetchSemanticsNode().boundsInRoot
            key(Key.DirectionDown)
            tile("Beta in Film").assertIsFocused().assertIsDisplayed()
            key(Key.DirectionRight)
            tile("Alpha in Film").assertIsFocused()
            key(Key.DirectionDown)
            tile("Beta in Music").assertIsFocused().assertIsDisplayed()
            key(Key.DirectionRight)
            tile("Alpha in Music").assertIsFocused()
            key(Key.DirectionUp)
            tile("Alpha in Film").assertIsFocused()
            key(Key.DirectionRight)
            tile("Open collection: Film").assertIsFocused().assertIsDisplayed()
            key(Key.DirectionCenter)
            awaitDialogFocus("Beta")
            back()
            tile("Open collection: Film").assertIsFocused()
            key(Key.DirectionLeft)
            tile("Alpha in Film").assertIsFocused()
            key(Key.DirectionDown)
            tile("Alpha in Music").assertIsFocused()
            assertEquals(header, tile("Settings").fetchSemanticsNode().boundsInRoot)
            tile("Alpha in Disabled").assertDoesNotExist()
            tile("Open collection: Unavailable").assertDoesNotExist()
            ui.runOnIdle { reset.intValue++ }
            tile("Alpha").assertIsFocused()
        }
        key(Key.DirectionDown)
        tile("Beta in Film").assertIsFocused()
        key(Key.DirectionCenter)
        ui.runOnIdle { assertEquals(listOf(beta.id), calls) }
        // The focused app disappears from just this collection, not from Favorites
        // or the second shelf. Recover to a valid sibling in the invoking shelf.
        tile("Beta in Film").performSemanticsAction(SemanticsActions.OnLongClick)
        ui.onNode(hasContentDescription("Remove from collection") and hasAnyAncestor(isDialog()))
            .performSemanticsAction(SemanticsActions.OnClick)
        tile("Alpha in Film").assertIsFocused()
        assertEquals(listOf(alpha.id), state.value.prefs.collections.first().appIds)
        key(Key.DirectionDown)
        tile("Beta in Music").assertIsFocused()
    }

    @Test fun lowerFocusedRowRemainsVisibleAfterContextualShelfChanges() {
        state.value = state.value.copy(programs = emptyList(), prefs = state.value.prefs.copy(
            favorites = listOf(alpha.id, beta.id),
            collections = listOf(
                AppCollection("film", "Film", listOf(alpha.id)),
                AppCollection("music", "Music", listOf(beta.id)),
            ),
        ))
        start()
        repeat(6) {
            if (ui.onAllNodes(hasContentDescription("Game console") and isFocused())
                    .fetchSemanticsNodes().isEmpty()) key(Key.DirectionDown)
        }
        tile("Game console").assertIsFocused().assertIsDisplayed()
        val header = tile("Settings").fetchSemanticsNode().boundsInRoot
        ui.runOnIdle {
            state.value = state.value.copy(prefs = state.value.prefs.copy(
                collections = state.value.prefs.collections.map { it.copy(showOnHome = true) },
            ))
        }
        tile("Game console").assertIsFocused().assertIsDisplayed()
        assertEquals(header, tile("Settings").fetchSemanticsNode().boundsInRoot)
        ui.runOnIdle {
            state.value = state.value.copy(prefs = state.value.prefs.copy(
                collections = state.value.prefs.collections.map { it.copy(showOnHome = false) },
            ))
        }
        tile("Game console").assertIsFocused().assertIsDisplayed()
        assertEquals(header, tile("Settings").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun remoteEnablesCollectionAndMovesItsHomeShelfEarlier() {
        state.value = state.value.copy(programs = emptyList(), prefs = state.value.prefs.copy(
            favorites = listOf(alpha.id, beta.id),
            collections = listOf(
                AppCollection("film", "Film", listOf(alpha.id), showOnHome = true),
                AppCollection("music", "Music", listOf(beta.id)),
            ),
        ))
        start()
        openCollectionsViaAllApps()
        awaitDialogFocus("Film")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        awaitDialogFocus("Music")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("Beta")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
        awaitDialogFocus("Manage")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("Choose apps")
        repeat(3) { dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        awaitDialogFocus("Show on Home")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("Hide from Home")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        awaitDialogFocus("Home shelf order")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("Move earlier")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        ui.runOnIdle { assertEquals(listOf("music", "film"), state.value.prefs.collections.map { it.id }) }
        // The same focused control remains present after reaching the boundary.
        // An additional OK is a no-op, while Down reaches the reverse action.
        awaitDialogFocus("Move earlier")
        ui.onNode(hasText("Already first") and hasAnyAncestor(isDialog()), useUnmergedTree = true).assertIsDisplayed()
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        ui.runOnIdle { assertEquals(listOf("music", "film"), state.value.prefs.collections.map { it.id }) }
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        awaitDialogFocus("Move later")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        ui.runOnIdle { assertEquals(listOf("film", "music"), state.value.prefs.collections.map { it.id }) }
        awaitDialogFocus("Move later")
        ui.onNode(hasText("Already last") and hasAnyAncestor(isDialog()), useUnmergedTree = true).assertIsDisplayed()
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
        awaitDialogFocus("Move earlier")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        ui.runOnIdle { assertEquals(listOf("music", "film"), state.value.prefs.collections.map { it.id }) }
        back(); back(); back(); back()
        awaitDialogFocus("Collections")
        back()
        tile("All apps").assertIsFocused()
        key(Key.DirectionDown)
        tile("Beta in Music").assertIsFocused()
        key(Key.DirectionDown)
        tile("Alpha in Film").assertIsFocused()
        key(Key.DirectionUp)
        tile("Beta in Music").assertIsFocused()
        key(Key.DirectionRight)
        tile("Open collection: Music").assertIsFocused()
        key(Key.DirectionCenter)
        awaitDialogFocus("Beta")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
        awaitDialogFocus("Manage")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("Choose apps")
        repeat(3) { dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        awaitDialogFocus("Hide from Home")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("Show on Home")
        back(); back()
        tile("Beta in Music").assertDoesNotExist()
        tile("Alpha").assertIsFocused()
        assertEquals(listOf(false, true), state.value.prefs.collections.map { it.showOnHome })
        key(Key.DirectionDown)
        tile("Alpha in Film").assertIsFocused()
    }

    @Test fun captureNativeCollectionsReview() {
        state.value = state.value.copy(prefs = state.value.prefs.copy(collections = listOf(
            AppCollection("demo-film", "Film night", listOf("a", "b")),
            AppCollection("demo-weekend", "Weekend", listOf("b")),
        )))
        val output = File(requireNotNull(ui.activity.getExternalFilesDir(null)), "lumen-native-review")
        output.mkdirs()
        start()
        openCollectionsViaAllApps()
        awaitDialogFocus("Film night")
        fun capture(name: String) {
            val image = ui.onNode(isDialog()).captureToImage().asAndroidBitmap()
            File(output, "$name.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        capture("collections-library")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("Alpha")
        capture("collections-app-grid")
    }

    /** Native review frames from the same deterministic, non-personal content.
     * The test uses the real Home composable; nothing is shipped in the app. */
    @Test fun captureNativePresetReview() {
        val apps = listOf("Video", "Music", "Movies", "Photos", "Games", "Live TV", "Radio", "Library")
            .mapIndexed { i, label -> AppTile("demo$i", label, "demo$i/.Main") }
        val programs = listOf("The Voyage", "Blue Horizon", "City at Night", "Wild Places")
            .mapIndexed { i, label -> item.copy(id = i.toLong() + 10, title = label,
                subtitle = "Episode ${i + 1}", positionMs = (i + 1) * 75000L,
                lastEngagementMs = (10 - i).toLong()) }
        state.value = state.value.copy(apps = apps, programs = programs,
            prefs = state.value.prefs.copy(favorites = apps.take(6).map { it.id }))
        val output = File(requireNotNull(ui.activity.getExternalFilesDir(null)), "lumen-native-review")
        output.mkdirs()
        start()
        fun capture(name: String) {
            ui.waitForIdle()
            val image = ui.onRoot().captureToImage().asAndroidBitmap()
            File(output, "$name.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        tile("Video").assertIsFocused().assertIsDisplayed()
        capture("01-gallery-home")
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused().assertIsDisplayed()
        capture("02-gallery-watch-next")
        ui.runOnIdle { state.value = state.value.copy(prefs = state.value.prefs.copy(homePreset = HomePreset.Cinema)) }
        tile("Resume featured").assertIsFocused().assertIsDisplayed()
        capture("03-cinema-home")
        key(Key.DirectionDown)
        tile("The Voyage").assertIsFocused().assertIsDisplayed()
        capture("04-cinema-watch-next")
        ui.runOnIdle { state.value = state.value.copy(prefs = state.value.prefs.copy(homePreset = HomePreset.Essential)) }
        tile("Video").assertIsFocused().assertIsDisplayed()
        capture("05-essential-home")
        key(Key.DirectionLeft)
        tile("Home").assertIsFocused()
        capture("06-essential-sidebar")
        // A separate synthetic Home shelf fixture, after the original comparison.
        ui.runOnIdle {
            state.value = state.value.copy(programs = emptyList(), prefs = state.value.prefs.copy(
                homePreset = HomePreset.Gallery,
                collections = listOf(AppCollection("review-shelf", "Evening collection",
                    listOf(apps[1].id, apps[3].id, apps[4].id), showOnHome = true)),
            ))
        }
        tile("Video").assertIsFocused()
        key(Key.DirectionDown)
        tile("Music in Evening collection").assertIsFocused().assertIsDisplayed()
        capture("08-contextual-gallery")
    }

    @Test fun ambientGalleryFromQuickAccessAndScenesRestoresFocusWithoutChangingWallpaper() {
        val root = requireNotNull(ui.activity.getExternalFilesDir(null))
        // Review captures must never include someone's pre-existing photo pack.
        org.junit.Assume.assumeTrue(WallpaperChoice.values().mapNotNull { it.filePath }
            .none { File(root, it).exists() })
        org.junit.Assume.assumeTrue(!File(root, "ambient/catalog.json").exists())
        org.junit.Assume.assumeTrue(!File(root, "wallpapers/monet.credit.txt").exists())
        val cityPhoto = File(root, "ambient/lumen-fixture-city.jpg")
        org.junit.Assume.assumeTrue(!cityPhoto.exists())
        val created = mutableListOf<File>()
        try {
            val legacy = listOf(WallpaperChoice.Alpine, WallpaperChoice.Coast, WallpaperChoice.Monet,
                WallpaperChoice.Elephant).map { File(root, requireNotNull(it.filePath)) }
            (legacy + cityPhoto).forEachIndexed { index, photo ->
                requireNotNull(photo.parentFile).mkdirs()
                created += photo
                // Purpose-built software gradient for this isolated review only.
                // Portrait fixture tests that Fit retains side mattes
                // while Fill explicitly crops to a full screen.
                val width = if (index == 2) 360 else 640
                val height = if (index == 2) 640 else 360
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    val colors = when (index) {
                        0 -> intArrayOf(0xff183043.toInt(), 0xffd19c6a.toInt())
                        1 -> intArrayOf(0xff164d68.toInt(), 0xffa3b7e4.toInt())
                        2 -> intArrayOf(0xff203c35.toInt(), 0xff9bb8a3.toInt())
                        3 -> intArrayOf(0xff68462e.toInt(), 0xffe5bf80.toInt())
                        else -> intArrayOf(0xff3b355f.toInt(), 0xffdfa9bc.toInt())
                    }
                    val paint = android.graphics.Paint().apply {
                        shader = android.graphics.LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), colors, null,
                            android.graphics.Shader.TileMode.CLAMP)
                    }
                    android.graphics.Canvas(bitmap).drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                    photo.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it)) }
                } finally { bitmap.recycle() }
            }
            val cityCatalog = File(root, "ambient/catalog.json")
            created += cityCatalog
            val cityBytes = cityPhoto.readBytes()
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(cityBytes)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            cityCatalog.writeText(org.json.JSONObject().put("version", 1).put("entries",
                org.json.JSONArray().put(org.json.JSONObject()
                    .put("id", "lumen-fixture-city").put("title", "Synthetic city study")
                    .put("category", "cities").put("creator", "Fixture studio")
                    .put("credit", "Synthetic emulator catalog fixture")
                    .put("bytes", cityBytes.size).put("sha256", digest))).toString())
            val credit = File(root, "wallpapers/alpine.credit.txt")
            if (!credit.exists()) {
                created += credit
                credit.writeText("Synthetic emulator review fixture")
            }
            start()
            ui.waitUntil(timeoutMillis = 5_000) {
                ui.onAllNodes(hasContentDescription("Scene: Matterhorn at twilight"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            key(Key.DirectionDown)
            tile("The Voyage").assertIsFocused()
            key(Key.DirectionDown)
            tile("Scene: Matterhorn at twilight").assertIsFocused()
            key(Key.DirectionDown)
            tile("Game console").assertIsFocused()
            key(Key.DirectionRight)
            tile("Wallpapers").assertIsFocused()
            key(Key.DirectionRight)
            tile("Ambient gallery").assertIsFocused()
            key(Key.DirectionCenter)
            awaitDialogFocus("All")
            ui.onNodeWithText("5 installed photos").assertIsDisplayed()
            if (credit in created) {
                val output = File(root, "lumen-native-review").apply { mkdirs() }
                ui.waitUntil(timeoutMillis = 5_000) {
                    listOf("all", "landscapes", "wildlife", "cities", "fine-art").all { id ->
                        ui.onAllNodes(hasTestTag("ambient-preview:$id"), useUnmergedTree = true)
                            .fetchSemanticsNodes().isNotEmpty()
                    }
                }
                val image = ui.onNodeWithTag("ambient-library").captureToImage().asAndroidBitmap()
                File(output, "08-ambient-library.png").outputStream().use {
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            awaitDialogFocus("Landscapes")
            ui.onNodeWithText("2 installed photos").assertIsDisplayed()
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            fun awaitPhoto(title: String) {
                ui.waitUntil(timeoutMillis = 5_000) {
                    ui.onAllNodes(hasTestTag("ambient-title") and hasText(title)).fetchSemanticsNodes().isNotEmpty() &&
                        ui.onAllNodes(hasTestTag("ambient-surface") and isFocused()).fetchSemanticsNodes().isNotEmpty()
                }
            }
            awaitPhoto("Matterhorn at twilight")
            if (credit in created) {
                ui.onNodeWithText("Synthetic emulator review fixture").assertIsDisplayed()
                val output = File(root, "lumen-native-review").apply { mkdirs() }
                val image = ui.onNodeWithTag("ambient-surface").captureToImage().asAndroidBitmap()
                File(output, "07-ambient-gallery.png").outputStream().use {
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
            ui.onNodeWithTag("ambient-chrome").assertDoesNotExist()
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            awaitPhoto("Matterhorn at twilight")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
            awaitPhoto("Cape Blanco")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            awaitPhoto("Matterhorn at twilight")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            ui.onNodeWithText("Playing", substring = true).assertIsDisplayed()
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            ui.onNodeWithText("Paused", substring = true).assertIsDisplayed()
            back()
            awaitDialogFocus("Landscapes")
            assertEquals(AmbientCategory.Landscapes, state.value.prefs.ambient.category)

            // The dedicated controls rail retains each control's focus
            // after the small preference dialog returns.
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
            awaitDialogFocus("All")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            awaitDialogFocus("Playback: Ordered")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Ordered")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            awaitDialogFocus("Shuffle")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Playback: Shuffle")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            awaitDialogFocus("Duration: 1 minute")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("1 minute")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
            awaitDialogFocus("30 seconds")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Duration: 30 seconds")
            if (credit in created) {
                val output = File(root, "lumen-native-review")
                ui.waitUntil(timeoutMillis = 5_000) {
                    ui.onAllNodes(hasTestTag("ambient-preview:fine-art"), useUnmergedTree = true)
                        .fetchSemanticsNodes().isNotEmpty()
                }
                val image = ui.onNodeWithTag("ambient-library").captureToImage().asAndroidBitmap()
                File(output, "09-ambient-playback-controls.png").outputStream().use {
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }

            // Change framing and caption using only the D-pad. Fill is
            // labelled crop, and hiding the caption retains remote hints.
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            awaitDialogFocus("Framing: Original aspect")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Original aspect")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            awaitDialogFocus("Fill (crop)")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Framing: Fill (crop)")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            awaitDialogFocus("Caption: Discreet")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Discreet")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            awaitDialogFocus("Hidden")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Caption: Hidden")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
            awaitDialogFocus("Fine Art")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            ui.waitUntil(timeoutMillis = 5_000) {
                ui.onAllNodes(hasTestTag("ambient-artwork") and hasContentDescription("Water Lilies"))
                    .fetchSemanticsNodes().isNotEmpty() &&
                    ui.onAllNodes(hasTestTag("ambient-controls")).fetchSemanticsNodes().isNotEmpty() &&
                    // The artwork can decode before the dialog gains remote focus.
                    ui.onAllNodes(hasTestTag("ambient-surface") and isFocused()).fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithTag("ambient-caption").assertDoesNotExist()
            ui.onNodeWithText("Fill (crop)", substring = true).assertIsDisplayed()
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
            ui.onNodeWithTag("ambient-chrome").assertDoesNotExist()
            val filled = ui.onNodeWithTag("ambient-surface").captureToImage().asAndroidBitmap()
            org.junit.Assert.assertNotEquals(android.graphics.Color.BLACK, filled.getPixel(16, filled.height / 2))
            if (credit in created) {
                val output = File(root, "lumen-native-review")
                File(output, "10-ambient-fill-crop.png").outputStream().use {
                    check(filled.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            back()
            awaitDialogFocus("Fine Art")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            awaitDialogFocus("Caption: Hidden")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Hidden")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
            awaitDialogFocus("Discreet")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Caption: Discreet")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
            awaitDialogFocus("Framing: Fill (crop)")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Fill (crop)")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
            awaitDialogFocus("Original aspect")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Framing: Original aspect")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
            awaitDialogFocus("Cities")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitPhoto("Synthetic city study")
            ui.onNodeWithText("Synthetic emulator catalog fixture").assertIsDisplayed()
            back()
            awaitDialogFocus("Cities")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            awaitDialogFocus("Fine Art")
            ui.onAllNodesWithText("1 installed photo").assertCountEquals(3)
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitPhoto("Water Lilies")
            ui.onNodeWithText("Claude Monet").assertIsDisplayed()
            val fitted = ui.onNodeWithTag("ambient-surface").captureToImage().asAndroidBitmap()
            assertEquals(android.graphics.Color.BLACK, fitted.getPixel(16, fitted.height / 2))
            if (credit in created) {
                val output = File(root, "lumen-native-review")
                File(output, "11-ambient-original-aspect.png").outputStream().use {
                    check(fitted.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            ui.onNodeWithTag("ambient-surface").assert(
                SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Rotation paused"))
            back()
            awaitDialogFocus("Fine Art")
            back()
            tile("Ambient gallery").assertIsFocused().assertIsDisplayed()
            key(Key.DirectionUp)
            tile("Scene: Matterhorn at twilight").assertIsFocused()
            tile("Scene: Matterhorn at twilight").performSemanticsAction(SemanticsActions.OnLongClick)
            awaitPhoto("Matterhorn at twilight")
            back()
            tile("Scene: Matterhorn at twilight").assertIsFocused()
            ui.runOnIdle {
                assertEquals(WallpaperChoice.Gradient, state.value.prefs.wallpaper)
                assertEquals(AmbientPreferences(AmbientCategory.FineArt, AmbientOrder.Shuffle,
                    AmbientInterval.ThirtySeconds), state.value.prefs.ambient)
                assertEquals(emptyList<String>(), calls)
            }
        } finally {
            created.forEach { it.delete() }
        }
    }

    @Test fun personalExhibitionPlaysSavedSequenceAndRestoresAllInvokingFocus() {
        val root = requireNotNull(ui.activity.getExternalFilesDir(null))
        org.junit.Assume.assumeTrue(WallpaperChoice.values().mapNotNull { it.filePath }
            .none { File(root, it).exists() })
        org.junit.Assume.assumeTrue(!File(root, "ambient/catalog.json").exists())
        val fixtureChoices = listOf(WallpaperChoice.Alpine, WallpaperChoice.Coast)
        val created = mutableListOf<File>()
        try {
            fixtureChoices.forEachIndexed { index, choice ->
                val file = File(root, requireNotNull(choice.filePath))
                requireNotNull(file.parentFile).mkdirs()
                check(file.createNewFile())
                created += file
                val bitmap = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(if (index == 0) 0xff204b65.toInt() else 0xffad7855.toInt())
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
                } finally { bitmap.recycle() }
            }
            val original = state.value.prefs
            val salon = AmbientExhibition("evening-salon", "Evening salon",
                listOf(WallpaperChoice.Coast.id, WallpaperChoice.Alpine.id, "local:missing-fixture"))
            state.value = state.value.copy(prefs = original.copy(
                ambient = original.ambient.copy(exhibitions = listOf(salon))))
            start()
            ui.waitUntil(5_000) {
                ui.onAllNodes(hasContentDescription("Scene: Matterhorn at twilight")).fetchSemanticsNodes().isNotEmpty()
            }
            key(Key.DirectionDown)
            tile("The Voyage").assertIsFocused()
            key(Key.DirectionDown)
            tile("Scene: Matterhorn at twilight").assertIsFocused()
            key(Key.DirectionDown)
            tile("Game console").assertIsFocused()
            key(Key.DirectionRight)
            tile("Wallpapers").assertIsFocused()
            key(Key.DirectionRight)
            tile("Ambient gallery").assertIsFocused()
            key(Key.DirectionCenter)
            awaitDialogFocus("All")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_UP)
            awaitDialogFocus("My exhibitions")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Evening salon")
            ui.onNodeWithText("2 of 3 available").assertIsDisplayed()
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            awaitDialogFocus("Play exhibition")
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            fun awaitArtwork(title: String) {
                ui.waitUntil(5_000) {
                    ui.onAllNodes(hasTestTag("ambient-artwork") and hasContentDescription(title))
                        .fetchSemanticsNodes().isNotEmpty() &&
                        ui.onAllNodes(hasTestTag("ambient-surface") and isFocused()).fetchSemanticsNodes().isNotEmpty()
                }
            }
            awaitArtwork(WallpaperChoice.Coast.label)
            ui.onNodeWithText("Evening salon").assertIsDisplayed()
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            awaitArtwork(WallpaperChoice.Alpine.label)
            dialogKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            awaitArtwork(WallpaperChoice.Coast.label)
            back()
            awaitDialogFocus("Play exhibition")
            back()
            awaitDialogFocus("Evening salon")
            back()
            awaitDialogFocus("My exhibitions")
            back()
            awaitHomeFocus("Ambient gallery")
            ui.runOnIdle {
                assertEquals(original.wallpaper, state.value.prefs.wallpaper)
                assertEquals(original.ambient.category, state.value.prefs.ambient.category)
                assertEquals(listOf(salon), state.value.prefs.ambient.exhibitions)
                assertEquals(emptyList<String>(), calls)
            }
        } finally {
            created.forEach { it.delete() }
        }
    }

    @Test fun ambientGalleryWithNoPackCanReturnToHome() {
        val root = requireNotNull(ui.activity.getExternalFilesDir(null))
        org.junit.Assume.assumeTrue(WallpaperChoice.values().mapNotNull { it.filePath }
            .none { File(root, it).exists() })
        org.junit.Assume.assumeTrue(!File(root, "ambient/catalog.json").exists())
        start()
        key(Key.DirectionUp)
        key(Key.DirectionUp)
        tile("Settings").assertIsFocused()
        key(Key.DirectionCenter)
        ui.waitUntil(timeoutMillis = 5_000) {
            ui.onAllNodes(hasContentDescription("Home layout: Gallery") and isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
        // Scroll the menu by key until the new option appears (other settings
        // additions need not alter this test's hardcoded navigation index).
        var reached = false
        repeat(16) {
            if (!reached) {
                if (ui.onAllNodes(hasContentDescription("Ambient gallery") and isFocused())
                        .fetchSemanticsNodes().isNotEmpty()) reached = true
                else dialogKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            }
        }
        ui.onNode(hasContentDescription("Ambient gallery") and isFocused()).assertIsFocused()
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        awaitDialogFocus("All")
        repeat(2) { dialogKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT) }
        awaitDialogFocus("Wildlife")
        dialogKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        ui.waitUntil(timeoutMillis = 5_000) {
            ui.onAllNodes(hasText("No photos available")).fetchSemanticsNodes().isNotEmpty() &&
                ui.onAllNodes(hasTestTag("ambient-surface") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("No local photos in Wildlife.", substring = true).assertIsDisplayed()
        back()
        awaitDialogFocus("Wildlife")
        back()
        tile("Settings").assertIsFocused()
        ui.runOnIdle { assertEquals(emptyList<String>(), calls) }
    }

}
