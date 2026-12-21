package app.lumen.tv.service

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import app.lumen.tv.MainActivity

/**
 * Optional, owner-authorized fallback for devices that will not honor Lumen as HOME.
 * Android sends only stock-launcher window-state events; never inspect window contents,
 * keys, text, gestures, or other apps. The user can disable this in Accessibility settings.
 */
class HomeRedirectService : AccessibilityService() {
    private val policy = HomeRedirectPolicy()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !policy.shouldRedirect(
                windowStateChanged = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                packageName = event.packageName,
                className = event.className,
                nowMs = SystemClock.elapsedRealtime(),
            )
        ) return

        try {
            startActivity(Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_HOME)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        } catch (_: ActivityNotFoundException) {
            // Fail open: Google TV Home stays visible if Lumen cannot start.
        } catch (_: SecurityException) {
            // Respect OS restrictions, with no retry loop or log of event information.
        }
    }

    override fun onInterrupt() = Unit
}
