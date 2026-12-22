package app.lumen.tv.domain

import org.junit.Assert.*
import org.junit.Test

class AppCollectionsTest {
    private val empty = LaunchPreferences(emptyList(), emptySet())
    private val available = setOf("a", "b", "c")
    private val apps = listOf(AppTile("a", "Alpha", "a/.Main"), AppTile("b", "Beta", "b/.Main"))

    private fun LaunchPreferences.edit(edit: CollectionEdit, visible: Set<String> = available) =
        withCollectionEdit(edit, visible)

    @Test fun createsUniqueTrimmedNamesAndRejectsInvalidOrDuplicateEdits() {
        val prefs = empty.edit(CollectionEdit.Create("1", " Movies "))
        assertEquals(listOf(AppCollection("1", "Movies")), prefs.collections)
        assertEquals(prefs, prefs.edit(CollectionEdit.Create("2", "movies")))
        assertEquals(prefs, prefs.edit(CollectionEdit.Create("2", " ")))
        assertEquals(prefs, prefs.edit(CollectionEdit.Create("2", "x".repeat(MaxCollectionName + 1))))
        assertEquals(prefs, prefs.edit(CollectionEdit.Create("1", "Games")))
        val renamed = prefs.edit(CollectionEdit.Rename("1", "Music"))
        assertEquals(listOf(AppCollection("1", "Music")), renamed.collections)
        assertEquals(renamed, renamed.edit(CollectionEdit.Rename("missing", "New")))
        val many = (1..MaxCollections + 2).fold(empty) { state, index ->
            state.edit(CollectionEdit.Create("$index", "Group $index"))
        }
        assertEquals(MaxCollections, many.collections.size)
    }

    @Test fun membershipIsOrderedDeduplicatedAndIndependentAcrossCollections() {
        val prefs = empty.edit(CollectionEdit.Create("1", "Games")).edit(CollectionEdit.Create("2", "Movies"))
            .edit(CollectionEdit.Membership("1", "b", true))
            .edit(CollectionEdit.Membership("1", "a", true))
            .edit(CollectionEdit.Membership("1", "b", true))
            .edit(CollectionEdit.Membership("2", "b", true))
            .edit(CollectionEdit.Membership("1", "unknown", true))
        assertEquals(listOf("b", "a"), prefs.collections[0].appIds)
        assertEquals(listOf("b"), prefs.collections[1].appIds)
        assertEquals(listOf("b", "a"), collectionApps(prefs.collections[0], apps).map { it.id })
        val deleted = prefs.edit(CollectionEdit.Delete("1"))
        assertEquals(listOf(AppCollection("2", "Movies", listOf("b"))), deleted.collections)
        assertEquals(empty.favorites, deleted.favorites)
        assertEquals(empty.hidden, deleted.hidden)
    }

    @Test fun unavailableAppsAreNotLaunchedAndVisibleReorderPreservesTheirReferences() {
        val prefs = empty.copy(hidden = setOf("hidden"), collections = listOf(
            AppCollection("1", "Mixed", listOf("a", "uninstalled", "hidden", "b")),
            AppCollection("2", "Other", listOf("uninstalled")),
        ))
        assertEquals(listOf("a", "b"), collectionApps(prefs.collections[0], apps).map { it.id })
        val reordered = prefs.edit(CollectionEdit.Move("1", "b", ReorderDirection.Earlier), setOf("a", "b", "hidden"))
        assertEquals(listOf("b", "uninstalled", "hidden", "a"), reordered.collections[0].appIds)
        assertEquals(reordered, reordered.edit(CollectionEdit.Move("1", "b", ReorderDirection.Earlier)))
        assertEquals(reordered, reordered.edit(CollectionEdit.Membership("1", "hidden", true)))
        val cleaned = reordered.edit(CollectionEdit.ResetUnavailable("1"))
        assertEquals(listOf("b", "a"), cleaned.collections[0].appIds)
        assertEquals(listOf("uninstalled"), cleaned.collections[1].appIds)
    }

