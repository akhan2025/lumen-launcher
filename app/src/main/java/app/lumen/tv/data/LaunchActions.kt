package app.lumen.tv.data

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.tv.TvContract
import android.os.FileUriExposedException
import android.provider.Settings
import app.lumen.tv.domain.DeviceControl
import app.lumen.tv.domain.AppTile
import app.lumen.tv.domain.HdmiInput
import app.lumen.tv.domain.WatchNextItem
import java.net.URISyntaxException

private const val SAFE_PROGRAM_ACTIVITY_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP

class LaunchActions(private val activity: Activity) {
    fun launchApp(tile: AppTile): Boolean = tryLaunch {
        val component = ComponentName.unflattenFromString(tile.component) ?: return@tryLaunch false
        if (component.packageName != tile.id) return@tryLaunch false
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
            .setComponent(component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        launchScoped(intent, tile.id)
    }

    fun launchProgram(item: WatchNextItem): Boolean = tryLaunch {
        val intent = parsePublishedIntent(item.intentUri) ?: return@tryLaunch false
        if (!matchesPublisher(item.packageName, intent.`package`, intent.component?.packageName)) {
            return@tryLaunch false
        }

        intent.selector = null
        intent.flags = publishedActivityFlags(intent.flags, SAFE_PROGRAM_ACTIVITY_FLAGS)
        intent.setPackage(item.packageName)
        // A package can handle this intent even when it is hidden from package-manager queries.
        activity.startActivity(intent)
        true
    }

    fun launchHdmi(input: HdmiInput): Boolean = tryLaunch {
        if (input.id.isBlank()) return@tryLaunch false
        val intent = Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(input.id))
        if (resolveActivity(intent) == null) return@tryLaunch false
        activity.startActivity(intent)
        true
    }

    /** Never dispatch an implicit settings action to an arbitrary third-party app.
     * Some TV firmware does not provide individual settings pages; fail safely
     * and leave the explicitly labeled System settings shortcut available. */
    @Suppress("DEPRECATION") // API 31 still uses integer resolver flags.
    fun openDeviceSettings(control: DeviceControl): Boolean = tryLaunch {
        val action = when (control) {
            DeviceControl.System -> Settings.ACTION_SETTINGS
            DeviceControl.Network -> Settings.ACTION_WIFI_SETTINGS
            DeviceControl.Bluetooth -> Settings.ACTION_BLUETOOTH_SETTINGS
            DeviceControl.Display -> Settings.ACTION_DISPLAY_SETTINGS
            DeviceControl.Sound -> Settings.ACTION_SOUND_SETTINGS
            DeviceControl.Storage -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            DeviceControl.Screensaver -> Settings.ACTION_DREAM_SETTINGS
        }
        val intent = Intent(action)
        val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
        val candidates = activity.packageManager.queryIntentActivities(intent, flags)
            .mapNotNull { it.activityInfo }
            .filter { it.exported && it.enabled && it.applicationInfo.enabled }
            .map { ComponentName(it.packageName, it.name) }
            .distinct()
        val preferred = activity.packageManager.resolveActivity(intent, flags)?.activityInfo
            ?.let { ComponentName(it.packageName, it.name) }
        val target = candidates.singleOrNull() ?: preferred?.takeIf { it in candidates }
            ?: return@tryLaunch false
        activity.startActivity(intent.setComponent(target))
        true
    }

    private fun launchScoped(intent: Intent, expectedPackage: String): Boolean =
        launchInPackage(
            expectedPackage,
            resolvePackage = {
                resolveActivity(intent)?.let { component ->
                    intent.component = component
                    component.packageName
                }
            },
            start = { activity.startActivity(intent) },
        )

    @Suppress("DEPRECATION") // API 31 still uses the int flags overload.
    private fun resolveActivity(intent: Intent): ComponentName? {
        val info = activity.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo ?: return null
        if (!info.exported || !info.enabled || !info.applicationInfo.enabled) return null
        return ComponentName(info.packageName, info.name)
    }

    private inline fun tryLaunch(block: () -> Boolean): Boolean = try {
        block()
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: FileUriExposedException) {
        false
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}

internal fun parsePublishedIntent(uri: String): Intent? {
    if (uri.isBlank()) return null
    return try {
        Intent.parseUri(uri, Intent.URI_INTENT_SCHEME or Intent.URI_ANDROID_APP_SCHEME)
            .takeIf { it.data?.scheme != null || it.component != null || it.`package` != null }
    } catch (_: URISyntaxException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
