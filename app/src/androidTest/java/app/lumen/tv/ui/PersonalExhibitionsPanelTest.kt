package app.lumen.tv.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.lumen.tv.domain.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class PersonalExhibitionsPanelTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val groups = mutableStateOf(emptyList<AmbientExhibition>())
    private val installed = mutableStateOf<List<AmbientEntry>>(emptyList())
    private var pendingCreate: AmbientExhibitionEdit.Create? = null
    private var deferCreate = false
    private var closed = false
    private val played = mutableListOf<String>()

    private fun start(initialId: String? = null, recoveryMessage: String? = null) = ui.setContent {
        LumenTheme {
            PersonalExhibitionsPanel(groups.value, installed.value,
                onEdit = { edit ->
                    if (deferCreate && edit is AmbientExhibitionEdit.Create) pendingCreate = edit
                    else applyEdit(edit)
                }, onPlay = { played += it }, onClose = { closed = true },
                initialExhibitionId = initialId, recoveryMessage = recoveryMessage)
        }
    }

    private fun applyEdit(edit: AmbientExhibitionEdit) {
        groups.value = editAmbientExhibitions(groups.value, edit, installed.value)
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

    @Test fun remoteCreateWaitsForPersistedNameAndRestoresMembershipFocus() {
        installed.value = listOf(WallpaperChoice.Alpine, WallpaperChoice.Coast)
        deferCreate = true
        start()
        focus("New exhibition")
        ok()
        focus("A")
        ok()
        ui.onNodeWithTag("exhibition-name-preview").assertTextEquals("A")
        repeat(4) { down() }
        focus("Change letter case")
        repeat(5) { key(KeyEvent.KEYCODE_DPAD_RIGHT) }
        focus("Save")
        ok()
        ui.runOnIdle {
            assertEquals(emptyList<AmbientExhibition>(), groups.value)
            assertEquals("A", requireNotNull(pendingCreate).name)
        }
        ui.onNodeWithText("Saving exhibition").assertIsDisplayed()
        focus("Back")
        ui.runOnIdle {
            applyEdit(requireNotNull(pendingCreate))
            pendingCreate = null
            deferCreate = false
        }
        focus("Choose artwork")
        ok()
        focus("All artworks")
        ok()
        focus(WallpaperChoice.Alpine.label)
        ok()
        focus(WallpaperChoice.Alpine.label)
        ui.runOnIdle { assertEquals(listOf(WallpaperChoice.Alpine.id), groups.value.single().artworkIds) }
        down()
        focus(WallpaperChoice.Coast.label)
        ok()
        ui.runOnIdle {
            assertEquals(listOf(WallpaperChoice.Alpine.id, WallpaperChoice.Coast.id), groups.value.single().artworkIds)
        }
        back()
        focus("All artworks")
        back()
        focus("Choose artwork")
        up()
        focus("Play exhibition")
        ok()
        ui.runOnIdle { assertEquals(listOf(groups.value.single().id), played) }
        back()
        focus("A")
    }

    @Test fun largerInstalledCatalogPagesByStableArtworkId() {
        // No artwork files or image decoding: the editor presents metadata.
        installed.value = List(50) { i ->
            requireNotNull(ambientCatalogEntry("fixture-$i", "Artwork $i", null, "landscapes",
                null, 200, "a".repeat(64), null, null))
        }
        groups.value = listOf(AmbientExhibition("themes", "Themes"))
        start("themes")
        focus("Choose artwork")
        ok()
        focus("All artworks")
        ok()
        focus("Artwork 0")
        up()
        focus("Next page")
        ok()
        focus("Next page")
        down()
        focus("Artwork 24")
        ok()
        focus("Artwork 24")
        up()
        focus("Next page")
        ok()
        focus("Next page")
        down()
        focus("Artwork 48")
        ok()
        focus("Artwork 48")
        ui.runOnIdle {
            assertEquals(listOf("local:fixture-24", "local:fixture-48"), groups.value.single().artworkIds)
        }
        back()
        focus("All artworks")
        back()
        focus("Choose artwork")
    }

    @Test fun reorderingAvailableArtPreservesMissingSlotsAndExplicitRemovalRestoresFocus() {
        val alpine = WallpaperChoice.Alpine
        val fox = WallpaperChoice.Fox
        installed.value = listOf(alpine, fox)
        groups.value = listOf(AmbientExhibition("themes", "Themes", listOf(alpine.id, "local:missing", fox.id)))
        start("themes")
        focus("Play exhibition")
        down()
        focus("Choose artwork")
        down()
        focus("Arrange sequence")
        ok()
        focus(alpine.label)
        ok()
        focus("Move earlier")
        ok()
        focus("Move earlier")
        down()
        focus("Move later")
        ok()
        focus("Move later")
        ui.runOnIdle {
            assertEquals(listOf(fox.id, "local:missing", alpine.id), groups.value.single().artworkIds)
        }
        back()
        focus(alpine.label)
        up()
        focus("Unavailable artwork 2")
        ok()
        focus("Remove artwork")
        ok()
        focus(alpine.label)
        ui.runOnIdle { assertEquals(listOf(fox.id, alpine.id), groups.value.single().artworkIds) }
        back()
        focus("Arrange sequence")
        back()
        focus("Themes")
    }

    @Test fun unsupportedStorageShowsReadOnlyRecoveryWithoutCreation() {
        val exhibit = AmbientExhibition("themes", "Themes")
        groups.value = listOf(exhibit)
        start(recoveryMessage = "Stored exhibitions cannot be read safely.")
        ui.onNodeWithText("Stored exhibitions cannot be read safely.").assertIsDisplayed()
        focus("Back")
        ui.onNodeWithContentDescription("New exhibition").assertDoesNotExist()
        ok()
        ui.runOnIdle {
            assertEquals(true, closed)
            assertEquals(listOf(exhibit), groups.value)
        }
    }
}
