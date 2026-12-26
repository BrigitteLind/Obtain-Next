package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.AppRelease
import dev.bikram.obtainnext.data.CheckResult
import dev.bikram.obtainnext.data.HttpClient
import dev.bikram.obtainnext.data.SourceException
import dev.bikram.obtainnext.data.SourceResolver
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.UpdateStatus
import dev.bikram.obtainnext.data.canInstall
import dev.bikram.obtainnext.data.normalizedGitHubToken
import dev.bikram.obtainnext.data.shouldNotify
import dev.bikram.obtainnext.data.uiState
import dev.bikram.obtainnext.data.updateStatus
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Test
import java.io.IOException

class SourceResolverTest {
    @After
    fun restoreDeviceAbis() {
        SourceResolver.deviceAbisProvider = {
            runCatching { android.os.Build.SUPPORTED_ABIS.toList() }.getOrDefault(emptyList())
        }
    }

    private val token = "fixture_only"
    private val github = app("https://github.com/example/Reader.git/releases/latest")
    private val releases = """
        [
          {"tag_name":"v1.0", "published_at":"2024-01-01T10:00:00Z", "assets":[
            {"name":"legacy.apk","browser_download_url":"https://cdn.example/old.apk"}]},
          {"tag_name":"v4.0", "draft":true, "published_at":"2025-03-01T10:00:00Z", "assets":[
            {"name":"draft.apk","browser_download_url":"https://cdn.example/draft.apk"}]},
          {"tag_name":"v3.0-beta", "prerelease":true, "published_at":"2025-02-01T10:00:00Z", "assets":[
            {"name":"preview.apk","browser_download_url":"https://cdn.example/preview.apk"}]},
          {"tag_name":"v2.1", "published_at":"2025-01-15T10:00:00Z", "assets":[
            {"name":"src.zip","browser_download_url":"https://cdn.example/src.zip"},
            {"name":"broken.apk","browser_download_url":null}]},
          {"tag_name":"release-v2.0", "published_at":null, "created_at":"2025-01-02T10:00:00Z",
           "draft":false, "prerelease":false, "body":"New features", "assets":[
            {"name":"reader-x86.apk","browser_download_url":"https://cdn.example/x86.apk"},
            {"name":"reader-universal.APK","browser_download_url":"https://cdn.example/all.APK"},
            {"name":"reader-arm64-debug.apk","browser_download_url":"https://cdn.example/debug.apk"},
            {"name":"reader-arm64-v8a.apk","size":13721,"browser_download_url":"https://cdn.example/release.apk"}]}
        ]
    """.trimIndent()

    private fun app(url: String) = TrackedApp("id", url, SourceResolver.detectSource(url), "")

    // Terminate every call before DNS/TLS. No live URLs or real credentials are needed.
    private fun offline(reply: (Request) -> Response): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { reply(it.request()) }
        .build()

    private fun Request.reply(body: String, status: Int = 200, vararg headers: Pair<String, String>): Response =
        Response.Builder().request(this).protocol(Protocol.HTTP_1_1).code(status).message("Fixture")
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .body(body.toResponseBody()).build()

    private fun resolve(app: TrackedApp, body: String) = SourceResolver.resolve(app, offline { it.reply(body) })

    @Test
    fun detectsSupportedUrlsAndExcludesLookalikes() {
        assertEquals(SourceType.GITHUB, github.sourceType)
        assertEquals(SourceType.GITLAB, app("https://gitlab.com/group/project/-/releases").sourceType)
        assertEquals(SourceType.CODEBERG, app("https://codeberg.org/owner/repo").sourceType)
        assertEquals(SourceType.FDROID, app("org.example.reader").sourceType)
        assertEquals(SourceType.FDROID, app("https://f-droid.org/en/packages/org.example.reader/").sourceType)
        assertEquals(SourceType.DIRECT_APK, app("https://cdn.example/app.APK?mirror=1").sourceType)
        assertEquals(SourceType.HTML, app("https://github.com.example/owner/repo").sourceType)
        assertEquals(SourceType.HTML, app("https://gitlab.com/explore/projects").sourceType)
    }

