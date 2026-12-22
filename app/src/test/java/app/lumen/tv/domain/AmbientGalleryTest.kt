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
}
