package app.lumen.tv.domain

/** Display-ready provider playback values shared by the cards and detail UI. */
internal data class ProgramPlayback(
    val fraction: Float,
    val remainingMinutes: Long?,
)

/**
 * A negative position or nonpositive duration is unknown. Over-reported positions
 * are clamped to duration and a positive remaining time always rounds up.
 */
internal fun WatchNextItem.playbackPresentation(): ProgramPlayback? {
    if (durationMs <= 0L || positionMs < 0L) return null
    val position = positionMs.coerceAtMost(durationMs)
    val remaining = durationMs - position
    return ProgramPlayback(
        fraction = (position.toDouble() / durationMs).toFloat(),
        remainingMinutes = if (remaining > 0L) (remaining - 1L) / 60_000L + 1L else null,
    )
}
