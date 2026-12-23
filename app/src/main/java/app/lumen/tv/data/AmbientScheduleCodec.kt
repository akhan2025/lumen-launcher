package app.lumen.tv.data

import android.util.JsonReader
import android.util.JsonToken
import app.lumen.tv.domain.*
import java.io.IOException
import java.io.StringReader
import org.json.JSONArray
import org.json.JSONObject

private const val ScheduleMaxBytes = 16 * 1024
private const val ScheduleDocumentVersion = 1

internal data class AmbientScheduleDocument(
    val schedule: AmbientSchedule = AmbientSchedule(),
    val status: AmbientScheduleStorageStatus = AmbientScheduleStorageStatus.Ready,
)

/** Read only the exact bounded primitive schema. No recursive unknown fields
 * or permissive numeric/string coercion. Future versions are kept untouched. */
internal fun decodeAmbientSchedule(value: String?): AmbientScheduleDocument {
    if (value == null) return AmbientScheduleDocument()
    if (value.length > ScheduleMaxBytes || value.toByteArray(Charsets.UTF_8).size > ScheduleMaxBytes)
        return AmbientScheduleDocument(status = AmbientScheduleStorageStatus.Oversized)
    return try {
        JsonReader(StringReader(value)).use { reader ->
            reader.isLenient = false
            reader.beginObject()
            var version: Int? = null
            var enabled: Boolean? = null
            var rules: List<AmbientScheduleRule>? = null
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "version" -> {
                        check(version == null)
                        version = reader.readInt()
                        if (version != ScheduleDocumentVersion)
                            return AmbientScheduleDocument(status = AmbientScheduleStorageStatus.UnsupportedVersion)
                    }
                    "enabled" -> {
                        check(enabled == null && reader.peek() == JsonToken.BOOLEAN)
                        enabled = reader.nextBoolean()
                    }
                    "rules" -> {
                        check(rules == null)
                        rules = reader.readScheduleRules()
                    }
                    else -> error("Unknown schedule document field")
                }
            }
            reader.endObject()
            check(version == ScheduleDocumentVersion && enabled != null && rules != null &&
                reader.peek() == JsonToken.END_DOCUMENT)
            val result = AmbientSchedule(requireNotNull(enabled), requireNotNull(rules))
            // Invalid/duplicate records should not silently alter priority on save.
            check(normalizeAmbientSchedule(result) == result)
            AmbientScheduleDocument(result)
        }
    } catch (_: TooManyScheduleRules) {
        AmbientScheduleDocument(status = AmbientScheduleStorageStatus.Oversized)
    } catch (_: IOException) {
        AmbientScheduleDocument(status = AmbientScheduleStorageStatus.Malformed)
    } catch (_: IllegalArgumentException) {
        AmbientScheduleDocument(status = AmbientScheduleStorageStatus.Malformed)
    } catch (_: IllegalStateException) {
        AmbientScheduleDocument(status = AmbientScheduleStorageStatus.Malformed)
    }
}

private class TooManyScheduleRules : IOException()

private fun JsonReader.readInt(): Int {
    check(peek() == JsonToken.NUMBER)
    return requireNotNull(nextString().toIntOrNull())
}

private fun JsonReader.readText(): String {
    check(peek() == JsonToken.STRING)
    return nextString()
}

private fun JsonReader.readScheduleRules(): List<AmbientScheduleRule> {
    val rules = mutableListOf<AmbientScheduleRule>()
    beginArray()
    while (hasNext()) {
        if (rules.size >= MaxAmbientScheduleRules) throw TooManyScheduleRules()
        beginObject()
        var id: String? = null
        var days: Int? = null
        var start: Int? = null
        var end: Int? = null
        var category: String? = null
        var exhibition: String? = null
        while (hasNext()) {
            when (nextName()) {
                "id" -> { check(id == null); id = readText() }
                "days" -> { check(days == null); days = readInt() }
                "startMinute" -> { check(start == null); start = readInt() }
                "endMinute" -> { check(end == null); end = readInt() }
                "category" -> { check(category == null && exhibition == null); category = readText() }
                "exhibition" -> { check(category == null && exhibition == null); exhibition = readText() }
                else -> error("Unknown schedule record field")
            }
        }
        endObject()
        val target = if (category != null) AmbientScheduleTarget.Category(
            requireNotNull(AmbientCategory.values().firstOrNull { it.id == category }))
            else AmbientScheduleTarget.Exhibition(requireNotNull(exhibition))
        rules += AmbientScheduleRule(requireNotNull(id), requireNotNull(days), requireNotNull(start), requireNotNull(end), target)
    }
    endArray()
    return rules
}

internal fun encodeAmbientSchedule(schedule: AmbientSchedule): String {
    val normalized = normalizeAmbientSchedule(schedule)
    check(normalized == schedule)
    return JSONObject().put("version", ScheduleDocumentVersion).put("enabled", normalized.enabled)
        .put("rules", JSONArray(normalized.rules.map { rule ->
            JSONObject().put("id", rule.id).put("days", rule.days)
                .put("startMinute", rule.startMinute).put("endMinute", rule.endMinute).also { item ->
                    when (val target = rule.target) {
                        is AmbientScheduleTarget.Category -> item.put("category", target.category.id)
                        is AmbientScheduleTarget.Exhibition -> item.put("exhibition", target.id)
                    }
                }
        })).toString().also { check(it.toByteArray(Charsets.UTF_8).size <= ScheduleMaxBytes) }
}
