package dev.bikram.obtainnext.data

import dev.bikram.obtainnext.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object HttpClient {
    const val USER_AGENT = "Obtain-Next/v4"
    const val GITHUB_ACCEPT = "application/vnd.github+json"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }
}

/** Resolves release metadata (version, APK link, notes...) from the supported sources. */
object SourceResolver {

    private val GITHUB_RE = Regex("^https?://(?:www\\.)?github\\.com/([a-z0-9_-]+)/([a-z0-9_.-]+)(?=[/?#]|$)", RegexOption.IGNORE_CASE)
    private val GITLAB_RE = Regex("^https?://(?:www\\.)?gitlab\\.com/(.+?)(?:/-/.*)?$", RegexOption.IGNORE_CASE)
    private val CODEBERG_RE = Regex("^https?://(?:www\\.)?codeberg\\.org/([^/]+)/([^/?#]+)", RegexOption.IGNORE_CASE)
    private val FDROID_RE = Regex("^https?://(?:www\\.)?f-droid\\.org/(?:[a-z]{2}/)?packages/([A-Za-z0-9_.]+)", RegexOption.IGNORE_CASE)
    private val PACKAGE_RE = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")

    fun detectSource(rawUrl: String): SourceType {
        val url = rawUrl.trim()
        return when {
            GITHUB_RE.containsMatchIn(url) -> SourceType.GITHUB
            CODEBERG_RE.containsMatchIn(url) -> SourceType.CODEBERG
            GITLAB_RE.containsMatchIn(url) && !url.contains("gitlab.com/explore", true) -> SourceType.GITLAB
            FDROID_RE.containsMatchIn(url) || PACKAGE_RE.matches(url) -> SourceType.FDROID
            url.substringBefore('?').endsWith(".apk", ignoreCase = true) || url.contains(".apk?", true) -> SourceType.DIRECT_APK
            else -> SourceType.HTML
        }
    }

    /** Human readable source preview used by the Add screen before fetching. */
    fun describeSource(rawUrl: String): String? {
        val url = rawUrl.trim()
        if (url.isEmpty()) return null
        return when (detectSource(url)) {
            SourceType.GITHUB -> "GitHub Releases"
            SourceType.FDROID -> "F-Droid"
            SourceType.GITLAB -> "GitLab Releases"
            SourceType.CODEBERG -> "Codeberg Releases"
            SourceType.DIRECT_APK -> "Direct APK link"
            SourceType.HTML -> "HTML page"
        }
    }

    suspend fun fetch(app: TrackedApp, githubToken: String? = null): AppRelease = withContext(Dispatchers.IO) {
        resolve(app, HttpClient.client, githubToken)
    }

    /** Synchronous entry point so offline fixtures exercise the same requests and parsers. */
    internal fun resolve(app: TrackedApp, client: OkHttpClient, githubToken: String? = null): AppRelease = try {
        when (app.sourceType) {
            SourceType.GITHUB -> client.fetchGitHub(app, githubToken)
            SourceType.FDROID -> client.fetchFdroid(app)
            SourceType.GITLAB -> client.fetchGitLab(app)
            SourceType.CODEBERG -> client.fetchCodeberg(app)
            SourceType.DIRECT_APK -> client.fetchDirectApk(app)
            SourceType.HTML -> client.fetchHtml(app)
        }
    } catch (_: JSONException) {
        // JSON exceptions can contain the raw response. Do not persist it in lastError.
        throw SourceException(AppStrings.get(R.string.err_invalid_source_response))
    }

    // ------------------------------------------------------------- HTTP

    /** Only the exact GitHub API origin may ever receive the bearer token. */
    private fun HttpUrl.isTrustedGitHubApi(): Boolean =
        isHttps && host == "api.github.com" && port == 443 && username.isEmpty() && password.isEmpty()

    /** GitHub answers 301/308 for renamed or transferred repositories. */
    private val GITHUB_API_REDIRECT_CODES = setOf(301, 308)
    private const val MAX_GITHUB_API_REDIRECTS = 3

