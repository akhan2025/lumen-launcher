package app.lumen.tv.domain

import java.util.Locale

/** Collections are ordered local references, independent of app ranking and presets. */
data class AppCollection(
    val id: String,
    val name: String,
    val appIds: List<String> = emptyList(),
    val showOnHome: Boolean = false,
)

enum class ReorderDirection(val offset: Int) { Earlier(-1), Later(1) }

const val MaxCollections = 24
const val MaxCollectionName = 32
const val MaxCollectionMembers = 256
const val MaxHomeCollectionShelves = 4
const val MaxHomeShelfApps = 12

/** Bounded, ordered Home preview. Open collection exposes the remaining members. */
internal data class HomeCollectionShelf(val id: String, val name: String, val apps: List<AppTile>, val totalApps: Int)

internal fun homeCollectionShelves(apps: List<AppTile>, prefs: LaunchPreferences): List<HomeCollectionShelf> {
    val visible = apps.filterNot { it.id in prefs.hidden }.associateBy { it.id }
    return prefs.collections.asSequence().filter { it.showOnHome }.take(MaxHomeCollectionShelves).mapNotNull { collection ->
        val members = collection.appIds.distinct().mapNotNull(visible::get)
        if (members.isEmpty()) null
        else HomeCollectionShelf(collection.id, collection.name, members.take(MaxHomeShelfApps), members.size)
    }.toList()
}

sealed interface CollectionEdit {
    data class Create(val id: String, val name: String) : CollectionEdit
    data class Rename(val id: String, val name: String) : CollectionEdit
    data class Delete(val id: String) : CollectionEdit
    data class Membership(val id: String, val appId: String, val included: Boolean) : CollectionEdit
    data class Move(val id: String, val appId: String, val direction: ReorderDirection) : CollectionEdit
    data class ResetUnavailable(val id: String) : CollectionEdit
    data class SetShowOnHome(val id: String, val enabled: Boolean) : CollectionEdit
    data class MoveShelf(val id: String, val direction: ReorderDirection) : CollectionEdit
}

fun collectionNameError(name: String, collections: List<AppCollection>, excludeId: String? = null): String? {
    val trimmed = name.trim()
    return when {
        trimmed.isBlank() -> "Enter a collection name."
        trimmed.length > MaxCollectionName -> "Use up to $MaxCollectionName characters."
        collections.any { it.id != excludeId && it.name.equals(trimmed, ignoreCase = true) } -> "That name is already in use."
        else -> null
    }
}

/** Swaps adjacent *visible* items while leaving unavailable references in their slots. */
fun reorderVisible(ids: List<String>, id: String, direction: ReorderDirection, visibleIds: Set<String>): List<String> {
    val clean = ids.distinct()
    val visible = clean.filter { it in visibleIds }
    val from = visible.indexOf(id)
    val to = from + direction.offset
    if (from < 0 || to !in visible.indices) return ids
    val other = visible[to]
    return clean.map { when (it) { id -> other; other -> id; else -> it } }
}

/** Normalizes persisted data defensively. Unknown app IDs remain available for reinstallation. */
fun normalizeCollections(collections: List<AppCollection>): List<AppCollection> {
    val ids = HashSet<String>()
    val names = HashSet<String>()
    var enabledShelves = 0
    return collections.asSequence().filter { collection ->
        val name = collection.name.trim()
        collection.id.isNotBlank() && name.isNotBlank() && name.length <= MaxCollectionName &&
            collection.id !in ids && name.lowercase(Locale.ROOT) !in names &&
            ids.add(collection.id) && names.add(name.lowercase(Locale.ROOT))
    }.take(MaxCollections).map { collection ->
        val show = collection.showOnHome && enabledShelves < MaxHomeCollectionShelves
        if (show) enabledShelves++
        collection.copy(name = collection.name.trim(), showOnHome = show,
            appIds = collection.appIds.filter { it.isNotBlank() }.distinct().take(MaxCollectionMembers))
    }.toList()
}

fun collectionApps(collection: AppCollection, apps: List<AppTile>): List<AppTile> {
    val available = apps.associateBy { it.id }
    return collection.appIds.distinct().mapNotNull(available::get)
}

/** Every edit applies to the latest stored collection, not a stale displayed snapshot. */
fun LaunchPreferences.withCollectionEdit(edit: CollectionEdit, availableIds: Set<String>): LaunchPreferences {
    val visible = availableIds - hidden
    val current = normalizeCollections(collections)
    val next = when (edit) {
        is CollectionEdit.Create -> {
            if (current.size >= MaxCollections || edit.id.isBlank() || current.any { it.id == edit.id } ||
                collectionNameError(edit.name, current) != null) current
            else current + AppCollection(edit.id, edit.name.trim())
        }
        is CollectionEdit.Rename -> if (collectionNameError(edit.name, current, edit.id) != null) current
            else current.map { if (it.id == edit.id) it.copy(name = edit.name.trim()) else it }
        is CollectionEdit.Delete -> current.filterNot { it.id == edit.id }
        is CollectionEdit.Membership -> current.map { collection ->
            if (collection.id != edit.id) collection
            else {
                val ids = collection.appIds
                val updated = if (!edit.included) ids.filterNot { it == edit.appId }
                    else if (edit.appId in visible && edit.appId !in ids && ids.size < MaxCollectionMembers) ids + edit.appId
                    else ids
                collection.copy(appIds = updated)
            }
        }
        is CollectionEdit.Move -> current.map { collection ->
            if (collection.id != edit.id) collection else collection.copy(
                appIds = reorderVisible(collection.appIds, edit.appId, edit.direction, visible))
        }
        is CollectionEdit.ResetUnavailable -> current.map { if (it.id != edit.id) it else it.copy(appIds = it.appIds.filter { id -> id in visible }) }
        is CollectionEdit.SetShowOnHome -> {
            val atLimit = current.count { it.showOnHome } >= MaxHomeCollectionShelves
            current.map { collection ->
                if (collection.id != edit.id || (edit.enabled && atLimit && !collection.showOnHome)) collection
                else collection.copy(showOnHome = edit.enabled)
            }
        }
        is CollectionEdit.MoveShelf -> {
            val enabled = current.filter { it.showOnHome }.mapTo(HashSet()) { it.id }
            val byId = current.associateBy { it.id }
            val order = reorderVisible(current.map { it.id }, edit.id, edit.direction, enabled)
            order.mapNotNull(byId::get)
        }
    }
    return if (next == collections) this else copy(collections = next)
}

fun LaunchPreferences.withMovedFavorite(id: String, direction: ReorderDirection, fallbackIds: List<String>): LaunchPreferences {
    val visible = fallbackIds.toSet() - hidden
    val current = (favorites ?: fallbackIds).distinct().filterNot { it in hidden }
    val changed = reorderVisible(current, id, direction, visible)
    // Browsing a boundary must not turn automatic suggestions into manual favorites.
    return if (changed == current) this else copy(favorites = changed)
}
