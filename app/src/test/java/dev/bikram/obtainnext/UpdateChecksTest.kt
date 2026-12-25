package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.AppRelease
import dev.bikram.obtainnext.data.CheckResult
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.UpdateStatus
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
}