    /** Authorization is opt-in for release lookups, never inferred from a pasted URL. */
    internal fun githubRequest(client: OkHttpClient, target: HttpUrl, token: String?): Pair<OkHttpClient, Request> {
        val request = Request.Builder().url(target)
            .header("User-Agent", HttpClient.USER_AGENT)
            .header("Accept", HttpClient.GITHUB_ACCEPT)
        val value = if (target.isTrustedGitHubApi()) normalizedGitHubToken(token) else null
        if (value == null) return client to request.build()
        // Never let the HTTP client follow a redirect with credentials; getGitHubApi follows
        // only vetted same-origin hops manually, rebuilding each request through this function.
        val authenticated = client.newBuilder().followRedirects(false).followSslRedirects(false).build()
        return authenticated to request.header("Authorization", "Bearer $value").build()
    }

    private fun OkHttpClient.get(url: String, githubApi: Boolean = false, githubToken: String? = null): String {
        val target = url.toHttpUrlOrNull() ?: throw SourceException(AppStrings.get(R.string.err_invalid_url))
        return try {
            if (githubApi) getGitHubApi(target, githubToken)
            else newCall(Request.Builder().url(target).header("User-Agent", HttpClient.USER_AGENT).build())
                .execute().use { resp -> handleResponse(url, resp) }
        } catch (e: SourceException) {
            throw e
        } catch (e: Exception) {
            val detail = if (githubApi) null else e.message
            throw SourceException(AppStrings.get(R.string.err_network, detail ?: AppStrings.get(R.string.err_request_failed_generic)))
        }
    }

    /**
     * The authenticated client disables automatic redirects, so a renamed repository's
     * 301/308 to another api.github.com path would otherwise fail the release lookup.
     * Follow those hops manually: a small bounded number of them, only when the Location
     * resolves back to the exact trusted GitHub API origin, and only for a request that
     * actually carried the bearer token. Every hop is rebuilt through [githubRequest],
     * which is the single place that attaches Authorization. Anything else keeps the
     * existing error and is never requested.
     */
    private fun OkHttpClient.getGitHubApi(target: HttpUrl, githubToken: String?): String {
        var current = target
        var redirects = 0
        val visited = HashSet<String>()
        visited.add(current.toString())
        while (true) {
            val (client, request) = githubRequest(this, current, githubToken)
            val authenticated = request.header("Authorization") != null
            client.newCall(request).execute().use { resp ->
                val followable = authenticated && resp.code in GITHUB_API_REDIRECT_CODES
                if (!followable) return handleResponse(current.toString(), resp)
                val next = resp.header("Location")?.let { location ->
                    runCatching { current.resolve(location) }.getOrNull()
                }
                if (next == null || !next.isTrustedGitHubApi() ||
                    redirects >= MAX_GITHUB_API_REDIRECTS || !visited.add(next.toString())
                ) {
                    return handleResponse(current.toString(), resp)
                }
                redirects++
                current = next
            }
        }
    }

    private fun handleResponse(url: String, resp: Response): String {
        if (resp.isSuccessful) return resp.body?.string() ?: ""
        val code = resp.code
        val remaining = resp.header("X-RateLimit-Remaining")
        val msg = when {
            code == 404 -> AppStrings.get(R.string.err_not_found_404, url)
            (code == 403 || code == 429) && remaining == "0" ->
                AppStrings.get(R.string.err_rate_limit)
            code == 403 || code == 401 -> AppStrings.get(R.string.err_access_denied, code)
            code == 429 -> AppStrings.get(R.string.err_too_many_requests)
            else -> AppStrings.get(R.string.err_request_failed, code, url)
        }
        throw SourceException(msg)
    }

    /** org.json's optString turns JSON null into the literal "null"; this avoids that. */
    private fun JSONObject.s(key: String): String = if (isNull(key)) "" else optString(key)

    private fun applyVersionRegex(raw: String, regex: String?): String {
        if (regex.isNullOrBlank()) return raw
        val pattern = try {
            Regex(regex)
        } catch (e: Exception) {
            throw SourceException(AppStrings.get(R.string.err_invalid_version_regex, e.message ?: ""))
        }
        val match = pattern.find(raw) ?: return raw
        return match.groupValues.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: match.value
    }

