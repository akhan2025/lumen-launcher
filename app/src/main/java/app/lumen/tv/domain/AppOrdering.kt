package app.lumen.tv.domain

fun orderApps(
    apps: List<AppTile>,
    foregroundMillis: Map<String, Long>?,
    prefs: LaunchPreferences,
): List<AppTile> {
    val visibleApps = apps.filterNot { it.id in prefs.hidden }.associateBy { it.id }
    val pinnedApps = prefs.pinned.distinct().mapNotNull(visibleApps::get)
    val pinnedIds = pinnedApps.mapTo(HashSet()) { it.id }
    val remaining = visibleApps.values
        .filterNot { it.id in pinnedIds }
        .sortedWith(
            compareByDescending<AppTile> { foregroundMillis?.get(it.id) ?: 0L }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
                .thenBy { it.id },
        )
    return pinnedApps + remaining
}
