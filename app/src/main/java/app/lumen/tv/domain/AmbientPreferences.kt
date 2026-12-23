package app.lumen.tv.domain

/** Stable local library IDs; Gradient is not a photograph in any collection. */
enum class AmbientCategory(val id: String, val label: String) {
    All("all", "All"),
    Landscapes("landscapes", "Landscapes"),
    Wildlife("wildlife", "Wildlife"),
    Cities("cities", "Cities"),
    FineArt("fine-art", "Fine Art");

    companion object {
        fun fromId(id: String?): AmbientCategory = values().firstOrNull { it.id == id } ?: All
    }
}

internal fun AmbientEntry.ambientCategory(): AmbientCategory? = when (this) {
    is AmbientCatalogEntry -> category
    WallpaperChoice.Alpine, WallpaperChoice.Coast, WallpaperChoice.Forest, WallpaperChoice.Aurora,
    WallpaperChoice.Desert, WallpaperChoice.Dolomites, WallpaperChoice.Waterfall, WallpaperChoice.Banff,
    WallpaperChoice.Napali -> AmbientCategory.Landscapes
    WallpaperChoice.Fox, WallpaperChoice.Wolf, WallpaperChoice.Elephant, WallpaperChoice.Owl -> AmbientCategory.Wildlife
    WallpaperChoice.NewYork, WallpaperChoice.Tokyo, WallpaperChoice.Kyoto, WallpaperChoice.Amsterdam,
    WallpaperChoice.Paris -> AmbientCategory.Cities
    WallpaperChoice.Turner, WallpaperChoice.Monet, WallpaperChoice.Cole, WallpaperChoice.Hokusai,
    WallpaperChoice.VanGogh, WallpaperChoice.Bierstadt -> AmbientCategory.FineArt
    WallpaperChoice.Gradient -> null
}

internal fun <T : AmbientEntry> ambientPhotos(installed: List<T>, category: AmbientCategory): List<T> =
    installed.filter {
        val actual = it.ambientCategory()
        actual != null && (category == AmbientCategory.All || actual == category)
    }.distinctBy { it.id }

enum class AmbientOrder(val id: String, val label: String) {
    Ordered("ordered", "Ordered"),
    Shuffle("shuffle", "Shuffle");

    companion object {
        fun fromId(id: String?): AmbientOrder = values().firstOrNull { it.id == id } ?: Ordered
    }
}

enum class AmbientInterval(val id: String, val label: String, val millis: Long) {
    FifteenSeconds("15s", "15 seconds", 15_000L),
    ThirtySeconds("30s", "30 seconds", 30_000L),
    OneMinute("1m", "1 minute", 60_000L),
    TwoMinutes("2m", "2 minutes", 120_000L),
    FiveMinutes("5m", "5 minutes", 300_000L);

    companion object {
        fun fromId(id: String?): AmbientInterval = values().firstOrNull { it.id == id } ?: OneMinute
    }
}

enum class AmbientFraming(val id: String, val label: String) {
    Fit("fit", "Original aspect"),
    Fill("fill", "Fill (crop)");

    companion object {
        fun fromId(id: String?): AmbientFraming = values().firstOrNull { it.id == id } ?: Fit
    }
}

enum class AmbientCaption(val id: String, val label: String) {
    Discreet("discreet", "Discreet"),
    Hidden("hidden", "Hidden");

    companion object {
        fun fromId(id: String?): AmbientCaption = values().firstOrNull { it.id == id } ?: Discreet
    }
}

/** Derived during preference decoding; never written as a second source of
 * truth. Non-Ready means preserve the raw document and disable edits until a
 * deliberate recovery path can be offered. */
enum class AmbientExhibitionStorageStatus {
    Ready, Malformed, Oversized, UnsupportedVersion,
}

/** Independent of the Home wallpaper selection, revision and idle rotation. */
data class AmbientPreferences(
    val category: AmbientCategory = AmbientCategory.All,
    val order: AmbientOrder = AmbientOrder.Ordered,
    val interval: AmbientInterval = AmbientInterval.OneMinute,
    val framing: AmbientFraming = AmbientFraming.Fit,
    val caption: AmbientCaption = AmbientCaption.Discreet,
    val exhibitions: List<AmbientExhibition> = emptyList(),
    val exhibitionStorageStatus: AmbientExhibitionStorageStatus = AmbientExhibitionStorageStatus.Ready,
    val schedule: AmbientSchedule = AmbientSchedule(),
    val scheduleStorageStatus: AmbientScheduleStorageStatus = AmbientScheduleStorageStatus.Ready,
    val idle: AmbientIdleDelay = AmbientIdleDelay.Off,
) {
    companion object {
        fun fromIds(category: String?, order: String?, interval: String?, framing: String? = null, caption: String? = null) =
            AmbientPreferences(AmbientCategory.fromId(category), AmbientOrder.fromId(order),
                AmbientInterval.fromId(interval), AmbientFraming.fromId(framing), AmbientCaption.fromId(caption))
    }
}

sealed interface AmbientPreferenceEdit {
    data class Category(val value: AmbientCategory) : AmbientPreferenceEdit
    data class Order(val value: AmbientOrder) : AmbientPreferenceEdit
    data class Interval(val value: AmbientInterval) : AmbientPreferenceEdit
    data class Framing(val value: AmbientFraming) : AmbientPreferenceEdit
    data class Caption(val value: AmbientCaption) : AmbientPreferenceEdit
    data class Schedule(val change: AmbientScheduleEdit) : AmbientPreferenceEdit
    data class Idle(val value: AmbientIdleDelay) : AmbientPreferenceEdit
}

/** Apply one field to the latest persisted snapshot so edits do not race with other preferences. */
fun LaunchPreferences.withAmbientEdit(edit: AmbientPreferenceEdit): LaunchPreferences = copy(ambient = when (edit) {
    is AmbientPreferenceEdit.Category -> ambient.copy(category = edit.value)
    is AmbientPreferenceEdit.Order -> ambient.copy(order = edit.value)
    is AmbientPreferenceEdit.Interval -> ambient.copy(interval = edit.value)
    is AmbientPreferenceEdit.Framing -> ambient.copy(framing = edit.value)
    is AmbientPreferenceEdit.Caption -> ambient.copy(caption = edit.value)
    is AmbientPreferenceEdit.Schedule -> {
        check(ambient.scheduleStorageStatus == AmbientScheduleStorageStatus.Ready)
        ambient.copy(schedule = editAmbientSchedule(ambient.schedule, edit.change))
    }
    is AmbientPreferenceEdit.Idle -> ambient.copy(idle = edit.value)
})


/** Apply only the exhibition field to the latest preferences and explicit
 * installed-artwork snapshot. Lost pack members are never pruned on read. */
fun LaunchPreferences.withAmbientExhibitionEdit(
    edit: AmbientExhibitionEdit,
    installed: List<AmbientEntry>,
): LaunchPreferences {
    check(ambient.exhibitionStorageStatus == AmbientExhibitionStorageStatus.Ready)
    return copy(ambient = ambient.copy(
        exhibitions = editAmbientExhibitions(ambient.exhibitions, edit, installed),
    ))
}
