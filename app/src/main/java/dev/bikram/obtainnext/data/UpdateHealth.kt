package dev.bikram.obtainnext.data

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

/** Why an app's update check may need the user's attention. */
enum class HealthReason(val id: String, val needsAttention: Boolean) {
    FAILED_CHECKS("failedChecks", true),
    ARCHIVED("archived", true),
    FILTERED_RELEASES("filteredReleases", true),
    MISSING_CERT_HASH("missingCertHash", true),
    STALE_VERSION("staleVersion", true),
    STALE_RELEASE("staleRelease", false),
}

/** Pure-JVM summary of an app's update health, computed from persisted state and the latest release. */
data class UpdateHealthReport(
    val reasons: List<HealthReason> = emptyList(),
    val needsAttention: Boolean = false,
    val dismissed: Boolean = false,
    val daysSinceVersionChange: Int? = null,
    val daysSinceRelease: Int? = null,
    val consecutiveFailedChecks: Int = 0,
    val noSuccessfulCheck: Boolean = false,
    val newerReleasesFilteredOut: Int = 0,
) {
    /** Reasons visible in the UI; dismissing health warnings for the current version hides them. */
    val activeReasons: List<HealthReason> get() = if (dismissed) emptyList() else reasons
}

/** True when the user has dismissed health warnings for exactly the current latest version. */
fun isUpdateHealthDismissed(dismissedVersion: String?, latestVersion: String?): Boolean {
    val dismissed = cleanTextOrNull(dismissedVersion) ?: return false
    val current = cleanTextOrNull(latestVersion) ?: return false
    return dismissed == current
}

private const val DAY_MILLIS = 86_400_000L

/** Parse a yyyy-MM-dd release date at local midnight; returns null for blank or malformed dates. */
fun parseReleaseDateEpoch(raw: String?): Long? {
    val text = cleanTextOrNull(raw) ?: return null
    return try {
        LocalDate.parse(text.take(10)).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }
}

private fun daysBetween(nowMillis: Long, thenMillis: Long): Int? {
    if (thenMillis > nowMillis) return 0
    return ((nowMillis - thenMillis) / DAY_MILLIS).toInt().coerceAtLeast(0)
}

/**
 * Compute update health without any Android framework dependency so it can be unit tested.
 * [release] is the most recently resolved AppRelease, when available in memory.
 */
fun TrackedApp.updateHealth(
    nowMillis: Long = System.currentTimeMillis(),
    release: AppRelease? = null,
    staleVersionDays: Int = 90,
    staleReleaseDays: Int = 365,
    failedChecksThreshold: Int = 2,
): UpdateHealthReport {
    val errors = consecutiveFailedChecks.coerceAtLeast(0)
    val failedChecks = lastError != null || errors >= failedChecksThreshold
    val noSuccessfulCheck = lastSuccessAt == null && lastCheckedAt != null

    val versionAnchor = latestVersionChangedAt ?: lastSuccessAt
    val daysSinceVersion = versionAnchor?.let { daysBetween(nowMillis, it) }
    val staleVersion = versionAnchor != null && daysSinceVersion != null &&
        (daysSinceVersion >= staleVersionDays || noSuccessfulCheck)

    val releaseEpoch = release?.releaseDateEpoch
        ?: parseReleaseDateEpoch(release?.releaseDate)
        ?: parseReleaseDateEpoch(latestReleaseDate)
    val daysSinceRelease = releaseEpoch?.let { daysBetween(nowMillis, it) }
    val staleRelease = staleReleaseDays > 0 && daysSinceRelease != null && daysSinceRelease >= staleReleaseDays

    val filtered = (release?.newerReleasesFilteredOut ?: 0) > 0
    val missingCert = allowedSigningCertHashes.isNullOrBlank() &&
        !trackOnly &&
        cleanTextOrNull(packageName) != null &&
        cleanTextOrNull(latestApkUrl) != null

    val reasons = buildList {
        if (failedChecks) add(HealthReason.FAILED_CHECKS)
        if (release?.isArchived == true) add(HealthReason.ARCHIVED)
        if (filtered) add(HealthReason.FILTERED_RELEASES)
        if (missingCert) add(HealthReason.MISSING_CERT_HASH)
        if (staleVersion) add(HealthReason.STALE_VERSION)
        if (staleRelease) add(HealthReason.STALE_RELEASE)
    }
    val dismissed = isUpdateHealthDismissed(updateHealthDismissedVersion, latestVersion)
    return UpdateHealthReport(
        reasons = reasons,
        needsAttention = !dismissed && reasons.any { it.needsAttention },
        dismissed = dismissed,
        daysSinceVersionChange = daysSinceVersion,
        daysSinceRelease = daysSinceRelease,
        consecutiveFailedChecks = errors,
        noSuccessfulCheck = noSuccessfulCheck,
        newerReleasesFilteredOut = release?.newerReleasesFilteredOut ?: 0,
    )
}
