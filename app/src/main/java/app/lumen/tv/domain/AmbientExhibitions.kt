package app.lumen.tv.domain

import java.util.Locale

/** Ordered local artwork references, not file paths or cached image objects. */
data class AmbientExhibition(
    val id: String,
    val name: String,
    val artworkIds: List<String> = emptyList(),
)

const val MaxAmbientExhibitions = 12
const val MaxAmbientExhibitionName = 32
const val MaxAmbientExhibitionMembers = 128

private val exhibitionIdPattern = Regex("[a-z0-9][a-z0-9-]{0,63}")

private fun safeExhibitionName(name: String): String? = name.trim().takeIf {
    it.isNotBlank() && it.length <= MaxAmbientExhibitionName &&
        name.codePoints().noneMatch { cp ->
            Character.isISOControl(cp) || Character.getType(cp) in setOf(
                Character.FORMAT.toInt(), Character.SURROGATE.toInt(),
                Character.LINE_SEPARATOR.toInt(), Character.PARAGRAPH_SEPARATOR.toInt())
        }
}

private fun validExhibitionArtworkId(id: String): Boolean =
    id != WallpaperChoice.Gradient.id && exhibitionIdPattern.matches(id.removePrefix("local:"))

private fun normalizedArtworkIds(ids: List<String>): List<String> =
    ids.asSequence().filter(::validExhibitionArtworkId).distinct().take(MaxAmbientExhibitionMembers).toList()

/** First valid ID and case-insensitive name wins. Retain well-formed references
 * even when their artwork is temporarily missing, without interpreting them as paths.
 * Apply after the persistence adapter has bounded and parsed its input. */
fun normalizeAmbientExhibitions(exhibitions: List<AmbientExhibition>): List<AmbientExhibition> {
    val ids = HashSet<String>()
    val names = HashSet<String>()
    return exhibitions.asSequence().mapNotNull { exhibition ->
        val name = safeExhibitionName(exhibition.name)
        if (!exhibitionIdPattern.matches(exhibition.id) || name == null ||
            exhibition.id in ids || name.lowercase(Locale.ROOT) in names) null
        else {
            ids += exhibition.id
            names += name.lowercase(Locale.ROOT)
            exhibition.copy(name = name, artworkIds = normalizedArtworkIds(exhibition.artworkIds))
        }
    }.take(MaxAmbientExhibitions).toList()
}

/** Apply edits to the latest stored collection, never by changing a displayed snapshot. */
sealed interface AmbientExhibitionEdit {
    data class Create(val id: String, val name: String) : AmbientExhibitionEdit
    data class Rename(val id: String, val name: String) : AmbientExhibitionEdit
    data class Duplicate(val sourceId: String, val id: String, val name: String) : AmbientExhibitionEdit
    data class Delete(val id: String) : AmbientExhibitionEdit
    data class MoveExhibition(val id: String, val direction: ReorderDirection) : AmbientExhibitionEdit
    data class Membership(val id: String, val artworkId: String, val included: Boolean) : AmbientExhibitionEdit
    data class MoveMember(val id: String, val artworkId: String, val direction: ReorderDirection) : AmbientExhibitionEdit
}

fun ambientExhibitionNameError(
    name: String,
    exhibitions: List<AmbientExhibition>,
    excludeId: String? = null,
): String? {
    val trimmed = name.trim()
    return when {
        trimmed.isBlank() -> "Enter an exhibition name."
        trimmed.length > MaxAmbientExhibitionName -> "Use up to $MaxAmbientExhibitionName characters."
        safeExhibitionName(name) == null -> "Use plain text without control characters."
        exhibitions.any { it.id != excludeId && it.name.trim().lowercase(Locale.ROOT) == trimmed.lowercase(Locale.ROOT) } ->
            "That name is already in use."
        else -> null
    }
}

/** Missing artwork is not deleted from membership: it reappears when installed again. */
fun <T : AmbientEntry> resolveAmbientExhibition(
    exhibition: AmbientExhibition,
    installed: List<T>,
): List<T> {
    val available = ambientPhotos(installed, AmbientCategory.All).associateBy { it.id }
    return normalizedArtworkIds(exhibition.artworkIds).mapNotNull(available::get)
}

fun editAmbientExhibitions(
    current: List<AmbientExhibition>,
    edit: AmbientExhibitionEdit,
    installed: List<AmbientEntry> = emptyList(),
): List<AmbientExhibition> {
    val normalized = normalizeAmbientExhibitions(current)
    val visible = ambientPhotos(installed, AmbientCategory.All).mapTo(HashSet()) { it.id }
    fun canCreate(id: String, name: String): Boolean =
        normalized.size < MaxAmbientExhibitions && exhibitionIdPattern.matches(id) &&
            normalized.none { it.id == id } && ambientExhibitionNameError(name, normalized) == null
    return when (edit) {
        is AmbientExhibitionEdit.Create -> if (canCreate(edit.id, edit.name))
            normalized + AmbientExhibition(edit.id, edit.name.trim()) else normalized
        is AmbientExhibitionEdit.Rename -> if (ambientExhibitionNameError(edit.name, normalized, edit.id) != null) normalized
            else normalized.map { if (it.id == edit.id) it.copy(name = edit.name.trim()) else it }
        is AmbientExhibitionEdit.Duplicate -> {
            val source = normalized.firstOrNull { it.id == edit.sourceId }
            if (source == null || !canCreate(edit.id, edit.name)) normalized
            else normalized + source.copy(id = edit.id, name = edit.name.trim())
        }
        is AmbientExhibitionEdit.Delete -> normalized.filterNot { it.id == edit.id }
        is AmbientExhibitionEdit.MoveExhibition -> {
            val ids = normalized.map { it.id }
            val moved = reorderVisible(ids, edit.id, edit.direction, ids.toSet())
            val byId = normalized.associateBy { it.id }
            moved.mapNotNull(byId::get)
        }
        is AmbientExhibitionEdit.Membership -> normalized.map { exhibition ->
            if (exhibition.id != edit.id) exhibition
            else {
                val ids = exhibition.artworkIds
                val next = if (!edit.included) ids.filterNot { it == edit.artworkId }
                    else if (edit.artworkId in visible && edit.artworkId !in ids && ids.size < MaxAmbientExhibitionMembers)
                        ids + edit.artworkId
                    else ids
                exhibition.copy(artworkIds = next)
            }
        }
        is AmbientExhibitionEdit.MoveMember -> normalized.map { exhibition ->
            if (exhibition.id != edit.id) exhibition
            else exhibition.copy(artworkIds = reorderVisible(exhibition.artworkIds, edit.artworkId, edit.direction, visible))
        }
    }
}