    @Test fun favoriteReorderingOnlyPersistsAnActualMoveAndPreservesUnavailableEntries() {
        val auto = listOf("a", "b", "c")
        assertNull(empty.withMovedFavorite("a", ReorderDirection.Earlier, auto).favorites)
        assertNull(empty.withMovedFavorite("unknown", ReorderDirection.Later, auto).favorites)
        val moved = empty.withMovedFavorite("a", ReorderDirection.Later, auto)
        assertEquals(listOf("b", "a", "c"), moved.favorites)
        val withMissing = moved.copy(favorites = listOf("b", "missing", "a", "c"))
        assertEquals(listOf("b", "missing", "c", "a"),
            withMissing.withMovedFavorite("a", ReorderDirection.Later, auto).favorites)
    }

    @Test fun normalizesMalformedDataAndBoundsMemberCountWithoutLosingGoodEntries() {
        val valid = AppCollection("1", " Games ", listOf("a", "a", "") + (1..300).map { "app$it" })
        val normalized = normalizeCollections(listOf(
            AppCollection("bad", ""), valid, AppCollection("1", "Duplicate id"),
            AppCollection("2", "games"), AppCollection("", "Blank id"), AppCollection("3", "Music"),
        ))
        assertEquals(listOf("1", "3"), normalized.map { it.id })
        assertEquals("Games", normalized[0].name)
        assertEquals(MaxCollectionMembers, normalized[0].appIds.size)
        assertEquals("a", normalized[0].appIds.first())
        assertEquals(MaxCollectionMembers, normalized[0].appIds.distinct().size)
    }
    @Test fun contextualShelvesAreExplicitlyEnabledBoundedAndIgnoreHiddenOrMissingApps() {
        val manyApps = (1..16).map { AppTile("app$it", "App $it", "app$it/.Main") }
        val raw = empty.copy(hidden = setOf("app2"), collections = listOf(
            AppCollection("legacy", "Legacy", listOf("app1")),
            AppCollection("films", "Films", listOf("app2", "missing") + manyApps.reversed().map { it.id }),
            AppCollection("empty", "Empty", listOf("missing")),
            AppCollection("music", "Music", listOf("app3")),
            AppCollection("games", "Games", listOf("app5")),
            AppCollection("art", "Art", listOf("app6")),
        ))
        assertEquals(emptyList<HomeCollectionShelf>(), homeCollectionShelves(manyApps, raw))
        val enabled = listOf("films", "empty", "music", "games", "art").fold(raw) { state, id ->
            state.edit(CollectionEdit.SetShowOnHome(id, true))
        }
        assertEquals(listOf("films", "empty", "music", "games"), enabled.collections.filter { it.showOnHome }.map { it.id })
        val shelves = homeCollectionShelves(manyApps, enabled)
        assertEquals(listOf("films", "music", "games"), shelves.map { it.id })
        assertEquals(manyApps.reversed().filterNot { it.id == "app2" }.take(MaxHomeShelfApps), shelves[0].apps)
        assertEquals(15, shelves[0].totalApps)
        val disabled = enabled.edit(CollectionEdit.SetShowOnHome("empty", false))
            .edit(CollectionEdit.SetShowOnHome("art", true))
        assertEquals(listOf("films", "music", "games", "art"), homeCollectionShelves(manyApps, disabled).map { it.id })
    }

    @Test fun reorderingHomeShelvesKeepsDisabledSlotsAndMemberOrderAndSurvivesDeletion() {
        val prefs = empty.copy(collections = listOf(
            AppCollection("a", "First", listOf("b", "a"), showOnHome = true),
            AppCollection("disabled", "Off", listOf("c")),
            AppCollection("b", "Second", listOf("a", "b"), showOnHome = true),
            AppCollection("c", "Third", listOf("c"), showOnHome = true),
        ))
        assertEquals(prefs, prefs.edit(CollectionEdit.MoveShelf("a", ReorderDirection.Earlier)))
        assertEquals(prefs, prefs.edit(CollectionEdit.MoveShelf("disabled", ReorderDirection.Later)))
        val moved = prefs.edit(CollectionEdit.MoveShelf("b", ReorderDirection.Earlier))
        assertEquals(listOf("b", "disabled", "a", "c"), moved.collections.map { it.id })
        assertEquals(listOf("a", "b"), moved.collections.first().appIds)
        assertEquals(listOf("b", "a"), moved.collections[2].appIds)
        val deleted = moved.edit(CollectionEdit.Delete("b"))
        assertEquals(listOf("disabled", "a", "c"), deleted.collections.map { it.id })
        assertEquals(listOf("a", "c"), deleted.collections.filter { it.showOnHome }.map { it.id })
    }
}
