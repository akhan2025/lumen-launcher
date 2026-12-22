package app.lumen.tv.domain

import kotlin.random.Random

/** A gallery session is intentionally independent of the Home wallpaper preference.
 * Shuffle retains the unvisited part of a cycle and at most two cycles of
 * browsing history; Previous revisits history instead of drawing at random. */
internal data class AmbientGallerySession private constructor(
    val photos: List<WallpaperChoice>,
    val current: WallpaperChoice,
    val playing: Boolean = false,
    private val direction: Int = 1,
    val order: AmbientOrder = AmbientOrder.Ordered,
    private val shuffleHistory: List<WallpaperChoice> = emptyList(),
    private val shuffleCursor: Int = 0,
    private val shuffleBag: List<WallpaperChoice> = emptyList(),
) {
    fun step(forward: Boolean, random: Random = Random.Default): AmbientGallerySession {
        if (photos.size <= 1) return this
        val delta = if (forward) 1 else -1
        if (order == AmbientOrder.Ordered) {
            val index = (photos.indexOf(current) + delta + photos.size) % photos.size
            return copy(current = photos[index], direction = delta)
        }

        val nextCursor = shuffleCursor + delta
        if (nextCursor in shuffleHistory.indices) {
            return copy(current = shuffleHistory[nextCursor], direction = delta, shuffleCursor = nextCursor)
        }
        // At the beginning of retained history there is no previous frame.
        if (!forward) return this
        val bag = shuffleBag.ifEmpty { newShuffleCycle(photos, current, random) }
        return appendShuffled(bag)
    }

    private fun appendShuffled(bag: List<WallpaperChoice>): AmbientGallerySession {
        val next = bag.first()
        val history = (shuffleHistory + next).takeLast(photos.size * 2)
        return copy(current = next, direction = 1, shuffleHistory = history,
            shuffleCursor = history.lastIndex, shuffleBag = bag.drop(1))
    }

    fun togglePlay(): AmbientGallerySession =
        copy(playing = photos.size > 1 && !playing)

    fun pause(): AmbientGallerySession = if (playing) copy(playing = false) else this

    /** Ignore delayed failures for obsolete requests; skip a bad photo once per session. */
    fun unavailable(choice: WallpaperChoice, random: Random = Random.Default): AmbientGallerySession {
        if (choice != current || choice == WallpaperChoice.Gradient) return this
        val index = photos.indexOf(current)
        val remaining = photos.filterNot { it == choice }
        if (remaining.isEmpty()) return create(emptyList(), WallpaperChoice.Gradient, order)
        val keepPlaying = playing && remaining.size > 1
        if (order == AmbientOrder.Ordered) {
            val next = if (direction > 0) index % remaining.size
                else (index - 1 + remaining.size) % remaining.size
            return copy(photos = remaining, current = remaining[next], playing = keepPlaying)
        }

        // Remove every reference from the retained history and pending cycle.
        // Prefer the direction the user was travelling when a decode failed.
        val before = shuffleHistory.take(shuffleCursor).count { it != choice }
        var history = shuffleHistory.filterNot { it == choice }
        val bag = shuffleBag.filterNot { it == choice }
        var cursor = if (direction < 0 && before > 0) before - 1 else before
        if (cursor in history.indices) {
            val selected = history[cursor]
            val excess = (history.size - remaining.size * 2).coerceAtLeast(0)
            // Retain the requested frame if trimming an older cycle after a removal.
            val trim = excess.coerceAtMost(cursor)
            history = history.drop(trim).take(remaining.size * 2)
            cursor -= trim
            return copy(photos = remaining, current = selected, playing = keepPlaying,
                shuffleHistory = history, shuffleCursor = cursor, shuffleBag = bag)
        }
        val nextBag = bag.ifEmpty { newShuffleCycle(remaining, history.lastOrNull(), random) }
        val next = nextBag.first()
        history = (history + next).takeLast(remaining.size * 2)
        return copy(photos = remaining, current = next, playing = keepPlaying,
            shuffleHistory = history, shuffleCursor = history.lastIndex, shuffleBag = nextBag.drop(1))
    }

    companion object {
        fun create(
            installed: List<WallpaperChoice>,
            start: WallpaperChoice,
            order: AmbientOrder = AmbientOrder.Ordered,
            random: Random = Random.Default,
        ): AmbientGallerySession {
            val photos = ambientPhotos(installed, AmbientCategory.All)
            val selected = start.takeIf { it in photos }
            if (order == AmbientOrder.Ordered || photos.isEmpty()) {
                return AmbientGallerySession(photos, selected ?: photos.firstOrNull() ?: WallpaperChoice.Gradient,
                    order = order)
            }
            val cycle = if (selected == null) photos.shuffled(random)
                else listOf(selected) + photos.filterNot { it == selected }.shuffled(random)
            return AmbientGallerySession(photos, cycle.first(), order = order,
                shuffleHistory = cycle.take(1), shuffleBag = cycle.drop(1))
        }
    }
}

/** A fresh cycle visits every remaining photo, avoiding an immediate boundary repeat. */
private fun newShuffleCycle(
    photos: List<WallpaperChoice>,
    previous: WallpaperChoice?,
    random: Random,
): List<WallpaperChoice> {
    val cycle = photos.shuffled(random).toMutableList()
    if (cycle.size > 1 && cycle.first() == previous) {
        val other = random.nextInt(1, cycle.size)
        val first = cycle.first()
        cycle[0] = cycle[other]
        cycle[other] = first
    }
    return cycle
}

internal const val AmbientCreditMaxBytes = 1024

/** The sidecar is display-only text; reject control characters and long captions. */
internal fun ambientCredit(text: String): String? {
    val credit = text.trim()
    if (credit.isEmpty() || credit.length > 160 || credit.codePoints().anyMatch {
            Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt()
        }) {
        return null
    }
    return credit
}
