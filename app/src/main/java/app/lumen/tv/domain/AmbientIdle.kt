package app.lumen.tv.domain

/** Only a Lumen Home inactivity delay; never changes Android's sleep policy. */
enum class AmbientIdleDelay(val id: String, val label: String, val millis: Long?) {
    Off("off", "Off", null),
    OneMinute("1m", "1 minute", 60_000L),
    FiveMinutes("5m", "5 minutes", 300_000L),
    TenMinutes("10m", "10 minutes", 600_000L),
    ThirtyMinutes("30m", "30 minutes", 1_800_000L);

    companion object {
        /** Unknown or missing settings always fail closed. */
        fun fromId(id: String?): AmbientIdleDelay = values().firstOrNull { it.id == id } ?: Off
    }
}

/** Every condition must be true in the same Home lifetime. */
internal data class AmbientIdleEligibility(
    val loaded: Boolean,
    val resumed: Boolean,
    val windowFocused: Boolean,
    val homeVisible: Boolean,
    val focusSettled: Boolean,
    val launchPending: Boolean,
) {
    val permits: Boolean get() =
        loaded && resumed && windowFocused && homeVisible && focusSettled && !launchPending
}

/** Monotonic clock only; an attempt consumes the epoch even for an empty or
 * unreadable catalog. Eligibility changes or user activity start a fresh epoch. */
internal class AmbientIdleEpoch(private val nowMillis: () -> Long) {
    private var delay = AmbientIdleDelay.Off
    private var eligible = false
    private var start = 0L
    private var attempted = false

    fun configure(delay: AmbientIdleDelay, eligibility: AmbientIdleEligibility) {
        if (this.delay != delay || eligible != eligibility.permits) {
            this.delay = delay
            eligible = eligibility.permits
            reset()
        }
    }

    fun reset() {
        start = nowMillis()
        attempted = false
    }

    fun remainingMillis(): Long? {
        val threshold = delay.millis ?: return null
        if (!eligible || attempted) return null
        return (threshold - (nowMillis() - start).coerceAtLeast(0L)).coerceAtLeast(0L)
    }

    fun claimAttempt(): Boolean {
        if (remainingMillis() != 0L) return false
        attempted = true
        return true
    }
}

/** Dismiss after the first ordinary remote key's matching release, rather than
 * letting its up event (or autorepeat) activate the newly restored Home tile. */
internal class IdleDismissKey {
    private var first: Int? = null
    private var firstReleased = false
    private val held = mutableSetOf<Int>()
    fun down(code: Int) {
        if (first == null) first = code
        held.add(code)
    }
    fun up(code: Int): Boolean {
        if (!held.remove(code)) return false
        if (first == code) firstReleased = true
        return firstReleased && held.isEmpty()
    }
    fun clear() { first = null; firstReleased = false; held.clear() }
}

/** Cap preflight decoding regardless of installed catalog size; a failed
 * probe does not walk a whole pack on a low-power TV with no viewer input. */
internal const val MaxIdleArtworkProbes = 12

internal class IdleArtworkProbe(
    photos: List<AmbientEntry>,
    order: AmbientOrder,
) {
    private var session = AmbientGallerySession.create(photos, WallpaperChoice.Gradient, order)
    private var attempts = 0
    val remainingPhotos: List<AmbientEntry> get() = session.photos

    fun next(): AmbientEntry? {
        if (attempts >= MaxIdleArtworkProbes || session.photos.isEmpty()) return null
        attempts++
        return session.current
    }

    fun unavailable(choice: AmbientEntry) {
        session = session.unavailable(choice)
    }
}
