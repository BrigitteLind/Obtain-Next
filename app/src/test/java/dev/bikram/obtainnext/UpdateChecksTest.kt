package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.AppRelease
import dev.bikram.obtainnext.data.CheckResult
import dev.bikram.obtainnext.data.InstalledVersionMatch
import dev.bikram.obtainnext.data.MinUpdateAge
import dev.bikram.obtainnext.data.Settings
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.UpdateStatus
import dev.bikram.obtainnext.data.VersionDetection
import dev.bikram.obtainnext.data.VersionSource
import dev.bikram.obtainnext.data.canInstall
import dev.bikram.obtainnext.data.checkInOrder
import dev.bikram.obtainnext.data.uiState
import dev.bikram.obtainnext.data.updateStatus
import dev.bikram.obtainnext.data.withRelease
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateChecksTest {
    private val app = TrackedApp(
        "id", "https://example.org", SourceType.HTML, "Example", packageName = "org.example.app",
        installedVersion = "1", latestVersion = "2", latestApkUrl = "https://example.org/app.apk",
    )
    private val versions = mapOf("org.example.app" to "1")

    @Test
    fun boundedChecksKeepQueueOrderEvenWhenFirstCheckCompletesLast() = runBlocking {
        val apps = (0..9).map { app.copy(id = it.toString()) }
        val lastStarted = CompletableDeferred<Unit>()
        var active = 0
        var peak = 0
        val results = withTimeout(3_000) {
            checkInOrder(apps) { item ->
                peak = maxOf(peak, ++active)
                if (item == apps.first()) lastStarted.await()
                if (item == apps.last()) lastStarted.complete(Unit)
                yield()
                active--
                CheckResult(item, if (item.id == "4") "offline" else null)
            }
        }
        assertEquals(4, peak)
        assertEquals(apps, results.map { it.app })
        assertEquals(listOf("offline"), results.mapNotNull { it.error })
    }

    @Test
    fun failedOrObsoleteChecksCannotQueueStaleDownloads() {
        val result = CheckResult(app)
        assertTrue(result.canInstall(app, versions))
        assertFalse(result.copy(error = "timeout").canInstall(app, versions))
        assertFalse(result.canInstall(null, versions))
        assertFalse(result.canInstall(app.copy(skipVersion = "2"), versions))
        assertFalse(result.canInstall(app.copy(apkFilterRegex = "new"), versions))
        assertFalse(result.canInstall(app.copy(latestApkUrl = "other"), versions))
        assertFalse(result.canInstall(app, mapOf("org.example.app" to "2")))
    }

    @Test
    fun removedPackageDoesNotUseBackupAsProofOfInstallation() {
        val removed = mapOf("org.example.app" to null)
        assertEquals(UpdateStatus.NOT_INSTALLED, app.uiState(removed).status)
        assertFalse(CheckResult(app).canInstall(app, removed))
    }

    @Test
    fun missingPackageNameNeverFallsBackToCachedVersionOrAnUnrelatedPackage() {
        for (pkg in listOf(null, "", " ", "null", " NULL ", "undefined")) {
            val unknown = app.copy(packageName = pkg)
            val live = versions + (pkg.orEmpty() to "1")
            val state = unknown.uiState(live)
            assertNull(state.installedVersion)
            assertNull(state.app.installedVersion)
            assertNull(state.app.packageName)
            assertEquals(UpdateStatus.NOT_INSTALLED, state.status)
            assertEquals(UpdateStatus.NOT_INSTALLED, unknown.updateStatus("1"))
            assertFalse(CheckResult(unknown).canInstall(unknown, live))
        }
    }

    @Test
    fun missingOrUnavailableLocalVersionNeverQueuesAnUpdate() {
        for (missing in listOf(null, "", " \t", "Null", " NULL ", "undefined")) {
            val live = mapOf("org.example.app" to missing)
            val state = app.uiState(live)
            assertNull(state.installedVersion)
            assertEquals(UpdateStatus.NOT_INSTALLED, app.updateStatus(missing))
            assertEquals(UpdateStatus.NOT_INSTALLED, state.status)
            assertFalse(CheckResult(app).canInstall(app, live))
        }
        assertFalse(CheckResult(app).canInstall(app, emptyMap()))
        assertEquals(UpdateStatus.NOT_INSTALLED, app.uiState(emptyMap()).status)
    }

    @Test
    fun nullRemoteVersionCannotTriggerAnUpdateOrLeakIntoTheDisplayRecord() {
        val bad = app.copy(latestVersion = " NuLL ", latestApkUrl = " undefined ")
        assertNull(bad.uiState(versions).app.latestVersion)
        assertNull(bad.uiState(versions).app.latestApkUrl)
        assertEquals(UpdateStatus.UP_TO_DATE, bad.uiState(versions).status)
        assertFalse(CheckResult(bad).canInstall(bad, versions))
        val refreshed = app.withRelease(AppRelease("null", "https://example.org/app.apk", "", "", "null"))
        assertNull(refreshed.latestVersion)
        assertEquals(app.packageName, refreshed.packageName)
        assertEquals(UpdateStatus.UP_TO_DATE, refreshed.uiState(versions).status)
    }

    @Test
    fun realLocalVersionOverridesStaleBackupAndDisappearsAfterUninstall() {
        val item = app.copy(installedVersion = "99")
        val state = item.uiState(mapOf("org.example.app" to " 1 "))
        assertEquals("1", state.installedVersion)
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, state.status)
        assertTrue(CheckResult(item).canInstall(item, versions))
        assertEquals(UpdateStatus.NOT_INSTALLED, item.uiState(emptyMap()).status)
        val changed = item.copy(packageName = "org.other.app")
        assertFalse(CheckResult(item).canInstall(changed, mapOf("org.other.app" to "1")))
    }

    @Test
    fun checkMergesMetadataWithoutResettingUserEdits() {
        val current = app.copy(pinned = true, skipVersion = "3", lastError = "old")
        val result = current.withRelease(AppRelease("3", "https://example.org/3.apk", "", ""))
        assertTrue(result.pinned)
        assertEquals("3", result.skipVersion)
        assertEquals(null, result.lastError)
        assertEquals("Example", result.name)
        assertEquals(UpdateStatus.UP_TO_DATE, result.uiState(versions).status)
    }

    @Test
    fun stellarBuildCodeInTagDoesNotReportAnUpdateWhenTheLatestVersionIsInstalled() {
        val pkg = "roro.stellar.manager"
        val stellar = TrackedApp(
            "stellar", "https://github.com/roro2239/Stellar", SourceType.GITHUB, "Stellar",
            packageName = pkg, latestVersion = "v1.1(101000)",
            latestApkUrl = "https://github.com/roro2239/Stellar/releases/download/v1.1%28101000%29/stellar-v1.1-release.apk",
        )
        val latestInstalled = mapOf(pkg to "1.1")
        val state = stellar.uiState(latestInstalled)
        assertEquals(UpdateStatus.UP_TO_DATE, state.status)
        // The raw tag stays intact for display and skipVersion matching.
        assertEquals("v1.1(101000)", state.app.latestVersion)
        assertEquals(UpdateStatus.UP_TO_DATE, stellar.updateStatus("1.1"))
        assertFalse(CheckResult(stellar).canInstall(stellar, latestInstalled))

        // A genuinely older installed version still gets the update.
        val olderInstalled = mapOf(pkg to "1.0.19")
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, stellar.uiState(olderInstalled).status)
        assertTrue(CheckResult(stellar).canInstall(stellar, olderInstalled))

        // An older tagged build code does not make the app look outdated.
        val stale = stellar.copy(latestVersion = "v1.0.19(100190)")
        assertEquals(UpdateStatus.UP_TO_DATE, stale.uiState(latestInstalled).status)
        assertFalse(CheckResult(stale).canInstall(stale, latestInstalled))
    }

    @Test
    fun versionCodeMatchingUsesNumericComparisonAndFallsBackToVersionName() {
        val byCode = app.copy(
            installedVersionMatch = "versionCode",
            latestVersion = "1.0",
            latestVersionCode = 105L,
        )
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, byCode.updateStatus("99.0", "versionCode", 100L))
        assertEquals(UpdateStatus.UP_TO_DATE, byCode.updateStatus("0.1", "versionCode", 105L))
        assertEquals(UpdateStatus.UP_TO_DATE, byCode.updateStatus("0.1", "versionCode", 110L))
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, byCode.updateStatus("0.9", "versionCode", null))
        assertEquals(UpdateStatus.NOT_INSTALLED, byCode.updateStatus(null, "versionCode", null))
        // Backward-compatible default overload still uses versionName.
        assertEquals(UpdateStatus.UP_TO_DATE, byCode.updateStatus("99.0"))
        assertEquals(
            UpdateStatus.UPDATE_AVAILABLE,
            byCode.uiState(mapOf("org.example.app" to "0.9"), mapOf("org.example.app" to 100L)).status,
        )
        assertTrue(CheckResult(byCode).canInstall(byCode, versions, mapOf("org.example.app" to 100L)))
    }

    @Test
    fun offMatchIgnoresInstalledVersion() {
        val off = app.copy(installedVersionMatch = "off", latestVersion = "9.9", latestVersionCode = 99L)
        assertEquals(UpdateStatus.UP_TO_DATE, off.updateStatus("1.0", InstalledVersionMatch.OFF, 1L))
        assertEquals(UpdateStatus.UP_TO_DATE, off.uiState(versions, mapOf("org.example.app" to 1L)).status)
        assertEquals(UpdateStatus.NOT_INSTALLED, off.updateStatus(null, InstalledVersionMatch.OFF, null))
    }

    @Test
    fun trackOnlyNeverReportsAnUpdateOrBecomesInstallable() {
        val tracked = app.copy(trackOnly = true, latestVersion = "9.0", latestVersionCode = 99L)
        val codes = mapOf("org.example.app" to 1L)
        // Even with an older live version and a newer remote versionCode, nothing is offered.
        assertEquals(UpdateStatus.UP_TO_DATE, tracked.updateStatus("1", InstalledVersionMatch.VERSION_CODE, 1L))
        assertEquals(UpdateStatus.UP_TO_DATE, tracked.updateStatus("1"))
        assertEquals(UpdateStatus.UP_TO_DATE, tracked.uiState(versions, codes).status)
        assertFalse(CheckResult(tracked).canInstall(tracked, versions, codes))
        // A track-only entry that is not installed still reports NOT_INSTALLED (not an update).
        assertEquals(UpdateStatus.NOT_INSTALLED, tracked.updateStatus(null))
    }

    @Test
    fun versionSourceModesResolveAndFallBackSafely() {
        assertEquals(VersionSource.SOURCE, VersionDetection.resolvePlan(app).effectiveSource)
        assertEquals(VersionSource.SOURCE, VersionSource.from("unknown-mode"))
        assertEquals(InstalledVersionMatch.VERSION_NAME, InstalledVersionMatch.from("unknown"))
        // Sources without release dates/titles fall back to "source".
        assertEquals(VersionSource.SOURCE, VersionDetection.resolvePlan(
            app.copy(sourceType = SourceType.HTML, versionSource = "releaseDate"),
        ).effectiveSource)
        assertEquals(VersionSource.SOURCE, VersionDetection.resolvePlan(
            app.copy(sourceType = SourceType.FDROID, versionSource = "releaseTitle"),
        ).effectiveSource)
        assertEquals(VersionSource.RELEASE_DATE, VersionDetection.resolvePlan(
            app.copy(sourceType = SourceType.GITHUB, versionSource = "releaseDate"),
        ).effectiveSource)

        val base = AppRelease("v1.0", "https://example.org/app-v2.4.1-arm64.apk", "", "", releaseDate = "2026-12-20")
        val gitHub = app.copy(sourceType = SourceType.GITHUB)
        val title = VersionDetection.detect(gitHub.copy(versionSource = "releaseTitle"), base, releaseTitle = "Release 2.4.1-beta")
        assertEquals("2.4.1-beta", title.version)
        assertEquals(VersionSource.RELEASE_TITLE, title.plan.effectiveSource)
        // No release title available -> fall back to the source tag.
        assertEquals("v1.0", VersionDetection.detect(gitHub.copy(versionSource = "releaseTitle"), base).version)

        assertEquals("2026-12-20", VersionDetection.detect(gitHub.copy(versionSource = "releaseDate"), base).version)
        assertEquals("2.4.1", VersionDetection.detect(app.copy(versionSource = "apk"), base).version)
        assertEquals("v1.0", VersionDetection.detect(
            app.copy(versionSource = "apk"), base.copy(apkUrl = "https://example.org/download"),
        ).version)
        val pseudo = VersionDetection.detect(gitHub.copy(versionSource = "pseudo"), base, nowMillis = 12345L)
        assertEquals("pseudo-${MinUpdateAge.parseReleaseDateEpoch("2026-12-20")}", pseudo.version)
        val pseudoNoDate = VersionDetection.detect(
            gitHub.copy(versionSource = "pseudo"), base.copy(releaseDate = null), nowMillis = 12345L,
        )
        assertEquals("pseudo-12345", pseudoNoDate.version)
    }

    @Test
    fun withReleaseAppliesSelectedVersionSource() {
        val rel = AppRelease(
            version = "v1.0", apkUrl = "https://example.org/app-v2.4.1-arm64.apk", name = "", author = "",
            releaseDate = "2026-12-20",
        )
        val gitHub = app.copy(sourceType = SourceType.GITHUB)
        assertEquals("2.4.1", app.copy(versionSource = "apk").withRelease(rel, Settings(), 1_000L).latestVersion)
        assertEquals("2026-12-20", gitHub.copy(versionSource = "releaseDate").withRelease(rel, Settings(), 1_000L).latestVersion)
        assertEquals(
            "pseudo-${MinUpdateAge.parseReleaseDateEpoch("2026-12-20")}",
            gitHub.copy(versionSource = "pseudo").withRelease(rel, Settings(), 1_000L).latestVersion,
        )
        assertEquals("pseudo-1000", gitHub.copy(versionSource = "pseudo").withRelease(
            rel.copy(releaseDate = null), Settings(), 1_000L,
        ).latestVersion)
        assertEquals("v1.0", app.withRelease(rel, Settings(), 1_000L).latestVersion)
    }

    @Test
    fun latestVersionChangedAtUpdatesOnlyWhenRemoteVersionActuallyChanges() {
        val rel = { version: String, code: Long? ->
            AppRelease(version, "https://example.org/app.apk", "", "", versionCode = code)
        }
        val first = app.withRelease(rel("1.0", 10L), Settings(), 1_000L)
        assertEquals(1_000L, first.latestVersionChangedAt)
        assertEquals(1_000L, first.lastCheckedAt)

        val equivalent = first.withRelease(rel("v1.0.0", 10L), Settings(), 2_000L)
        assertEquals(1_000L, equivalent.latestVersionChangedAt)
        assertEquals(2_000L, equivalent.lastCheckedAt)

        val codeBump = first.withRelease(rel("1.0", 11L), Settings(), 3_000L)
        assertEquals(3_000L, codeBump.latestVersionChangedAt)

        val realBump = codeBump.withRelease(rel("1.1", 11L), Settings(), 4_000L)
        assertEquals(4_000L, realBump.latestVersionChangedAt)
    }

    @Test
    fun minUpdateAgeSuppressesWholeReleaseAndHonoursPerAppOverride() {
        val day = 86_400_000L
        val now = 1_000_000_000L
        val young = AppRelease(
            version = "2.0", apkUrl = "https://example.org/2.apk", name = "", author = "",
            notes = "fresh release", releaseDate = "2026-12-26", releaseDateEpoch = now - day,
            apkUrls = listOf("https://example.org/2.apk", "https://example.org/2-arm64.apk"),
        )
        val global = Settings(minUpdateAgeDays = 3)
        val fresh = app.copy(
            latestVersion = null, latestApkUrl = null, latestNotes = null,
            latestVersionChangedAt = null, availableApkUrls = emptyList(),
        )
        val suppressed = fresh.withRelease(young, global, now)
        assertNull(suppressed.latestVersion)
        assertNull(suppressed.latestApkUrl)
        assertNull(suppressed.latestNotes)
        assertNull(suppressed.latestVersionChangedAt)
        assertTrue(suppressed.availableApkUrls.isEmpty())
        assertEquals(now, suppressed.lastCheckedAt)
        assertNull(suppressed.lastError)
        assertFalse(CheckResult(suppressed).canInstall(suppressed, versions))

        // Per-app override wins in either direction.
        val allowedByOverride = fresh.copy(minUpdateAgeDays = 0).withRelease(young, global, now)
        assertEquals("2.0", allowedByOverride.latestVersion)
        assertEquals("https://example.org/2.apk", allowedByOverride.latestApkUrl)
        assertEquals(young.apkUrls, allowedByOverride.availableApkUrls)
        assertEquals("fresh release", allowedByOverride.latestNotes)
        assertEquals(now, allowedByOverride.latestVersionChangedAt)

        val suppressedByOverride = fresh.copy(minUpdateAgeDays = 3).withRelease(young, Settings(), now)
        assertNull(suppressedByOverride.latestVersion)

        // Once old enough, the same release is applied.
        val aged = fresh.withRelease(young, global, now + 2 * day)
        assertEquals("2.0", aged.latestVersion)
        assertEquals(now + 2 * day, aged.latestVersionChangedAt)
    }

    @Test
    fun suppressionRollsBackNewReleaseWithoutLosingPreviouslyAcceptedMetadata() {
        val day = 86_400_000L
        val now = 1_000_000_000L
        val previous = app.withRelease(
            AppRelease("1.0", "https://example.org/1.apk", "", "", notes = "stable", apkUrls = listOf("https://example.org/1.apk")),
            Settings(), now - 2 * day,
        )
        val young = AppRelease(
            "2.0", "https://example.org/2.apk", "", "", notes = "too young",
            releaseDateEpoch = now - day, apkUrls = listOf("https://example.org/2.apk"),
        )
        val suppressed = previous.withRelease(young, Settings(minUpdateAgeDays = 3), now)
        assertEquals("1.0", suppressed.latestVersion)
        assertEquals("https://example.org/1.apk", suppressed.latestApkUrl)
        assertEquals(listOf("https://example.org/1.apk"), suppressed.availableApkUrls)
        assertEquals("stable", suppressed.latestNotes)
        assertEquals(previous.latestVersionChangedAt, suppressed.latestVersionChangedAt)
        assertEquals(now, suppressed.lastCheckedAt)
        assertNull(suppressed.lastError)
    }

    @Test
    fun successfulChecksIncludingAgeSuppressionResetFailureHealthState() {
        val day = 86_400_000L
        val now = 1_000_000_000L
        val failing = app.copy(
            latestVersion = null, latestApkUrl = null, latestNotes = null,
            latestVersionChangedAt = null, availableApkUrls = emptyList(),
            consecutiveFailedChecks = 3, lastError = "check failed", lastSuccessAt = null,
        )
        val young = AppRelease(
            "2.0", "https://example.org/2.apk", "", "",
            releaseDateEpoch = now - day, apkUrls = listOf("https://example.org/2.apk"),
        )
        val suppressed = failing.withRelease(young, Settings(minUpdateAgeDays = 3), now)
        assertEquals(now, suppressed.lastCheckedAt)
        assertEquals(now, suppressed.lastSuccessAt)
        assertEquals(0, suppressed.consecutiveFailedChecks)
        assertNull(suppressed.lastError)
        assertNull(suppressed.latestVersion)

        val accepted = failing.withRelease(young.copy(releaseDateEpoch = now - 5 * day), Settings(minUpdateAgeDays = 3), now)
        assertEquals(now, accepted.lastCheckedAt)
        assertEquals(now, accepted.lastSuccessAt)
        assertEquals(0, accepted.consecutiveFailedChecks)
        assertNull(accepted.lastError)
        assertEquals("2.0", accepted.latestVersion)
    }
}
