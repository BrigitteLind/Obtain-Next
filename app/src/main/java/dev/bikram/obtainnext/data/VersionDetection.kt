package dev.bikram.obtainnext.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Where a remote version string is read from. */
enum class VersionSource(val id: String) {
    SOURCE("source"),
    RELEASE_TITLE("releaseTitle"),
    RELEASE_DATE("releaseDate"),
    APK("apk"),
    PSEUDO("pseudo");

    companion object {
        fun from(raw: String?): VersionSource {
            val id = cleanTextOrNull(raw)?.lowercase() ?: return SOURCE
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SOURCE
        }
    }
}

/** How the installed app is compared with the remote release. */
enum class InstalledVersionMatch(val id: String) {
    VERSION_NAME("versionName"),
    VERSION_CODE("versionCode"),
    OFF("off");

    companion object {
        fun from(raw: String?): InstalledVersionMatch {
            val id = cleanTextOrNull(raw)?.lowercase() ?: return VERSION_NAME
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: VERSION_NAME
        }
    }
}

data class VersionPlan(
    val requestedSource: VersionSource,
    val effectiveSource: VersionSource,
    val match: InstalledVersionMatch,
) {
    val fellBackToSource: Boolean get() = requestedSource != effectiveSource
}

data class DetectedVersion(
    val version: String?,
    val versionCode: Long?,
    val plan: VersionPlan,
)

/**
 * Pure JVM version-source resolution and update decision logic. Unsupported source modes fall
 * back safely to the source-provided version rather than producing an unusable version string.
 */
object VersionDetection {
    private val DATE_ONLY = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val APK_VERSION = Regex("""(?i)(?:^|[^a-z0-9])v?(\d+(?:[._]\d+){1,3})(?=$|[^0-9])""")
    private val TITLE_VERSION = Regex("""(?i)(?:^|[^a-z0-9])v?(\d+(?:\.\d+){1,3}(?:[-.][a-z0-9]+)*)(?=$|[^a-z0-9])""")

    private val RELEASE_TITLE_SOURCES = setOf(SourceType.GITHUB, SourceType.GITLAB, SourceType.CODEBERG)
    private val RELEASE_DATE_SOURCES = RELEASE_TITLE_SOURCES + SourceType.DIRECT_APK

    /** Whether a source type can publish the metadata required by [mode]. */
    fun supports(sourceType: SourceType, mode: VersionSource): Boolean = when (mode) {
        VersionSource.SOURCE, VersionSource.APK, VersionSource.PSEUDO -> true
        VersionSource.RELEASE_TITLE -> sourceType in RELEASE_TITLE_SOURCES
        VersionSource.RELEASE_DATE -> sourceType in RELEASE_DATE_SOURCES
    }

    fun resolvePlan(app: TrackedApp, sourceType: SourceType = app.sourceType): VersionPlan {
        val requested = VersionSource.from(app.versionSource)
        val effective = if (supports(sourceType, requested)) requested else VersionSource.SOURCE
        return VersionPlan(requested, effective, InstalledVersionMatch.from(app.installedVersionMatch))
    }

    /** Resolve the remote version for [app] from [release]; [releaseTitle] is optional metadata. */
    fun detect(
        app: TrackedApp,
        release: AppRelease,
        releaseTitle: String? = null,
        nowMillis: Long = System.currentTimeMillis(),
    ): DetectedVersion {
        val plan = resolvePlan(app)
        val fallback = cleanTextOrNull(release.version)
        val version = when (plan.effectiveSource) {
            VersionSource.SOURCE -> fallback
            VersionSource.RELEASE_TITLE -> fromReleaseTitle(releaseTitle) ?: fallback
            VersionSource.RELEASE_DATE -> fromReleaseDate(release) ?: fallback
            VersionSource.APK -> fromApkUrl(release.apkUrl)
                ?: release.apkUrls.firstNotNullOfOrNull { fromApkUrl(it) }
                ?: fallback
            VersionSource.PSEUDO -> {
                val epoch = release.releaseDateEpoch
                    ?: MinUpdateAge.parseReleaseDateEpoch(release.releaseDate)
                    ?: nowMillis
                "pseudo-$epoch"
            }
        }
        return DetectedVersion(cleanTextOrNull(version), release.versionCode, plan)
    }

    private fun fromReleaseTitle(title: String?): String? {
        val text = cleanTextOrNull(title) ?: return null
        if (DATE_ONLY.matches(text)) return text
        val match = TITLE_VERSION.find(text) ?: return null
        return VersionCompare.rationalize(match.groupValues[1])
    }

    private fun fromReleaseDate(release: AppRelease): String? {
        val raw = cleanTextOrNull(release.releaseDate)
        if (raw != null && DATE_ONLY.matches(raw)) return raw
        val epoch = release.releaseDateEpoch ?: MinUpdateAge.parseReleaseDateEpoch(raw)
        return epoch?.let { LocalDate.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()).toString() }
    }

    private fun fromApkUrl(url: String?): String? {
        val fileName = cleanTextOrNull(url)?.substringBefore('?')?.substringAfterLast('/') ?: return null
        if (!fileName.endsWith(".apk", ignoreCase = true)) return null
        val match = APK_VERSION.find(fileName) ?: return null
        return match.groupValues[1].replace('_', '.')
    }

    /**
     * Decide whether an update is available using the installed versionName/versionCode and
     * the app's selected matching strategy.
     */
    fun isUpdateAvailable(
        app: TrackedApp,
        installedVersion: String?,
        installedVersionCode: Long? = null,
    ): Boolean {
        if (cleanTextOrNull(app.packageName) == null) return false
        val installedName = cleanTextOrNull(installedVersion)
        if (installedName == null && installedVersionCode == null) return false
        val latest = cleanTextOrNull(app.latestVersion) ?: return false
        if (latest == cleanTextOrNull(app.skipVersion)) return false
        val match = InstalledVersionMatch.from(app.installedVersionMatch)
        if (match == InstalledVersionMatch.OFF) return false
        val latestCode = app.latestVersionCode
        if (match == InstalledVersionMatch.VERSION_CODE && latestCode != null && installedVersionCode != null) {
            return latestCode > installedVersionCode
        }
        if (VersionSource.from(app.versionSource) == VersionSource.PSEUDO &&
            match == InstalledVersionMatch.VERSION_NAME && installedName != null
        ) {
            // Pseudo versions carry no real ordering; any difference is an update.
            return !VersionCompare.equivalent(latest, installedName)
        }
        if (installedName == null) return false
        return VersionCompare.isNewer(latest, installedName)
    }
}