    private fun matchesApkFilter(name: String, regex: String?): Boolean {
        if (regex.isNullOrBlank()) return true
        return try {
            Regex(regex, RegexOption.IGNORE_CASE).containsMatchIn(name)
        } catch (e: Exception) {
            throw SourceException(AppStrings.get(R.string.err_invalid_apk_filter_regex, e.message ?: ""))
        }
    }

    private fun scoreApk(name: String): Int {
        val n = name.lowercase()
        var s = 0
        if (n.contains("arm64") || n.contains("aarch64") || n.contains("arm64-v8a")) s += 100
        if (n.contains("universal") || n.contains("noarch") || n.contains("all")) s += 60
        if (n.contains("armeabi") || n.contains("armv7") || n.contains("arm-v7") ||
            Regex("(^|[^a-z0-9])arm([^a-z0-9]|$)").containsMatchIn(n)
        ) s -= 50
        if (n.contains("x86") || n.contains("x64")) s -= 80
        if (n.contains("debug")) s -= 20
        return s
    }

    private data class Apk(val name: String, val url: String, val size: Long? = null)

    private fun chooseApk(candidates: List<Apk>, filter: String?): Apk? = candidates.asSequence()
        .filter { it.name.substringBefore('?').endsWith(".apk", ignoreCase = true) }
        .filter { it.url.toHttpUrlOrNull() != null && matchesApkFilter(it.name, filter) }
        .maxByOrNull { scoreApk(it.name) }

    // ----------------------------------------------------------- GitHub

    private fun OkHttpClient.fetchGitHub(app: TrackedApp, token: String?): AppRelease {
        val m = GITHUB_RE.find(app.url.trim()) ?: throw SourceException(AppStrings.get(R.string.err_invalid_github_url))
        val owner = m.groupValues[1]
        val repo = m.groupValues[2].removeSuffix(".git")
        if (repo.isEmpty() || repo == "." || repo == "..") throw SourceException(AppStrings.get(R.string.err_invalid_github_url))
        val api = "https://api.github.com/repos/$owner/$repo/releases?per_page=50"
        val json = JSONArray(get(api, githubApi = true, githubToken = token))
        if (json.length() == 0) throw SourceException(AppStrings.get(R.string.err_no_releases, "$owner/$repo"))

        fun date(release: JSONObject) = release.s("published_at").ifBlank { release.s("created_at") }
        val releases = (0 until json.length()).mapNotNull { json.optJSONObject(it) }
            .filter { !it.optBoolean("draft", false) && (app.includePrereleases || !it.optBoolean("prerelease", false)) }
            .sortedByDescending { date(it) }

        for (rel in releases) {
            val tag = rel.s("tag_name").takeIf { it.isNotBlank() } ?: continue
            val assetsArr = rel.optJSONArray("assets") ?: continue
            val assets = (0 until assetsArr.length()).mapNotNull { j ->
                val a = assetsArr.optJSONObject(j) ?: return@mapNotNull null
                val name = a.s("name")
                val url = a.s("browser_download_url")
                Apk(name, url, a.optLong("size").takeIf { it > 0 })
            }
            val apk = chooseApk(assets, app.apkFilterRegex) ?: continue
            return AppRelease(
                version = applyVersionRegex(tag, app.versionRegex),
                apkUrl = apk.url,
                name = repo,
                author = owner,
                notes = rel.s("body").takeIf { it.isNotBlank() },
                releaseDate = date(rel).take(10).takeIf { it.isNotBlank() },
                iconUrl = "https://github.com/$owner.png?size=200",
                apkSize = apk.size,
            )
        }
        throw SourceException(AppStrings.get(R.string.err_no_matching_apk, "$owner/$repo"))
    }

    // ---------------------------------------------------------- F-Droid