    @Test
    fun githubSkipsDraftPreviewAndMissingAssetsThenRanksVariantsByArchitectureAndBuild() {
        val result = resolve(github.copy(versionRegex = """v(\d+\.\d+)"""), releases)
        assertEquals(
            AppRelease(
                version = "2.0", apkUrl = "https://cdn.example/release.apk", name = "Reader", author = "example",
                notes = "New features", releaseDate = "2025-01-02", iconUrl = "https://github.com/example.png?size=200",
                apkSize = 13721L,
                apkUrls = listOf(
                    "https://cdn.example/release.apk",
                    "https://cdn.example/all.APK",
                    "https://cdn.example/x86.apk",
                    "https://cdn.example/debug.apk",
                ),
                newerReleasesFilteredOut = 1,
            ),
            result,
        )
    }

    @Test
    fun githubPrereleaseToggleDoesNotIncludeDraftAndFilterCanSelectOlderRelease() {
        val preview = resolve(github.copy(includePrereleases = true), releases)
        assertEquals("v3.0-beta", preview.version)
        assertNull(preview.notes)
        assertEquals("https://cdn.example/all.APK", resolve(github.copy(apkFilterRegex = "UNIVERSAL"), releases).apkUrl)
        assertEquals("v1.0", resolve(github.copy(apkFilterRegex = "legacy"), releases).version)
    }

    @Test
    fun fdroidPrefersSuggestedCodeAndExtractsPageMetadata() {
        val client = offline { req ->
            assertNull(req.header("Authorization"))
            when (req.url.encodedPath) {
                "/api/v1/packages/org.example.reader" -> req.reply("""
                    {"suggestedVersionCode":12,"packages":[
                      {"versionCode":15,"versionName":"2.0-beta"}, {"versionCode":12,"versionName":"1.0"}]}
                """)
                "/en/packages/org.example.reader/" -> req.reply("""
                    <meta property="og:title" content="Reader | F-Droid">
                    <meta property="og:image" content="https://cdn.example/icon.png">
                    <div class="package-description"><p>Books &amp; articles</p></div>
                """)
                else -> throw AssertionError("Unexpected endpoint")
            }
        }
        assertEquals(
            AppRelease("1.0", "https://f-droid.org/repo/org.example.reader_12.apk", "Reader", "F-Droid",
                packageName = "org.example.reader", versionCode = 12L, notes = "Books & articles",
                iconUrl = "https://cdn.example/icon.png",
                apkUrls = listOf("https://f-droid.org/repo/org.example.reader_12.apk")),
            SourceResolver.resolve(app("https://f-droid.org/en/packages/org.example.reader/"), client, token),
        )
    }

    @Test
    fun fdroidFallsBackToHighestCodeWhenSuggestionIsMissingAndPageFails() {
        val client = offline { req ->
            if (req.url.encodedPath.startsWith("/api/")) req.reply("""
                {"suggestedVersionCode":4,"packages":[{"versionCode":8,"versionName":null},{"versionCode":2}]}
            """) else req.reply("", 404)
        }
        val result = SourceResolver.resolve(app("org.example.reader"), client)
        assertEquals("8", result.version)
        assertEquals("org.example.reader", result.name)
        assertEquals("https://f-droid.org/repo/org.example.reader_8.apk", result.apkUrl)
    }

    @Test
    fun gitlabEncodesSubgroupAndUsesDirectAssetWhenLinkNameIsDescriptive() {
        val client = offline { req ->
            assertNull(req.header("Authorization"))
            assertEquals("/api/v4/projects/team%2Fmobile%2Freader/releases", req.url.encodedPath)
            req.reply("""[{"tag_name":"v5", "description":"Fixes", "released_at":"2024-09-10T18:00:00Z",
                "assets":{"links":[{"name":"Android build", "url":"https://cdn.example/job/12",
                "direct_asset_url":"https://cdn.example/reader.apk?ref=5"}]}}]""")
        }
        val result = SourceResolver.resolve(app("https://gitlab.com/team/mobile/reader/-/releases"), client, token)
        assertEquals(AppRelease("v5", "https://cdn.example/reader.apk?ref=5", "reader", "team/mobile",
            notes = "Fixes", releaseDate = "2024-09-10",
            apkUrls = listOf("https://cdn.example/reader.apk?ref=5")), result)
    }

