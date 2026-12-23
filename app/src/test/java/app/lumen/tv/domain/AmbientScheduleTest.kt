package app.lumen.tv.domain

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class AmbientScheduleTest {
    private val photos = listOf<AmbientEntry>(WallpaperChoice.Alpine, WallpaperChoice.Fox, WallpaperChoice.Monet)
    private val manual = AmbientPreferences(category = AmbientCategory.FineArt)
    private val landscapes = AmbientScheduleTarget.Category(AmbientCategory.Landscapes)
    private val wildlife = AmbientScheduleTarget.Category(AmbientCategory.Wildlife)
    private val cities = AmbientScheduleTarget.Category(AmbientCategory.Cities)
    private fun rule(
        id: String = "night", days: Int = WeekdayAmbientScheduleDays, start: Int = 22 * 60, end: Int = 6 * 60,
        target: AmbientScheduleTarget = landscapes,
    ) = AmbientScheduleRule(id, days, start, end, target)
    private fun prefs(vararg rules: AmbientScheduleRule) = manual.copy(schedule = AmbientSchedule(true, rules.toList()))
    private fun time(text: String) = ZonedDateTime.parse(text)
    private fun resolve(p: AmbientPreferences, t: String, installed: List<AmbientEntry> = photos) =
        resolveAmbientSchedule(p, installed, time(t))

    @Test fun defaultsDisabledAndFallbackDoesNotChangeSelection() {
        assertFalse(manual.schedule.enabled)
        assertEquals(listOf(WallpaperChoice.Monet), resolve(manual, "2026-12-21T12:00Z").photos)
        val disabled = manual.copy(schedule = AmbientSchedule(false, listOf(rule())))
        assertEquals(AmbientCategory.FineArt, resolve(disabled, "2026-12-21T22:00Z").category)
        assertEquals(AmbientCategory.All, resolve(manual.copy(category = AmbientCategory.Cities), "2026-12-21T12:00Z").category)
        val empty = resolve(manual, "2026-12-21T12:00Z", emptyList())
        assertEquals(AmbientCategory.All, empty.category)
        assertTrue(empty.photos.isEmpty())
    }

    @Test fun overnightUsesStartDayAndExactExclusiveEndIncludingWeekend() {
        val p = prefs(rule())
        assertNull(resolve(p, "2026-12-21T21:59Z").ruleId)
        assertEquals("night", resolve(p, "2026-12-21T22:00Z").ruleId)
        assertEquals("night", resolve(p, "2026-12-22T05:59:59Z").ruleId)
        assertNull(resolve(p, "2026-12-22T06:00Z").ruleId)
        assertEquals("night", resolve(p, "2026-12-26T05:59Z").ruleId) // Saturday, Friday's window
        assertNull(resolve(p, "2026-12-26T22:00Z").ruleId)
        assertNull(resolve(p, "2026-12-27T05:59Z").ruleId)
        assertNull(resolve(p, "2026-12-21T05:59Z").ruleId) // Monday, Sunday's window
    }

    @Test fun sameDayAndEqualTimeWindows() {
        val p = prefs(rule("weekend-day", WeekendAmbientScheduleDays, 9 * 60, 12 * 60),
            rule("weekend-all", WeekendAmbientScheduleDays, 8 * 60, 8 * 60, wildlife))
        assertEquals("weekend-all", resolve(p, "2026-12-26T00:00Z").ruleId)
        assertEquals("weekend-day", resolve(p, "2026-12-26T09:00Z").ruleId)
        assertEquals("weekend-all", resolve(p, "2026-12-26T12:00Z").ruleId)
        assertNull(resolve(p, "2026-12-28T00:00Z").ruleId)
    }

    @Test fun prioritySkipsUnavailableAndKeepsStableExhibitionMembership() {
        val t = "2026-12-21T22:01Z"
        val personal = AmbientExhibition("salon", "Renamed salon", listOf("fox", "local:missing", "alpine"))
        val exhibitionTarget = AmbientScheduleTarget.Exhibition("salon")
        val rules = listOf(rule("missing", target = AmbientScheduleTarget.Exhibition("removed")),
            rule("empty", target = cities), rule("salon", target = exhibitionTarget), rule("fallback"))
        val p = prefs(*rules.toTypedArray()).copy(exhibitions = listOf(personal))
        val resolved = resolve(p, t)
        assertEquals("salon", resolved.ruleId)
        assertEquals("Renamed salon", resolved.exhibitionTitle)
        assertEquals(exhibitionTarget, resolved.target)
        assertEquals(listOf(WallpaperChoice.Fox, WallpaperChoice.Alpine), resolved.photos)
        assertEquals("fallback", resolve(p.copy(exhibitions = emptyList()), t).ruleId)
        assertNull(resolve(p, "2026-12-22T06:00Z").ruleId)
        // Already-resolved artwork remains stable after future time/preferences changes.
        assertEquals(listOf(WallpaperChoice.Fox, WallpaperChoice.Alpine), resolved.photos)
        assertEquals(p.schedule.rules, rules)
    }

    @Test fun daylightSavingSpringGapUsesActualTransitionAndFallRepeatsBothWindows() {
        val spring = prefs(rule("spring", AllAmbientScheduleDays, 2 * 60 + 30, 3 * 60 + 30))
        val springPreview = ambientSchedulePreview(spring, photos,
            time("2026-03-08T01:59-05:00[America/New_York]"))
        assertEquals("spring", springPreview.next?.ruleId)
        assertEquals(time("2026-03-08T03:00-04:00[America/New_York]"), springPreview.nextAt)
        assertEquals("spring", resolve(spring, "2026-03-08T03:00-04:00[America/New_York]").ruleId)
        assertNull(resolve(spring, "2026-03-08T03:30-04:00[America/New_York]").ruleId)

        val fall = prefs(rule("fall", AllAmbientScheduleDays, 60 + 15, 60 + 45))
        assertEquals("fall", resolve(fall, "2026-11-01T01:30-04:00[America/New_York]").ruleId)
        assertEquals("fall", resolve(fall, "2026-11-01T01:30-05:00[America/New_York]").ruleId)
        val fallPreview = ambientSchedulePreview(fall, photos,
            time("2026-11-01T01:50-04:00[America/New_York]"))
        assertEquals(time("2026-11-01T01:15-05:00[America/New_York]"), fallPreview.nextAt)
    }

    @Test fun changedTimeZoneIsReadAtEachEntryNotCapturedAsUtcOffset() {
        val p = prefs(rule("afternoon", AllAmbientScheduleDays, 12 * 60, 14 * 60))
        val sameInstant = time("2026-12-21T13:00Z")
        assertEquals("afternoon", resolveAmbientSchedule(p, photos, sameInstant).ruleId)
        assertNull(resolveAmbientSchedule(p, photos, sameInstant.withZoneSameInstant(ZoneId.of("America/Los_Angeles"))).ruleId)
    }

    @Test fun previewSkipsNoOpOverlapAndUnavailableTargets() {
        val p = prefs(
            rule("empty", AllAmbientScheduleDays, 0, 0, cities),
            rule("first", AllAmbientScheduleDays, 10 * 60, 12 * 60),
            rule("second", AllAmbientScheduleDays, 11 * 60, 14 * 60),
            rule("third", AllAmbientScheduleDays, 13 * 60, 15 * 60, wildlife),
        )
        val preview = ambientSchedulePreview(p, photos, time("2026-12-21T11:00Z"))
        assertEquals("first", preview.current.ruleId)
        assertEquals("third", preview.next?.ruleId)
        assertEquals(time("2026-12-21T14:00Z"), preview.nextAt)
        val disabled = ambientSchedulePreview(p.copy(schedule = p.schedule.copy(enabled = false)), photos, time("2026-12-21T11:00Z"))
        assertNull(disabled.nextAt)
        assertNull(disabled.next)
    }

    @Test fun editsBoundRuleCountRejectMalformedChangesAndPreserveOtherPrefs() {
        val a = rule("a")
        val b = rule("b", target = wildlife)
        var launch = LaunchPreferences(emptyList(), emptySet(), wallpaper = WallpaperChoice.Monet, wallpaperSelectionRevision = 42,
            ambient = manual.copy(exhibitions = listOf(AmbientExhibition("salon", "Salon"))))
        val original = launch
        listOf(AmbientScheduleEdit.Create(a), AmbientScheduleEdit.Create(b), AmbientScheduleEdit.Enable(true),
            AmbientScheduleEdit.Move("b", ReorderDirection.Earlier)).forEach {
            launch = launch.withAmbientEdit(AmbientPreferenceEdit.Schedule(it))
        }
        assertEquals(listOf(b, a), launch.ambient.schedule.rules)
        assertTrue(launch.ambient.schedule.enabled)
        assertEquals(original, launch.copy(ambient = launch.ambient.copy(schedule = AmbientSchedule())))
        assertEquals(launch.ambient.schedule, editAmbientSchedule(launch.ambient.schedule,
            AmbientScheduleEdit.Update(a.copy(days = 0))))
        assertEquals(launch.ambient.schedule, editAmbientSchedule(launch.ambient.schedule,
            AmbientScheduleEdit.Create(a.copy(id = "../unsafe"))))
        val bounded = (1..20).fold(AmbientSchedule()) { schedule, i ->
            editAmbientSchedule(schedule, AmbientScheduleEdit.Create(rule("r$i")))
        }
        assertEquals(MaxAmbientScheduleRules, bounded.rules.size)
        assertEquals(listOf(a), editAmbientSchedule(launch.ambient.schedule, AmbientScheduleEdit.Delete("b")).rules)
        val failed = launch.ambient.copy(scheduleStorageStatus = AmbientScheduleStorageStatus.Malformed)
        assertNull(resolve(failed, "2026-12-21T22:00Z").ruleId)
        try {
            launch.copy(ambient = failed).withAmbientEdit(AmbientPreferenceEdit.Schedule(AmbientScheduleEdit.Enable(false)))
            fail("Malformed storage must be preserved")
        } catch (_: IllegalStateException) {}
    }
}