    private fun OkHttpClient.fetchFdroid(app: TrackedApp): AppRelease {
        val raw = app.url.trim()
        val pkg = FDROID_RE.find(raw)?.groupValues?.get(1) ?: raw.takeIf { PACKAGE_RE.matches(it) }
            ?: throw SourceException(AppStrings.get(R.string.err_invalid_fdroid))
        val json = JSONObject(get("https://f-droid.org/api/v1/packages/$pkg"))
        val packages = json.optJSONArray("packages") ?: JSONArray()
        if (packages.length() == 0) throw SourceException(AppStrings.get(R.string.err_fdroid_not_found, pkg))

        val suggested = json.optLong("suggestedVersionCode", -1L)
        var bestCode = -1L
        var bestName = ""
        var suggestedName: String? = null
        for (i in 0 until packages.length()) {
            val p = packages.optJSONObject(i) ?: continue
            val code = p.optLong("versionCode", -1L)
            if (code == suggested) suggestedName = p.s("versionName")
            if (code > bestCode) {
                bestCode = code
                bestName = p.s("versionName")
            }
        }
        if (bestCode < 0) throw SourceException(AppStrings.get(R.string.err_fdroid_not_found, pkg))
        if (suggested > 0 && suggestedName != null) {
            bestCode = suggested
            bestName = suggestedName
        }
        val version = bestName.ifBlank { bestCode.toString() }

        // Display name + release notes from the package page (best effort).
        var name = pkg
        var notes: String? = null
        var iconUrl: String? = "https://f-droid.org/repo/icons-640/$pkg.png"
        runCatching {
            val html = get("https://f-droid.org/en/packages/$pkg/")
            val og = Regex("""property=["']og:title["']\s+content=["']([^"']+)["']""").find(html)?.groupValues?.get(1)
            val title = og ?: Regex("""<title>([^<]+)</title>""").find(html)?.groupValues?.get(1)
            title?.substringBefore(" | ")?.trim()?.takeIf { it.isNotBlank() }?.let { name = it }
            Regex("""property=["']og:image["']\s+content=["']([^"']+)["']""").find(html)?.groupValues?.get(1)?.let {
                if (it.startsWith("http")) iconUrl = it
            }
            notes = Regex("""<div[^>]*class=["'][^"']*package-description[^"']*["'][^>]*>([\s\S]*?)</div>""")
                .find(html)?.groupValues?.get(1)?.let { stripHtml(it) }?.takeIf { it.isNotBlank() }
        }

        return AppRelease(
            version = version,
            apkUrl = "https://f-droid.org/repo/${pkg}_$bestCode.apk",
            name = name,
            author = "F-Droid",
            packageName = pkg,
            versionCode = bestCode,
            notes = notes,
            releaseDate = null,
            iconUrl = iconUrl,
            apkSize = null,
        )
    }

    // ----------------------------------------------------------- GitLab

    private fun OkHttpClient.fetchGitLab(app: TrackedApp): AppRelease {
        val m = GITLAB_RE.find(app.url.trim()) ?: throw SourceException(AppStrings.get(R.string.err_invalid_gitlab_url))
        val path = m.groupValues[1].trim('/').removeSuffix(".git")
        if (path.isBlank()) throw SourceException(AppStrings.get(R.string.err_invalid_gitlab_url))
        val encoded = URLEncoder.encode(path, "UTF-8")
        val arr = JSONArray(get("https://gitlab.com/api/v4/projects/$encoded/releases?per_page=30"))
        if (arr.length() == 0) throw SourceException(AppStrings.get(R.string.err_no_releases, path))

        for (i in 0 until arr.length()) {
            val rel = arr.optJSONObject(i) ?: continue
            val tag = rel.s("tag_name").ifBlank { rel.s("name") }
            if (tag.isBlank()) continue
            val assets = rel.optJSONObject("assets")?.optJSONArray("links") ?: JSONArray()
            val candidates = (0 until assets.length()).mapNotNull { j ->
                val a = assets.optJSONObject(j) ?: return@mapNotNull null
                val n = a.s("name")
                val u = a.s("direct_asset_url").ifBlank { a.s("url") }
                val fileName = n.takeIf { it.endsWith(".apk", true) } ?: u.substringBefore('?').substringAfterLast('/')
                Apk(fileName, u)
            }
            val apk = chooseApk(candidates, app.apkFilterRegex) ?: continue
            val segments = path.split('/')
            return AppRelease(
                version = applyVersionRegex(tag, app.versionRegex),
                apkUrl = apk.url,
                name = segments.last(),
                author = segments.dropLast(1).joinToString("/").ifBlank { "GitLab" },
                notes = rel.s("description").takeIf { it.isNotBlank() },
                releaseDate = rel.s("released_at").take(10).takeIf { it.isNotBlank() },
                iconUrl = null,
            )
        }
        throw SourceException(AppStrings.get(R.string.err_no_matching_apk, path))
    }

