package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.AppRelease
import dev.bikram.obtainnext.data.HealthReason
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.isUpdateHealthDismissed
import dev.bikram.obtainnext.data.parseReleaseDateEpoch
import dev.bikram.obtainnext.data.updateHealth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateHealthTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun app(
        lastError: String? = null,
        consecutiveFailedChecks: Int = 0,
        latestVersionChangedAt: Long? = now - 2 * day,
        lastSuccessAt: Long? = now - 2 * day,
        lastCheckedAt: Long? = now - 2 * day,
        latestVersion: String? = "1.0.0",
        trackOnly: Boolean = false,
        allowedSigningCertHashes: String? = "AA:BB",
        updateHealthDismissedVersion: String? = null,
        latestApkUrl: String? = "https://example.org/app.apk",
        packageName: String? = "org.example.app",
        latestReleaseDate: String? = null,
    ) = TrackedApp(
        id = "a1",
        url = "https://github.com/example/app",
        sourceType = SourceType.GITHUB,
        name = "Example",
        packageName = packageName,
        latestVersion = latestVersion,
        latestApkUrl = latestApkUrl,
        latestReleaseDate = latestReleaseDate,
        trackOnly = trackOnly,
        allowedSigningCertHashes = allowedSigningCertHashes,
        consecutiveFailedChecks = consecutiveFailedChecks,
        latestVersionChangedAt = latestVersionChangedAt,
        lastSuccessAt = lastSuccessAt,
        lastCheckedAt = lastCheckedAt,
        lastError = lastError,
        updateHealthDismissedVersion = updateHealthDismissedVersion,
    )

    private fun release(
        releaseDateEpoch: Long? = now - 10 * day,
        isArchived: Boolean = false,
        newerReleasesFilteredOut: Int = 0,
    ) = AppRelease(
        version = "1.0.0",
        apkUrl = "https://example.org/app.apk",
        name = "Example",
        author = "Example",
        releaseDateEpoch = releaseDateEpoch,
        isArchived = isArchived,
        newerReleasesFilteredOut = newerReleasesFilteredOut,
    )

    @Test
    fun healthyAppHasNoReasons() {
        val report = app().updateHealth(nowMillis = now, release = release())
        assertTrue(report.reasons.isEmpty())
        assertFalse(report.needsAttention)
        assertEquals(2, report.daysSinceVersionChange)
        assertEquals(10, report.daysSinceRelease)
    }

    @Test
    fun failedChecksFromLastErrorOrRepeatedFailures() {
        val withError = app(lastError = "HTTP 503").updateHealth(nowMillis = now)
        assertTrue(HealthReason.FAILED_CHECKS in withError.reasons)
        assertTrue(withError.needsAttention)

        val repeated = app(consecutiveFailedChecks = 2).updateHealth(nowMillis = now)
        assertTrue(HealthReason.FAILED_CHECKS in repeated.reasons)
        assertTrue(repeated.needsAttention)

        val single = app(consecutiveFailedChecks = 1).updateHealth(nowMillis = now)
        assertFalse(HealthReason.FAILED_CHECKS in single.reasons)
    }

    @Test
    fun staleVersionNeedsAttentionWhileStaleReleaseIsInformational() {
        val staleVersion = app(
            latestVersionChangedAt = now - 120 * day,
            lastSuccessAt = now - 2 * day,
        ).updateHealth(nowMillis = now, staleVersionDays = 90)
        assertTrue(HealthReason.STALE_VERSION in staleVersion.reasons)
        assertTrue(staleVersion.needsAttention)
        assertEquals(120, staleVersion.daysSinceVersionChange)

        val staleRelease = app().updateHealth(
            nowMillis = now,
            release = release(releaseDateEpoch = now - 400 * day),
            staleReleaseDays = 365,
        )
        assertTrue(HealthReason.STALE_RELEASE in staleRelease.reasons)
        assertFalse(staleRelease.needsAttention)
    }

    @Test
    fun archivedFilteredAndMissingCertReasons() {
        val report = app(allowedSigningCertHashes = null).updateHealth(
            nowMillis = now,
            release = release(isArchived = true, newerReleasesFilteredOut = 3),
        )
        assertTrue(HealthReason.ARCHIVED in report.reasons)
        assertTrue(HealthReason.FILTERED_RELEASES in report.reasons)
        assertTrue(HealthReason.MISSING_CERT_HASH in report.reasons)
        assertEquals(3, report.newerReleasesFilteredOut)
        assertTrue(report.needsAttention)

        val trackOnly = app(trackOnly = true, allowedSigningCertHashes = null)
            .updateHealth(nowMillis = now)
        assertFalse(HealthReason.MISSING_CERT_HASH in trackOnly.reasons)
    }

    @Test
    fun dismissedVersionHidesReasonsUntilVersionChanges() {
        val dismissed = app(
            lastError = "timeout",
            updateHealthDismissedVersion = "1.0.0",
        ).updateHealth(nowMillis = now)
        assertTrue(dismissed.dismissed)
        assertTrue(dismissed.reasons.isNotEmpty())
        assertTrue(dismissed.activeReasons.isEmpty())
        assertFalse(dismissed.needsAttention)

        val changed = app(
            lastError = "timeout",
            latestVersion = "1.1.0",
            updateHealthDismissedVersion = "1.0.0",
        ).updateHealth(nowMillis = now)
        assertFalse(changed.dismissed)
        assertTrue(changed.needsAttention)

        assertFalse(isUpdateHealthDismissed("1.0.0", null))
        assertFalse(isUpdateHealthDismissed(null, "1.0.0"))
    }

    @Test
    fun noSuccessfulCheckAndDateParsing() {
        val neverSucceeded = app(lastSuccessAt = null, lastCheckedAt = now - day)
            .updateHealth(nowMillis = now)
        assertTrue(neverSucceeded.noSuccessfulCheck)
        assertTrue(HealthReason.STALE_VERSION in neverSucceeded.reasons)

        val brandNew = app(lastSuccessAt = null, lastCheckedAt = null, latestVersionChangedAt = null)
            .updateHealth(nowMillis = now)
        assertNull(brandNew.daysSinceVersionChange)
        assertFalse(brandNew.needsAttention)

        assertNull(parseReleaseDateEpoch("not-a-date"))
        assertNull(parseReleaseDateEpoch(null))
        val parsed = parseReleaseDateEpoch("2026-01-15")
        assertTrue(parsed != null && parsed > 0L)
    }
}
