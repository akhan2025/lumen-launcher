package app.lumen.tv.data

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class UsageResult(val granted: Boolean, val foregroundMillis: Map<String, Long>)

class UsageSource(context: Context) {
    private val context = context.applicationContext

    suspend fun load(): UsageResult = withContext(Dispatchers.IO) {
        try {
            if (hasUsageAccess()) {
                UsageResult(granted = true, foregroundMillis = readForegroundMillis())
            } else {
                UsageResult(granted = false, foregroundMillis = emptyMap())
            }
        } catch (_: SecurityException) {
            // Usage Access can change between the AppOps check and the query.
            UsageResult(granted = false, foregroundMillis = emptyMap())
        }
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        return when (appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )) {
            AppOpsManager.MODE_ALLOWED -> true
            AppOpsManager.MODE_DEFAULT -> context.checkSelfPermission(
                Manifest.permission.PACKAGE_USAGE_STATS,
            ) == PackageManager.PERMISSION_GRANTED
            else -> false
        }
    }

    private fun readForegroundMillis(): Map<String, Long> {
        val user = context.getSystemService(UserManager::class.java) ?: return emptyMap()
        if (!user.isUserUnlocked) return emptyMap()

        val usage = context.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        val now = System.currentTimeMillis()
        // Android aggregates whole buckets that intersect the requested window.
        return usage.queryAndAggregateUsageStats(now - TimeUnit.DAYS.toMillis(30), now)
            .orEmpty()
            .mapValues { (_, stats) -> stats.totalTimeInForeground }
    }
}
