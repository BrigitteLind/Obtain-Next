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
    val categories: List<String> = emptyList(),
    val addedAt: Long = System.currentTimeMillis(),
    val lastCheckedAt: Long? = null,
    val lastError: String? = null,
)

/** Category names are user labels, not a delimited string. Keep the first occurrence and order. */
internal object Categories {
    fun normalize(names: List<String>): List<String> = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun rename(names: List<String>, oldName: String, newName: String): List<String> {
        if (newName.isBlank() || oldName !in names) return names
        return normalize(names.map { if (it == oldName) newName else it })
    }

    fun setMember(names: List<String>, name: String, member: Boolean): List<String> = when {
        member && name !in names -> names + name
        !member && name in names -> names - name
        else -> names
    }
}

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
    val themeMode: Int = 0,
    val paletteStyle: Int = 0,
    val keyColorIndex: Int = 0,
    val checkOnLaunch: Boolean = true,
    val includePrereleasesDefault: Boolean = false,
    /** Use `su` + `pm install` for silent installation when root access is available. */
    val rootInstall: Boolean = false,
    /** Enable glass blur effects on supported devices (Android 13+ runtime shaders). */
    val blurEnabled: Boolean = true,
    /** Interface language tag: "system" (follow system), "zh-CN" or "en". */
    val language: String = "system",
    /** Opt in on this device only; never restored from an imported file. */
    val backgroundChecks: Boolean = false,
)

/** Update state of a tracked app relative to what is installed on the device. */
enum class UpdateStatus { NOT_INSTALLED, UP_TO_DATE, UPDATE_AVAILABLE }

data class AppUiState(
    val app: TrackedApp,
    val installedVersion: String?,
    val status: UpdateStatus,
)

class SourceException(message: String) : Exception(message)
