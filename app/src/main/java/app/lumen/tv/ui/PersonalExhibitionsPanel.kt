package app.lumen.tv.ui

import androidx.compose.runtime.*
import app.lumen.tv.domain.*
import java.util.UUID
import kotlinx.coroutines.delay

private const val ExhibitionPageSize = 24

private sealed interface PersonalExhibitionScreen {
    object Library : PersonalExhibitionScreen
    data class Detail(val id: String) : PersonalExhibitionScreen
    data class Categories(val id: String) : PersonalExhibitionScreen
    data class Choose(val id: String, val category: AmbientCategory, val page: Int = 0) : PersonalExhibitionScreen
    data class Sequence(val id: String, val page: Int = 0) : PersonalExhibitionScreen
    data class Member(val id: String, val artworkId: String) : PersonalExhibitionScreen
    data class ShelfOrder(val id: String) : PersonalExhibitionScreen
    data class Name(val existingId: String? = null, val duplicateSourceId: String? = null) : PersonalExhibitionScreen
    data class Saving(val id: String, val name: String, val previous: PersonalExhibitionScreen,
        val nextFocus: String) : PersonalExhibitionScreen
    data class ConfirmDelete(val id: String) : PersonalExhibitionScreen
    data class Deleting(val id: String, val neighborId: String?) : PersonalExhibitionScreen
    data class Removing(val id: String, val artworkId: String, val neighborId: String?) : PersonalExhibitionScreen
}

private fun lastExhibitionPage(size: Int): Int = ((size - 1).coerceAtLeast(0)) / ExhibitionPageSize

private fun exhibitionCount(exhibition: AmbientExhibition, installedById: Map<String, AmbientEntry>): String =
    "${exhibition.artworkIds.count { it in installedById }} of ${exhibition.artworkIds.size} available"

private fun exhibitionKey(id: String) = "exhibition:$id"
private fun artworkKey(id: String) = "artwork:$id"

/** Text-only editor. No photo decoding, image retention, catalog rescans or
 * filesystem writes happen here. Each edit describes one explicit intent;
 * confirmation is read from the caller's current persisted projection. */