    @Test
    fun codebergFiltersPreviewAndFallsBackToNameDateAndAssetUrl() {
        val client = offline { req ->
            assertNull(req.header("Authorization"))
            req.reply("""[
              {"tag_name":"v2","prerelease":true,"published_at":"2025-02-01T00:00:00Z",
               "assets":[{"name":"beta.apk","browser_download_url":"https://cdn.example/beta.apk"}]},
              {"tag_name":null,"name":"v1","body":null,"published_at":null,"created_at":"2024-02-03T11:00:00Z",
               "assets":[{"name":"stable.apk","size":201,"url":"https://cdn.example/stable.apk"}]}
            ]""")
        }
        val result = SourceResolver.resolve(app("https://codeberg.org/team/Reader"), client, token)
        assertEquals(AppRelease("v1", "https://cdn.example/stable.apk", "Reader", "team",
            releaseDate = "2024-02-03", apkSize = 201L,
            apkUrls = listOf("https://cdn.example/stable.apk")), result)
    }

    @Test
    fun htmlResolvesRelativeUrlsAndExtractsVersionFromFilenameOrCustomRegex() {
        val source = app("https://site.example/downloads/index.html")
        val body = """<title>Reader</title><link rel="icon" href="/icon.png">Build: 123
            <a href="javascript:ignore.apk">Bad</a><a href="../reader-v2_1.apk?a=1&amp;b=2">Download</a>"""
        val result = resolve(source, body)
        assertEquals(AppRelease("2.1", "https://site.example/reader-v2_1.apk?a=1&b=2", "Reader", "site.example",
            iconUrl = "https://site.example/icon.png",
            apkUrls = listOf("https://site.example/reader-v2_1.apk?a=1&b=2")), result)
        assertEquals("123", resolve(source.copy(versionRegex = """Build: (\d+)"""), body).version)
    }

    @Test
    fun directApkRetriesHeadAsRangeAndUsesFullSizeRatherThanOneByte() {
        val methods = mutableListOf<String>()
        val client = offline { req ->
            methods += req.method
            assertNull(req.header("Authorization"))
            if (req.method == "HEAD") req.reply("", 405) else {
                assertEquals("bytes=0-0", req.header("Range"))
                req.reply("a", 206, "Content-Length" to "1", "Content-Range" to "bytes 0-0/12345")
            }
        }
        val url = "https://cdn.example/my-reader-v2.4.apk?mirror=1"
        assertEquals(AppRelease("2.4", url, "My Reader", "cdn.example", apkSize = 12345L,
            apkUrls = listOf(url)),
            SourceResolver.resolve(app(url), client, token))
        assertEquals(listOf("HEAD", "GET"), methods)
    }

    @Test
    fun malformedEmptyAndUnusableResponsesFailAsSourceErrors() {
        listOf("not JSON", "{}", "[]", "[{\"tag_name\":\"v1\",\"assets\":[]}]").forEach { body ->
            assertThrows(SourceException::class.java) { resolve(github, body) }
        }
        assertThrows(SourceException::class.java) { resolve(app("org.example.reader"), """{"packages":[null,{}]}""") }
        assertThrows(SourceException::class.java) { resolve(app("https://site.example"), "<p>No downloads</p>") }
        assertThrows(SourceException::class.java) { resolve(github.copy(apkFilterRegex = "no-match"), releases) }
        assertThrows(SourceException::class.java) { resolve(github.copy(apkFilterRegex = "["), releases) }
        assertThrows(SourceException::class.java) { resolve(github.copy(versionRegex = "("), releases) }
    }

