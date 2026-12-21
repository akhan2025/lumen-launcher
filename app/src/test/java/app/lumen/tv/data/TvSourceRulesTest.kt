package app.lumen.tv.data

import java.net.URISyntaxException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvSourceRulesTest {
    @Test
    fun nonpositiveDurationHasNoProgress() {
        assertNull(progressFraction(50, 0))
        assertNull(progressFraction(50, -1))
    }

    @Test
    fun progressIsClampedBetweenZeroAndOne() {
        assertEquals(0f, progressFraction(0, 100)!!, 0f)
        assertEquals(0.5f, progressFraction(50, 100)!!, 0f)
        assertEquals(1f, progressFraction(120, 100)!!, 0f)
        assertEquals(0f, progressFraction(-1, 100)!!, 0f)
    }

    @Test
    fun malformedAndNonBrowsableProgramsDoNotHideValidSiblings() {
        val valid = program(1, 100)
        val items = watchNextItems(listOf(
            program(2, 200).copy(title = " "),
            program(3, 300).copy(intentUri = ""),
            program(4, 400).copy(packageName = null),
            program(5, 500).copy(id = null),
            program(6, 600).copy(isBrowsableContinue = false),
            valid,
        ))

        assertEquals(listOf(1L), items.map { it.id })
        assertEquals("Episode 1", items.single().title)
        assertNull(items.single().posterUri)
        assertNull(items.single().subtitle)
        assertNull(progressFraction(items.single().positionMs, items.single().durationMs))
        assertTrue(watchNextItems(emptyList()).isEmpty())
    }

    @Test
    fun programsSortByRecentEngagementThenById() {
        assertEquals(listOf(2L, 3L, 1L), watchNextItems(listOf(
            program(3, 200),
            program(1, 100),
            program(2, 200),
        )).map { it.id })
    }

    @Test
    fun providerThumbnailIsKeptEvenWhenPosterIsMissing() {
        val item = watchNextItems(listOf(program(1, 100).copy(thumbnailUri = "content://provider/art/1"))).single()
        assertNull(item.posterUri)
        assertEquals("content://provider/art/1", item.thumbnailUri)
        assertNull(watchNextItems(listOf(program(1, 100).copy(thumbnailUri = " "))).single().thumbnailUri)
    }

    @Test
    fun onlyHdmiPassthroughInputsAreVisible() {
        val inputs = listOf(
            TvInputCandidate("tuner", "Tuner", null, isHdmi = false, isPassthrough = false),
            TvInputCandidate("composite", "AV", null, isHdmi = false, isPassthrough = true),
            TvInputCandidate("invalid", "Other", null, isHdmi = true, isPassthrough = false),
            hdmi("port1", "Console"),
        )
        assertEquals(listOf("Console"), hdmiInputs(inputs).map { it.label })
    }

    @Test
    fun hdmiChildIsHiddenOnlyWhenItsParentIsPresent() {
        val inputs = listOf(
            hdmi("cec", "Console CEC", "root"),
            hdmi("root", "Game console"),
            hdmi("orphan", "Receiver", "absent"),
        )
        assertEquals(listOf("root", "orphan"), hdmiInputs(inputs).map { it.id })
    }

    @Test
    fun launchRejectsMissingHandler() {
        assertFalse(launchInPackage("tv.example", { null }) { error("Cannot start without an activity") })
    }

    @Test
    fun launchRejectsMalformedIntent() {
        assertFalse(launchInPackage("tv.example", { throw URISyntaxException("uri", "Malformed") }) {
            error("Cannot start a malformed intent")
        })
    }

    @Test
    fun launchRejectsRedirectToDifferentPackage() {
        assertFalse(launchInPackage("tv.example", { "tv.other" }) { error("Cannot start another package") })
    }

    @Test
    fun launchReturnsFalseWhenAndroidDeniesTheStart() {
        assertFalse(launchInPackage("tv.example", { "tv.example" }) { throw SecurityException() })
    }

    @Test
    fun launchAcceptsTheExpectedPackage() {
        var started = false
        assertTrue(launchInPackage("tv.example", { "tv.example" }) { started = true })
        assertTrue(started)
    }

    @Test
    fun programKeepsOnlyAllowedActivityFlags() {
        val newTask = 0x10000000
        val singleTop = 0x20000000
        val clearTask = 0x00008000
        val readGrant = 0x00000001
        val safeFlags = newTask or singleTop

        assertEquals(safeFlags, publishedActivityFlags(safeFlags or clearTask or readGrant, safeFlags))
        assertEquals(0, publishedActivityFlags(clearTask or readGrant, safeFlags))
        assertEquals(singleTop, publishedActivityFlags(singleTop, safeFlags))
    }

    @Test
    fun programRejectsOtherPackageAndComponentTargets() {
        assertFalse(matchesPublisher("tv.example", declaredPackage = "tv.other", componentPackage = null))
        assertFalse(matchesPublisher("tv.example", declaredPackage = "tv.example", componentPackage = "tv.other"))
        assertFalse(matchesPublisher("", declaredPackage = null, componentPackage = null))
        assertTrue(matchesPublisher("tv.example", declaredPackage = null, componentPackage = null))
        assertTrue(matchesPublisher("tv.example", declaredPackage = "tv.example", componentPackage = "tv.example"))
    }

    private fun program(id: Long, lastEngagementMs: Long) = WatchNextRow(
        id = id,
        packageName = "tv.example",
        title = "Episode $id",
        subtitle = null,
        posterUri = null,
        durationMs = null,
        positionMs = null,
        intentUri = "example:episode/$id",
        lastEngagementMs = lastEngagementMs,
        isBrowsableContinue = true,
    )

    private fun hdmi(id: String, label: String, parentId: String? = null) =
        TvInputCandidate(id, label, parentId, isHdmi = true, isPassthrough = true)
}
