package app.lumen.tv.data

import app.lumen.tv.domain.AppCollection
import org.junit.Assert.assertEquals
import org.junit.Test

/** Uses Android's actual org.json implementation rather than local mock stubs. */
class CollectionCodecTest {
    @Test fun escapesNamesAndAppIdsAndPreservesCollectionAndMemberOrder() {
        val collections = listOf(
            AppCollection("1", "Film \"Night\"", listOf("b", "a\\tag"), showOnHome = true),
            AppCollection("2", "Art & Music", emptyList()),
        )
        assertEquals(collections, decodeCollections(encodeCollections(collections)))
    }

    @Test fun missingLegacyOrCorruptDataFallsBackAndValidEntriesSurvive() {
        assertEquals(emptyList<AppCollection>(), decodeCollections(null))
        assertEquals(emptyList<AppCollection>(), decodeCollections("invalid"))
        assertEquals(listOf(AppCollection("1", "Movies", listOf("a"))),
            decodeCollections("""[{"id":1,"name":"Invalid"},null,{"id":"1","name":"Movies","apps":["a","a",null,8]}]"""))
    }
}
