package dev.bikram.obtainnext.data

import android.content.pm.PackageManager
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Merge only source metadata. Retain edits to pinning and skipped versions.
 * A release younger than the effective minimum update age is suppressed completely so that
 * neither its version, APK URLs nor release notes leak into the tracked app.
 */
fun TrackedApp.withRelease(
    rel: AppRelease,
    settings: Settings = Settings(),
    nowMillis: Long = System.currentTimeMillis(),
): TrackedApp = withRelease(rel, settings.minUpdateAgeDays, nowMillis)

/** Overload for callers that already resolved the global minimum update age. */
fun TrackedApp.withRelease(
    rel: AppRelease,
    globalMinAgeDays: Int,
    nowMillis: Long = System.currentTimeMillis(),
): TrackedApp {
    val minAgeDays = MinUpdateAge.effectiveDays(minUpdateAgeDays, globalMinAgeDays)
    if (MinUpdateAge.isReleaseTooYoung(MinUpdateAge.releaseDateEpochOf(rel), minAgeDays, nowMillis)) {
        // A suppressed release is still a successful check: record health state without leaking
        // any of the young release's version, APK URLs or notes.
        return copy(
            lastCheckedAt = nowMillis,
            lastError = null,
            lastSuccessAt = nowMillis,
            consecutiveFailedChecks = 0,
        )
    }
    val detected = VersionDetection.detect(this, rel, nowMillis = nowMillis)
    val newVersion = detected.version
    val newVersionCode = detected.versionCode ?: latestVersionCode
    val versionChanged = !VersionCompare.equivalent(latestVersion, newVersion) ||
        (detected.versionCode != null && detected.versionCode != latestVersionCode)
    val apkUrls = rel.apkUrls.ifEmpty { listOfNotNull(cleanTextOrNull(rel.apkUrl)) }
    return copy(
        name = rel.name.ifBlank { name },
        author = rel.author.ifBlank { author },
        packageName = cleanTextOrNull(rel.packageName) ?: cleanTextOrNull(packageName),
        latestVersion = newVersion,
        latestVersionCode = newVersionCode,
        latestApkUrl = cleanTextOrNull(rel.apkUrl),
        availableApkUrls = apkUrls,
        latestNotes = rel.notes,
        latestReleaseDate = rel.releaseDate,
        latestApkSize = rel.apkSize,
        iconUrl = cleanTextOrNull(rel.iconUrl) ?: iconUrl,
        lastCheckedAt = nowMillis,
        lastSuccessAt = nowMillis,
        consecutiveFailedChecks = 0,
        lastError = null,
        latestVersionChangedAt = if (versionChanged) nowMillis else latestVersionChangedAt,
    )
}

/** Missing, hidden and inaccessible packages must all fail closed for update purposes. */
@Suppress("DEPRECATION")
internal fun PackageManager.installedVersionOf(pkg: String): String? = try {
    cleanTextOrNull(getPackageInfo(pkg, 0).versionName)
} catch (_: PackageManager.NameNotFoundException) {
    null
} catch (_: RuntimeException) {
    // Includes SecurityException and ROM-specific package visibility failures.
    null
}

/** Reads the installed app's longVersionCode (API 26+ safe via PackageInfoCompat). */
@Suppress("DEPRECATION")
internal fun PackageManager.installedVersionCodeOf(pkg: String): Long? = try {
    PackageInfoCompat.getLongVersionCode(getPackageInfo(pkg, 0))
} catch (_: PackageManager.NameNotFoundException) {
    null
} catch (_: RuntimeException) {
    null
}

/** Backward-compatible default: versionName matching with no cached versionCode. */
fun TrackedApp.updateStatus(installed: String?): UpdateStatus =
    updateStatus(installed, InstalledVersionMatch.VERSION_NAME, null)

fun TrackedApp.updateStatus(
    installed: String?,
    installedVersionMatch: String?,
    installedVersionCode: Long? = null,
): UpdateStatus = updateStatus(installed, InstalledVersionMatch.from(installedVersionMatch), installedVersionCode)

fun TrackedApp.updateStatus(
    installed: String?,
    match: InstalledVersionMatch,
    installedVersionCode: Long? = null,
): UpdateStatus {
    if (cleanTextOrNull(packageName) == null) return UpdateStatus.NOT_INSTALLED
    val installedName = cleanTextOrNull(installed)
    if (installedName == null && installedVersionCode == null) return UpdateStatus.NOT_INSTALLED
    val latest = cleanTextOrNull(latestVersion) ?: return UpdateStatus.UP_TO_DATE
    if (latest == cleanTextOrNull(skipVersion)) return UpdateStatus.UP_TO_DATE
    // Track-only entries are informational: they never report or offer an update.
    if (trackOnly) return UpdateStatus.UP_TO_DATE
    return if (VersionDetection.isUpdateAvailable(
            app = copy(installedVersionMatch = match.id),
            installedVersion = installedName,
            installedVersionCode = installedVersionCode,
        )
    ) UpdateStatus.UPDATE_AVAILABLE else UpdateStatus.UP_TO_DATE
}

internal fun TrackedApp.sameSourceAs(other: TrackedApp): Boolean =
    id == other.id && url == other.url && sourceType == other.sourceType &&
        includePrereleases == other.includePrereleases && versionRegex == other.versionRegex &&
        apkFilterRegex == other.apkFilterRegex && versionSource == other.versionSource &&
        installedVersionMatch == other.installedVersionMatch && minUpdateAgeDays == other.minUpdateAgeDays

internal fun TrackedApp.uiState(
    versions: Map<String, String?>,
    versionCodes: Map<String, Long?> = emptyMap(),
): AppUiState {
    // Only a live PackageManager lookup proves that an app is installed. The cached
    // installedVersion comes from another device (or from before an uninstall) and must never
    // turn a missing app into a fake update, especially right after importing a backup.
    val pkg = cleanTextOrNull(packageName)
    val installed = pkg?.let { cleanTextOrNull(versions[it]) }
    val installedCode = pkg?.let { versionCodes[it] }
    // Keep the UI's nested record (including the icon cache key) in sync with the live value.
    val display = copy(
        packageName = pkg,
        installedVersion = installed,
        latestVersion = cleanTextOrNull(latestVersion),
        latestApkUrl = cleanTextOrNull(latestApkUrl),
    )
    return AppUiState(
        display,
        installed,
        display.updateStatus(installed, installedVersionMatch, installedCode),
    )
}

internal data class CheckResult(val app: TrackedApp, val error: String? = null)

/** Limit in-flight HTTP requests, but preserve the user's order for the installation queue. */
internal suspend fun checkInOrder(
    apps: List<TrackedApp>,
    check: suspend (TrackedApp) -> CheckResult,
): List<CheckResult> = coroutineScope {
    val slots = Semaphore(4)
    apps.map { app -> async { slots.withPermit { check(app) } } }.awaitAll()
}

internal fun CheckResult.canInstall(
    current: TrackedApp?,
    versions: Map<String, String?>,
    versionCodes: Map<String, Long?> = emptyMap(),
): Boolean =
    error == null && current != null && current.lastError == null && current.sameSourceAs(app) &&
        current.packageName == app.packageName && current.latestVersion == app.latestVersion &&
        current.latestApkUrl == app.latestApkUrl &&
        current.uiState(versions, versionCodes).status == UpdateStatus.UPDATE_AVAILABLE
