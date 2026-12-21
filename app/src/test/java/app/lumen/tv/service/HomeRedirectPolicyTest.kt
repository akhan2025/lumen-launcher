package app.lumen.tv.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRedirectPolicyTest {
    private val stock = "com.google.android.apps.tv.launcherx"
    private val stockHome = "$stock.home.HomeActivity"

    @Test fun onlyExactStockHomeWindowEventQualifies() {
        val policy = HomeRedirectPolicy()
        assertFalse(policy.shouldRedirect(false, stock, stockHome, 100))
        assertFalse(policy.shouldRedirect(true, "other.app", stockHome, 100))
        assertFalse(policy.shouldRedirect(true, stock, "$stock.SettingsActivity", 100))
        assertFalse(policy.shouldRedirect(true, stock, "$stockHome\$Nested", 100))
        assertFalse(policy.shouldRedirect(true, stock, ".home.HomeActivity", 100))
        assertFalse(policy.shouldRedirect(true, null, stockHome, 100))
        assertFalse(policy.shouldRedirect(true, stock, null, 100))
        assertTrue(policy.shouldRedirect(true, stock, stockHome, 100))
    }

    @Test fun duplicateEventsThrottleWithoutSlidingTheCooldown() {
        val policy = HomeRedirectPolicy(cooldownMs = 750)
        assertTrue(policy.shouldRedirect(true, stock, stockHome, 0))
        assertFalse(policy.shouldRedirect(true, stock, stockHome, 0))
        assertFalse(policy.shouldRedirect(true, stock, stockHome, 100))
        assertFalse(policy.shouldRedirect(true, stock, stockHome, 749))
        assertTrue(policy.shouldRedirect(true, stock, stockHome, 750))
        assertFalse(policy.shouldRedirect(true, stock, stockHome, 1_499))
        assertTrue(policy.shouldRedirect(true, stock, stockHome, 1_500))
    }

    @Test fun unrelatedEventsDoNotConsumeCooldown() {
        val policy = HomeRedirectPolicy(cooldownMs = 750)
        assertTrue(policy.shouldRedirect(true, stock, stockHome, 10))
        assertFalse(policy.shouldRedirect(true, stock, "$stock.SettingsActivity", 900))
        assertTrue(policy.shouldRedirect(true, stock, stockHome, 900))
    }
}
