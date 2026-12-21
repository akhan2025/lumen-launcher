package app.lumen.tv.service

/** Pure allowlist and debounce for the opt-in Home redirect. No event contents are retained. */
internal class HomeRedirectPolicy(private val cooldownMs: Long = 750) {
    private var lastRedirectMs: Long? = null

    fun shouldRedirect(
        windowStateChanged: Boolean,
        packageName: CharSequence?,
        className: CharSequence?,
        nowMs: Long,
    ): Boolean {
        if (!windowStateChanged || packageName?.toString() != STOCK_PACKAGE ||
            className?.toString() != STOCK_HOME_ACTIVITY
        ) return false
        val previous = lastRedirectMs
        if (previous != null && nowMs - previous < cooldownMs) return false
        lastRedirectMs = nowMs
        return true
    }

    private companion object {
        const val STOCK_PACKAGE = "com.google.android.apps.tv.launcherx"
        const val STOCK_HOME_ACTIVITY = "com.google.android.apps.tv.launcherx.home.HomeActivity"
    }
}
