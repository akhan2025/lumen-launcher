package app.lumen.tv.domain

import app.lumen.tv.data.withHiddenApp
import app.lumen.tv.data.withPinnedApp
import app.lumen.tv.data.withNoPins
import app.lumen.tv.data.withUnhiddenApp
import app.lumen.tv.data.withUnpinnedApp
import org.junit.Assert.assertEquals
import org.junit.Test

class AppOrderingTest {
    private val a = AppTile("a", "Alpha", "a/Activity")
    private val b = AppTile("b", "Beta", "b/Activity")
    private val c = AppTile("c", "Charlie", "c/Activity")
    private val d = AppTile("d", "Delta", "d/Activity")
    private val apps = listOf(d, c, b, a)
    private val prefs = LaunchPreferences(emptyList(), emptySet())

    @Test
    fun pinsKeepTheirManualOrderAheadOfUsage() {
        val pinned = prefs.copy(pinned = listOf("b", "a"))
        assertEquals(listOf(b, a, c, d), orderApps(apps, mapOf("c" to 60L), pinned))
    }

    @Test
    fun greaterUsageRanksFirstEvenWhenTheLabelSortsLater() {
        assertEquals(listOf(d, c), orderApps(listOf(c, d), mapOf("d" to 60L, "c" to 10L), prefs))
        assertEquals(listOf(c, d), orderApps(listOf(d, c), mapOf("c" to 60L, "d" to 10L), prefs))
    }

    @Test
    fun equalUsageSortsCaseInsensitiveLabelsAndBreaksLabelTiesById() {
        val lower = a.copy(label = "alpha")
        val upper = b.copy(label = "ALPHA")
        assertEquals(
            listOf(lower, upper, c),
            orderApps(listOf(c, upper, lower), mapOf("a" to 1L, "b" to 1L, "c" to 1L), prefs),
        )
    }

    @Test
    fun missingUsageKeepsPinsAndSortsRemainingAppsAlphabetically() {
        val pinned = prefs.copy(pinned = listOf("d"))
        assertEquals(listOf(d, a, b, c), orderApps(apps, null, pinned))
    }

    @Test
    fun emptyHistorySortsAppsAlphabetically() {
        assertEquals(listOf(a, b, c, d), orderApps(apps, emptyMap(), prefs))
    }

    @Test
    fun hiddenAppsAreExcludedEvenWhenPinned() {
        val pinnedAndHidden = LaunchPreferences(listOf("b"), setOf("b"))
        assertEquals(listOf(a, c, d), orderApps(apps, null, pinnedAndHidden))
    }

    @Test
    fun stalePinsAreIgnored() {
        val pinned = prefs.copy(pinned = listOf("missing", "c"))
        assertEquals(listOf(c, a, b, d), orderApps(apps, null, pinned))
    }

    @Test
    fun hidingAllAppsYieldsAnEmptyList() {
        val hidden = prefs.copy(hidden = setOf("a", "b", "c", "d"))
        assertEquals(emptyList<AppTile>(), orderApps(apps, null, hidden))
    }

    @Test
    fun duplicatePinsDoNotDuplicateTiles() {
        val pinned = prefs.copy(pinned = listOf("a", "a", "b"))
        assertEquals(listOf(a, b), orderApps(listOf(b, a), null, pinned))
    }

    @Test
    fun pinAppendsToTheOrderedList() {
        val existing = prefs.copy(pinned = listOf("b", "d"))
        assertEquals(listOf("b", "d", "a"), existing.withPinnedApp("a").pinned)
    }

    @Test
    fun unpinKeepsTheRelativeOrderOfRemainingPins() {
        val existing = prefs.copy(pinned = listOf("b", "d", "a"))
        assertEquals(listOf("b", "a"), existing.withUnpinnedApp("d").pinned)
    }

    @Test
    fun hidingRemovesThePin() {
        val existing = LaunchPreferences(listOf("b", "a"), setOf("c"))
        assertEquals(LaunchPreferences(listOf("a"), setOf("b", "c")), existing.withHiddenApp("b"))
    }

    @Test
    fun unhidingRestoresTheAppUnpinned() {
        val hidden = LaunchPreferences(listOf("a"), setOf("b", "c"))
        assertEquals(LaunchPreferences(listOf("a"), setOf("c")), hidden.withUnhiddenApp("b"))
    }

    @Test
    fun resettingPinsPreservesHiddenApps() {
        val existing = LaunchPreferences(listOf("a"), setOf("b"))
        assertEquals(LaunchPreferences(emptyList(), setOf("b")), existing.withNoPins())
    }

    @Test
    fun pinningAnExistingPinPreservesItsPosition() {
        val existing = prefs.copy(pinned = listOf("b", "a"))
        assertEquals(existing, existing.withPinnedApp("b"))
    }

    @Test
    fun attemptingToPinAHiddenAppDoesNotLeaveAHiddenPin() {
        val existing = prefs.copy(hidden = setOf("b"))
        assertEquals(existing, existing.withPinnedApp("b"))
    }
}
