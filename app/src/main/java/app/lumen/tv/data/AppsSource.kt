package app.lumen.tv.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import app.lumen.tv.domain.AppTile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AppsSource(context: Context) {
    private val context = context.applicationContext

    @Suppress("DEPRECATION") // API 31 still uses the int flags overload.
    suspend fun load(): List<AppTile> = withContext(Dispatchers.IO) {
        val packages = context.packageManager
        val leanbackIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        packages.queryIntentActivities(leanbackIntent, 0)
            .asSequence()
            .mapNotNull { resolve ->
                val activity = resolve.activityInfo ?: return@mapNotNull null
                if (!activity.exported || !activity.enabled || !activity.applicationInfo.enabled ||
                    activity.packageName == context.packageName
                ) {
                    return@mapNotNull null
                }
                AppTile(
                    id = activity.packageName,
                    label = resolve.loadLabel(packages).toString().ifBlank { activity.packageName },
                    component = ComponentName(activity.packageName, activity.name).flattenToString(),
                )
            }
            .sortedBy { it.component }
            .distinctBy { it.id }
            .toList()
    }
}
