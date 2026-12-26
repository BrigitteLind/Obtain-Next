package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.AppRelease
import dev.bikram.obtainnext.data.MinUpdateAge
import dev.bikram.obtainnext.data.Settings
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.withRelease
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class MinUpdateAgeTest {
    private val day = 86_400_000L
    private val now = LocalDate.of(2026, 12, 27).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 12 * 3_600_000L

    @Test
    fun effectiveDaysPrefersPerAppOverrideAndClampsNegativeValues() {
        assertEquals(7, MinUpdateAge.effectiveDays(null, 7))
        assertEquals(0, MinUpdateAge.effectiveDays(0, 7))
        assertEquals(2, MinUpdateAge.effectiveDays(2, 7))
        assertEquals(0, MinUpdateAge.effectiveDays(-3, 7))
        assertEquals(0, MinUpdateAge.effectiveDays(null, -1))
    }

    @Test
    fun dateOnlyStringResolvesToLocalMidnight() {
        val epoch = MinUpdateAge.parseReleaseDateEpoch("2026-12-27")
        assertEquals(
            LocalDate.of(2026, 12, 27).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            epoch,
        )
        // A date-only release published today is 0 days old: suppressed at 1 day, allowed at 0.
        assertTrue(MinUpdateAge.isReleaseTooYoung(epoch, 1, now))
        assertFalse(MinUpdateAge.isReleaseTooYoung(epoch, 0, now))
        assertFalse(MinUpdateAge.isReleaseTooYoung(epoch!! - day, 1, now))
        assertTrue(MinUpdateAge.isReleaseTooYoung(epoch, 1, now - 12 * 3_600_000L))
    }

    @Test
    fun parsesIsoRfc1123AndEpochMillisecondDates() {
        val iso = "2026-12-26T10:00:00Z"
        assertEquals(
            ZonedDateTime.parse("2026-12-26T10:00:00Z").toInstant().toEpochMilli(),
            MinUpdateAge.parseReleaseDateEpoch(iso),
        )
        assertEquals(
            ZonedDateTime.parse("Sat, 26 Dec 2026 10:00:00 GMT", java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant().toEpochMilli(),
            MinUpdateAge.parseReleaseDateEpoch("Sat, 26 Dec 2026 10:00:00 GMT"),
        )
        assertEquals(1_700_000_000_000L, MinUpdateAge.parseReleaseDateEpoch("1700000000000"))
        assertNull(MinUpdateAge.parseReleaseDateEpoch("unknown"))
        assertNull(MinUpdateAge.parseReleaseDateEpoch(" NuLL "))
        assertNull(MinUpdateAge.parseReleaseDateEpoch(null))
    }

    @Test
    fun isReleaseTooYoungRespectsThresholdAndFutureDates() {
        assertFalse(MinUpdateAge.isReleaseTooYoung(now - day, 0, now))
        assertFalse(MinUpdateAge.isReleaseTooYoung(null, 10, now))
        assertFalse(MinUpdateAge.isReleaseTooYoung(now - day, -1, now))

        assertTrue(MinUpdateAge.isReleaseTooYoung(now - day, 2, now))
        assertFalse(MinUpdateAge.isReleaseTooYoung(now - day, 1, now))
        assertTrue(MinUpdateAge.isReleaseTooYoung(now - 23 * 3_600_000L, 1, now))
        assertFalse(MinUpdateAge.isReleaseTooYoung(now - 25 * 3_600_000L, 1, now))

        assertTrue(MinUpdateAge.isReleaseTooYoung(now, 1, now))
        assertTrue(MinUpdateAge.isReleaseTooYoung(now + day, 1, now))
        assertTrue(MinUpdateAge.isReleaseTooYoung(now + 1000L, 7, now))
    }

    @Test
    fun releaseAndAppLevelSettingsResolveCorrectly() {
        val app = TrackedApp("id", "https://example.org", SourceType.GITHUB, "Example")
        val release = AppRelease("2.0", "https://example.org/2.apk", "", "", releaseDate = "2026-12-26")
        assertTrue(MinUpdateAge.isReleaseTooYoung(release, app, Settings(minUpdateAgeDays = 3), now))
        assertFalse(MinUpdateAge.isReleaseTooYoung(release, app.copy(minUpdateAgeDays = 1), Settings(minUpdateAgeDays = 3), now))
        assertTrue(MinUpdateAge.isReleaseTooYoung(release, app.copy(minUpdateAgeDays = 3), Settings(minUpdateAgeDays = 0), now))
        assertFalse(MinUpdateAge.isReleaseTooYoung(release, app.copy(minUpdateAgeDays = 0), Settings(minUpdateAgeDays = 3), now))
    }

    @Test
    fun releaseDateEpochTakesPrecedenceOverDateString() {
        val release = AppRelease(
            version = "2.0", apkUrl = "https://example.org/2.apk", name = "", author = "",
            releaseDate = "2026-12-26", releaseDateEpoch = now - 5 * day,
        )
        assertEquals(now - 5 * day, MinUpdateAge.releaseDateEpochOf(release))
        assertFalse(MinUpdateAge.isReleaseTooYoung(release, TrackedApp("id", "https://example.org", SourceType.GITHUB, "E"),
            Settings(minUpdateAgeDays = 2), now))
    }

    @Test
    fun globalThresholdPassedToWithReleaseSuppressesReleaseAndPerAppOverrideWins() {
        val fresh = TrackedApp("id", "https://example.org", SourceType.GITHUB, "Example")
        val young = AppRelease("9.0", "https://example.org/9.apk", "", "", releaseDateEpoch = now - day)
        val global = Settings(minUpdateAgeDays = 3)

        assertNull(fresh.withRelease(young, global.minUpdateAgeDays, now).latestVersion)
        assertEquals("9.0", fresh.copy(minUpdateAgeDays = 0).withRelease(young, global.minUpdateAgeDays, now).latestVersion)
        assertNull(fresh.copy(minUpdateAgeDays = 3).withRelease(young, Settings().minUpdateAgeDays, now).latestVersion)
        assertEquals("9.0", fresh.withRelease(young.copy(releaseDateEpoch = now - 5 * day), global.minUpdateAgeDays, now).latestVersion)
    }
}
