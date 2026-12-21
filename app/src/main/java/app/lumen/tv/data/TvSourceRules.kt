package app.lumen.tv.data

import app.lumen.tv.domain.HdmiInput
import app.lumen.tv.domain.WatchNextItem
import java.net.URISyntaxException

fun progressFraction(positionMs: Long, durationMs: Long): Float? {
    if (durationMs <= 0) return null
    return (positionMs.coerceIn(0, durationMs).toDouble() / durationMs).toFloat()
}

internal data class WatchNextRow(
    val id: Long?,
    val packageName: String?,
    val title: String?,
    val subtitle: String?,
    val posterUri: String?,
    val durationMs: Long?,
    val positionMs: Long?,
    val intentUri: String?,
    val lastEngagementMs: Long?,
    val isBrowsableContinue: Boolean,
    val thumbnailUri: String? = null,
)

internal fun watchNextItems(rows: List<WatchNextRow>): List<WatchNextItem> =
    rows.mapNotNull { row ->
        if (!row.isBrowsableContinue) return@mapNotNull null
        val id = row.id?.takeIf { it > 0 } ?: return@mapNotNull null
        val packageName = row.packageName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val title = row.title?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val intentUri = row.intentUri?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        WatchNextItem(
            id = id,
            packageName = packageName,
            title = title,
            subtitle = row.subtitle?.takeIf { it.isNotBlank() },
            posterUri = row.posterUri?.takeIf { it.isNotBlank() },
            durationMs = row.durationMs ?: 0,
            positionMs = row.positionMs ?: 0,
            intentUri = intentUri,
            lastEngagementMs = row.lastEngagementMs ?: 0,
            thumbnailUri = row.thumbnailUri?.takeIf { it.isNotBlank() },
        )
    }.sortedWith(compareByDescending<WatchNextItem> { it.lastEngagementMs }.thenBy { it.id })

internal data class TvInputCandidate(
    val id: String,
    val label: String,
    val parentId: String?,
    val isHdmi: Boolean,
    val isPassthrough: Boolean,
)

internal fun hdmiInputs(inputs: List<TvInputCandidate>): List<HdmiInput> {
    val candidates = inputs.filter { it.isHdmi && it.isPassthrough && it.id.isNotBlank() }
        .distinctBy { it.id }
    val ids = candidates.mapTo(mutableSetOf()) { it.id }
    return candidates.filterNot { it.parentId in ids && it.parentId != it.id }
        .map { HdmiInput(it.id, it.label) }
}

internal fun publishedActivityFlags(flags: Int, safeActivityFlags: Int): Int =
    flags and safeActivityFlags

internal fun matchesPublisher(
    expectedPackage: String,
    declaredPackage: String?,
    componentPackage: String?,
): Boolean = expectedPackage.isNotBlank() &&
    (declaredPackage == null || declaredPackage == expectedPackage) &&
    (componentPackage == null || componentPackage == expectedPackage)

internal fun launchInPackage(
    expectedPackage: String,
    resolvePackage: () -> String?,
    start: () -> Unit,
): Boolean = try {
    if (expectedPackage.isBlank() || resolvePackage() != expectedPackage) {
        false
    } else {
        start()
        true
    }
} catch (_: SecurityException) {
    false
} catch (_: URISyntaxException) {
    false
} catch (_: IllegalArgumentException) {
    false
}
