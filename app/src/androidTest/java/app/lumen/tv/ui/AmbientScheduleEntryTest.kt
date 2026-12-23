package app.lumen.tv.ui

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.lumen.tv.domain.*
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class AmbientScheduleEntryTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun focus(label: String) {
        ui.waitUntil(5_000) {
            ui.onAllNodes(hasContentDescription(label) and isFocused() and hasAnyAncestor(isDialog()))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }
    private fun key(code: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        ui.waitForIdle()
    }
    private fun photo(title: String) = ui.waitUntil(5_000) {
        ui.onAllNodes(hasTestTag("ambient-artwork") and hasContentDescription(title))
            .fetchSemanticsNodes().isNotEmpty() &&
            ui.onAllNodes(hasTestTag("ambient-surface") and isFocused()).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun playNowFreezesScheduledSequenceAndRestoresSettingsAndManualFocus() {
        val root = requireNotNull(ui.activity.getExternalFilesDir(null))
        assumeTrue(WallpaperChoice.values().mapNotNull { it.filePath }.none { File(root, it).exists() })
        assumeTrue(!File(root, "ambient/catalog.json").exists())
        val choices = listOf(WallpaperChoice.Alpine, WallpaperChoice.Coast, WallpaperChoice.Fox)
        val created = mutableListOf<File>()
        try {
            choices.forEachIndexed { i, choice ->
                val f = File(root, requireNotNull(choice.filePath))
                requireNotNull(f.parentFile).mkdirs()
                check(f.createNewFile())
                created += f
                val bitmap = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(listOf(0xff204b65.toInt(), 0xffad7855.toInt(), 0xff765d2e.toInt())[i])
                    f.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
                } finally { bitmap.recycle() }
            }
            val exhibition = AmbientExhibition("salon", "Synthetic salon", listOf("coast", "alpine"))
            val rule = AmbientScheduleRule("all-day", AllAmbientScheduleDays, 0, 0, AmbientScheduleTarget.Exhibition("salon"))
            val manual = AmbientPreferences(category = AmbientCategory.Wildlife, exhibitions = listOf(exhibition),
                schedule = AmbientSchedule(true, listOf(rule)))
            val prefs = mutableStateOf(manual)
            var closed = false
            ui.setContent {
                LumenTheme {
                    AmbientExperience(scene = null, preferences = prefs.value,
                        onEdit = { edit -> prefs.value = LaunchPreferences(emptyList(), emptySet(), ambient = prefs.value).withAmbientEdit(edit).ambient },
                        onClose = { closed = true }, onExhibitionEdit = { _, _ -> })
                }
            }
            focus("Wildlife")
            key(KeyEvent.KEYCODE_DPAD_UP)
            focus("My exhibitions")
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            focus("Schedule: On")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            focus("Play now")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            photo(WallpaperChoice.Coast.label)
            // Update the schedule while gallery is active; frozen entry still
            // shows the original ordered exhibition and never changes category.
            ui.runOnIdle {
                prefs.value = prefs.value.copy(schedule = AmbientSchedule(false))
            }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            photo(WallpaperChoice.Alpine.label)
            key(KeyEvent.KEYCODE_BACK)
            focus("Play now")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            photo(WallpaperChoice.Fox.label)
            key(KeyEvent.KEYCODE_BACK)
            focus("Play now")
            key(KeyEvent.KEYCODE_BACK)
            focus("Schedule: Off")
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            focus("Wildlife")
            key(KeyEvent.KEYCODE_BACK)
            ui.runOnIdle {
                assertTrue(closed)
                assertEquals(AmbientCategory.Wildlife, prefs.value.category)
                assertEquals(listOf(exhibition), prefs.value.exhibitions)
            }
        } finally {
            created.forEach { it.delete() }
        }
    }
}
