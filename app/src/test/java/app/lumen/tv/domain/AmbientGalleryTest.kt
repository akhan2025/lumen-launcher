package app.lumen.tv.domain

import app.lumen.tv.domain.WallpaperChoice.*
import org.junit.Assert.*
import org.junit.Test

class AmbientGalleryTest {
    @Test fun emptyAndSinglePhotoRemainManual() {
        val empty = AmbientGallerySession.create(listOf(Gradient, Gradient), Alpine)
        assertEquals(Gradient, empty.current)
        assertTrue(empty.photos.isEmpty())
        assertEquals(empty, empty.step(true).togglePlay())

        val single = AmbientGallerySession.create(listOf(Gradient, Coast, Coast), Alpine)
        assertEquals(listOf(Coast), single.photos)
        assertEquals(Coast, single.current)
        assertFalse(single.togglePlay().playing)
        assertEquals(single, single.step(false))
    }

    @Test fun startsAtRequestedPhotoAndWrapsBothDirections() {
        val gallery = AmbientGallerySession.create(listOf(Gradient, Alpine, Coast, Forest, Coast), Coast)
        assertEquals(Coast, gallery.current)
        assertEquals(listOf(Alpine, Coast, Forest), gallery.photos)
        assertEquals(Alpine, gallery.step(false).current)
        assertEquals(Forest, gallery.step(false).step(false).current)
        assertEquals(Alpine, gallery.step(true).step(true).current)
        assertTrue(gallery.togglePlay().playing)
        assertFalse(gallery.togglePlay().pause().playing)
    }

    @Test fun staleFailureIgnoredAndCorruptCurrentSkippedInTravelDirection() {
        val gallery = AmbientGallerySession.create(listOf(Alpine, Coast, Forest), Alpine).togglePlay()
        assertEquals(gallery, gallery.unavailable(Coast))
        val backward = gallery.step(false)
        val next = backward.unavailable(Forest)
        assertEquals(Coast, next.current)
        assertTrue(next.playing)
        val one = next.unavailable(Coast)
        assertEquals(Alpine, one.current)
        assertFalse(one.playing)
        val exhausted = one.unavailable(Alpine)
        assertEquals(Gradient, exhausted.current)
        assertTrue(exhausted.photos.isEmpty())
        assertFalse(exhausted.playing)
    }

    @Test fun creditIsOnlyBoundedPlainText() {
        assertEquals("Photo by the owner", ambientCredit(" Photo by the owner\n"))
        assertEquals("Claude Monet — Musée", ambientCredit("Claude Monet — Musée"))
        assertNull(ambientCredit("A\nB"))
        assertNull(ambientCredit("A\u202eB"))
        assertNull(ambientCredit("A" + String(Character.toChars(0xE0001)) + "B"))
        assertNull(ambientCredit(""))
        assertNull(ambientCredit("x".repeat(161)))
    }
    @Test fun categoryLibraryIsLocalDeduplicatedAndExcludesGradient() {
        val pack = listOf(Gradient, Alpine, Monet, Fox, Paris, Alpine, Turner, Coast)
        assertEquals(listOf(Alpine, Monet, Fox, Paris, Turner, Coast), ambientPhotos(pack, AmbientCategory.All))
        assertEquals(listOf(Alpine, Coast), ambientPhotos(pack, AmbientCategory.Landscapes))
        assertEquals(listOf(Fox), ambientPhotos(pack, AmbientCategory.Wildlife))
        assertEquals(listOf(Paris), ambientPhotos(pack, AmbientCategory.Cities))
        assertEquals(listOf(Monet, Turner), ambientPhotos(pack, AmbientCategory.FineArt))
        assertTrue(ambientPhotos(listOf(Alpine), AmbientCategory.FineArt).isEmpty())
        WallpaperChoice.values().filterNot { it == Gradient }.forEach { choice ->
            assertEquals(1, AmbientCategory.values().filterNot { it == AmbientCategory.All }
                .count { choice in ambientPhotos(listOf(choice), it) })
        }
    }

    @Test fun shuffleVisitsEachEligiblePhotoBeforeRepeatingAndNoBoundaryRepeat() {
        val random = kotlin.random.Random(77)
        val pack = listOf(Alpine, Coast, Forest, Paris)
        var gallery = AmbientGallerySession.create(pack, Coast, AmbientOrder.Shuffle, random)
        assertEquals(Coast, gallery.current)
        var previous: AmbientEntry? = null
        repeat(4) {
            val cycle = mutableListOf<AmbientEntry>()
            repeat(pack.size) {
                assertNotEquals(previous, gallery.current)
                cycle += gallery.current
                previous = gallery.current
                gallery = gallery.step(true, random)
            }
            assertEquals(pack.toSet(), cycle.toSet())
        }
    }

