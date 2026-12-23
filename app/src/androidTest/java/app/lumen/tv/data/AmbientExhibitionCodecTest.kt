package app.lumen.tv.data

import app.lumen.tv.domain.AmbientExhibition
import app.lumen.tv.domain.AmbientExhibitionStorageStatus
import app.lumen.tv.domain.MaxAmbientExhibitions
import app.lumen.tv.domain.MaxAmbientExhibitionMembers
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

/** Exercises Android's actual org.json implementation with synthetic IDs. */
class AmbientExhibitionCodecTest {
    @Test fun roundTripEscapesTextAndPreservesOrderedOfflineMemberIds() {
        val exhibitions = listOf(
            AmbientExhibition("one", "Art \"Night\"", listOf("local:art", "alpine", "local:unavailable")),
            AmbientExhibition("two", "東京 & Côte", emptyList()),
        )
        val text = encodeAmbientExhibitions(exhibitions)
        val document = JSONObject(text)
        assertEquals(1, document.getInt("version"))
        assertEquals(2, document.getJSONArray("exhibitions").length())
        assertEquals(exhibitions, decodeAmbientExhibitions(text))
    }

    @Test fun absentLegacyKeyDefaultsAndMalformedOrUnknownVersionFailsClosed() {
        assertEquals(emptyList<AmbientExhibition>(), decodeAmbientExhibitions(null))
        val malformed = listOf(
            "not json",
            "null",
            "[]",
            """{"version":2,"exhibitions":[]}""",
            """{"version":"1","exhibitions":[]}""",
            """{"version":1,"version":1,"exhibitions":[]}""",
            """{version:1,"exhibitions":[]}""",
            """{"version":1.0,"exhibitions":[]}""",
            """{"version":1,"exhibitions":"none"}""",
            """{"version":1,"exhibitions":[{"id":"a","name":"Art","artworkIds":[1]}]}""",
            """{"version":1,"exhibitions":[{"id":"a","name":"Art"}]}""",
            """{"version":1,"exhibitions":[]} trailing""",
            """{"version":1,"exhibitions":[],"unexpected":""" + "[".repeat(50) + "]".repeat(50) + "}",
            " ".repeat(256 * 1024 + 1),
        )
        malformed.forEach { text -> assertEquals(emptyList<AmbientExhibition>(), decodeAmbientExhibitions(text)) }
    }

    @Test fun maximumValidCatalogFitsVersionedByteBoundAndRejectsOversizedUtf8() {
        val members = (1..MaxAmbientExhibitionMembers).map { "local:" + "a".repeat(60) + it.toString().padStart(4, '0') }
        val full = (1..MaxAmbientExhibitions).map { AmbientExhibition("group-$it", "展覧会 $it", members) }
        val encoded = encodeAmbientExhibitions(full)
        assertTrue(encoded.toByteArray(Charsets.UTF_8).size <= 256 * 1024)
        assertEquals(full, decodeAmbientExhibitions(encoded))
        assertEquals(AmbientExhibitionStorageStatus.Oversized,
            decodeAmbientExhibitionDocument("é".repeat(131_073)).status)
    }

    @Test fun rejectsOversizedListsBeforeNormalizingAndDeduplicatesValidRecords() {
        val tooManyGroups = JSONArray()
        repeat(MaxAmbientExhibitions + 1) { index ->
            tooManyGroups.put(JSONObject().put("id", "group-$index").put("name", "Gallery $index")
                .put("artworkIds", JSONArray()))
        }
        val groups = JSONObject().put("version", 1).put("exhibitions", tooManyGroups)
        assertTrue(decodeAmbientExhibitions(groups.toString()).isEmpty())

        val tooManyMembers = JSONArray()
        repeat(MaxAmbientExhibitionMembers + 1) { tooManyMembers.put("local:item-$it") }
        val members = JSONObject().put("version", 1).put("exhibitions", JSONArray().put(
            JSONObject().put("id", "one").put("name", "Art").put("artworkIds", tooManyMembers)))
        assertTrue(decodeAmbientExhibitions(members.toString()).isEmpty())

        val valid = """{"version":1,"exhibitions":[{"id":"one","name":"Art","artworkIds":["local:art","gradient","alpine","local:art"]},{"id":"one","name":"Duplicate","artworkIds":[]}]}"""
        assertEquals(listOf(AmbientExhibition("one", "Art", listOf("local:art", "alpine"))),
            decodeAmbientExhibitions(valid))
    }
}
