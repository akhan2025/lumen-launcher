package app.lumen.tv.data

import android.util.JsonReader
import android.util.JsonToken
import app.lumen.tv.domain.AmbientExhibition
import app.lumen.tv.domain.AmbientExhibitionStorageStatus
import app.lumen.tv.domain.MaxAmbientExhibitions
import app.lumen.tv.domain.MaxAmbientExhibitionMembers
import app.lumen.tv.domain.normalizeAmbientExhibitions
import java.io.IOException
import java.io.StringReader
import org.json.JSONArray
import org.json.JSONObject

private const val MaxDocumentBytes = 256 * 1024
private const val DocumentVersion = 1

internal data class AmbientExhibitionDocument(
    val exhibitions: List<AmbientExhibition> = emptyList(),
    val status: AmbientExhibitionStorageStatus = AmbientExhibitionStorageStatus.Ready,
)

/** Preference data is private but still untrusted. Stream the exact schema:
 * root object → exhibition array → record object → member array. We never
 * recurse into or skip unknown nested values; unexpected fields fail closed.
 * A stored version we do not understand must not be overwritten on downgrade.
 */
internal fun decodeAmbientExhibitionDocument(value: String?): AmbientExhibitionDocument {
    if (value == null) return AmbientExhibitionDocument()
    if (value.length > MaxDocumentBytes || value.toByteArray(Charsets.UTF_8).size > MaxDocumentBytes)
        return AmbientExhibitionDocument(status = AmbientExhibitionStorageStatus.Oversized)
    return try {
        JsonReader(StringReader(value)).use { reader ->
            reader.isLenient = false
            reader.beginObject()
            var version: Int? = null
            var exhibitions: List<AmbientExhibition>? = null
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "version" -> {
                        check(version == null && reader.peek() == JsonToken.NUMBER)
                        version = reader.nextString().toIntOrNull() ?: error("Non-integer document version")
                        if (version != DocumentVersion)
                            return AmbientExhibitionDocument(status = AmbientExhibitionStorageStatus.UnsupportedVersion)
                    }
                    "exhibitions" -> {
                        check(exhibitions == null)
                        exhibitions = reader.readExhibitions()
                    }
                    else -> error("Unknown document field")
                }
            }
            reader.endObject()
            check(version == DocumentVersion && exhibitions != null && reader.peek() == JsonToken.END_DOCUMENT)
            AmbientExhibitionDocument(normalizeAmbientExhibitions(requireNotNull(exhibitions)))
        }
    } catch (_: OversizedExhibitionDocument) {
        AmbientExhibitionDocument(status = AmbientExhibitionStorageStatus.Oversized)
    } catch (_: IOException) {
        AmbientExhibitionDocument(status = AmbientExhibitionStorageStatus.Malformed)
    } catch (_: IllegalArgumentException) {
        AmbientExhibitionDocument(status = AmbientExhibitionStorageStatus.Malformed)
    } catch (_: IllegalStateException) {
        AmbientExhibitionDocument(status = AmbientExhibitionStorageStatus.Malformed)
    }
}

internal fun decodeAmbientExhibitions(value: String?): List<AmbientExhibition> =
    decodeAmbientExhibitionDocument(value).exhibitions

private class OversizedExhibitionDocument : IOException()

private fun JsonReader.readStringField(): String {
    check(peek() == JsonToken.STRING)
    return nextString()
}

private fun JsonReader.readMembers(): List<String> {
    val ids = mutableListOf<String>()
    beginArray()
    while (hasNext()) {
        if (ids.size >= MaxAmbientExhibitionMembers) throw OversizedExhibitionDocument()
        ids += readStringField()
    }
    endArray()
    return ids
}

private fun JsonReader.readExhibitions(): List<AmbientExhibition> {
    val result = mutableListOf<AmbientExhibition>()
    beginArray()
    while (hasNext()) {
        if (result.size >= MaxAmbientExhibitions) throw OversizedExhibitionDocument()
        beginObject()
        var id: String? = null
        var name: String? = null
        var artworkIds: List<String>? = null
        while (hasNext()) {
            when (nextName()) {
                "id" -> { check(id == null); id = readStringField() }
                "name" -> { check(name == null); name = readStringField() }
                "artworkIds" -> { check(artworkIds == null); artworkIds = readMembers() }
                else -> error("Unknown record field")
            }
        }
        endObject()
        result += AmbientExhibition(requireNotNull(id), requireNotNull(name), requireNotNull(artworkIds))
    }
    endArray()
    return result
}

internal fun encodeAmbientExhibitions(exhibitions: List<AmbientExhibition>): String =
    JSONObject().put("version", DocumentVersion).put("exhibitions",
        JSONArray(normalizeAmbientExhibitions(exhibitions).map { exhibition ->
            JSONObject().put("id", exhibition.id).put("name", exhibition.name)
                .put("artworkIds", JSONArray(exhibition.artworkIds))
        })).toString().also { check(it.toByteArray(Charsets.UTF_8).size <= MaxDocumentBytes) }