    @Test fun shuffleBackRevisitsHistoryAndRemovedPhotoNeverReappears() {
        val random = kotlin.random.Random(3)
        val gallery = AmbientGallerySession.create(listOf(Alpine, Coast, Forest), Alpine, AmbientOrder.Shuffle, random)
        val second = gallery.step(true, random)
        assertEquals(Alpine, second.step(false, random).current)
        assertEquals(second.current, second.step(false, random).step(true, random).current)
        val damaged = second.current
        var next = second.unavailable(damaged, random)
        repeat(30) {
            assertNotEquals(damaged, next.current)
            assertFalse(damaged in next.photos)
            next = next.step(true, random)
        }
        next = next.unavailable(next.current, random)
        assertFalse(next.togglePlay().playing)
        next = next.unavailable(next.current, random)
        assertEquals(Gradient, next.current)
        assertTrue(next.photos.isEmpty())
    }

    @Test fun expandedCatalogPreservesHomeIdsAndVisitsAllEntries() {
        val entries = (1..48).map { index ->
            requireNotNull(ambientCatalogEntry("work-$index", "Artwork $index", "Artist",
                AmbientCategory.FineArt.id, "Public domain", 1234, "a".repeat(64), null, null))
        }
        val renamed = entries.first().copy(label = "Updated title")
        val pack = listOf(Alpine, Gradient) + entries + renamed
        assertEquals(49, ambientPhotos(pack, AmbientCategory.All).size)
        assertEquals(entries, ambientPhotos(pack, AmbientCategory.FineArt))
        assertEquals(Gradient, WallpaperChoice.fromId(entries.first().id))
        val random = kotlin.random.Random(91)
        var gallery = AmbientGallerySession.create(pack, renamed, AmbientOrder.Shuffle, random)
        assertEquals(entries.first(), gallery.current)
        val visited = mutableSetOf<String>()
        repeat(49) {
            assertTrue(visited.add(gallery.current.id))
            gallery = gallery.step(true, random)
        }
        assertEquals(49, visited.size)
    }

    @Test fun catalogMetadataRejectsPathsUnknownCategoriesAndInvalidImageMetadata() {
        fun entry(slug: String = "valid-id", title: String = "Title", category: String = "cities",
                  bytes: Int = 1234, hash: String = "b".repeat(64), thumbBytes: Int? = null,
                  thumbHash: String? = null) =
            ambientCatalogEntry(slug, title, null, category, null, bytes, hash, thumbBytes, thumbHash)
        assertEquals("local:valid-id", entry()?.id)
        assertNull(entry(slug = "../escape"))
        assertNull(entry(slug = "local:other"))
        assertNull(entry(title = "Invalid‮ title"))
        assertNull(entry(title = "a".repeat(121)))
        assertNull(entry(category = "all"))
        assertNull(entry(category = "unknown"))
        assertNull(entry(bytes = AmbientJpegMaxBytes))
        assertNull(entry(hash = "not a hash"))
        assertNull(entry(thumbBytes = 1000))
        assertNull(entry(thumbHash = "c".repeat(64)))
        assertNotNull(entry(thumbBytes = 999, thumbHash = "c".repeat(64)))
    }

    @Test fun ambientPreferenceIdsDefaultAndEditsDoNotChangeHomeWallpaper() {
        assertEquals(AmbientPreferences(), AmbientPreferences.fromIds(null, null, null))
        assertEquals(AmbientPreferences(), AmbientPreferences.fromIds("unknown", "unknown", "unknown"))
        val base = LaunchPreferences(emptyList(), emptySet(), wallpaper = Coast,
            wallpaperRotation = WallpaperRotation.Daily, wallpaperSelectionRevision = 19)
        val edited = base.withAmbientEdit(AmbientPreferenceEdit.Category(AmbientCategory.FineArt))
            .withAmbientEdit(AmbientPreferenceEdit.Order(AmbientOrder.Shuffle))
            .withAmbientEdit(AmbientPreferenceEdit.Interval(AmbientInterval.TwoMinutes))
        assertEquals(AmbientPreferences(AmbientCategory.FineArt, AmbientOrder.Shuffle, AmbientInterval.TwoMinutes), edited.ambient)
        assertEquals(base, edited.copy(ambient = base.ambient))
        assertEquals(edited.ambient, AmbientPreferences.fromIds(edited.ambient.category.id,
            edited.ambient.order.id, edited.ambient.interval.id))
    }

    @Test fun exhibitionPresentationPreferencesDefaultAndRemainIndependent() {
        val base = LaunchPreferences(emptyList(), emptySet(), wallpaper = Coast)
        val edited = base.withAmbientEdit(AmbientPreferenceEdit.Framing(AmbientFraming.Fill))
            .withAmbientEdit(AmbientPreferenceEdit.Caption(AmbientCaption.Hidden))
        assertEquals(AmbientPreferences(), AmbientPreferences.fromIds(null, null, null, "unknown", "unknown"))
        assertEquals(AmbientFraming.Fill, edited.ambient.framing)
        assertEquals(AmbientCaption.Hidden, edited.ambient.caption)
        assertEquals(base, edited.copy(ambient = base.ambient))
        assertEquals(edited.ambient, AmbientPreferences.fromIds("all", "ordered", "1m", "fill", "hidden"))
        assertEquals(edited.ambient, edited.withAmbientEdit(AmbientPreferenceEdit.Category(AmbientCategory.Cities))
            .withAmbientEdit(AmbientPreferenceEdit.Category(AmbientCategory.All)).ambient)
    }

}