    // --------------------------------------------------------- Codeberg

    private fun OkHttpClient.fetchCodeberg(app: TrackedApp): AppRelease {
        val m = CODEBERG_RE.find(app.url.trim()) ?: throw SourceException(AppStrings.get(R.string.err_invalid_codeberg_url))
        val owner = m.groupValues[1]
        val repo = m.groupValues[2].removeSuffix(".git")
        val arr = JSONArray(get("https://codeberg.org/api/v1/repos/$owner/$repo/releases?limit=30"))
        if (arr.length() == 0) throw SourceException(AppStrings.get(R.string.err_no_releases, "$owner/$repo"))

        val releases = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { !it.optBoolean("draft", false) && (app.includePrereleases || !it.optBoolean("prerelease", false)) }
            .sortedByDescending { it.s("published_at").ifBlank { it.s("created_at") } }

        for (rel in releases) {
            val tag = rel.s("tag_name").ifBlank { rel.s("name") }
            if (tag.isBlank()) continue
            val assets = rel.optJSONArray("assets") ?: JSONArray()
            val candidates = (0 until assets.length()).mapNotNull { j ->
                val a = assets.optJSONObject(j) ?: return@mapNotNull null
                val n = a.s("name")
                val u = a.s("browser_download_url").ifBlank { a.s("url") }
                Apk(n, u, a.optLong("size").takeIf { it > 0 })
            }
            val apk = chooseApk(candidates, app.apkFilterRegex) ?: continue
            return AppRelease(
                version = applyVersionRegex(tag, app.versionRegex),
                apkUrl = apk.url,
                apkSize = apk.size,
                name = repo,
                author = owner,
                notes = rel.s("body").takeIf { it.isNotBlank() },
                releaseDate = rel.s("published_at").ifBlank { rel.s("created_at") }.take(10).takeIf { it.isNotBlank() },
                iconUrl = null,
            )
        }
        throw SourceException(AppStrings.get(R.string.err_no_matching_apk, "$owner/$repo"))
    }

    // ------------------------------------------------------- Direct APK

    private fun OkHttpClient.fetchDirectApk(app: TrackedApp): AppRelease {
        val url = app.url.trim()
        if (!url.startsWith("http", ignoreCase = true)) throw SourceException(AppStrings.get(R.string.err_invalid_url))
        var resp: Response = try {
            val head = Request.Builder().url(url).head().header("User-Agent", HttpClient.USER_AGENT).build()
            newCall(head).execute()
        } catch (e: Exception) {
            throw SourceException(AppStrings.get(R.string.err_network, e.message ?: AppStrings.get(R.string.err_request_failed_generic)))
        }
        if (!resp.isSuccessful) {
            resp.close()
            val getReq = Request.Builder().url(url).header("User-Agent", HttpClient.USER_AGENT)
                .header("Range", "bytes=0-0").build()
            resp = try {
                newCall(getReq).execute()
            } catch (e: Exception) {
                throw SourceException(AppStrings.get(R.string.err_network, e.message ?: AppStrings.get(R.string.err_request_failed_generic)))
            }
        }
        resp.use { r ->
            if (!r.isSuccessful) throw SourceException(AppStrings.get(R.string.err_request_failed, r.code, url))
            val finalUrl = r.request.url.toString()
            val fileName = finalUrl.substringBefore('?').substringAfterLast('/').ifBlank { "app.apk" }
            val etag = r.header("ETag")
            val lastMod = r.header("Last-Modified")
            val length = if (r.code == 206) r.header("Content-Range")?.substringAfterLast('/') else r.header("Content-Length")
            val size = length?.toLongOrNull()?.takeIf { it > 0 }
            val version = extractVersionFromName(fileName)
                ?: ("build-" + Integer.toHexString((etag ?: lastMod ?: finalUrl).hashCode()).take(8))
            val displayName = cleanNameFromFile(fileName).ifBlank { "Direct APK" }
            return AppRelease(
                version = applyVersionRegex(version, app.versionRegex),
                apkUrl = finalUrl,
                name = displayName,
                author = runCatching { URI(finalUrl).host ?: "" }.getOrDefault(""),
                notes = null,
                releaseDate = lastMod,
                iconUrl = null,
                apkSize = size,
            )
        }
    }

