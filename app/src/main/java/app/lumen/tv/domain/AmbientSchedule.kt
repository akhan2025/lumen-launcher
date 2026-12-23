package app.lumen.tv.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** IDs are independent of names; deleted/reinstalled exhibitions never silently retarget a rule. */
sealed interface AmbientScheduleTarget {
    data class Category(val category: AmbientCategory) : AmbientScheduleTarget
    data class Exhibition(val id: String) : AmbientScheduleTarget
}

const val MaxAmbientScheduleRules = 8
const val AllAmbientScheduleDays = 0b1111111
const val WeekdayAmbientScheduleDays = 0b0011111
const val WeekendAmbientScheduleDays = 0b1100000
const val MinutesPerDay = 1440

private val scheduleIdPattern = Regex("[a-z0-9][a-z0-9-]{0,63}")

fun ambientScheduleDay(day: DayOfWeek): Int = 1 shl (day.value - 1)

data class AmbientScheduleRule(
    val id: String,
    val days: Int,
    val startMinute: Int,
    val endMinute: Int,
    val target: AmbientScheduleTarget,
) {
    /** Days refer to the start of a window. Overnight early hours use the prior day.
     * Equal start/end represents a full local calendar day (e.g. Monday only). */
    fun matches(time: ZonedDateTime): Boolean {
        val minute = time.hour * 60 + time.minute
        fun includes(day: DayOfWeek) = days and ambientScheduleDay(day) != 0
        return when {
            startMinute == endMinute -> includes(time.dayOfWeek)
            startMinute < endMinute -> includes(time.dayOfWeek) && minute in startMinute until endMinute
            minute >= startMinute -> includes(time.dayOfWeek)
            minute < endMinute -> includes(time.dayOfWeek.minus(1))
            else -> false
        }
    }
}

data class AmbientSchedule(val enabled: Boolean = false, val rules: List<AmbientScheduleRule> = emptyList())

enum class AmbientScheduleStorageStatus { Ready, Malformed, Oversized, UnsupportedVersion }

sealed interface AmbientScheduleEdit {
    data class Enable(val enabled: Boolean) : AmbientScheduleEdit
    data class Create(val rule: AmbientScheduleRule) : AmbientScheduleEdit
    data class Update(val rule: AmbientScheduleRule) : AmbientScheduleEdit
    data class Delete(val id: String) : AmbientScheduleEdit
    data class Move(val id: String, val direction: ReorderDirection) : AmbientScheduleEdit
}

fun validAmbientScheduleRule(rule: AmbientScheduleRule): Boolean =
    scheduleIdPattern.matches(rule.id) && rule.days in 1..AllAmbientScheduleDays &&
        rule.startMinute in 0 until MinutesPerDay && rule.endMinute in 0 until MinutesPerDay &&
        (rule.target !is AmbientScheduleTarget.Exhibition || scheduleIdPattern.matches(rule.target.id))

fun normalizeAmbientSchedule(schedule: AmbientSchedule): AmbientSchedule =
    schedule.copy(rules = schedule.rules.asSequence().filter(::validAmbientScheduleRule)
        .distinctBy { it.id }.take(MaxAmbientScheduleRules).toList())

/** One field edit applied transactionally to the latest rule list. */
fun editAmbientSchedule(current: AmbientSchedule, edit: AmbientScheduleEdit): AmbientSchedule {
    val normalized = normalizeAmbientSchedule(current)
    val rules = normalized.rules
    return when (edit) {
        is AmbientScheduleEdit.Enable -> normalized.copy(enabled = edit.enabled)
        is AmbientScheduleEdit.Create -> if (validAmbientScheduleRule(edit.rule) &&
            rules.size < MaxAmbientScheduleRules && rules.none { it.id == edit.rule.id })
            normalized.copy(rules = rules + edit.rule) else normalized
        is AmbientScheduleEdit.Update -> if (validAmbientScheduleRule(edit.rule))
            normalized.copy(rules = rules.map { if (it.id == edit.rule.id) edit.rule else it }) else normalized
        is AmbientScheduleEdit.Delete -> normalized.copy(rules = rules.filterNot { it.id == edit.id })
        is AmbientScheduleEdit.Move -> {
            val ids = rules.map { it.id }
            val moved = reorderVisible(ids, edit.id, edit.direction, ids.toSet())
            val byId = rules.associateBy { it.id }
            normalized.copy(rules = moved.mapNotNull(byId::get))
        }
    }
}

/** Immutable entry selection. The viewer must keep this snapshot for the entire session. */
data class ResolvedAmbientTarget(
    val category: AmbientCategory,
    val exhibitionTitle: String?,
    val photos: List<AmbientEntry>,
    val target: AmbientScheduleTarget,
    val ruleId: String?,
) {
    val label: String get() = exhibitionTitle ?: category.label
}

private class ScheduleResolver(preferences: AmbientPreferences, installed: List<AmbientEntry>) {
    private val available = ambientPhotos(installed, AmbientCategory.All)
    private val groups = preferences.exhibitions.associateBy { it.id }
    private val categories = AmbientCategory.values().associateWith { ambientPhotos(available, it) }

