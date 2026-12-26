package dev.bikram.obtainnext.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** Offline codec: no store access, network requests, or changes to device preferences. */
object BackupCodec {
    data class Decoded(val apps: List<TrackedApp>, val settings: Settings?)

    /** Full-fidelity section written by Obtain-Next. */
    const val FULL_RECORDS_KEY = "obtainNext"

    /** Full-fidelity section written by ObtainX-Miuix builds; still read for old backups. */
    const val LEGACY_FULL_RECORDS_KEY = "obtainxMiuix"

    fun encode(apps: List<TrackedApp>, settings: Settings): String {
        val compatible = JSONArray()
        val full = JSONArray()
        apps.forEach { app ->
            compatible.put(compatibleApp(app))
            full.put(AppStore.appToJson(app))
        }
        val portable = AppStore.settingsToJson(settings).apply {
            remove("rootInstall")
            remove("installMethod")
            remove("thirdPartyInstallerPackage")
            remove("backgroundChecks")
        }
        return JSONObject().apply {
            put("apps", compatible)
            put("settings", portable)
            put(FULL_RECORDS_KEY, JSONObject().put("version", 1).put("apps", full))
        }.toString(2)
    }

    private fun compatibleApp(app: TrackedApp): JSONObject {
        val apks = JSONArray()
        cleanTextOrNull(app.latestApkUrl)?.let { url ->
            apks.put(JSONArray().put(url).put("${app.name}.apk"))
        }
        val additional = JSONObject().apply {
            put("includePrereleases", app.includePrereleases)
            app.versionRegex?.let { put("versionExtractionRegEx", it) }
            app.apkFilterRegex?.let { put("apkFilterRegEx", it) }
            cleanTextOrNull(app.packageName)?.let { put("appId", it) }
            put("trackOnly", app.trackOnly)
            app.minUpdateAgeDays?.let { put("minUpdateAgeDays", it) }
            put("apkFilterInvert", app.apkFilterInvert)
            put("fallbackToOlderReleases", app.fallbackToOlderReleases)
            app.versionSource?.let { put("versionSource", it) }
            app.installedVersionMatch?.let { put("installedVersionMatch", it) }
            app.allowedSigningCertHashes?.let { put("allowedSigningCertHashes", it) }
        }
        return JSONObject().apply {
            put("id", app.id)
            put("url", app.url)
            put("author", app.author)
            put("name", app.name)
            put("installedVersion", cleanTextOrNull(app.installedVersion) ?: JSONObject.NULL)
            put("latestVersion", cleanTextOrNull(app.latestVersion) ?: JSONObject.NULL)
            put("apkUrls", apks.toString())
            put("additionalSettings", additional.toString())
            put("pinned", app.pinned)
            put("changeLog", app.latestNotes ?: JSONObject.NULL)
            cleanTextOrNull(app.iconUrl)?.let { put("iconUrl", it) }
        }
    }

    /** Prefer our full records; also support an Obtainium object or a bare app array. */
    fun decode(text: String, existing: List<TrackedApp>): Decoded {
        val parser = JSONTokener(text.removePrefix("\uFEFF"))
        val value = parser.nextValue()
        if (parser.nextClean() != '\u0000') throw JSONException("Unexpected data after backup")
        val root = value as? JSONObject
        val full = root?.optJSONObject(FULL_RECORDS_KEY)?.optJSONArray("apps")
            ?: root?.optJSONObject(LEGACY_FULL_RECORDS_KEY)?.optJSONArray("apps")
        val records = full ?: root?.optJSONArray("apps") ?: (value as? JSONArray)
            ?: throw JSONException("Missing apps array")
        val candidates = (0 until records.length()).mapNotNull { index ->
            val record = records.optJSONObject(index) ?: return@mapNotNull null
            val url = cleanTextOrNull(record.text("url")) ?: return@mapNotNull null
            if (full != null) {
                AppStore.appFromJson(record).copy(id = AppStore.newId(), url = url)
            } else {
                compatibleAppFromJson(record, url)
            }
        }
        val settings = root?.optJSONObject("settings")
            ?.takeIf { it.optInt("themeMode", -1) in 0..5 }
            ?.let {
                AppStore.settingsFromJson(it).copy(
                    rootInstall = false,
                    installMethod = InstallMethod.SYSTEM.id,
                    thirdPartyInstallerPackage = null,
                    backgroundChecks = false,
                )
            }
        return Decoded(AppStore.uniqueApps(candidates, existing), settings)
    }

    // JSONObject.optString turns a JSON null into the literal "null" on Android.
    private fun JSONObject.text(key: String): String? = (opt(key) as? String)?.takeIf { it.isNotBlank() }

    private fun compatibleAppFromJson(record: JSONObject, url: String): TrackedApp {
        // Legacy exports sometimes encode the nested JSON as strings.
        val additional = record.optJSONObject("additionalSettings")
            ?: record.text("additionalSettings")?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: JSONObject()
        val apks = record.optJSONArray("apkUrls")
            ?: record.text("apkUrls")?.let { runCatching { JSONArray(it) }.getOrNull() }
        val apkUrl = when (val first = apks?.opt(0)) {
            is JSONArray -> first.opt(0) as? String
            is JSONObject -> first.text("url")
            is String -> first
            else -> null
        }
        return TrackedApp(
            id = AppStore.newId(),
            url = url,
            sourceType = SourceResolver.detectSource(url),
            name = record.text("name") ?: url,
            author = record.text("author").orEmpty(),
            packageName = cleanTextOrNull(additional.text("appId")) ?: cleanTextOrNull(record.text("packageName")),
            latestVersion = cleanTextOrNull(record.text("latestVersion")),
            latestApkUrl = cleanTextOrNull(apkUrl),
            latestNotes = record.text("changeLog"),
            iconUrl = cleanTextOrNull(record.text("iconUrl")),
            installedVersion = cleanTextOrNull(record.text("installedVersion")),
            includePrereleases = additional.optBoolean("includePrereleases", false),
            versionRegex = additional.text("versionExtractionRegEx"),
            apkFilterRegex = additional.text("apkFilterRegEx"),
            pinned = record.optBoolean("pinned", false),
            trackOnly = additional.optBoolean("trackOnly", false),
            allowedSigningCertHashes = cleanTextOrNull(additional.text("allowedSigningCertHashes")),
            minUpdateAgeDays = additional.intOrNull("minUpdateAgeDays")?.coerceAtLeast(0),
            versionSource = cleanTextOrNull(additional.text("versionSource")),
            installedVersionMatch = cleanTextOrNull(additional.text("installedVersionMatch")),
            apkFilterInvert = additional.optBoolean("apkFilterInvert", false),
            fallbackToOlderReleases = additional.optBoolean("fallbackToOlderReleases", true),
        )
    }
}
