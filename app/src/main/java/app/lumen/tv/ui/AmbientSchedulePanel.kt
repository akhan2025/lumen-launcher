package app.lumen.tv.ui

import androidx.compose.runtime.*
import app.lumen.tv.domain.*
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

private enum class SchedulePage {
    Index, Edit, Target, Days, StartTime, EndTime, StartHour, EndHour,
    StartMinute, EndMinute, ConfirmDelete, Saving, Deleting,
}

/** Drafts are local to this dialog. Saving is one transaction, with durable
 * confirmation projected back from preferences. Preview is a snapshot taken
 * when settings open, never a ticking clock or a wakeup. */
@Composable
internal fun AmbientSchedulePanel(
    preferences: AmbientPreferences,
    installed: List<AmbientEntry>,
    onEdit: (AmbientScheduleEdit) -> Unit,
    onPlay: (ResolvedAmbientTarget) -> Unit,
    onClose: () -> Unit,
    now: () -> ZonedDateTime = { ZonedDateTime.now() },
) {
    val schedule = remember(preferences.schedule) { normalizeAmbientSchedule(preferences.schedule) }
    val entryTime = remember { now() }
    val preview = remember(preferences, installed, entryTime) { ambientSchedulePreview(preferences, installed, entryTime) }
    val rememberedFocus = remember { mutableMapOf<SchedulePage, String>() }
    var page by remember { mutableStateOf(SchedulePage.Index) }
    var draft by remember { mutableStateOf<AmbientScheduleRule?>(null) }
    var editingExisting by remember { mutableStateOf(false) }
    val close = { onClose() }
    fun index(focus: String? = null) {
        if (focus != null) rememberedFocus[SchedulePage.Index] = focus
        draft = null
        page = SchedulePage.Index
    }
    fun editField(field: SchedulePage, focus: String) {
        rememberedFocus[SchedulePage.Edit] = focus
        page = field
    }
    fun back() {
        when (page) {
            SchedulePage.Index -> close()
            SchedulePage.Edit -> index()
            SchedulePage.Target, SchedulePage.Days, SchedulePage.StartTime, SchedulePage.EndTime,
            SchedulePage.ConfirmDelete -> page = SchedulePage.Edit
            SchedulePage.StartHour, SchedulePage.StartMinute -> page = SchedulePage.StartTime
            SchedulePage.EndHour, SchedulePage.EndMinute -> page = SchedulePage.EndTime
            SchedulePage.Saving, SchedulePage.Deleting -> index("play")
        }
    }
    @Composable
    fun panel(title: String, detail: String?, options: List<PanelOption>, default: String? = null, detailLines: Int? = null) {
        // Bind callbacks to this panel identity: a closing dialog can report
        // focus after the next page is already selected.
        val panelPage = page
        key(panelPage) {
            ModalPanel(title, detail, options, ::back, detailMaxLines = detailLines,
                initialFocusKey = rememberedFocus[panelPage] ?: default,
                onFocusChanged = { rememberedFocus[panelPage] = it })
        }
    }

    if (preferences.scheduleStorageStatus != AmbientScheduleStorageStatus.Ready) {
        ModalPanel("Exhibition schedule", "The saved schedule cannot be read safely. Existing data is preserved; your manually selected gallery is still available.",
            listOf(PanelOption("play", "Play now") { onPlay(resolveAmbientSchedule(preferences, installed, now())) },
                PanelOption("back", "Back", close)), close)
        return
    }

    val current = draft
    LaunchedEffect(schedule, page, current) {
        when {
            page == SchedulePage.Saving && current != null && schedule.rules.any { it == current } ->
                index("rule:${current.id}")
            page == SchedulePage.Deleting && current != null && schedule.rules.none { it.id == current.id } ->
                index("add")
        }
    }

    val done = PanelOption("back", "Back", ::back)
    if (page != SchedulePage.Index && current == null) {
        panel("Schedule rule", "This rule is no longer available.", listOf(done))
        return
    }
    when (page) {
        SchedulePage.Index -> {
            val options = mutableListOf(
                PanelOption("play", "Play now", secondaryLabel = preview.current.label) {
                    // Actual playback uses a fresh time at entry, not the
                    // possibly older preview rendered when this panel opened.
                    onPlay(resolveAmbientSchedule(preferences, installed, now()))
                },
                PanelOption("enabled", if (schedule.enabled) "Scheduling: On" else "Scheduling: Off") {
                    onEdit(AmbientScheduleEdit.Enable(!schedule.enabled))
                },
            )
            if (schedule.rules.size < MaxAmbientScheduleRules) {
                options += PanelOption("add", "Add time rule") {
                    rememberedFocus.keys.retainAll(setOf(SchedulePage.Index))
                    editingExisting = false
                    draft = AmbientScheduleRule(UUID.randomUUID().toString(), AllAmbientScheduleDays,
                        18 * 60, 23 * 60, AmbientScheduleTarget.Category(preferences.category))
                    page = SchedulePage.Edit
                }
            }
            schedule.rules.forEachIndexed { i, rule ->
                options += PanelOption("rule:${rule.id}", "${i + 1}. ${ambientScheduleTargetLabel(rule.target, preferences.exhibitions)}",
                    secondaryLabel = "${ambientScheduleDays(rule.days)} • ${ambientScheduleWindow(rule)}") {
                    rememberedFocus.keys.retainAll(setOf(SchedulePage.Index))
                    editingExisting = true
                    draft = rule
                    page = SchedulePage.Edit
                }
            }
            val currentLabel = if (preview.current.ruleId == null) "${preview.current.label} (manual fallback)" else preview.current.label
            panel("Exhibition schedule",
                "Current: $currentLabel\nNext: ${ambientScheduleNextLabel(preview)}\nFirst available matching rule wins.",
                options + done, "play", detailLines = 4)
        }
        SchedulePage.Edit -> {
            val rule = requireNotNull(current)
            val position = schedule.rules.indexOfFirst { it.id == rule.id }
            val options = mutableListOf(
                PanelOption("target", "Collection", secondaryLabel = ambientScheduleTargetLabel(rule.target, preferences.exhibitions)) {
                    rememberedFocus.remove(SchedulePage.Target)
                    editField(SchedulePage.Target, "target")
                },
                PanelOption("days", "Days", secondaryLabel = ambientScheduleDays(rule.days)) {
                    rememberedFocus.remove(SchedulePage.Days)
                    editField(SchedulePage.Days, "days")
                },
                PanelOption("start", "Start time", secondaryLabel = ambientScheduleTime(rule.startMinute)) {
                    rememberedFocus.remove(SchedulePage.StartTime)
                    editField(SchedulePage.StartTime, "start")
                },
                PanelOption("end", "End time", secondaryLabel = ambientScheduleTime(rule.endMinute)) {
                    rememberedFocus.remove(SchedulePage.EndTime)
                    editField(SchedulePage.EndTime, "end")
                },
                PanelOption("save", "Save rule") {
                    page = SchedulePage.Saving
                    onEdit(if (editingExisting) AmbientScheduleEdit.Update(rule) else AmbientScheduleEdit.Create(rule))
                },
            )
            if (editingExisting && position >= 0) {
                if (position > 0) options += PanelOption("earlier", "Move to higher priority") {
                    onEdit(AmbientScheduleEdit.Move(rule.id, ReorderDirection.Earlier))
                }
                if (position < schedule.rules.lastIndex) options += PanelOption("later", "Move to lower priority") {
                    onEdit(AmbientScheduleEdit.Move(rule.id, ReorderDirection.Later))
                }
                options += PanelOption("delete", "Delete rule") { page = SchedulePage.ConfirmDelete }
            }
            panel(if (editingExisting) "Edit time rule" else "New time rule",
                "${ambientScheduleDays(rule.days)} • ${ambientScheduleWindow(rule)}",
                options + done, "target")
        }
        SchedulePage.Target -> {
            val rule = requireNotNull(current)
            val categories = AmbientCategory.values().map { category ->
                val target = AmbientScheduleTarget.Category(category)
                PanelOption("category:${category.id}", category.label, rule.target == target,
                    secondaryLabel = "${ambientPhotos(installed, category).size} photos") {
                    draft = rule.copy(target = target)
                    back()
                }
            }
            val exhibitions = preferences.exhibitions.map { group ->
                val target = AmbientScheduleTarget.Exhibition(group.id)
                PanelOption("exhibition:${group.id}", group.name, rule.target == target,
                    secondaryLabel = "${resolveAmbientExhibition(group, installed).size} photos") {
                    draft = rule.copy(target = target)
                    back()
                }
            }
            panel("Choose collection", "Missing or empty artwork is skipped safely.", categories + exhibitions + done)
        }
        SchedulePage.Days -> {
            val rule = requireNotNull(current)
            fun preset(key: String, label: String, days: Int) = PanelOption(key, label, rule.days == days) {
                draft = rule.copy(days = days)
            }
            val presets = listOf(
                preset("all", "Every day", AllAmbientScheduleDays),
                preset("weekdays", "Weekdays", WeekdayAmbientScheduleDays),
                preset("weekends", "Weekends", WeekendAmbientScheduleDays),
            )
            val dayOptions = DayOfWeek.values().map { day ->
                val bit = ambientScheduleDay(day)
                PanelOption(day.name, day.getDisplayName(TextStyle.FULL, Locale.getDefault()), rule.days and bit != 0) {
                    val next = rule.days xor bit
                    if (next != 0) draft = rule.copy(days = next)
                }
            }
            panel("Days", "Toggle specific days; at least one is required. Overnight windows start on these days.",
                presets + dayOptions + PanelOption("done", "Done", ::back))
        }
        SchedulePage.StartTime, SchedulePage.EndTime -> {
            val rule = requireNotNull(current)
            val start = page == SchedulePage.StartTime
            val minute = if (start) rule.startMinute else rule.endMinute
            val timePage = page
            panel(if (start) "Start time" else "End time", "${ambientScheduleTime(minute)} (24-hour local time)",
                listOf(PanelOption("hour", "Hour", secondaryLabel = "${minute / 60}") {
                    rememberedFocus[timePage] = "hour"
                    page = if (start) SchedulePage.StartHour else SchedulePage.EndHour
                    rememberedFocus.remove(page)
                }, PanelOption("minute", "Minute", secondaryLabel = "%02d".format(Locale.ROOT, minute % 60)) {
                    rememberedFocus[timePage] = "minute"
                    page = if (start) SchedulePage.StartMinute else SchedulePage.EndMinute
                    rememberedFocus.remove(page)
                }, PanelOption("done", "Done", ::back)), "hour")
        }
        SchedulePage.StartHour, SchedulePage.EndHour, SchedulePage.StartMinute, SchedulePage.EndMinute -> {
            val rule = requireNotNull(current)
            val start = page == SchedulePage.StartHour || page == SchedulePage.StartMinute
            val hour = page == SchedulePage.StartHour || page == SchedulePage.EndHour
            val minute = if (start) rule.startMinute else rule.endMinute
            val values = if (hour) (0..23).toList() else (listOf(0, 15, 30, 45, minute % 60).distinct().sorted())
            panel(if (hour) "Choose hour" else "Choose minute", null, values.map { v ->
                PanelOption("value:$v", "%02d".format(Locale.ROOT, v), v == if (hour) minute / 60 else minute % 60) {
                    val newTime = if (hour) v * 60 + minute % 60 else minute / 60 * 60 + v
                    draft = if (start) rule.copy(startMinute = newTime) else rule.copy(endMinute = newTime)
                    back()
                }
            } + done)
        }
        SchedulePage.ConfirmDelete -> panel("Delete time rule?", "This removes scheduling only, not artwork or exhibitions.",
            listOf(PanelOption("cancel", "Cancel", ::back), PanelOption("delete", "Delete rule") {
                val rule = requireNotNull(current)
                page = SchedulePage.Deleting
                onEdit(AmbientScheduleEdit.Delete(rule.id))
            }))
        SchedulePage.Saving -> panel("Saving time rule…", "Waiting for the saved rule to be confirmed.", listOf(done))
        SchedulePage.Deleting -> panel("Deleting rule…", "Waiting for the change to be confirmed.", listOf(done))
    }
}
