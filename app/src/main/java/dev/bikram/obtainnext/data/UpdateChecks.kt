package dev.bikram.obtainnext.data

import android.content.pm.PackageManager
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Merge only source metadata. Retain edits to pinning and skipped versions. */
fun TrackedApp.withRelease(rel: AppRelease): TrackedApp = copy(
    name = rel.name.ifBlank { name },
    author = rel.author.ifBlank { author },
    packageName = cleanTextOrNull(rel.packageName) ?: cleanTextOrNull(packageName),
    latestVersion = cleanTextOrNull(rel.version),
    latestVersionCode = rel.versionCode ?: latestVersionCode,
    latestApkUrl = cleanTextOrNull(rel.apkUrl),
    latestNotes = rel.notes,
    latestReleaseDate = rel.releaseDate,
    latestApkSize = rel.apkSize,
    iconUrl = cleanTextOrNull(rel.iconUrl) ?: iconUrl,
    lastCheckedAt = System.currentTimeMillis(),
    lastError = null,
)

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

fun TrackedApp.updateStatus(installed: String?): UpdateStatus {
    if (cleanTextOrNull(packageName) == null) return UpdateStatus.NOT_INSTALLED
    val current = cleanTextOrNull(installed) ?: return UpdateStatus.NOT_INSTALLED
    val latest = cleanTextOrNull(latestVersion) ?: return UpdateStatus.UP_TO_DATE
    if (latest == cleanTextOrNull(skipVersion)) return UpdateStatus.UP_TO_DATE
    return if (VersionCompare.isNewer(latest, current)) {
        UpdateStatus.UPDATE_AVAILABLE
    } else {
        UpdateStatus.UP_TO_DATE
    }
}

internal fun TrackedApp.sameSourceAs(other: TrackedApp): Boolean =
    id == other.id && url == other.url && sourceType == other.sourceType &&
        includePrereleases == other.includePrereleases && versionRegex == other.versionRegex &&
        apkFilterRegex == other.apkFilterRegex

internal fun TrackedApp.uiState(versions: Map<String, String?>): AppUiState {
    // Only a live PackageManager lookup proves that an app is installed. The cached
    // installedVersion comes from another device (or from before an uninstall) and must never
    // turn a missing app into a fake update, especially right after importing a backup.
    val pkg = cleanTextOrNull(packageName)
    val installed = pkg?.let { cleanTextOrNull(versions[it]) }
    // Keep the UI's nested record (including the icon cache key) in sync with the live value.
    val display = copy(
        packageName = pkg,
        installedVersion = installed,
        latestVersion = cleanTextOrNull(latestVersion),
        latestApkUrl = cleanTextOrNull(latestApkUrl),
    )
    return AppUiState(display, installed, display.updateStatus(installed))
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

internal fun CheckResult.canInstall(current: TrackedApp?, versions: Map<String, String?>): Boolean =
    error == null && current != null && current.lastError == null && current.sameSourceAs(app) &&
        current.packageName == app.packageName && current.latestVersion == app.latestVersion &&
        current.latestApkUrl == app.latestApkUrl &&
        current.uiState(versions).status == UpdateStatus.UPDATE_AVAILABLE
