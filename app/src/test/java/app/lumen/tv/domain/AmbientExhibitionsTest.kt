package app.lumen.tv.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class AmbientExhibitionsTest {
    @Test fun createExhibitionUsesStableIdentityAndRejectsDuplicateNamesOrIds() {
        val created = editAmbientExhibitions(emptyList(), AmbientExhibitionEdit.Create("weekend", " Weekend "))
        assertEquals(listOf(AmbientExhibition("weekend", "Weekend")), created)
        assertEquals(created, editAmbientExhibitions(created, AmbientExhibitionEdit.Create("weekend", "Morning")))
        assertEquals(created, editAmbientExhibitions(created, AmbientExhibitionEdit.Create("morning", "wEeKeNd")))
        assertEquals(created, editAmbientExhibitions(created, AmbientExhibitionEdit.Create("bad/id", "Landscape")))
    }

    @Test fun unavailableArtworkStaysInItsSlotAndReturnsWhenReinstalled() {
        val exhibition = AmbientExhibition("exhibit", "Mountain gallery", listOf("alpine", "local:missing", "dolomites"))
        val installed = listOf(WallpaperChoice.Alpine, WallpaperChoice.Dolomites, WallpaperChoice.Gradient)
        val moved = editAmbientExhibitions(listOf(exhibition),
            AmbientExhibitionEdit.MoveMember("exhibit", "alpine", ReorderDirection.Later), installed)
        assertEquals(listOf("dolomites", "local:missing", "alpine"), moved.single().artworkIds)
        assertEquals(listOf(WallpaperChoice.Dolomites, WallpaperChoice.Alpine), resolveAmbientExhibition(moved.single(), installed))

        val restored = requireNotNull(ambientCatalogEntry("missing", "Recovered artwork", null, "fine-art", null, 10, "a".repeat(64), null, null))
        assertEquals(listOf(WallpaperChoice.Dolomites, restored, WallpaperChoice.Alpine),
            resolveAmbientExhibition(moved.single(), installed + restored))

        val duplicate = editAmbientExhibitions(moved, AmbientExhibitionEdit.Membership("exhibit", "alpine", true), installed)
        val gradient = editAmbientExhibitions(duplicate, AmbientExhibitionEdit.Membership("exhibit", "gradient", true), installed)
        val unavailable = editAmbientExhibitions(gradient, AmbientExhibitionEdit.Membership("exhibit", "local:unknown", true), installed)
        assertEquals(moved, unavailable)
        val removed = editAmbientExhibitions(moved, AmbientExhibitionEdit.Membership("exhibit", "local:missing", false), installed)
        assertEquals(listOf("dolomites", "alpine"), removed.single().artworkIds)
    }

    @Test fun malformedRecordsAndOversizedMembershipNormalizeDeterministically() {
        val rawMembers = listOf("alpine", "alpine", "", "local:", "gradient", "local:../bad",
            "a/b", "local:" + "a".repeat(65), "local:future-art") + (1..200).map { "local:art-$it" }
        val dirty = listOf(
            AmbientExhibition("bad id", "Invalid ID"),
            AmbientExhibition("bad-name", "Control\u202etext"),
            AmbientExhibition("first", "  Dawn  ", rawMembers),
            AmbientExhibition("first", "Other"),
            AmbientExhibition("other", "DAWN"),
            AmbientExhibition("valid", "Night"),
        ) + (1..20).map { AmbientExhibition("gallery-$it", "Gallery $it") }
        val clean = normalizeAmbientExhibitions(dirty)
        assertEquals(listOf("first", "valid") + (1..10).map { "gallery-$it" }, clean.map { it.id })
        assertEquals("Dawn", clean.first().name)
        assertEquals(listOf("alpine", "local:future-art") + (1..126).map { "local:art-$it" }, clean.first().artworkIds)
        assertEquals(clean, normalizeAmbientExhibitions(clean))
        assertEquals(clean, editAmbientExhibitions(clean, AmbientExhibitionEdit.Create("over-cap", "One more")))
        assertEquals(clean, editAmbientExhibitions(clean, AmbientExhibitionEdit.Membership("first", "coast", true),
            listOf(WallpaperChoice.Coast)))
        assertEquals(clean, editAmbientExhibitions(dirty, AmbientExhibitionEdit.Membership("missing", "coast", true)))
    }

    @Test fun personalExhibitionsCanBeRenamedDuplicatedReorderedAndDeletedIndependently() {
        val initial = listOf(AmbientExhibition("dusk", "Dusk", listOf("local:missing")), AmbientExhibition("dawn", "Dawn"))
        val installed = listOf(WallpaperChoice.Coast)
        val added = editAmbientExhibitions(initial, AmbientExhibitionEdit.Membership("dusk", "coast", true), installed)
        assertEquals(listOf("local:missing", "coast"), added.first().artworkIds)

        val renamed = editAmbientExhibitions(added, AmbientExhibitionEdit.Rename("dusk", " Evening "))
        assertEquals(AmbientExhibition("dusk", "Evening", listOf("local:missing", "coast")), renamed.first())
        assertEquals(renamed, editAmbientExhibitions(renamed, AmbientExhibitionEdit.Rename("dusk", "DAWN")))
        assertEquals(renamed, editAmbientExhibitions(renamed, AmbientExhibitionEdit.Rename("dusk", "Bad\nname")))
        assertEquals(renamed, editAmbientExhibitions(renamed, AmbientExhibitionEdit.Duplicate("dusk", "copy", "dawn")))
        assertEquals(renamed, editAmbientExhibitions(renamed, AmbientExhibitionEdit.Duplicate("missing", "copy", "My Copy")))

        val duplicated = editAmbientExhibitions(renamed, AmbientExhibitionEdit.Duplicate("dusk", "copy", "My Copy"))
        assertEquals(AmbientExhibition("copy", "My Copy", listOf("local:missing", "coast")), duplicated.last())
        val reordered = editAmbientExhibitions(duplicated, AmbientExhibitionEdit.MoveExhibition("copy", ReorderDirection.Earlier))
        assertEquals(listOf("dusk", "copy", "dawn"), reordered.map { it.id })
        assertEquals(reordered, editAmbientExhibitions(reordered, AmbientExhibitionEdit.MoveExhibition("dusk", ReorderDirection.Earlier)))
        val deleted = editAmbientExhibitions(reordered, AmbientExhibitionEdit.Delete("dusk"))
        assertEquals(listOf(AmbientExhibition("copy", "My Copy", listOf("local:missing", "coast")),
            AmbientExhibition("dawn", "Dawn")), deleted)

        org.junit.Assert.assertNull(ambientExhibitionNameError(" My Copy ", deleted, excludeId = "copy"))
        org.junit.Assert.assertNotNull(ambientExhibitionNameError("MY COPY", deleted))
        org.junit.Assert.assertNotNull(ambientExhibitionNameError("A".repeat(33), deleted))
        org.junit.Assert.assertNotNull(ambientExhibitionNameError("    ", deleted))
    }
}
