package dev.bikram.obtainnext.data

/**
 * Some exporters stringify missing values. Only use this for identifiers, versions and
 * links, not free-form fields such as regexes or release notes where "null" is valid.
 */
internal fun cleanTextOrNull(raw: String?): String? = raw?.trim()?.takeUnless {
    it.isEmpty() || it.equals("null", ignoreCase = true) || it.equals("undefined", ignoreCase = true)
}

/** Where an app's updates come from. */
enum class SourceType(val label: String, val short: String) {
    GITHUB("GitHub Releases", "GitHub"),
    FDROID("F-Droid", "F-Droid"),
    GITLAB("GitLab Releases", "GitLab"),
    CODEBERG("Codeberg Releases", "Codeberg"),
    DIRECT_APK("Direct APK link", "Direct"),
    HTML("HTML page", "HTML"),
}

/** A tracked app entry (persisted as JSON). */
data class TrackedApp(
    val id: String,
    val url: String,
    val sourceType: SourceType,
    val name: String,
    val author: String = "",
    val packageName: String? = null,
    val latestVersion: String? = null,
    val latestVersionCode: Long? = null,
    val latestApkUrl: String? = null,
    val latestNotes: String? = null,
    val latestReleaseDate: String? = null,
    val latestApkSize: Long? = null,
    val iconUrl: String? = null,
    /** Historical backup metadata only. Never use as evidence of a local installation. */
    val installedVersion: String? = null,
    val includePrereleases: Boolean = false,
    val versionRegex: String? = null,
    val apkFilterRegex: String? = null,
    val skipVersion: String? = null,
    val pinned: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    val lastCheckedAt: Long? = null,
    val lastError: String? = null,
    /** Track releases for information only; do not offer download/install in Obtain-Next. */
    val trackOnly: Boolean = false,
    /** Exclude from automatic and bulk checks; check only when explicitly requested. */
    val onDemandOnly: Boolean = false,
    /** Uppercase colon-separated SHA-256 signing cert hashes; null learns from the installed app. */
    val allowedSigningCertHashes: String? = null,
    /** Per-app minimum release age in days; null follows [Settings.minUpdateAgeDays]. */
    val minUpdateAgeDays: Int? = null,
    /** "source"|"releaseTitle"|"releaseDate"|"apk"|"pseudo"; null uses the default "source". */
    val versionSource: String? = null,
    /** "versionName"|"versionCode"|"off"; null uses the default "versionName". */
    val installedVersionMatch: String? = null,
    /** Exclude APKs matching [apkFilterRegex] instead of including only matches. */
    val apkFilterInvert: Boolean = false,
    /** Check older releases when the latest release has no compatible APK. */
    val fallbackToOlderReleases: Boolean = true,
    val consecutiveFailedChecks: Int = 0,
    val latestVersionChangedAt: Long? = null,
    val lastSuccessAt: Long? = null,
    val updateHealthDismissedVersion: String? = null,
    /** All compatible APK URLs resolved for the current release, in preference order. */
    val availableApkUrls: List<String> = emptyList(),
    val preferredApkIndex: Int = 0,
)

/** Result of resolving a source for an app. */
data class AppRelease(
    val version: String,
    /** Preferred download URL; null for a metadata-only release (e.g. a track-only check). */
    val apkUrl: String?,
    val name: String,
    val author: String,
    val packageName: String? = null,
    val versionCode: Long? = null,
    val notes: String? = null,
    val releaseDate: String? = null,
    val iconUrl: String? = null,
    val apkSize: Long? = null,
    /** All compatible APK URLs for this release, ordered by preference; [apkUrl] is the first. */
    val apkUrls: List<String> = emptyList(),
    val releaseDateEpoch: Long? = null,
    val isArchived: Boolean = false,
    val newerReleasesFilteredOut: Int = 0,
)

/** User settings (persisted as JSON). */
data class Settings(
    /** 0 = follow system, 1 = light, 2 = dark. Legacy Monet modes are normalized on load. */
    val themeMode: Int = 0,
    val checkOnLaunch: Boolean = true,
    val includePrereleasesDefault: Boolean = false,
    /** Use `su` + `pm install` for silent installation when root access is available. */
    val rootInstall: Boolean = false,
    /**
     * How downloaded APKs are handed to the device. Kept as a string so old/new builds and
     * backups degrade gracefully; use [InstallMethod.fromId] for the normalized value.
     * [rootInstall] is retained only as the legacy representation of [InstallMethod.ROOT].
     */
    val installMethod: String = InstallMethod.SYSTEM.id,
    /** Preferred third-party installer package; null means ask the user every time. */
    val thirdPartyInstallerPackage: String? = null,
    /** Enable glass blur effects on supported devices (Android 13+ runtime shaders). */
    val blurEnabled: Boolean = true,
    /** Appearance: use smooth (squircle) corners on cards and surfaces. */
    val smoothCorners: Boolean = true,
    /** Interface language tag: "system" (follow system), "zh-CN" or "en". */
    val language: String = "system",
    /** Opt in on this device only; never restored from an imported file. */
    val backgroundChecks: Boolean = false,
    /** Appearance: use the bottom navigation bar instead of the navigation rail on wide screens. */
    val wideScreenBottomBar: Boolean = false,
    /** Appearance: show a badge on the navigation entry when updates are available. */
    val showUpdateBadge: Boolean = true,
    /** Appearance: progressively blur the home top bar while scrolling (needs [blurEnabled]). */
    val topBarBlur: Boolean = true,
    /** Appearance: expand the home top bar title and collapse it as the list scrolls. */
    val topBarExpandable: Boolean = true,
    /** Appearance: use denser app cards on the home list. */
    val cardCompact: Boolean = false,
    /** Minimum age in days before a newly published release may be offered as an update. */
    val minUpdateAgeDays: Int = 0,
    /** Appearance: locally tint an app's detail page from the colors of its icon. */
    val matchAppIconColors: Boolean = false,
    /** Appearance: enable predictive back gesture transitions for in-app pages. */
    val predictiveBackEnabled: Boolean = true,
    /** Appearance: predictive back visual style ("miuix" or "aosp"). */
    val predictiveBackStyle: String = PredictiveBackStyle.MIUIX.id,
)

/** Visual style of the in-app predictive back animation. */
enum class PredictiveBackStyle(val id: String) {
    MIUIX("miuix"),
    AOSP("aosp");

    companion object {
        fun fromId(raw: String?): PredictiveBackStyle = entries.firstOrNull { it.id == raw } ?: MIUIX
    }
}

/** Supported APK installation backends. */
enum class InstallMethod(val id: String) {
    SYSTEM("system"),
    SHIZUKU("shizuku"),
    THIRD_PARTY("third_party"),
    ROOT("root");

    companion object {
        fun fromId(raw: String?): InstallMethod = entries.firstOrNull { it.id == raw } ?: SYSTEM
    }
}

/** Update state of a tracked app relative to what is installed on the device. */
enum class UpdateStatus { NOT_INSTALLED, UP_TO_DATE, UPDATE_AVAILABLE }

data class AppUiState(
    val app: TrackedApp,
    val installedVersion: String?,
    val status: UpdateStatus,
)

class SourceException(message: String) : Exception(message)
