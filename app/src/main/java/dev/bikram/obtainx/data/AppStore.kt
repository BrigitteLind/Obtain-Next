package dev.bikram.obtainx.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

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
            next[idx] = changed.copy(categories = Categories.normalize(changed.categories))
            saveApps(next)
        }
    }

    fun remove(id: String) = synchronized(lock) {
        saveApps(_apps.value.filterNot { it.id == id })
    }

    fun renameCategory(oldName: String, newName: String) = updateCategories { app ->
        Categories.rename(app.categories, oldName.trim(), newName)
    }

    fun deleteCategory(name: String) = setCategoryMembers(name, emptySet())

    fun setCategoryMembers(name: String, appIds: Set<String>) {
        val label = name.trim().ifEmpty { return }
        updateCategories { app -> Categories.setMember(app.categories, label, app.id in appIds) }
    }

    private fun updateCategories(transform: (TrackedApp) -> List<String>) = synchronized(lock) {
        val current = _apps.value
        val next = current.map { app ->
            val names = transform(app)
            if (names == app.categories) app else app.copy(categories = names)
        }
        if (next != current) saveApps(next)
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
                app.copy(id = id, url = app.url.trim(), categories = Categories.normalize(app.categories))
            }
        }

        // ------------------------------------------------------ app mapping

        fun appToJson(a: TrackedApp): JSONObject = JSONObject().apply {
            put("id", a.id)
            put("url", a.url)
            put("sourceType", a.sourceType.name)
            put("name", a.name)
            put("author", a.author)
            put("packageName", a.packageName ?: JSONObject.NULL)
            put("latestVersion", a.latestVersion ?: JSONObject.NULL)
            put("latestVersionCode", a.latestVersionCode ?: JSONObject.NULL)
            put("latestApkUrl", a.latestApkUrl ?: JSONObject.NULL)
            put("latestNotes", a.latestNotes ?: JSONObject.NULL)
            put("latestReleaseDate", a.latestReleaseDate ?: JSONObject.NULL)
            put("latestApkSize", a.latestApkSize ?: JSONObject.NULL)
            put("iconUrl", a.iconUrl ?: JSONObject.NULL)
            put("installedVersion", a.installedVersion ?: JSONObject.NULL)
            put("includePrereleases", a.includePrereleases)
            put("versionRegex", a.versionRegex ?: JSONObject.NULL)
            put("apkFilterRegex", a.apkFilterRegex ?: JSONObject.NULL)
            put("skipVersion", a.skipVersion ?: JSONObject.NULL)
            put("pinned", a.pinned)
            val labels = Categories.normalize(a.categories)
            put("categories", JSONArray(labels))
            put("category", labels.firstOrNull() ?: JSONObject.NULL) // Older ObtainX readers
            put("addedAt", a.addedAt)
            put("lastCheckedAt", a.lastCheckedAt ?: JSONObject.NULL)
            put("lastError", a.lastError ?: JSONObject.NULL)
        }

        private fun JSONObject.strOrNull(key: String): String? =
            (opt(key) as? String)?.takeIf { it.isNotEmpty() }

        private fun JSONObject.longOrNull(key: String): Long? =
            opt(key)?.toString()?.toLongOrNull()

        internal fun categoriesFromJson(o: JSONObject): List<String> {
            val array = o.optJSONArray("categories")
            val names = if (array == null) listOfNotNull(o.strOrNull("category")) else {
                (0 until array.length()).mapNotNull { array.opt(it) as? String }
            }
            return Categories.normalize(names)
        }

        fun appFromJson(o: JSONObject): TrackedApp = TrackedApp(
            id = o.strOrNull("id") ?: newId(),
            url = o.strOrNull("url").orEmpty(),
            sourceType = runCatching {
                SourceType.valueOf(o.optString("sourceType", SourceType.HTML.name))
            }.getOrDefault(SourceType.HTML),
            name = o.strOrNull("name") ?: o.strOrNull("url").orEmpty(),
            author = o.strOrNull("author").orEmpty(),
            packageName = o.strOrNull("packageName"),
            latestVersion = o.strOrNull("latestVersion"),
            latestVersionCode = o.longOrNull("latestVersionCode"),
            latestApkUrl = o.strOrNull("latestApkUrl"),
            latestNotes = o.strOrNull("latestNotes"),
            latestReleaseDate = o.strOrNull("latestReleaseDate"),
            latestApkSize = o.longOrNull("latestApkSize"),
            iconUrl = o.strOrNull("iconUrl"),
            installedVersion = o.strOrNull("installedVersion"),
            includePrereleases = o.optBoolean("includePrereleases", false),
            versionRegex = o.strOrNull("versionRegex"),
            apkFilterRegex = o.strOrNull("apkFilterRegex"),
            skipVersion = o.strOrNull("skipVersion"),
            pinned = o.optBoolean("pinned", false),
            categories = categoriesFromJson(o),
            addedAt = o.optLong("addedAt", System.currentTimeMillis()),
            lastCheckedAt = o.longOrNull("lastCheckedAt"),
            lastError = o.strOrNull("lastError"),
        )

        // ------------------------------------------------- settings mapping

        fun settingsToJson(s: Settings): JSONObject = JSONObject().apply {
            put("themeMode", s.themeMode)
            put("paletteStyle", s.paletteStyle)
            put("keyColorIndex", s.keyColorIndex)
            put("checkOnLaunch", s.checkOnLaunch)
            put("includePrereleasesDefault", s.includePrereleasesDefault)
            put("rootInstall", s.rootInstall)
            put("backgroundChecks", s.backgroundChecks)
            put("blurEnabled", s.blurEnabled)
            put("language", AppStrings.normalizeLanguage(s.language))
        }

        fun settingsFromJson(o: JSONObject): Settings = Settings(
            themeMode = o.optInt("themeMode", 0),
            paletteStyle = o.optInt("paletteStyle", 0),
            keyColorIndex = o.optInt("keyColorIndex", 0),
            checkOnLaunch = o.optBoolean("checkOnLaunch", true),
            includePrereleasesDefault = o.optBoolean("includePrereleasesDefault", false),
            rootInstall = o.optBoolean("rootInstall", false),
            backgroundChecks = o.optBoolean("backgroundChecks", false),
            blurEnabled = o.optBoolean("blurEnabled", true),
            language = AppStrings.normalizeLanguage(o.optString("language", "system")),
        )
    }
}