    @Test
    fun bearerIsOnlyAddedToTheExactHttpsGitHubApiOrigin() {
        val base = OkHttpClient.Builder().followRedirects(true).followSslRedirects(true).build()
        val api = "https://api.github.com:443/repos/example/Reader/releases".toHttpUrl()
        val (authenticated, request) = SourceResolver.githubRequest(base, api, " $token ")
        assertEquals("Bearer $token", request.header("Authorization"))
        assertFalse(authenticated.followRedirects)
        assertFalse(authenticated.followSslRedirects)
        assertTrue(base.followRedirects)
        listOf("http://api.github.com", "https://api.github.com:8443", "https://api.github.com.example",
            "https://api.github.com@evil.example", "https://user@api.github.com", "https://github.com",
            "https://objects.githubusercontent.com").forEach { url ->
            assertNull(SourceResolver.githubRequest(base, url.toHttpUrl(), token).second.header("Authorization"))
        }
        listOf(null, "", " \n ").forEach { blank ->
            assertNull(SourceResolver.githubRequest(base, api, blank).second.header("Authorization"))
        }
    }

    @Test
    fun authenticatedRequestRejectsRedirectAndDoesNotContaminateHtmlOnSameHost() {
        val calls = mutableListOf<Request>()
        val client = offline { req ->
            calls += req
            if (req.url.encodedPath == "/manual") req.reply("""<a href="/app.apk">Download</a>""")
            else req.reply("", 302, "Location" to "https://other.example/releases")
        }
        assertThrows(SourceException::class.java) { SourceResolver.resolve(github, client, token) }
        val api = calls.single()
        assertEquals("https://api.github.com/repos/example/Reader/releases?per_page=50", api.url.toString())
        assertEquals(HttpClient.GITHUB_ACCEPT, api.header("Accept"))
        assertEquals("Bearer $token", api.header("Authorization"))
        SourceResolver.resolve(app("https://api.github.com/manual"), client, token)
        assertNull(calls.last().header("Authorization"))
    }

    private fun oneRelease(tag: String) = """
        [{"tag_name":"$tag", "published_at":"2025-01-01T10:00:00Z", "assets":[
          {"name":"reader-arm64-v8a.apk","browser_download_url":"https://cdn.example/release.apk"}]}]
    """.trimIndent()

    @Test
    fun authenticatedRequestFollowsRenamedRepositoryRedirectWithTheSameBearer() {
        val calls = mutableListOf<Request>()
        val client = offline { req ->
            calls += req
            when (req.url.encodedPath) {
                "/repos/example/Reader/releases" -> req.reply("", 301,
                    "Location" to "https://api.github.com/repositories/123/releases?per_page=50")
                "/repositories/123/releases" -> req.reply(oneRelease("v2.0"))
                else -> throw AssertionError("Unexpected endpoint ${req.url}")
            }
        }
        val result = SourceResolver.resolve(github, client, token)
        assertEquals("v2.0", result.version)
        assertEquals("https://cdn.example/release.apk", result.apkUrl)
        assertEquals(listOf(
            "https://api.github.com/repos/example/Reader/releases?per_page=50",
            "https://api.github.com/repositories/123/releases?per_page=50",
        ), calls.map { it.url.toString() })
        calls.forEach { call ->
            assertEquals("Bearer $token", call.header("Authorization"))
            assertEquals(HttpClient.GITHUB_ACCEPT, call.header("Accept"))
            assertEquals(HttpClient.USER_AGENT, call.header("User-Agent"))
            assertEquals("GET", call.method)
        }
    }

    @Test
    fun authenticatedRequestResolvesRelativeLocationAndFollows308() {
        val calls = mutableListOf<Request>()
        val client = offline { req ->
            calls += req
            when (req.url.encodedPath) {
                "/repos/example/Reader/releases" -> req.reply("", 308,
                    "Location" to "/repositories/123/releases?per_page=50")
                "/repositories/123/releases" -> req.reply(oneRelease("v2.1"))
                else -> throw AssertionError("Unexpected endpoint ${req.url}")
            }
        }
        val result = SourceResolver.resolve(github, client, token)
        assertEquals("v2.1", result.version)
        assertEquals(2, calls.size)
        assertEquals("https://api.github.com/repositories/123/releases?per_page=50", calls[1].url.toString())
        calls.forEach { assertEquals("Bearer $token", it.header("Authorization")) }
    }

