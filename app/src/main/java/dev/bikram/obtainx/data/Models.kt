package dev.bikram.obtainx.data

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
    val installedVersion: String? = null,
    val includePrereleases: Boolean = false,
    val versionRegex: String? = null,
    val apkFilterRegex: String? = null,
    val skipVersion: String? = null,
    val pinned: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    val lastCheckedAt: Long? = null,
    val lastError: String? = null,
)

/** Result of resolving a source for an app. */
data class AppRelease(
    val version: String,
    val apkUrl: String,
    val name: String,
    val author: String,
    val packageName: String? = null,
    val versionCode: Long? = null,
    val notes: String? = null,
    val releaseDate: String? = null,
    val iconUrl: String? = null,
    val apkSize: Long? = null,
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
    /** Interface language tag: "system" (follow system), "zh-CN" or "en". */
    val language: String = "system",
    /** Opt in on this device only; never restored from an imported file. */
    val backgroundChecks: Boolean = false,
    /** Home list ordering; see [AppSort]. Unknown stored values fall back to [AppSort.DEFAULT]. */
    val sortMode: String = AppSort.DEFAULT.id,
)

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
