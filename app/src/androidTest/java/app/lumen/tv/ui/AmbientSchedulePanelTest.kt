package app.lumen.tv.ui

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.lumen.tv.domain.*
import java.io.File
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class AmbientSchedulePanelTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val prefs = mutableStateOf(AmbientPreferences(category = AmbientCategory.FineArt))
    private val photos = listOf<AmbientEntry>(WallpaperChoice.Alpine, WallpaperChoice.Fox, WallpaperChoice.Monet)
    private var now = ZonedDateTime.parse("2026-12-21T19:25Z")
    private var played: ResolvedAmbientTarget? = null
    private var closed = false
    private var pending: AmbientScheduleEdit.Create? = null
    private var deferCreate = false

    private fun start() = ui.setContent {
        LumenTheme {
            AmbientSchedulePanel(prefs.value, photos, onEdit = { change ->
                if (deferCreate && change is AmbientScheduleEdit.Create) pending = change else apply(change)
            }, onPlay = { played = it }, onClose = { closed = true }, now = { now })
        }
    }

    private fun apply(change: AmbientScheduleEdit) {
        prefs.value = prefs.value.copy(schedule = editAmbientSchedule(prefs.value.schedule, change))
    }

    private fun focus(label: String) {
        ui.waitUntil(5_000) {
            ui.onAllNodes(hasContentDescription(label) and isFocused() and hasAnyAncestor(isDialog()))
                .fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNode(hasContentDescription(label) and isFocused()).assertIsDisplayed()
    }

    private fun key(code: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        ui.waitForIdle()
    }

    private fun ok() = key(KeyEvent.KEYCODE_DPAD_CENTER)
    private fun down() = key(KeyEvent.KEYCODE_DPAD_DOWN)
    private fun up() = key(KeyEvent.KEYCODE_DPAD_UP)
    private fun back() = key(KeyEvent.KEYCODE_BACK)

    // Dedicated synthetic screen. No private files or real artwork are loaded.
    private fun capture(name: String) {
        val output = File(requireNotNull(ui.activity.getExternalFilesDir(null)), "lumen-native-review").apply { mkdirs() }
        val image = ui.onNode(isDialog()).captureToImage().asAndroidBitmap()
        File(output, name).outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun remoteRuleCreationAndPlaybackSnapshotRespectManualSelection() {
        deferCreate = true
        start()
        focus("Play now")
        down()
        focus("Scheduling: Off")
        ok()
        focus("Scheduling: On")
        down()
        focus("Add time rule")
        ok()
        focus("Collection")
        capture("13-ambient-schedule-rule.png")
        ok()
        focus("Fine Art")
        up()
        focus("Cities")
        up()
        focus("Wildlife")
        ok()
        focus("Collection")
        down()
        focus("Days")
        ok()
        focus("Every day")
        down()
        focus("Weekdays")
        ok()
        focus("Weekdays")
        back()
        focus("Days")
        down()
        focus("Start time")
        ok()
        focus("Hour")
        ok()
        focus("18")
        down()
        focus("19")
        ok()
        focus("Hour")
        down()
        focus("Minute")
        ok()
        focus("00")
        down()
        focus("15")
        ok()
        focus("Minute")
        back()
        focus("Start time")
        down()
        focus("End time")
        down()
        focus("Save rule")
        ok()
        focus("Back")
        ui.onNodeWithText("Saving time rule…").assertIsDisplayed()
        ui.runOnIdle {
            assertTrue(prefs.value.schedule.rules.isEmpty())
            val change = requireNotNull(pending)
            assertEquals(19 * 60 + 15, change.rule.startMinute)
            assertEquals(WeekdayAmbientScheduleDays, change.rule.days)
            assertEquals(AmbientScheduleTarget.Category(AmbientCategory.Wildlife), change.rule.target)
            apply(change)
            pending = null
        }
        focus("1. Wildlife")
        capture("12-ambient-schedule-preview.png")
        ui.onNodeWithText("Current: Wildlife", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Next: Mon 23:00", substring = true).assertIsDisplayed()
        repeat(3) { up() }
        focus("Play now")
        ok()
        ui.runOnIdle {
            assertEquals(listOf(WallpaperChoice.Fox), requireNotNull(played).photos)
            assertEquals(AmbientCategory.FineArt, prefs.value.category)
            now = ZonedDateTime.parse("2026-12-21T23:00Z")
        }
        // An unchanged settings snapshot does not re-tick; actual reentry
        // resolves against the fresh clock at the time of the second press.
        ui.onNodeWithText("Current: Wildlife", substring = true).assertIsDisplayed()
        ok()
        ui.runOnIdle {
            assertEquals(listOf(WallpaperChoice.Monet), requireNotNull(played).photos)
            assertEquals(AmbientCategory.FineArt, prefs.value.category)
        }
    }

    @Test fun unavailableScheduleStorageDoesNotOfferEdits() {
        prefs.value = prefs.value.copy(scheduleStorageStatus = AmbientScheduleStorageStatus.UnsupportedVersion)
        start()
        focus("Play now")
        ui.onNodeWithContentDescription("Add time rule").assertDoesNotExist()
        ok()
        ui.runOnIdle { assertEquals(listOf(WallpaperChoice.Monet), requireNotNull(played).photos) }
        down()
        focus("Back")
        ok()
        ui.runOnIdle { assertTrue(closed) }
    }
}