    @Test
    fun authenticatedRequestRefusesUnsafeRedirectTargetsWithoutSendingTheToken() {
        val targets = listOf(
            "https://other.example/releases",
            "http://api.github.com/repositories/123/releases",
            "https://api.github.com:8443/repositories/123/releases",
            "https://api.github.com.evil.example/repositories/123/releases",
            "https://api.github.com@evil.example/repositories/123/releases",
            "https://user@api.github.com/repositories/123/releases",
            "https://github.com/repositories/123/releases",
            "https://objects.githubusercontent.com/repositories/123/releases",
            "//evil.example/repositories/123/releases",
            "https://evil.example/https://api.github.com/repositories/123/releases",
        )
        targets.forEach { location ->
            val calls = mutableListOf<Request>()
            val client = offline { req ->
                calls += req
                req.reply("", 301, "Location" to location)
            }
            val error = assertThrows(SourceException::class.java) { SourceResolver.resolve(github, client, token) }
            assertEquals("only the first hop may be requested for $location", 1, calls.size)
            assertEquals("Bearer $token", calls.single().header("Authorization"))
            assertNull(error.cause)
            assertFalse(error.toString().contains(token))
        }
    }

    @Test
    fun authenticatedRedirectsWithoutLocationOrBeyondTheHopLimitFailSafely() {
        // A 301 without Location is reported as the existing request failure and not retried.
        val noLocation = mutableListOf<Request>()
        val missing = offline { req -> noLocation += req; req.reply("", 301) }
        assertThrows(SourceException::class.java) { SourceResolver.resolve(github, missing, token) }
        assertEquals(1, noLocation.size)
        assertEquals("Bearer $token", noLocation.single().header("Authorization"))

        // Endless redirects to fresh trusted URLs stop after MAX_GITHUB_API_REDIRECTS hops.
        val chain = mutableListOf<Request>()
        val endless = offline { req ->
            chain += req
            req.reply("", 301, "Location" to "https://api.github.com/repositories/${chain.size}/releases?per_page=50")
        }
        assertThrows(SourceException::class.java) { SourceResolver.resolve(github, endless, token) }
        assertEquals(4, chain.size)
        chain.forEach { assertEquals("Bearer $token", it.header("Authorization")) }

        // A self loop is detected before the same URL is requested twice.
        val selfLoopCalls = mutableListOf<Request>()
        val selfLoop = offline { req ->
            selfLoopCalls += req
            req.reply("", 301, "Location" to req.url.toString())
        }
        assertThrows(SourceException::class.java) { SourceResolver.resolve(github, selfLoop, token) }
        assertEquals(1, selfLoopCalls.size)

        // An A -> B -> A cycle stops as soon as a URL repeats.
        val cycleCalls = mutableListOf<Request>()
        val cycle = offline { req ->
            cycleCalls += req
            val next = if (req.url.encodedPath.startsWith("/repositories/7/")) {
                "https://api.github.com/repos/example/Reader/releases?per_page=50"
            } else {
                "https://api.github.com/repositories/7/releases?per_page=50"
            }
            req.reply("", 301, "Location" to next)
        }
        assertThrows(SourceException::class.java) { SourceResolver.resolve(github, cycle, token) }
        assertEquals(2, cycleCalls.size)
    }

