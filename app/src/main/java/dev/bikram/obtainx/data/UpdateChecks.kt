package dev.bikram.obtainx.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Merge only source metadata. In particular, retain edits to folders, pinning and skipped versions. */
fun TrackedApp.withRelease(rel: AppRelease): TrackedApp = copy(
    name = rel.name.ifBlank { name },
    author = rel.author.ifBlank { author },
    packageName = rel.packageName ?: packageName,
    latestVersion = rel.version,
    latestVersionCode = rel.versionCode ?: latestVersionCode,
    latestApkUrl = rel.apkUrl,
    latestNotes = rel.notes,
    latestReleaseDate = rel.releaseDate,
    latestApkSize = rel.apkSize,
    iconUrl = rel.iconUrl ?: iconUrl,
    lastCheckedAt = System.currentTimeMillis(),
    lastError = null,
)

fun TrackedApp.updateStatus(installed: String?): UpdateStatus = when {
    installed == null -> UpdateStatus.NOT_INSTALLED
    latestVersion == null || latestVersion == skipVersion -> UpdateStatus.UP_TO_DATE
    VersionCompare.isNewer(latestVersion, installed) -> UpdateStatus.UPDATE_AVAILABLE
    else -> UpdateStatus.UP_TO_DATE
}

internal fun TrackedApp.sameSourceAs(other: TrackedApp): Boolean =
    id == other.id && url == other.url && sourceType == other.sourceType &&
        includePrereleases == other.includePrereleases && versionRegex == other.versionRegex &&
        apkFilterRegex == other.apkFilterRegex

internal fun TrackedApp.uiState(versions: Map<String, String?>): AppUiState {
    // A known package with no system version must not be reinstalled from a stale backup.
    val installed = if (packageName == null) installedVersion else versions[packageName]
    return AppUiState(this, installed, updateStatus(installed))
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
        current.latestVersion == app.latestVersion && current.latestApkUrl == app.latestApkUrl &&
        current.uiState(versions).status == UpdateStatus.UPDATE_AVAILABLE