    private fun target(target: AmbientScheduleTarget, ruleId: String?): ResolvedAmbientTarget? = when (target) {
        is AmbientScheduleTarget.Category -> categories.getValue(target.category).takeIf { it.isNotEmpty() }?.let {
            ResolvedAmbientTarget(target.category, null, it, target, ruleId)
        }
        is AmbientScheduleTarget.Exhibition -> groups[target.id]?.let { exhibition ->
            resolveAmbientExhibition(exhibition, available).takeIf { it.isNotEmpty() }?.let {
                ResolvedAmbientTarget(AmbientCategory.All, exhibition.name, it, target, ruleId)
            }
        }
    }

    val fallback = target(AmbientScheduleTarget.Category(preferences.category), null)
        ?: ResolvedAmbientTarget(AmbientCategory.All, null, available, AmbientScheduleTarget.Category(AmbientCategory.All), null)
    val active = if (preferences.schedule.enabled && preferences.scheduleStorageStatus == AmbientScheduleStorageStatus.Ready)
        normalizeAmbientSchedule(preferences.schedule).rules.mapNotNull { rule ->
            target(rule.target, rule.id)?.let { rule to it }
        } else emptyList()

    fun at(now: ZonedDateTime): ResolvedAmbientTarget =
        active.firstOrNull { (rule, _) -> rule.matches(now) }?.second ?: fallback
}

/** First matching *available* rule wins; stale/empty targets fall through to the
 * next eligible match, then manual category, then all installed art (possibly empty). */
fun resolveAmbientSchedule(preferences: AmbientPreferences, installed: List<AmbientEntry>, now: ZonedDateTime): ResolvedAmbientTarget =
    ScheduleResolver(preferences, installed).at(now)

data class AmbientSchedulePreview(
    val current: ResolvedAmbientTarget,
    val next: ResolvedAmbientTarget? = null,
    val nextAt: ZonedDateTime? = null,
)

/** Entry-time snapshot only, not a timer. Enumerate real instants at window and
 * zone-transition boundaries over eight days; include both occurrences of an
 * ambiguous wall time during fall-back, and the actual DST transition during
 * a skipped hour. The work is bounded by the small rule limit. */
fun ambientSchedulePreview(preferences: AmbientPreferences, installed: List<AmbientEntry>, now: ZonedDateTime): AmbientSchedulePreview {
    val resolver = ScheduleResolver(preferences, installed)
    val current = resolver.at(now)
    if (resolver.active.isEmpty()) return AmbientSchedulePreview(current)
    val zone = now.zone
    val candidates = sortedSetOf<Instant>()
    val startDate = now.toLocalDate()
    fun add(date: LocalDate, minute: Int) {
        val local = date.atStartOfDay().plusMinutes(minute.toLong())
        zone.rules.getValidOffsets(local).forEach { offset -> candidates += local.toInstant(offset) }
    }
    for (day in 0L..8L) {
        val date = startDate.plusDays(day)
        // Midnight covers all-day rules, day-of-week eligibility and end-of-day.
        add(date, 0)
        resolver.active.forEach { (rule, _) ->
            if (rule.startMinute != rule.endMinute) {
                add(date, rule.startMinute)
                add(date, rule.endMinute)
            }
        }
    }
    val horizon = startDate.plusDays(9).atStartOfDay(zone).toInstant()
    var transition = zone.rules.nextTransition(now.toInstant())
    // ZoneRules returns the next transition strictly after the supplied instant.
    while (transition != null && transition.instant < horizon) {
        candidates += transition.instant
        transition = zone.rules.nextTransition(transition.instant)
    }
    for (candidate in candidates) {
        if (candidate <= now.toInstant() || candidate >= horizon) continue
        val dateTime = candidate.atZone(zone)
        val next = resolver.at(dateTime)
        if (next.target != current.target) return AmbientSchedulePreview(current, next, dateTime)
    }
    return AmbientSchedulePreview(current)
}

fun ambientScheduleTime(minute: Int): String =
    "%02d:%02d".format(java.util.Locale.ROOT, minute / 60, minute % 60)

fun ambientScheduleDays(days: Int): String = when (days) {
    AllAmbientScheduleDays -> "Every day"
    WeekdayAmbientScheduleDays -> "Weekdays"
    WeekendAmbientScheduleDays -> "Weekends"
    else -> DayOfWeek.values().filter { days and ambientScheduleDay(it) != 0 }
        .joinToString(", ") { it.name.take(3).lowercase(java.util.Locale.ROOT).replaceFirstChar(Char::uppercase) }
}

fun ambientScheduleWindow(rule: AmbientScheduleRule): String =
    if (rule.startMinute == rule.endMinute) "All day"
    else "${ambientScheduleTime(rule.startMinute)} – ${ambientScheduleTime(rule.endMinute)}" +
        if (rule.startMinute > rule.endMinute) " (+1 day)" else ""

fun ambientScheduleTargetLabel(target: AmbientScheduleTarget, exhibitions: List<AmbientExhibition>): String = when (target) {
    is AmbientScheduleTarget.Category -> target.category.label
    is AmbientScheduleTarget.Exhibition -> exhibitions.firstOrNull { it.id == target.id }?.name ?: "Unavailable exhibition"
}

fun ambientScheduleNextLabel(preview: AmbientSchedulePreview): String =
    if (preview.nextAt == null || preview.next == null) "No upcoming change"
    else "${preview.nextAt.format(DateTimeFormatter.ofPattern("EEE HH:mm", java.util.Locale.getDefault()))} • ${preview.next.label}"