    // -------------------------------------------------------------- HTML

    private fun OkHttpClient.fetchHtml(app: TrackedApp): AppRelease {
        val url = app.url.trim()
        if (!url.startsWith("http", ignoreCase = true)) throw SourceException(AppStrings.get(R.string.err_invalid_url))
        val html = get(url)
        val base = URI(url)
        val hrefRe = Regex("""href\s*=\s*["']([^"']+?\.apk(?:\?[^"']*)?)["']""", RegexOption.IGNORE_CASE)
        val links = hrefRe.findAll(html).mapNotNull { m ->
            runCatching { base.resolve(m.groupValues[1].replace("&amp;", "&")).toString() }.getOrNull()
        }.distinct().toList()
        if (links.isEmpty()) throw SourceException(AppStrings.get(R.string.err_no_apk_link))

        val candidates = links.map { Apk(it.substringBefore('?').substringAfterLast('/'), it) }
        val chosen = chooseApk(candidates, app.apkFilterRegex)
            ?: throw SourceException(AppStrings.get(R.string.err_no_apk_filter_match))

        val og = Regex("""property=["']og:title["']\s+content=["']([^"']+)["']""").find(html)?.groupValues?.get(1)
        val titleTag = Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
        val name = (og ?: titleTag)?.trim()?.takeIf { it.isNotBlank() } ?: base.host.orEmpty()

        val version = applyVersionRegex(html.take(200_000), app.versionRegex)
            .takeIf { !app.versionRegex.isNullOrBlank() && it != html.take(200_000) }
            ?: extractVersionFromName(chosen.name)
            ?: "latest"

        val iconHref = Regex("""<link[^>]+rel=["'](?:shortcut )?icon["'][^>]*href=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
        val iconUrl = iconHref?.let { runCatching { base.resolve(it).toString() }.getOrNull() }
            ?: runCatching { "${base.scheme}://${base.authority}/favicon.ico" }.getOrNull()

        return AppRelease(
            version = version,
            apkUrl = chosen.url,
            name = name,
            author = base.host.orEmpty(),
            notes = null,
            releaseDate = null,
            iconUrl = iconUrl,
        )
    }

    // ----------------------------------------------------------- helpers

    private fun stripHtml(html: String): String =
        html.replace(Regex("""<[^>]+>"""), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("""\s+"""), " ")
            .trim()

    fun extractVersionFromName(fileName: String): String? {
        val m = Regex("""(?i)(?:^|[^a-z0-9])v?(\d+(?:[._]\d+){1,3})(?=$|[^0-9])""").find(fileName)
        return m?.groupValues?.get(1)?.replace('_', '.')
    }

    private fun cleanNameFromFile(fileName: String): String {
        var n = fileName.removeSuffix(".apk").removeSuffix(".APK")
        n = n.replace(Regex("""(?i)[-_.\s]*v?\d+(?:[._]\d+){1,3}.*$"""), "")
        n = n.replace(Regex("""[-_.]+"""), " ").trim()
        return n.split(" ").filter { it.isNotBlank() }.joinToString(" ") { w ->
            w.replaceFirstChar { c -> if (c.isLowerCase()) c.titlecase() else c.toString() }
        }
    }
}
