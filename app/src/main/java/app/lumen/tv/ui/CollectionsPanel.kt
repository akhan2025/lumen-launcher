package app.lumen.tv.ui

import androidx.compose.runtime.*
import app.lumen.tv.HomeActions
import app.lumen.tv.domain.*
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.delay

private sealed interface CollectionScreen {
    object Library : CollectionScreen
    data class View(val id: String, val initialAppId: String? = null, val focusManage: Boolean = false) : CollectionScreen
    data class Manage(val id: String) : CollectionScreen
    data class ShelfOrder(val id: String) : CollectionScreen
    data class Members(val id: String) : CollectionScreen
    data class Member(val id: String, val appId: String) : CollectionScreen
    data class Name(val id: String? = null) : CollectionScreen
    data class Creating(val id: String) : CollectionScreen
    data class Delete(val id: String) : CollectionScreen
    data class ClearUnavailable(val id: String) : CollectionScreen
    object Favorites : CollectionScreen
    data class Favorite(val id: String) : CollectionScreen
}

/** Shared across the presets. All apps remains available regardless of collection membership. */
@Composable
internal fun CollectionsPanel(
    state: HomeUiState,
    actions: HomeActions,
    onLaunch: (AppTile) -> Unit,
    onClose: () -> Unit,
    initialCollectionId: String? = null,
) {
    var screen by remember(initialCollectionId) {
        mutableStateOf<CollectionScreen>(initialCollectionId?.let { CollectionScreen.View(it) } ?: CollectionScreen.Library)
    }
    var directEntry by remember(initialCollectionId) { mutableStateOf(initialCollectionId != null) }
    val collections = state.prefs.collections
    val enabledShelves = remember(collections) { collections.filter { it.showOnHome } }
    val orderedFavorites = remember(state.apps, state.prefs) { favoriteApps(state) }
    val favorites = remember(orderedFavorites) { orderedFavorites.mapTo(HashSet()) { it.id } }
    val available = remember(state.apps) {
        state.apps.sortedWith(compareBy<AppTile> { it.label.lowercase(Locale.ROOT) }.thenBy { it.id })
    }
    fun find(id: String) = collections.firstOrNull { it.id == id }
    fun library() {
        directEntry = false
        screen = CollectionScreen.Library
    }
    fun view(id: String, initialAppId: String? = null, manage: Boolean = false) {
        screen = CollectionScreen.View(id, initialAppId, manage)
    }
    fun manage(id: String) { screen = CollectionScreen.Manage(id) }
    fun missing() { if (directEntry) onClose() else library() }
    fun back() {
        when (val current = screen) {
            CollectionScreen.Library -> onClose()
            is CollectionScreen.View -> if (directEntry) onClose() else library()
            is CollectionScreen.Manage -> view(current.id, manage = true)
            is CollectionScreen.ShelfOrder -> manage(current.id)
            is CollectionScreen.Members, is CollectionScreen.Delete, is CollectionScreen.ClearUnavailable -> {
                val id = when (current) {
                    is CollectionScreen.Members -> current.id
                    is CollectionScreen.Delete -> current.id
                    is CollectionScreen.ClearUnavailable -> current.id
                    else -> error("Unreachable")
                }
                manage(id)
            }
            is CollectionScreen.Member -> view(current.id, current.appId)
            is CollectionScreen.Name -> current.id?.let(::manage) ?: library()
            is CollectionScreen.Creating -> library()
            CollectionScreen.Favorites -> library()
            is CollectionScreen.Favorite -> screen = CollectionScreen.Favorites
        }
    }
    val backOption = PanelOption("back", "Back", ::back)

    when (val current = screen) {
        CollectionScreen.Library -> ModalPanel(
            "Collections", "Personal app groups, shared across all Home layouts.",
            collections.map { collection ->
                val count = collectionApps(collection, state.apps).size
                val status = if (collection.showOnHome) {
                    if (count == 0) " · On Home when available" else " · On Home"
                } else ""
                PanelOption("collection:" + collection.id, collection.name,
                    secondaryLabel = (if (count == 1) "1 app" else "$count apps") + status) { view(collection.id) }
            } + (if (collections.size < MaxCollections) listOf(
                PanelOption("new", "New collection", secondaryLabel = "Create a named app group") {
                    screen = CollectionScreen.Name()
                }
            ) else emptyList()) + listOf(
                PanelOption("favorites", "Favorites order", secondaryLabel = "Arrange your Home apps manually") {
                    screen = CollectionScreen.Favorites
                }, backOption,
            ), ::back,
        )
        is CollectionScreen.View -> {
            val collection = find(current.id)
            if (collection == null) MissingCollectionPanel(::missing) else {
                val apps = collectionApps(collection, state.apps)
                AllAppsPanel(apps, actions, favorites,
                    onAppMenu = { screen = CollectionScreen.Member(collection.id, it.id) },
                    onLaunch = onLaunch, onClose = ::back,
                    initialAppId = current.initialAppId, title = collection.name, preserveOrder = true,
                    headerActionLabel = "Manage", onHeaderAction = { manage(collection.id) },
                    initialHeaderFocus = current.focusManage || apps.isEmpty(),
                    emptyMessage = "No visible apps in this collection. Choose Manage to add apps.",
                )
            }
        }
        is CollectionScreen.Manage -> {
            val collection = find(current.id)
            if (collection == null) MissingCollectionPanel(::missing) else {
                val visibleCount = collectionApps(collection, state.apps).size
                val missingCount = collection.appIds.size - visibleCount
                val shelfPosition = enabledShelves.indexOfFirst { it.id == collection.id }
                val options = buildList {
                    add(PanelOption("members", "Choose apps") { screen = CollectionScreen.Members(collection.id) })
                    add(PanelOption("rename", "Rename collection") { screen = CollectionScreen.Name(collection.id) })
                    add(PanelOption("delete", "Delete collection") { screen = CollectionScreen.Delete(collection.id) })
                    if (collection.showOnHome) {
                        add(PanelOption("home-visibility", "Hide from Home",
                            secondaryLabel = "Collection and apps remain in the library") {
                            actions.editCollection(CollectionEdit.SetShowOnHome(collection.id, false))
                        })
                        add(PanelOption("shelf-order", "Home shelf order",
                            secondaryLabel = "Position ${shelfPosition + 1} of ${enabledShelves.size}") {
                            screen = CollectionScreen.ShelfOrder(collection.id)
                        })
                    } else if (enabledShelves.size < MaxHomeCollectionShelves) {
                        add(PanelOption("home-visibility", "Show on Home",
                            secondaryLabel = if (visibleCount == 0) "Appears when this group has visible apps"
                                else "Show this shelf on all Home layouts") {
                            actions.editCollection(CollectionEdit.SetShowOnHome(collection.id, true))
                        })
                    } else {
                        add(PanelOption("home-limit", "Home shelves full",
                            secondaryLabel = "Hide another shelf first · Open all collections") { library() })
                    }
                    if (missingCount > 0) add(
                        PanelOption("unavailable", "Remove unavailable apps ($missingCount)",
                            secondaryLabel = "Hidden or uninstalled apps are otherwise kept") {
                            screen = CollectionScreen.ClearUnavailable(collection.id)
                        }
                    )
                    if (directEntry) add(PanelOption("all-collections", "All collections", ::library))
                    add(backOption)
                }
                ModalPanel(collection.name, "Manage collection · ${enabledShelves.size}/$MaxHomeCollectionShelves Home shelves enabled.",
                    options, ::back)
            }
        }
        is CollectionScreen.ShelfOrder -> {
            val collection = find(current.id)
            val index = enabledShelves.indexOfFirst { it.id == current.id }
            if (collection == null || index < 0) {
                ModalPanel("Home shelf order", "Show this collection on Home before changing its shelf order.",
                    listOf(backOption), ::back)
            } else {
                val boundary = when {
                    enabledShelves.size == 1 -> "Only enabled shelf."
                    index == 0 -> "First enabled shelf."
                    index == enabledShelves.lastIndex -> "Last enabled shelf."
                    else -> "Move earlier or later."
                }
                ModalPanel("Home shelf order",
                    "${collection.name} · Position ${index + 1} of ${enabledShelves.size}. $boundary",
                    // Keep both control identities attached when reaching a boundary.
                    // Removing the focused move from a live LazyColumn can let
                    // native focus jump to Back instead of the other direction.
                    listOf(
                        PanelOption("earlier", "Move earlier",
                            secondaryLabel = if (index == 0) "Already first" else "Move up one shelf") {
                            if (index > 0) actions.editCollection(CollectionEdit.MoveShelf(collection.id, ReorderDirection.Earlier))
                        },
                        PanelOption("later", "Move later",
                            secondaryLabel = if (index == enabledShelves.lastIndex) "Already last" else "Move down one shelf") {
                            if (index < enabledShelves.lastIndex) actions.editCollection(CollectionEdit.MoveShelf(collection.id, ReorderDirection.Later))
                        },
                        backOption,
                    ), ::back)
            }
        }
        is CollectionScreen.Members -> {
            val collection = find(current.id)
            if (collection == null) MissingCollectionPanel(::missing) else {
                val included = collection.appIds.toSet()
                val full = included.size >= MaxCollectionMembers
                ModalPanel("Choose apps", if (full) "Collection full. Remove an app to add another."
                    else if (available.isEmpty()) "No visible apps. Restore hidden apps in Settings."
                    else "Press OK to add or remove apps. Back returns to management.",
                    available.filter { !full || it.id in included }.map { app ->
                        val selected = app.id in included
                        PanelOption("member:" + app.id, app.label, selected = selected,
                            secondaryLabel = if (selected) "In collection · Press OK to remove" else "Press OK to add") {
                            actions.editCollection(CollectionEdit.Membership(collection.id, app.id, !selected))
                        }
                    } + backOption, ::back)
            }
        }
        is CollectionScreen.Member -> {
            val collection = find(current.id)
            val apps = collection?.let { collectionApps(it, state.apps) }.orEmpty()
            val index = apps.indexOfFirst { it.id == current.appId }
            if (collection == null || index < 0) {
                ModalPanel("App unavailable", "This app is no longer visible.", listOf(backOption), ::back)
            } else {
                val app = apps[index]
                val moveOptions = moveOptions(index, apps.lastIndex) { direction ->
                    actions.editCollection(CollectionEdit.Move(collection.id, app.id, direction))
                }
                ModalPanel(app.label, "Position ${index + 1} of ${apps.size}", moveOptions + listOf(
                    PanelOption("remove", "Remove from collection") {
                        actions.editCollection(CollectionEdit.Membership(collection.id, app.id, false))
                        view(collection.id)
                    },
                    backOption,
                ), ::back)
            }
        }
        is CollectionScreen.Name -> {
            val existing = current.id?.let(::find)
            if (current.id != null && existing == null) MissingCollectionPanel(::missing) else
                CollectionNamePanel(existing?.name.orEmpty(), collections, existing?.id,
                    onSave = { name ->
                        val id = existing?.id
                        if (id != null) {
                            actions.editCollection(CollectionEdit.Rename(id, name))
                            manage(id)
                        } else {
                            val createdId = UUID.randomUUID().toString()
                            // A preference write is asynchronous. Do not reopen the
                            // library with stale contents and focus its old first item.
                            screen = CollectionScreen.Creating(createdId)
                            actions.editCollection(CollectionEdit.Create(createdId, name))
                        }
                    }, onClose = ::back)
        }
        is CollectionScreen.Creating -> {
            val confirmed = find(current.id) != null
            var waitingLong by remember(current.id) { mutableStateOf(false) }
            LaunchedEffect(current.id, confirmed) {
                if (confirmed) view(current.id, manage = true)
                else {
                    delay(5_000)
                    waitingLong = true
                }
            }
            ModalPanel("Creating collection",
                if (waitingLong) "The save has not been confirmed. Back returns to Collections."
                else "Saving to this TV. The collection will open when ready.",
                listOf(backOption), ::back)
        }
        is CollectionScreen.Delete -> {
            val collection = find(current.id)
            if (collection == null) MissingCollectionPanel(::missing) else
                ModalPanel("Delete ${collection.name}?", "Apps remain installed and visible in All apps.",
                    listOf(PanelOption("keep", "Keep collection", ::back), PanelOption("delete", "Delete collection") {
                        actions.editCollection(CollectionEdit.Delete(collection.id)); library()
                    }), ::back)
        }
        is CollectionScreen.ClearUnavailable -> ModalPanel(
            "Remove unavailable apps?", "Hidden or uninstalled apps will no longer be remembered by this collection.",
            listOf(PanelOption("keep", "Keep references", ::back), PanelOption("remove", "Remove unavailable apps") {
                actions.editCollection(CollectionEdit.ResetUnavailable(current.id)); manage(current.id)
            }), ::back,
        )
        CollectionScreen.Favorites -> ModalPanel("Favorites order",
            if (orderedFavorites.isEmpty()) "No Favorites to reorder. Add Favorites from All apps."
            else "Select an app to move earlier or later. This sets the same order on every Home layout.",
            orderedFavorites.mapIndexed { index, app ->
                PanelOption("favorite:" + app.id, app.label, secondaryLabel = "Position ${index + 1}") {
                    screen = CollectionScreen.Favorite(app.id)
                }
            } + backOption, ::back)
        is CollectionScreen.Favorite -> {
            val index = orderedFavorites.indexOfFirst { it.id == current.id }
            if (index < 0) ModalPanel("App unavailable", null, listOf(backOption), ::back)
            else ModalPanel(orderedFavorites[index].label, "Position ${index + 1} of ${orderedFavorites.size}",
                moveOptions(index, orderedFavorites.lastIndex) { direction ->
                    actions.moveFavorite(current.id, direction)
                } + backOption, ::back)
        }
    }
}

@Composable
private fun MissingCollectionPanel(close: () -> Unit) {
    ModalPanel("Collection unavailable", "This collection is no longer saved.", listOf(
        PanelOption("back", "Back", close)
    ), close)
}

private fun moveOptions(index: Int, lastIndex: Int, move: (ReorderDirection) -> Unit): List<PanelOption> =
    buildList {
        if (index > 0) add(PanelOption("earlier", "Move earlier") { move(ReorderDirection.Earlier) })
        if (index < lastIndex) add(PanelOption("later", "Move later") { move(ReorderDirection.Later) })
    }
