package app.lumen.tv.domain

private const val AutomaticFavoriteCount = 5

/** Apps are already ranked by usage. Explicit favorites preserve selection order. */
fun favoriteApps(apps: List<AppTile>, prefs: LaunchPreferences): List<AppTile> {
    val visibleApps = apps.filterNot { it.id in prefs.hidden }.distinctBy { it.id }
    val visibleById = visibleApps.associateBy { it.id }
    val explicit = prefs.favorites
    if (explicit != null) return explicit.distinct().mapNotNull(visibleById::get)

    // Keep every visible legacy pin, including lists longer than the default five.
    val pinned = prefs.pinned.distinct().mapNotNull(visibleById::get)
    val pinnedIds = pinned.mapTo(HashSet()) { it.id }
    val suggested = visibleApps.filterNot { it.id in pinnedIds }
    return pinned + suggested.take((AutomaticFavoriteCount - pinned.size).coerceAtLeast(0))
}

fun favoriteApps(state: HomeUiState): List<AppTile> = favoriteApps(state.apps, state.prefs)
