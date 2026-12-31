package dev.bikram.obtainnext.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal fun JSONObject.intOrNull(key: String): Int? = when (val value = opt(key)) {
    is Number -> value.toInt()
    is String -> value.toIntOrNull()
    else -> null
}

internal fun JSONObject.stringListOrEmpty(key: String): List<String> =
    (opt(key) as? JSONArray)?.let { arr ->
        (0 until arr.length()).mapNotNull { i ->
            (arr.opt(i) as? String)?.let { cleanTextOrNull(it) }
        }
    } ?: emptyList()

/** JSON-backed persistence for tracked apps and settings. */
class AppStore private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("obtainx_store", Context.MODE_PRIVATE)

    private val _apps = MutableStateFlow(loadApps())
    val apps: StateFlow<List<TrackedApp>> = _apps

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<Settings> = _settings

    private val lock = Any()

    // ---------------------------------------------------------------- apps

    /** Recheck against the latest snapshot, including any additions during a fetch/import. */
    fun appendUnique(apps: List<TrackedApp>): Int = synchronized(lock) {
        val current = _apps.value
        val additions = uniqueApps(apps, current)
        if (additions.isNotEmpty()) saveApps(current + additions)
        additions.size
    }

    fun update(id: String, transform: (TrackedApp) -> TrackedApp) {
        synchronized(lock) {
            val current = _apps.value
            val idx = current.indexOfFirst { it.id == id }
            if (idx < 0) return
            val next = current.toMutableList()
            val changed = transform(next[idx])
            next[idx] = changed
            saveApps(next)
        }
    }

    fun remove(id: String) = synchronized(lock) {
        saveApps(_apps.value.filterNot { it.id == id })
    }

    // ------------------------------------------------------------ settings

    fun updateSettings(transform: (Settings) -> Settings) = synchronized(lock) {
        val next = transform(_settings.value)
        prefs.edit().putString(KEY_SETTINGS, settingsToJson(next).toString()).apply()
        _settings.value = next
    }

    // ------------------------------------------------------------ (de)ser

    private fun loadApps(): List<TrackedApp> {
        val raw = prefs.getString(KEY_APPS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { runCatching { appFromJson(it) }.getOrNull() }
            }
        }.getOrDefault(emptyList())
    }

    private fun loadSettings(): Settings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return Settings()
        return runCatching { settingsFromJson(JSONObject(raw)) }.getOrDefault(Settings())
    }

    private fun saveApps(apps: List<TrackedApp>) {
        val arr = JSONArray()
        apps.forEach { arr.put(appToJson(it)) }
        prefs.edit().putString(KEY_APPS, arr.toString()).apply()
        _apps.value = apps
    }

    companion object {
        private const val KEY_APPS = "apps_json"
        private const val KEY_SETTINGS = "settings_json"

        @Volatile private var instance: AppStore? = null

        fun get(context: Context): AppStore = instance ?: synchronized(this) {
            instance ?: AppStore(context.applicationContext).also { instance = it }
        }

        fun newId(): String = UUID.randomUUID().toString()

        internal fun uniqueApps(candidates: List<TrackedApp>, existing: List<TrackedApp>): List<TrackedApp> {
            fun key(url: String) = url.trim().trimEnd('/').lowercase()
            val seen = existing.mapTo(hashSetOf()) { key(it.url) }
            val ids = existing.mapTo(hashSetOf()) { it.id }
            return candidates.mapNotNull { app ->
                val urlKey = key(app.url)
                if (urlKey.isBlank() || !seen.add(urlKey)) return@mapNotNull null
                val id = if (app.id.isBlank() || !ids.add(app.id)) newId().also { ids.add(it) } else app.id
                app.copy(id = id, url = app.url.trim())
            }
        }

        // ------------------------------------------------------ app mapping

        fun appToJson(a: TrackedApp): JSONObject = JSONObject().apply {
            put("id", a.id)
            put("url", a.url)
            put("sourceType", a.sourceType.name)
            put("name", a.name)
            put("author", a.author)
            put("packageName", cleanTextOrNull(a.packageName) ?: JSONObject.NULL)
            put("latestVersion", cleanTextOrNull(a.latestVersion) ?: JSONObject.NULL)
            put("latestVersionCode", a.latestVersionCode ?: JSONObject.NULL)
            put("latestApkUrl", cleanTextOrNull(a.latestApkUrl) ?: JSONObject.NULL)
            put("latestNotes", a.latestNotes ?: JSONObject.NULL)
            put("latestReleaseDate", a.latestReleaseDate ?: JSONObject.NULL)
            put("latestApkSize", a.latestApkSize ?: JSONObject.NULL)
            put("iconUrl", a.iconUrl ?: JSONObject.NULL)
            put("installedVersion", cleanTextOrNull(a.installedVersion) ?: JSONObject.NULL)
            put("includePrereleases", a.includePrereleases)
            put("versionRegex", a.versionRegex ?: JSONObject.NULL)
            put("apkFilterRegex", a.apkFilterRegex ?: JSONObject.NULL)
            put("skipVersion", cleanTextOrNull(a.skipVersion) ?: JSONObject.NULL)
            put("pinned", a.pinned)
            put("addedAt", a.addedAt)
            put("lastCheckedAt", a.lastCheckedAt ?: JSONObject.NULL)
            put("lastError", a.lastError ?: JSONObject.NULL)
            put("trackOnly", a.trackOnly)
            put("onDemandOnly", a.onDemandOnly)
            put("allowedSigningCertHashes", a.allowedSigningCertHashes ?: JSONObject.NULL)
            put("minUpdateAgeDays", a.minUpdateAgeDays ?: JSONObject.NULL)
            put("versionSource", a.versionSource ?: JSONObject.NULL)
            put("installedVersionMatch", a.installedVersionMatch ?: JSONObject.NULL)
            put("apkFilterInvert", a.apkFilterInvert)
            put("fallbackToOlderReleases", a.fallbackToOlderReleases)
            put("consecutiveFailedChecks", a.consecutiveFailedChecks)
            put("latestVersionChangedAt", a.latestVersionChangedAt ?: JSONObject.NULL)
            put("lastSuccessAt", a.lastSuccessAt ?: JSONObject.NULL)
            put("updateHealthDismissedVersion", a.updateHealthDismissedVersion ?: JSONObject.NULL)
            put("availableApkUrls", JSONArray().apply { a.availableApkUrls.forEach { put(it) } })
            put("preferredApkIndex", a.preferredApkIndex)
        }

        private fun JSONObject.strOrNull(key: String): String? =
            (opt(key) as? String)?.takeIf { it.isNotEmpty() }

        private fun JSONObject.longOrNull(key: String): Long? =
            when (val value = opt(key)) {
                is Number -> value.toLong()
                is String -> value.toLongOrNull()
                else -> null
            }

        fun appFromJson(o: JSONObject): TrackedApp = TrackedApp(
            id = o.strOrNull("id") ?: newId(),
            url = o.strOrNull("url").orEmpty(),
            sourceType = runCatching {
                SourceType.valueOf(o.optString("sourceType", SourceType.HTML.name))
            }.getOrDefault(SourceType.HTML),
            name = o.strOrNull("name") ?: o.strOrNull("url").orEmpty(),
            author = o.strOrNull("author").orEmpty(),
            packageName = cleanTextOrNull(o.strOrNull("packageName")),
            latestVersion = cleanTextOrNull(o.strOrNull("latestVersion")),
            latestVersionCode = o.longOrNull("latestVersionCode"),
            latestApkUrl = cleanTextOrNull(o.strOrNull("latestApkUrl")),
            latestNotes = o.strOrNull("latestNotes"),
            latestReleaseDate = o.strOrNull("latestReleaseDate"),
            latestApkSize = o.longOrNull("latestApkSize"),
            iconUrl = cleanTextOrNull(o.strOrNull("iconUrl")),
            installedVersion = cleanTextOrNull(o.strOrNull("installedVersion")),
            includePrereleases = o.optBoolean("includePrereleases", false),
            versionRegex = o.strOrNull("versionRegex"),
            apkFilterRegex = o.strOrNull("apkFilterRegex"),
            skipVersion = cleanTextOrNull(o.strOrNull("skipVersion")),
            pinned = o.optBoolean("pinned", false),
            addedAt = o.optLong("addedAt", System.currentTimeMillis()),
            lastCheckedAt = o.longOrNull("lastCheckedAt"),
            lastError = o.strOrNull("lastError"),
            trackOnly = o.optBoolean("trackOnly", false),
            onDemandOnly = o.optBoolean("onDemandOnly", false),
            allowedSigningCertHashes = cleanTextOrNull(o.strOrNull("allowedSigningCertHashes")),
            minUpdateAgeDays = o.intOrNull("minUpdateAgeDays")?.coerceAtLeast(0),
            versionSource = cleanTextOrNull(o.strOrNull("versionSource")),
            installedVersionMatch = cleanTextOrNull(o.strOrNull("installedVersionMatch")),
            apkFilterInvert = o.optBoolean("apkFilterInvert", false),
            fallbackToOlderReleases = o.optBoolean("fallbackToOlderReleases", true),
            consecutiveFailedChecks = o.optInt("consecutiveFailedChecks", 0).coerceAtLeast(0),
            latestVersionChangedAt = o.longOrNull("latestVersionChangedAt"),
            lastSuccessAt = o.longOrNull("lastSuccessAt"),
            updateHealthDismissedVersion = cleanTextOrNull(o.strOrNull("updateHealthDismissedVersion")),
            availableApkUrls = o.stringListOrEmpty("availableApkUrls"),
            preferredApkIndex = o.optInt("preferredApkIndex", 0).coerceAtLeast(0),
        )

        // ------------------------------------------------- settings mapping

        fun settingsToJson(s: Settings): JSONObject = JSONObject().apply {
            val method = InstallMethod.fromId(s.installMethod)
            put("themeMode", normalizeThemeMode(s.themeMode))
            put("checkOnLaunch", s.checkOnLaunch)
            put("includePrereleasesDefault", s.includePrereleasesDefault)
            // Keep rootInstall in sync for builds that only understand the legacy root switch.
            put("rootInstall", method == InstallMethod.ROOT)
            put("installMethod", method.id)
            put("thirdPartyInstallerPackage", s.thirdPartyInstallerPackage ?: JSONObject.NULL)
            put("backgroundChecks", s.backgroundChecks)
            put("blurEnabled", s.blurEnabled)
            put("smoothCorners", s.smoothCorners)
            put("language", AppStrings.normalizeLanguage(s.language))
            put("wideScreenBottomBar", s.wideScreenBottomBar)
            put("showUpdateBadge", s.showUpdateBadge)
            put("topBarBlur", s.topBarBlur)
            put("topBarExpandable", s.topBarExpandable)
            put("cardCompact", s.cardCompact)
            put("minUpdateAgeDays", s.minUpdateAgeDays)
            put("matchAppIconColors", s.matchAppIconColors)
            put("predictiveBackEnabled", s.predictiveBackEnabled)
            put("predictiveBackStyle", PredictiveBackStyle.fromId(s.predictiveBackStyle).id)
        }

        /** Maps legacy Monet theme modes (3/4/5) to follow-system/light/dark and drops unknown values. */
        fun normalizeThemeMode(raw: Int): Int = when (raw) {
            1, 4 -> 1
            2, 5 -> 2
            else -> 0
        }

        fun settingsFromJson(o: JSONObject): Settings {
            // Older versions only stored the boolean root switch. A present installMethod always
            // wins; otherwise migrate rootInstall=true to the explicit root backend.
            val method = if (o.has("installMethod")) {
                InstallMethod.fromId(o.optString("installMethod"))
            } else if (o.optBoolean("rootInstall", false)) {
                InstallMethod.ROOT
            } else {
                InstallMethod.SYSTEM
            }
            return Settings(
                themeMode = normalizeThemeMode(o.optInt("themeMode", 0)),
                checkOnLaunch = o.optBoolean("checkOnLaunch", true),
                includePrereleasesDefault = o.optBoolean("includePrereleasesDefault", false),
                rootInstall = method == InstallMethod.ROOT,
                installMethod = method.id,
                thirdPartyInstallerPackage = cleanTextOrNull(o.strOrNull("thirdPartyInstallerPackage")),
                backgroundChecks = o.optBoolean("backgroundChecks", false),
                blurEnabled = o.optBoolean("blurEnabled", true),
                smoothCorners = o.optBoolean("smoothCorners", true),
                language = AppStrings.normalizeLanguage(o.optString("language", "system")),
                wideScreenBottomBar = o.optBoolean("wideScreenBottomBar", false),
                showUpdateBadge = o.optBoolean("showUpdateBadge", true),
                topBarBlur = o.optBoolean("topBarBlur", true),
                topBarExpandable = o.optBoolean("topBarExpandable", true),
                cardCompact = o.optBoolean("cardCompact", false),
                minUpdateAgeDays = o.optInt("minUpdateAgeDays", 0).coerceAtLeast(0),
                matchAppIconColors = o.optBoolean("matchAppIconColors", false),
                predictiveBackEnabled = o.optBoolean("predictiveBackEnabled", true),
                predictiveBackStyle = PredictiveBackStyle.fromId(
                    o.strOrNull("predictiveBackStyle"),
                ).id,
            )
        }
    }
}
