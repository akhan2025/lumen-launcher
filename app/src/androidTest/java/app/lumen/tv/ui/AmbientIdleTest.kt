package app.lumen.tv.ui

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.KeyEvent as NativeKeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import app.lumen.tv.HomeActions
import app.lumen.tv.HomeEvent
import app.lumen.tv.LaunchKind
import app.lumen.tv.domain.*
import java.io.File
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Real isolated Android window/remote events, injected monotonic time. Tests
 * use only generated JPEGs and refuse to overwrite an installed local pack. */
@OptIn(ExperimentalTestApi::class)
class AmbientIdleTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val alpha = AppTile("a", "Alpha", "a/.Main")
    private val beta = AppTile("b", "Beta", "b/.Main")
    private val state = mutableStateOf(HomeUiState(apps = listOf(alpha, beta), loaded = true))
    private val reset = mutableIntStateOf(0)
    private val calls = mutableListOf<String>()
    private val launches = Channel<HomeEvent>(Channel.UNLIMITED)

    private class FakeClock {
        val now = MutableStateFlow(0L)
        @Volatile var deadline: Long? = null
            private set
        @Volatile var waits = 0
            private set
        val timing = AmbientIdleTiming({ now.value }) { millis ->
            val until = now.value + millis
            deadline = until
            waits++
            try { now.first { it >= until } } finally { deadline = null }
        }
        fun advance(millis: Long) { now.value += millis }
    }
    private val clock = FakeClock()
    private val actions = object : HomeActions {
        override val events = launches.receiveAsFlow()
        override fun launchApp(tile: AppTile) { calls += tile.id }
        override fun launchProgram(item: WatchNextItem) { calls += item.title }
        override fun launchHdmi(input: HdmiInput) { calls += input.id }
        override fun openDeviceSettings(control: DeviceControl) { calls += control.name }
        override fun pin(id: String) = Unit
        override fun unpin(id: String) = Unit
        override fun hide(id: String) = Unit
        override fun unhide(id: String) = Unit
        override fun resetPins() = Unit
        override fun setFavorite(id: String, favorite: Boolean) = Unit
        override fun resetFavorites() = Unit
        override fun moveFavorite(id: String, direction: ReorderDirection) = Unit
        override fun editCollection(change: CollectionEdit) = Unit
        override fun editAmbient(change: AmbientPreferenceEdit) {
            state.value = state.value.copy(prefs = state.value.prefs.withAmbientEdit(change))
        }
        override fun editAmbientExhibition(change: AmbientExhibitionEdit, installed: List<AmbientEntry>) = Unit
        override fun setWallpaper(choice: WallpaperChoice) = Unit
        override fun setWallpaperRotation(rotation: WallpaperRotation) = Unit
        override fun setOnlineArtwork(enabled: Boolean) = Unit
        override fun setHomePreset(preset: HomePreset) = Unit
        override fun refresh() = Unit
        override suspend fun appArtwork(tile: AppTile) = null
        override suspend fun programArtwork(item: WatchNextItem, allowOnline: Boolean) = null
    }

    private fun start(enabled: Boolean = false) {
        if (enabled) actions.editAmbient(AmbientPreferenceEdit.Idle(AmbientIdleDelay.OneMinute))
        ui.setContent {
            CompositionLocalProvider(LocalAmbientIdleTiming provides clock.timing) {
                LumenTheme { HomeScreen(state.value, actions, reset.intValue) }
            }
        }
        awaitFocus("Alpha")
    }

    private fun key(key: Key) = ui.onRoot().performKeyInput { pressKey(key) }
    private fun remote(code: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        ui.waitForIdle()
    }
    private fun awaitFocus(label: String) {
        ui.waitUntil(5_000) {
            ui.onAllNodes(hasContentDescription(label) and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
    }
    private fun awaitDeadline(expected: Long) = ui.waitUntil(5_000) { clock.deadline == expected }
    private fun advance(millis: Long) { ui.runOnIdle { clock.advance(millis) }; ui.waitForIdle() }
    private fun awaitGallery() {
        ui.waitUntil(5_000) {
            ui.onAllNodes(hasTestTag("ambient-surface") and isFocused() and
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Rotation playing"))
                .fetchSemanticsNodes().isNotEmpty() &&
                ui.onAllNodes(hasTestTag("ambient-artwork")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun emptyRoot(): File {
        val root = requireNotNull(ui.activity.getExternalFilesDir(null))
        assumeTrue(WallpaperChoice.values().mapNotNull { it.filePath }.none { File(root, it).exists() })
        assumeTrue(!File(root, "ambient/catalog.json").exists())
        return root
    }

    private fun withSyntheticPack(test: (File) -> Unit) {
        val root = emptyRoot()
        val files = mutableListOf<File>()
        try {
            listOf(WallpaperChoice.Alpine, WallpaperChoice.Coast).forEachIndexed { index, choice ->
                val file = File(root, requireNotNull(choice.filePath))
                requireNotNull(file.parentFile).mkdirs()
                check(file.createNewFile())
                files += file
                val image = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
                try {
                    image.eraseColor(if (index == 0) 0xff224966.toInt() else 0xff9f7e60.toInt())
                    file.outputStream().use { check(image.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
                } finally { image.recycle() }
            }
            test(root)
        } finally {
            files.forEach { it.delete() }
        }
    }

    @Test fun idlePreflightChoosesScheduledExhibitionWithoutChangingSavedCategory() = withSyntheticPack {
        val group = AmbientExhibition("evening", "Evening salon", listOf(WallpaperChoice.Coast.id, WallpaperChoice.Alpine.id))
        val rule = AmbientScheduleRule("evening-rule", AllAmbientScheduleDays, 18 * 60, 23 * 60,
            AmbientScheduleTarget.Exhibition(group.id))
        val prefs = AmbientPreferences(category = AmbientCategory.Landscapes,
            exhibitions = listOf(group), schedule = AmbientSchedule(true, listOf(rule)))
        val context = ui.activity.applicationContext
        val selected = runBlocking {
            withTimeout(10_000) {
                requireNotNull(prepareIdleAmbient(context, prefs) { ZonedDateTime.parse("2026-12-22T20:00-05:00") })
            }
        }
        assertEquals("Evening salon", selected.title)
        assertEquals(listOf(WallpaperChoice.Coast, WallpaperChoice.Alpine), selected.photos)
        assertEquals(WallpaperChoice.Coast, selected.start)
        assertNotNull(selected.takeInitialPhoto())
        assertNull(selected.takeInitialPhoto()) // transfer once, no retained duplicate
        assertEquals(AmbientCategory.Landscapes, prefs.category)
        val fallback = runBlocking {
            withTimeout(10_000) {
                requireNotNull(prepareIdleAmbient(context, prefs) { ZonedDateTime.parse("2026-12-22T08:00-05:00") })
            }
        }
        assertNull(fallback.title)
        assertEquals(AmbientCategory.Landscapes, fallback.category)
        assertEquals(WallpaperChoice.Alpine, fallback.start)
    }

    @Test fun defaultOffAndRemoteSettingsDoNotActivateWhileModalIsOpen() = withSyntheticPack { root ->
        start()
        advance(600_000)
        assertEquals(0, clock.waits)
        ui.onNodeWithTag("ambient-surface").assertDoesNotExist()
        key(Key.DirectionUp)
        key(Key.DirectionUp)
        awaitFocus("Settings")
        key(Key.DirectionCenter)
        awaitFocus("Home layout: Gallery")
        val idleOff = hasContentDescription("Idle gallery: Off") and isFocused()
        repeat(16) {
            if (ui.onAllNodes(idleOff).fetchSemanticsNodes().isEmpty()) remote(NativeKeyEvent.KEYCODE_DPAD_DOWN)
        }
        awaitFocus("Idle gallery: Off")
        remote(NativeKeyEvent.KEYCODE_DPAD_CENTER)
        awaitFocus("Off")
        val output = File(root, "lumen-native-review").apply { mkdirs() }
        ui.onNodeWithText("Idle gallery").assertIsDisplayed()
        remote(NativeKeyEvent.KEYCODE_DPAD_DOWN)
        awaitFocus("1 minute")
        remote(NativeKeyEvent.KEYCODE_DPAD_CENTER)
        awaitFocus("Idle gallery: 1 minute")
        advance(600_000)
        ui.onNodeWithTag("ambient-surface").assertDoesNotExist()
        assertEquals(AmbientIdleDelay.OneMinute, state.value.prefs.ambient.idle)
        remote(NativeKeyEvent.KEYCODE_BACK)
        awaitFocus("Settings")
        awaitDeadline(clock.now.value + 60_000)
        advance(60_000)
        awaitGallery()
        File(output, "13-ambient-idle-playback.png").outputStream().use {
            check(ui.onNodeWithTag("ambient-surface").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        remote(NativeKeyEvent.KEYCODE_BACK)
        awaitFocus("Settings")
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun activeInputRestartsEpochAndDismissalConsumesMatchingReleaseWithoutLaunching() = withSyntheticPack {
        start(enabled = true)
        awaitDeadline(60_000)
        advance(59_999)
        key(Key.DirectionRight)
        awaitFocus("Beta")
        awaitDeadline(119_999)
        advance(1)
        ui.onNodeWithTag("ambient-surface").assertDoesNotExist()
        advance(59_999)
        awaitGallery()
        val original = state.value.prefs
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val down = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(NativeKeyEvent(down, down, NativeKeyEvent.ACTION_DOWN,
            NativeKeyEvent.KEYCODE_DPAD_CENTER, 0))
        ui.waitForIdle()
        ui.onNodeWithTag("ambient-surface").assertExists()
        instrumentation.sendKeySync(NativeKeyEvent(down, SystemClock.uptimeMillis(),
            NativeKeyEvent.ACTION_UP, NativeKeyEvent.KEYCODE_DPAD_CENTER, 0))
        awaitFocus("Beta")
        ui.onNodeWithTag("ambient-surface").assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
        assertEquals(original, state.value.prefs)
        awaitDeadline(clock.now.value + 60_000)
        key(Key.DirectionCenter)
        ui.runOnIdle { assertEquals(listOf("b"), calls) }
        advance(600_000)
        // No launch-result yet: remain on Home instead of stealing focus.
        ui.onNodeWithTag("ambient-surface").assertDoesNotExist()
        ui.runOnIdle { check(launches.trySend(HomeEvent.LaunchResult(LaunchKind.App, false)).isSuccess) }
        awaitDeadline(clock.now.value + 60_000)
        advance(60_000)
        awaitGallery()
        remote(NativeKeyEvent.KEYCODE_DPAD_LEFT)
        awaitFocus("Beta") // no navigation leakage
        ui.onNodeWithTag("ambient-surface").assertDoesNotExist()
        assertEquals(listOf("b"), calls)
    }

    @Test fun emptyPackMakesOneAttemptWithoutRetryingUntilActivity() {
        emptyRoot()
        start(enabled = true)
        awaitDeadline(60_000)
        advance(60_000)
        ui.waitUntil(5_000) { clock.deadline == null }
        val attempts = clock.waits
        advance(600_000)
        assertEquals(attempts, clock.waits)
        ui.onNodeWithTag("ambient-surface").assertDoesNotExist()
        key(Key.DirectionRight)
        awaitFocus("Beta")
        awaitDeadline(clock.now.value + 60_000)
        advance(60_000)
        ui.waitUntil(5_000) { clock.deadline == null }
        ui.onNodeWithTag("ambient-surface").assertDoesNotExist()
        assertTrue(clock.waits > attempts)
    }

    @Test fun resumedLossAndHomeIntentDiscardPriorIdleTime() = withSyntheticPack {
        start(enabled = true)
        awaitDeadline(60_000)
        advance(50_000)
        ui.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        ui.waitUntil(5_000) { clock.deadline == null }
        clock.advance(600_000)
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        awaitFocus("Alpha")
        awaitDeadline(clock.now.value + 60_000)
        advance(59_999)
        ui.onNodeWithTag("ambient-surface").assertDoesNotExist()
        ui.runOnIdle { reset.intValue++ }
        awaitDeadline(clock.now.value + 60_000)
        advance(60_000)
        awaitGallery()
        remote(NativeKeyEvent.KEYCODE_BACK)
        awaitFocus("Alpha")
    }
}
