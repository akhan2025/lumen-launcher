package app.lumen.tv.domain

import org.junit.Assert.*
import org.junit.Test

class AmbientIdleTest {
    private val home = AmbientIdleEligibility(
        loaded = true, resumed = true, windowFocused = true, homeVisible = true,
        focusSettled = true, launchPending = false,
    )

    @Test fun disabledAndUnknownPreferencesNeverArm() {
        var time = 10L
        val epoch = AmbientIdleEpoch { time }
        epoch.configure(AmbientIdleDelay.Off, home)
        time += 9_000_000L
        assertNull(epoch.remainingMillis())
        assertFalse(epoch.claimAttempt())
        assertEquals(AmbientIdleDelay.Off, AmbientIdleDelay.fromId(null))
        assertEquals(AmbientIdleDelay.Off, AmbientIdleDelay.fromId("unrecognized"))
        assertEquals(AmbientIdleDelay.Off, AmbientPreferences().idle)
    }

    @Test fun exactBoundaryAndSingleAttemptUntilActivity() {
        var time = 1_000L
        val epoch = AmbientIdleEpoch { time }
        epoch.configure(AmbientIdleDelay.OneMinute, home)
        assertEquals(60_000L, epoch.remainingMillis())
        time += 59_999L
        assertEquals(1L, epoch.remainingMillis())
        assertFalse(epoch.claimAttempt())
        time++
        assertTrue(epoch.claimAttempt())
        time += 1_000_000L // empty catalog must not retry even indefinitely later
        assertNull(epoch.remainingMillis())
        assertFalse(epoch.claimAttempt())
        epoch.reset()
        assertEquals(60_000L, epoch.remainingMillis())
        time += 60_000L
        assertTrue(epoch.claimAttempt())
    }

    @Test fun inputAndEveryForegroundExclusionRestartAtFreshBoundary() {
        var time = 0L
        val epoch = AmbientIdleEpoch { time }
        val blocked = listOf(
            home.copy(loaded = false), home.copy(resumed = false), home.copy(windowFocused = false),
            home.copy(homeVisible = false), home.copy(focusSettled = false), home.copy(launchPending = true),
        )
        epoch.configure(AmbientIdleDelay.OneMinute, home)
        blocked.forEach { exclusion ->
            time += 59_999L
            epoch.configure(AmbientIdleDelay.OneMinute, exclusion)
            time += 600_000L
            assertNull(epoch.remainingMillis())
            assertFalse(epoch.claimAttempt())
            epoch.configure(AmbientIdleDelay.OneMinute, home)
            assertEquals(60_000L, epoch.remainingMillis())
        }
        time += 59_999L
        epoch.reset()
        time++
        assertFalse(epoch.claimAttempt())
        time += 59_999L
        assertTrue(epoch.claimAttempt())
    }

    @Test fun changingDelayAndHomeResetNeverCarryPriorInactivity() {
        var time = 100L
        val epoch = AmbientIdleEpoch { time }
        epoch.configure(AmbientIdleDelay.OneMinute, home)
        time += 50_000L
        epoch.configure(AmbientIdleDelay.FiveMinutes, home)
        assertEquals(300_000L, epoch.remainingMillis())
        time += 200_000L
        epoch.reset() // new Home intent
        assertEquals(300_000L, epoch.remainingMillis())
        time -= 1L // conservative if test clock is mistakenly rewound
        assertEquals(300_000L, epoch.remainingMillis())
        epoch.configure(AmbientIdleDelay.Off, home)
        assertNull(epoch.remainingMillis())
    }

    @Test fun preferenceEditIsIndependentOfWallpaperAndOtherAmbientChoices() {
        val original = LaunchPreferences(emptyList(), emptySet(),
            wallpaper = WallpaperChoice.Alpine,
            ambient = AmbientPreferences(AmbientCategory.Cities, AmbientOrder.Shuffle))
        val edited = original.withAmbientEdit(AmbientPreferenceEdit.Idle(AmbientIdleDelay.TenMinutes))
        assertEquals(AmbientIdleDelay.TenMinutes, edited.ambient.idle)
        assertEquals(original, edited.withAmbientEdit(AmbientPreferenceEdit.Idle(AmbientIdleDelay.Off)))
    }

    @Test fun dismissalConsumesRepeatsAndWaitsForTheMatchingRelease() {
        val keys = IdleDismissKey()
        assertFalse(keys.up(23))
        keys.down(23)
        keys.down(23) // held center autorepeat
        keys.down(22) // other direction cannot finish the gesture
        assertFalse(keys.up(22))
        assertTrue(keys.up(23))
        keys.clear()
        assertFalse(keys.up(23))
        keys.down(4)
        keys.down(22)
        assertFalse(keys.up(4)) // no held second gesture leaks to Home
        assertTrue(keys.up(22))
    }

    @Test fun idlePreflightHasFixedBoundEvenWhenHeadersAdvertiseManyUnreadablePhotos() {
        val installed = WallpaperChoice.values().filterNot { it == WallpaperChoice.Gradient }
        assertTrue(installed.size > MaxIdleArtworkProbes)
        val probe = IdleArtworkProbe(installed, AmbientOrder.Ordered)
        val attempted = mutableListOf<AmbientEntry>()
        repeat(MaxIdleArtworkProbes) {
            val choice = requireNotNull(probe.next())
            attempted.add(choice)
            probe.unavailable(choice)
        }
        assertEquals(MaxIdleArtworkProbes, attempted.distinct().size)
        assertNull(probe.next())
        assertTrue(probe.remainingPhotos.isNotEmpty()) // manual library not modified
        assertEquals(installed.size - MaxIdleArtworkProbes, probe.remainingPhotos.size)
        assertNull(IdleArtworkProbe(emptyList(), AmbientOrder.Ordered).next())
    }
}
