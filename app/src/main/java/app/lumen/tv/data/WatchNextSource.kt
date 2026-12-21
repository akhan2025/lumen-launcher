package app.lumen.tv.data

import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.media.tv.TvContract.WatchNextPrograms as Columns
import android.provider.BaseColumns
import androidx.tvprovider.media.tv.TvContractCompat.WatchNextPrograms
import app.lumen.tv.domain.WatchNextItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

class WatchNextSource(context: Context) {
    private val resolver = context.applicationContext.contentResolver

    val changes: Flow<Unit> = callbackFlow<Unit> {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        try {
            resolver.registerContentObserver(WatchNextPrograms.CONTENT_URI, true, observer)
        } catch (_: SecurityException) {
            close()
            return@callbackFlow
        } catch (_: IllegalArgumentException) {
            close()
            return@callbackFlow
        }
        // Reconcile changes that may have happened before the observer was registered.
        trySend(Unit)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.conflate()

    suspend fun load(): List<WatchNextItem> = withContext(Dispatchers.IO) {
        try {
            // Android restricts custom selection on this cross-package query.
            resolver.query(WatchNextPrograms.CONTENT_URI, null, null, null, null)?.use { cursor ->
                val rows = mutableListOf<WatchNextRow>()
                while (cursor.moveToNext()) {
                    cursor.readRow()?.let(rows::add)
                }
                watchNextItems(rows)
            }.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun Cursor.readRow(): WatchNextRow? {
        val isBrowsableContinue = text(Columns.COLUMN_BROWSABLE) == "1" &&
            text(Columns.COLUMN_WATCH_NEXT_TYPE)?.toIntOrNull() == Columns.WATCH_NEXT_TYPE_CONTINUE
        if (!isBrowsableContinue) return null

        val intentUri = text(Columns.COLUMN_INTENT_URI) ?: return null
        if (parsePublishedIntent(intentUri) == null) return null

        return WatchNextRow(
            id = text(BaseColumns._ID)?.toLongOrNull(),
            packageName = text(Columns.COLUMN_PACKAGE_NAME),
            title = text(Columns.COLUMN_TITLE),
            subtitle = subtitle(),
            posterUri = text(Columns.COLUMN_POSTER_ART_URI),
            durationMs = text(Columns.COLUMN_DURATION_MILLIS)?.toLongOrNull(),
            positionMs = text(Columns.COLUMN_LAST_PLAYBACK_POSITION_MILLIS)?.toLongOrNull(),
            intentUri = intentUri,
            lastEngagementMs = text(Columns.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS)?.toLongOrNull(),
            isBrowsableContinue = isBrowsableContinue,
            // Some provider versions include this optional column. Cursor.text
            // checks the actual projection and returns null if not published.
            thumbnailUri = text("thumbnail_uri"),
        )
    }

    private fun Cursor.subtitle(): String? {
        val season = text(Columns.COLUMN_SEASON_DISPLAY_NUMBER)?.let { "S$it" }
        val episode = text(Columns.COLUMN_EPISODE_DISPLAY_NUMBER)?.let { "E$it" }
        val episodeTitle = text(Columns.COLUMN_EPISODE_TITLE)
        val episodeNumber = listOfNotNull(season, episode).joinToString(" ").takeIf { it.isNotEmpty() }
        return listOfNotNull(episodeNumber, episodeTitle).joinToString(" · ").takeIf { it.isNotEmpty() }
    }

    private fun Cursor.text(column: String): String? {
        val index = getColumnIndex(column)
        if (index == -1 || getType(index) == Cursor.FIELD_TYPE_BLOB) return null
        return getString(index)?.takeIf { it.isNotBlank() }
    }
}