    @Test
    fun stellarDownloadUrlDetectsGitHubAndResolvesBuildCodeTagWithoutFalseUpdate() {
        val rawUrl = "https://github.com/roro2239/Stellar/releases/download/v1.1%28101000%29/stellar-v1.1-release.apk"
        val stellarApp = app(rawUrl)
        assertEquals(SourceType.GITHUB, stellarApp.sourceType)

        val requested = mutableListOf<String>()
        val release = SourceResolver.resolve(stellarApp, offline { req ->
            requested += req.url.toString()
            req.reply(
                """
                [{"tag_name":"v1.1(101000)", "published_at":"2025-12-01T10:00:00Z", "assets":[
                  {"name":"stellar-v1.1-release.apk","browser_download_url":"$rawUrl"}]}]
                """.trimIndent(),
            )
        })
        assertEquals(listOf("https://api.github.com/repos/roro2239/Stellar/releases?per_page=50"), requested)
        assertEquals("v1.1(101000)", release.version)
        assertEquals(rawUrl, release.apkUrl)

        val tracked = stellarApp.copy(packageName = "roro.stellar.manager", latestVersion = release.version)
        assertEquals(UpdateStatus.UP_TO_DATE, tracked.updateStatus("1.1"))
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, tracked.updateStatus("1.0.19"))
    }

    @Test
    fun rejectsHeaderInjectionAndSuppressesServerAndTransportDetails() {
        val invalid = "$token\r\nX-Test: value"
        val failure = assertThrows(IllegalArgumentException::class.java) { normalizedGitHubToken(invalid) }
        assertFalse(failure.toString().contains(token))
        val unreachable = offline { throw AssertionError("Invalid token must not reach network") }
        assertThrows(SourceException::class.java) { SourceResolver.resolve(github, unreachable, invalid) }
        val failures = listOf(
            offline { throw IOException("Header: Bearer $token") },
            offline { it.reply("Invalid JSON $token") },
            offline { it.reply(token, 401) },
            offline { it.reply(token, 403, "X-RateLimit-Remaining" to "0") },
            offline { it.reply(token, 429) },
        )
        failures.forEach { client ->
            val error = assertThrows(SourceException::class.java) { SourceResolver.resolve(github, client, token) }
            assertFalse(error.toString().contains(token))
            assertNull(error.cause)
        }
    }

    @Test
    fun deviceAbisRankExactMatchFirstKeepUniversalFallbackAndExcludeForeignAbis() {
        SourceResolver.deviceAbisProvider = { listOf("arm64-v8a", "armeabi-v7a") }
        val result = resolve(github, releases)
        assertEquals("release-v2.0", result.version)
        assertEquals(
            listOf(
                "https://cdn.example/release.apk",
                "https://cdn.example/all.APK",
                "https://cdn.example/debug.apk",
            ),
            result.apkUrls,
        )
        assertEquals("https://cdn.example/release.apk", result.apkUrl)
    }

    @Test
    fun apkFilterInvertExcludesMatchingNamesAndStillAppliesAbiFilter() {
        SourceResolver.deviceAbisProvider = { listOf("arm64-v8a") }
        val result = resolve(github.copy(apkFilterRegex = "arm64", apkFilterInvert = true), releases)
        assertEquals(listOf("https://cdn.example/all.APK"), result.apkUrls)
        assertEquals("https://cdn.example/all.APK", result.apkUrl)
    }

    @Test
    fun fallbackToOlderReleasesSwitchControlsInspectionOfOlderReleases() {
        SourceResolver.deviceAbisProvider = { listOf("arm64-v8a") }
        val body = """
            [
              {"tag_name":"v2.0","published_at":"2025-02-01T10:00:00Z","assets":[
                {"name":"reader-x86.apk","browser_download_url":"https://cdn.example/x86.apk"}]},
              {"tag_name":"v1.0","published_at":"2025-01-01T10:00:00Z","assets":[
                {"name":"reader-arm64-v8a.apk","browser_download_url":"https://cdn.example/arm64.apk"}]}
            ]
        """.trimIndent()
        val withFallback = resolve(github.copy(fallbackToOlderReleases = true), body)
        assertEquals("v1.0", withFallback.version)
        assertEquals(listOf("https://cdn.example/arm64.apk"), withFallback.apkUrls)
        assertThrows(SourceException::class.java) {
            resolve(github.copy(fallbackToOlderReleases = false), body)
        }
    }

    @Test
    fun trackOnlyResolvesGithubMetadataWithoutCompatibleApkAndStaysUninstallableAndSilent() {
        val trackOnly = app("https://github.com/example/Reader.git/releases/latest")
            .copy(trackOnly = true, apkFilterRegex = "no-match", versionRegex = """v(\d+\.\d+)""")
        val release = resolve(trackOnly, releases)
        assertNull(release.apkUrl)
        assertTrue(release.apkUrls.isEmpty())
        assertNull(release.apkSize)
        assertEquals("2.1", release.version)
        assertEquals("Reader", release.name)
        assertEquals("example", release.author)
        assertNull(release.notes)
        assertEquals("2025-01-15", release.releaseDate)
        assertEquals("https://github.com/example.png?size=200", release.iconUrl)
        assertEquals(0, release.newerReleasesFilteredOut)

        // The exact same input still fails for a normal (installable) entry.
        assertThrows(SourceException::class.java) { resolve(trackOnly.copy(trackOnly = false), releases) }
        // The metadata-only branch does not depend on older-release fallback being enabled.
        val noFallback = resolve(trackOnly.copy(fallbackToOlderReleases = false), releases)
        assertNull(noFallback.apkUrl)
        assertEquals("2.1", noFallback.version)

        // A track-only result never reports an update, queues an install, or notifies.
        val tracked = trackOnly.copy(
            packageName = "org.example.reader",
            latestVersion = release.version,
            latestVersionCode = release.versionCode,
            latestApkUrl = release.apkUrl,
        )
        assertEquals(UpdateStatus.UP_TO_DATE, tracked.updateStatus("0.9", "versionCode", 5L))
        assertEquals(
            UpdateStatus.UP_TO_DATE,
            tracked.uiState(mapOf("org.example.reader" to "0.9"), mapOf("org.example.reader" to 5L)).status,
        )
        assertFalse(CheckResult(tracked).canInstall(
            tracked, mapOf("org.example.reader" to "0.9"), mapOf("org.example.reader" to 5L),
        ))
        assertFalse(tracked.shouldNotify("0.9", null, 5L, "versionCode"))
    }

    @Test
    fun trackOnlyKeepsGitlabAndCodebergMetadataWhenNoAssetMatches() {
        val gitlabClient = offline { req ->
            assertNull(req.header("Authorization"))
            req.reply("""[{"tag_name":"v5", "description":"Fixes", "released_at":"2024-09-10T18:00:00Z",
                "assets":{"links":[{"name":"Android build", "url":"https://cdn.example/job/12",
                "direct_asset_url":"https://cdn.example/reader.apk?ref=5"}]}}]""")
        }
        val gitlabSource = app("https://gitlab.com/team/mobile/reader/-/releases")
        val gitlab = SourceResolver.resolve(
            gitlabSource.copy(trackOnly = true, apkFilterRegex = "no-match"), gitlabClient, token,
        )
        assertNull(gitlab.apkUrl)
        assertTrue(gitlab.apkUrls.isEmpty())
        assertEquals("v5", gitlab.version)
        assertEquals("reader", gitlab.name)
        assertEquals("team/mobile", gitlab.author)
        assertEquals("Fixes", gitlab.notes)
        assertEquals("2024-09-10", gitlab.releaseDate)
        // The metadata-only fallback selects the newest release, so none was skipped.
        assertEquals(0, gitlab.newerReleasesFilteredOut)
        assertThrows(SourceException::class.java) {
            SourceResolver.resolve(gitlabSource.copy(apkFilterRegex = "no-match"), gitlabClient, token)
        }

        val codebergClient = offline { req ->
            assertNull(req.header("Authorization"))
            req.reply("""[
              {"tag_name":"v2","prerelease":true,"published_at":"2025-02-01T00:00:00Z",
               "assets":[{"name":"beta.apk","browser_download_url":"https://cdn.example/beta.apk"}]},
              {"tag_name":null,"name":"v1","body":null,"published_at":null,"created_at":"2024-02-03T11:00:00Z",
               "assets":[{"name":"stable.apk","size":201,"url":"https://cdn.example/stable.apk"}]}
            ]""")
        }
        val codebergSource = app("https://codeberg.org/team/Reader")
        val codeberg = SourceResolver.resolve(
            codebergSource.copy(trackOnly = true, apkFilterRegex = "no-match"), codebergClient, token,
        )
        assertNull(codeberg.apkUrl)
        assertTrue(codeberg.apkUrls.isEmpty())
        assertNull(codeberg.apkSize)
        assertEquals("v1", codeberg.version)
        assertEquals("Reader", codeberg.name)
        assertEquals("team", codeberg.author)
        assertEquals("2024-02-03", codeberg.releaseDate)
        assertThrows(SourceException::class.java) {
            SourceResolver.resolve(codebergSource.copy(apkFilterRegex = "no-match"), codebergClient, token)
        }
    }

    @Test
    fun trackOnlyKeepsFdroidMetadataWhenTheSingleApkIsFilteredOut() {
        val client = offline { req ->
            when (req.url.encodedPath) {
                "/api/v1/packages/org.example.reader" -> req.reply("""
                    {"suggestedVersionCode":12,"packages":[
                      {"versionCode":15,"versionName":"2.0-beta"}, {"versionCode":12,"versionName":"1.0"}]}
                """)
                "/en/packages/org.example.reader/" -> req.reply("""
                    <meta property="og:title" content="Reader | F-Droid">
                    <meta property="og:image" content="https://cdn.example/icon.png">
                    <div class="package-description"><p>Books &amp; articles</p></div>
                """)
                else -> throw AssertionError("Unexpected endpoint")
            }
        }
        val source = app("https://f-droid.org/en/packages/org.example.reader/")
        val release = SourceResolver.resolve(
            source.copy(trackOnly = true, apkFilterRegex = "no-match"), client, token,
        )
        assertNull(release.apkUrl)
        assertTrue(release.apkUrls.isEmpty())
        assertNull(release.apkSize)
        assertEquals("1.0", release.version)
        assertEquals("Reader", release.name)
        assertEquals("F-Droid", release.author)
        assertEquals("org.example.reader", release.packageName)
        assertEquals(12L, release.versionCode)
        assertEquals("Books & articles", release.notes)
        assertEquals("https://cdn.example/icon.png", release.iconUrl)
        assertThrows(SourceException::class.java) {
            SourceResolver.resolve(source.copy(apkFilterRegex = "no-match"), client, token)
        }
    }

    @Test
    fun trackOnlyHtmlResolvesTitleAndVersionWithoutAnyCompatibleApkLink() {
        val source = app("https://site.example/downloads/index.html")
        val body = """<title>Reader</title><link rel="icon" href="/icon.png">Build: 123
            <a href="javascript:ignore.apk">Bad</a><a href="../reader-v2_1.apk?a=1&amp;b=2">Download</a>"""
        val filtered = resolve(source.copy(trackOnly = true, apkFilterRegex = "no-match"), body)
        assertNull(filtered.apkUrl)
        assertTrue(filtered.apkUrls.isEmpty())
        assertNull(filtered.apkSize)
        assertEquals("2.1", filtered.version)
        assertEquals("Reader", filtered.name)
        assertEquals("site.example", filtered.author)
        assertEquals("https://site.example/icon.png", filtered.iconUrl)
        assertThrows(SourceException::class.java) { resolve(source.copy(apkFilterRegex = "no-match"), body) }

        val noLinks = resolve(source.copy(trackOnly = true), "<title>Reader</title>")
        assertNull(noLinks.apkUrl)
        assertTrue(noLinks.apkUrls.isEmpty())
        assertEquals("latest", noLinks.version)
        assertEquals("Reader", noLinks.name)
        assertEquals("https://site.example/favicon.ico", noLinks.iconUrl)
        assertThrows(SourceException::class.java) { resolve(source, "<title>Reader</title>") }
    }
}
