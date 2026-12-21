package app.lumen.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PanelFocusTest {
    @Test fun selectedChoiceGetsInitialFocusEvenAtEndOfList() {
        assertEquals(3, panelFocusIndex(listOf("gallery", "cinema", "essential", "back"), 3, null))
    }

    @Test fun refreshPreservesFocusedKeyWhenAnOptionMoves() {
        assertEquals(0, panelFocusIndex(listOf("cinema", "gallery", "back"), 1, "cinema"))
    }

    @Test fun removedChoiceFallsBackToSelectionOrFirstReachableOption() {
        assertEquals(1, panelFocusIndex(listOf("gallery", "essential"), 1, "cinema"))
        assertEquals(0, panelFocusIndex(listOf("gallery", "essential"), -1, "cinema"))
        assertEquals(-1, panelFocusIndex(emptyList(), 8, "cinema"))
    }
}
