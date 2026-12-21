package app.lumen.tv.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProgramPlaybackTest {
    private val program = WatchNextItem(
        id = 1L,
        packageName = "test.provider",
        title = "Example",
        subtitle = null,
        posterUri = null,
        durationMs = 120_000L,
        positionMs = 30_000L,
        intentUri = "intent://example",
        lastEngagementMs = 0L,
    )

    @Test
    fun actualPlaybackIsShownAndRemainingMinutesRoundUp() {
        val playback = requireNotNull(program.playbackPresentation())
        assertEquals(.25f, playback.fraction, 0.001f)
        assertEquals(2L, playback.remainingMinutes)
        assertEquals(1L, program.copy(positionMs = 119_999L).playbackPresentation()?.remainingMinutes)
    }

    @Test
    fun unknownOrInvalidPlaybackDoesNotFabricateProgress() {
        assertNull(program.copy(durationMs = 0L).playbackPresentation())
        assertNull(program.copy(durationMs = -1L).playbackPresentation())
        assertNull(program.copy(positionMs = -1L).playbackPresentation())
    }

    @Test
    fun completedOrOverreportedPlaybackIsClampedWithoutNegativeTime() {
        for (position in listOf(program.durationMs, Long.MAX_VALUE)) {
            val playback = requireNotNull(program.copy(positionMs = position).playbackPresentation())
            assertEquals(1f, playback.fraction, 0f)
            assertNull(playback.remainingMinutes)
        }
    }

    @Test
    fun veryLargeDurationsDoNotOverflowTheRoundedRemainingTime() {
        val playback = requireNotNull(
            program.copy(durationMs = Long.MAX_VALUE, positionMs = 0L).playbackPresentation()
        )
        assertEquals(0f, playback.fraction, 0f)
        assertEquals(153_722_867_280_913L, playback.remainingMinutes)
    }
}
