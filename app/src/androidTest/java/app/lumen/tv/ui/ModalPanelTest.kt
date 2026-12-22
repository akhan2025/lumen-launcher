package app.lumen.tv.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class ModalPanelTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun awaitInitialDialogFocus(label: String) {
        // Compose can be idle before the separate native Dialog window gains
        // focus. ModalPanel requests the selected tile only after that handoff.
        ui.waitUntil(timeoutMillis = 5_000L) {
            ui.onAllNodes(hasContentDescription(label) and isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun selectedOptionGetsInitialFocusAndStableIdentitySurvivesRefresh() {
        val options = mutableStateOf(
            listOf(
                PanelOption("gallery", "Gallery") {},
                PanelOption("cinema", "Cinema", selected = true, secondaryLabel = "Movie-night home") {},
                PanelOption("essential", "Essential") {},
                PanelOption("back", "Back") {},
            ),
        )
        ui.setContent { LumenTheme { ModalPanel("Layout", null, options.value, {}) } }
        awaitInitialDialogFocus("Cinema")
        ui.onNodeWithContentDescription("Cinema").assertIsFocused().assertIsSelected()
        ui.onNodeWithContentDescription("Cinema").performKeyInput { pressKey(Key.DirectionDown) }
        ui.onNodeWithContentDescription("Essential").assertIsFocused()
        // Replacing labels, selection state and earlier options must not
        // pull remote focus away from the user's still-valid choice.
        ui.runOnIdle {
            options.value = listOf(
                PanelOption("cinema", "Cinema", selected = true) {},
                PanelOption("essential", "Essential updated") {},
                PanelOption("back", "Back") {},
            )
        }
        ui.onNodeWithContentDescription("Essential updated").assertIsFocused()
    }

    @Test fun selectedOptionInLongMenuCanNavigateAndCloseViaBack() {
        val options = (0..20).map { n ->
            PanelOption("key$n", "Option $n", selected = n == 15) {}
        }
        var closed = false
        ui.setContent { LumenTheme { ModalPanel("Long menu", null, options, { closed = true }) } }
        awaitInitialDialogFocus("Option 15")
        ui.onNodeWithContentDescription("Option 15").assertIsFocused().assertIsDisplayed()
        ui.onNodeWithContentDescription("Option 15").performKeyInput { pressKey(Key.DirectionDown) }
        ui.onNodeWithContentDescription("Option 16").assertIsFocused().assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        ui.runOnIdle { assertTrue(closed) }
    }
}