@Composable
internal fun PersonalExhibitionsPanel(
    exhibitions: List<AmbientExhibition>,
    installed: List<AmbientEntry>,
    onEdit: (AmbientExhibitionEdit) -> Unit,
    onPlay: (String) -> Unit,
    onClose: () -> Unit,
    initialExhibitionId: String? = null,
    recoveryMessage: String? = null,
) {
    val groups = remember(exhibitions) { normalizeAmbientExhibitions(exhibitions) }
    val catalog = remember(installed) { ambientPhotos(installed, AmbientCategory.All) }
    val byId = remember(catalog) { catalog.associateBy { it.id } }
    val catalogGroups = remember(catalog) { AmbientCategory.values().associateWith { ambientPhotos(catalog, it) } }
    val focus = remember(initialExhibitionId) { mutableMapOf<PersonalExhibitionScreen, String>() }
    val initial = groups.firstOrNull { it.id == initialExhibitionId }
    var screen by remember(initialExhibitionId) {
        mutableStateOf<PersonalExhibitionScreen>(
            initial?.let { PersonalExhibitionScreen.Detail(it.id) } ?: PersonalExhibitionScreen.Library)
    }

    fun find(id: String) = groups.firstOrNull { it.id == id }
    fun saveFocus(page: PersonalExhibitionScreen, key: String) {
        // Bounded session-only history, including category/member pages.
        if (page !in focus && focus.size >= 256) focus.remove(focus.keys.first())
        focus[page] = key
    }
    fun library(id: String? = null) {
        id?.let { saveFocus(PersonalExhibitionScreen.Library, exhibitionKey(it)) }
        screen = PersonalExhibitionScreen.Library
    }
    fun detail(id: String, wanted: String? = null) {
        val next = PersonalExhibitionScreen.Detail(id)
        wanted?.let { saveFocus(next, it) }
        screen = next
    }
    fun sequence(id: String, wanted: String? = null) {
        val index = find(id)?.artworkIds?.indexOf(wanted) ?: -1
        val next = PersonalExhibitionScreen.Sequence(id, index.coerceAtLeast(0) / ExhibitionPageSize)
        if (wanted != null && index >= 0) saveFocus(next, artworkKey(wanted))
        screen = next
    }
    fun back() {
        when (val page = screen) {
            PersonalExhibitionScreen.Library -> onClose()
            is PersonalExhibitionScreen.Detail -> library(page.id)
            is PersonalExhibitionScreen.Categories -> detail(page.id)
            is PersonalExhibitionScreen.Choose -> screen = PersonalExhibitionScreen.Categories(page.id)
            is PersonalExhibitionScreen.Sequence -> detail(page.id)
            is PersonalExhibitionScreen.Member -> sequence(page.id, page.artworkId)
            is PersonalExhibitionScreen.ShelfOrder -> detail(page.id)
            is PersonalExhibitionScreen.Name -> {
                val id = page.existingId ?: page.duplicateSourceId
                if (id == null) library() else detail(id)
            }
            is PersonalExhibitionScreen.Saving -> screen = page.previous
            is PersonalExhibitionScreen.ConfirmDelete -> detail(page.id)
            is PersonalExhibitionScreen.Deleting -> library(page.neighborId)
            is PersonalExhibitionScreen.Removing -> sequence(page.id, page.neighborId)
        }
    }

    if (recoveryMessage != null) {
        ModalPanel("My exhibitions", recoveryMessage, listOf(PanelOption("back", "Back", onClose)), onClose,
            detailMaxLines = 5)
        return
    }

    val page = screen
    val close = PanelOption("back", "Back", ::back)
    val existing = when (page) {
        is PersonalExhibitionScreen.Detail -> find(page.id)
        is PersonalExhibitionScreen.Categories -> find(page.id)
        is PersonalExhibitionScreen.Choose -> find(page.id)
        is PersonalExhibitionScreen.Sequence -> find(page.id)
        is PersonalExhibitionScreen.Member -> find(page.id)
        is PersonalExhibitionScreen.ShelfOrder -> find(page.id)
        is PersonalExhibitionScreen.ConfirmDelete -> find(page.id)
        else -> null
    }
    val needsExisting = when (page) {
        is PersonalExhibitionScreen.Detail, is PersonalExhibitionScreen.Categories,
        is PersonalExhibitionScreen.Choose, is PersonalExhibitionScreen.Sequence,
        is PersonalExhibitionScreen.Member, is PersonalExhibitionScreen.ShelfOrder,
        is PersonalExhibitionScreen.ConfirmDelete -> true
        else -> false
    }
    if (needsExisting && existing == null) {
        val missing = { library() }
        ModalPanel("Exhibition unavailable", "This exhibition is no longer saved.",
            listOf(PanelOption("back", "Back", missing)), missing)
        return
    }
    // Recreate only when the page identity changes. Live persistence updates
    // preserve the ModalPanel's stable key focus rather than its row index.
    @Composable
    fun panel(title: String, detail: String?, options: List<PanelOption>, default: String? = null) {
        key(page) {
            ModalPanel(title, detail, options, ::back,
                initialFocusKey = focus[page] ?: default,
                onFocusChanged = { saveFocus(page, it) })
        }
    }

    when (page) {
        PersonalExhibitionScreen.Library -> {
            val options = groups.map { group ->
                PanelOption(exhibitionKey(group.id), group.name,
                    secondaryLabel = exhibitionCount(group, byId)) { detail(group.id) }
            } + (if (groups.size < MaxAmbientExhibitions) listOf(
                PanelOption("new", "New exhibition") { screen = PersonalExhibitionScreen.Name() })
            else emptyList()) + close
            panel("My exhibitions",
                if (groups.size == MaxAmbientExhibitions)
                    "Exhibition limit reached. Delete one to create another."
                else "Create and arrange your own artwork collections.",
                options)
        }
        is PersonalExhibitionScreen.Detail -> {
            val group = requireNotNull(existing)
            val available = group.artworkIds.count { it in byId }
            val options = buildList {
                if (available > 0) add(PanelOption("play", "Play exhibition") { onPlay(group.id) })
                add(PanelOption("choose", "Choose artwork") { screen = PersonalExhibitionScreen.Categories(group.id) })
                add(PanelOption("sequence", "Arrange sequence", secondaryLabel = "${group.artworkIds.size} saved artworks") {
                    sequence(group.id)
                })
                add(PanelOption("rename", "Rename exhibition") { screen = PersonalExhibitionScreen.Name(existingId = group.id) })
                if (groups.size > 1) add(PanelOption("order", "Exhibition order",
                    secondaryLabel = "Position ${groups.indexOf(group) + 1} of ${groups.size}") {
                    screen = PersonalExhibitionScreen.ShelfOrder(group.id)
                })
                if (groups.size < MaxAmbientExhibitions) add(PanelOption("duplicate", "Duplicate exhibition") {
                    screen = PersonalExhibitionScreen.Name(duplicateSourceId = group.id)
                })
                add(PanelOption("delete", "Delete exhibition") { screen = PersonalExhibitionScreen.ConfirmDelete(group.id) })
                add(close)
            }
            val description = if (available == 0)
                "${exhibitionCount(group, byId)}. Choose artwork or restore missing files."
            else exhibitionCount(group, byId) + if (available < group.artworkIds.size)
                ". Missing items remain saved." else ""
            panel(group.name, description, options, if (available > 0) "play" else "choose")
        }
        is PersonalExhibitionScreen.Categories -> {
            val group = requireNotNull(existing)
            val options = AmbientCategory.values().map { category ->
                val entries = catalogGroups.getValue(category)
                PanelOption(category.id, if (category == AmbientCategory.All) "All artworks" else category.label,
                    secondaryLabel = "${entries.size} available") {
                    screen = PersonalExhibitionScreen.Choose(group.id, category)
                }
            } + close
            panel("Choose artwork", "Select a category to add or remove artwork.", options)
        }
        is PersonalExhibitionScreen.Choose -> {
            val group = requireNotNull(existing)
            val entries = catalogGroups.getValue(page.category)
            val last = lastExhibitionPage(entries.size)
            val index = page.page.coerceIn(0, last)
            val visible = entries.drop(index * ExhibitionPageSize).take(ExhibitionPageSize)
            val included = group.artworkIds.toSet()
            val full = included.size >= MaxAmbientExhibitionMembers
            val pages = pageControls(index, last) { next, target ->
                val destination = page.copy(page = next)
                saveFocus(destination, target)
                screen = destination
            }
            val options = pages + visible.map { entry ->
                val selected = entry.id in included
                val status = when {
                    selected -> "In exhibition · OK removes"
                    full -> "Exhibition full"
                    else -> "OK adds"
                }
                PanelOption(artworkKey(entry.id), entry.label, selected,
                    secondaryLabel = listOfNotNull(status, entry.artist).joinToString(" · ")) {
                    if (selected || !full) onEdit(AmbientExhibitionEdit.Membership(group.id, entry.id, !selected))
                }
            } + close
            panel(if (page.category == AmbientCategory.All) "All artworks" else page.category.label,
                if (entries.isEmpty()) "No installed artwork in this category."
                else "${group.artworkIds.size}/$MaxAmbientExhibitionMembers saved · Page ${index + 1} of ${last + 1}",
                options, visible.firstOrNull()?.let { artworkKey(it.id) } ?: "back")
        }
        is PersonalExhibitionScreen.Sequence -> {
            val group = requireNotNull(existing)
            val last = lastExhibitionPage(group.artworkIds.size)
            val index = page.page.coerceIn(0, last)
            val start = index * ExhibitionPageSize
            val visible = group.artworkIds.drop(start).take(ExhibitionPageSize)
            val pages = pageControls(index, last) { next, target ->
                val destination = page.copy(page = next)
                saveFocus(destination, target)
                screen = destination
            }
            val options = pages + visible.mapIndexed { offset, id ->
                val entry = byId[id]
                val position = start + offset + 1
                PanelOption(artworkKey(id), entry?.label ?: "Unavailable artwork $position",
                    secondaryLabel = if (entry == null) "Position $position · Missing from local library"
                        else "Position $position") {
                    screen = PersonalExhibitionScreen.Member(group.id, id)
                }
            } + close
            panel("Arrange sequence",
                if (group.artworkIds.isEmpty()) "No saved artwork. Back to Choose artwork."
                else "${exhibitionCount(group, byId)} · Page ${index + 1} of ${last + 1}",
                options, visible.firstOrNull()?.let(::artworkKey) ?: "back")
        }
        is PersonalExhibitionScreen.Member -> {
            val group = requireNotNull(existing)
            val position = group.artworkIds.indexOf(page.artworkId)
            val entry = byId[page.artworkId]
            val playable = resolveAmbientExhibition(group, catalog)
            val availablePosition = playable.indexOfFirst { it.id == page.artworkId }
            if (position < 0) {
                panel("Artwork removed", "It is no longer a member of this exhibition.", listOf(close))
            } else {
                val options = buildList {
                    if (entry != null) {
                        add(PanelOption("earlier", "Move earlier",
                            secondaryLabel = if (availablePosition == 0) "Already first available" else "Move one available position") {
                            if (availablePosition > 0) onEdit(AmbientExhibitionEdit.MoveMember(group.id, page.artworkId, ReorderDirection.Earlier))
                        })
                        add(PanelOption("later", "Move later",
                            secondaryLabel = if (availablePosition == playable.lastIndex) "Already last available" else "Move one available position") {
                            if (availablePosition in 0 until playable.lastIndex) onEdit(AmbientExhibitionEdit.MoveMember(group.id, page.artworkId, ReorderDirection.Later))
                        })
                    }
                    add(PanelOption("remove", "Remove artwork") {
                        val neighbor = group.artworkIds.getOrNull(position + 1) ?: group.artworkIds.getOrNull(position - 1)
                        screen = PersonalExhibitionScreen.Removing(group.id, page.artworkId, neighbor)
                        onEdit(AmbientExhibitionEdit.Membership(group.id, page.artworkId, false))
                    })
                    add(close)
                }
                panel(entry?.label ?: "Unavailable artwork ${position + 1}",
                    if (entry == null) "Missing from the library. Restore it to play, or remove it from this exhibition."
                    else "Position ${position + 1} of ${group.artworkIds.size} saved. Missing items keep their slots.",
                    options)
            }
        }
        is PersonalExhibitionScreen.ShelfOrder -> {
            val group = requireNotNull(existing)
            val position = groups.indexOf(group)
            panel("Exhibition order", "${group.name} · Position ${position + 1} of ${groups.size}",
                listOf(PanelOption("earlier", "Move earlier", secondaryLabel = if (position == 0) "Already first" else "Move up one") {
                    if (position > 0) onEdit(AmbientExhibitionEdit.MoveExhibition(group.id, ReorderDirection.Earlier))
                }, PanelOption("later", "Move later", secondaryLabel = if (position == groups.lastIndex) "Already last" else "Move down one") {
                    if (position in 0 until groups.lastIndex) onEdit(AmbientExhibitionEdit.MoveExhibition(group.id, ReorderDirection.Later))
                }, close))
        }
        is PersonalExhibitionScreen.Name -> {
            val original = page.existingId?.let(::find)
            val duplicate = page.duplicateSourceId?.let(::find)
            if ((page.existingId != null && original == null) || (page.duplicateSourceId != null && duplicate == null)) {
                panel("Exhibition unavailable", "This exhibition is no longer saved.", listOf(close))
            } else {
                val title = when {
                    original != null -> "Rename exhibition"
                    duplicate != null -> "Duplicate exhibition"
                    else -> "New exhibition"
                }
                val initialName = original?.name ?: duplicate?.let {
                    it.name.take(MaxAmbientExhibitionName - " copy".length) + " copy"
                }.orEmpty()
                RemoteNamePanel(initialName, title, MaxAmbientExhibitionName, "exhibition-name-preview",
                    { ambientExhibitionNameError(it, groups, original?.id) }, onSave = { name ->
                        val id = original?.id ?: UUID.randomUUID().toString()
                        val prior = (original ?: duplicate)?.let { PersonalExhibitionScreen.Detail(it.id) }
                            ?: PersonalExhibitionScreen.Library
                        screen = PersonalExhibitionScreen.Saving(id, name, prior,
                            if (original != null) "rename" else if (duplicate != null) "play" else "choose")
                        onEdit(when {
                            original != null -> AmbientExhibitionEdit.Rename(id, name)
                            duplicate != null -> AmbientExhibitionEdit.Duplicate(duplicate.id, id, name)
                            else -> AmbientExhibitionEdit.Create(id, name)
                        })
                    }, onClose = ::back)
            }
        }
        is PersonalExhibitionScreen.Saving -> {
            val confirmed = find(page.id)?.name == page.name
            PendingExhibitionEdit("Saving exhibition", confirmed, ::back) {
                detail(page.id, page.nextFocus)
            }
        }
        is PersonalExhibitionScreen.ConfirmDelete -> {
            val group = requireNotNull(existing)
            val index = groups.indexOf(group)
            panel("Delete ${group.name}?", "Only the saved exhibition is removed. Artwork files remain.",
                listOf(PanelOption("keep", "Keep exhibition", ::back), PanelOption("delete", "Delete exhibition") {
                    val neighbor = groups.getOrNull(index + 1) ?: groups.getOrNull(index - 1)
                    screen = PersonalExhibitionScreen.Deleting(group.id, neighbor?.id)
                    onEdit(AmbientExhibitionEdit.Delete(group.id))
                }))
        }
        is PersonalExhibitionScreen.Deleting -> {
            PendingExhibitionEdit("Removing exhibition", find(page.id) == null, ::back) {
                library(page.neighborId)
            }
        }
        is PersonalExhibitionScreen.Removing -> {
            val confirmed = find(page.id)?.artworkIds?.contains(page.artworkId) != true
            PendingExhibitionEdit("Removing artwork", confirmed, ::back) {
                if (find(page.id) != null) sequence(page.id, page.neighborId) else library()
            }
        }
    }
}

private fun pageControls(index: Int, last: Int, navigate: (Int, String) -> Unit): List<PanelOption> {
    if (last == 0) return emptyList()
    return listOf(
        PanelOption("previous", "Previous page", secondaryLabel = if (index == 0) "Already first page" else null) {
            if (index > 0) navigate(index - 1, "previous")
        },
        PanelOption("next", "Next page", secondaryLabel = if (index == last) "Already last page" else null) {
            if (index < last) navigate(index + 1, "next")
        },
    )
}

@Composable
private fun PendingExhibitionEdit(
    title: String,
    confirmed: Boolean,
    close: () -> Unit,
    completed: () -> Unit,
) {
    var waitingLong by remember(title) { mutableStateOf(false) }
    val onCompleted by rememberUpdatedState(completed)
    LaunchedEffect(confirmed) {
        if (confirmed) onCompleted()
        else {
            delay(5_000)
            waitingLong = true
        }
    }
    ModalPanel(title, if (waitingLong) "The save has not been confirmed. You can go Back."
        else "Saving locally. This panel will close when confirmed.",
        listOf(PanelOption("back", "Back", close)), close)
}
