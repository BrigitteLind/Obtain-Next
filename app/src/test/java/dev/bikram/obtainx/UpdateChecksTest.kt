package dev.bikram.obtainx

import dev.bikram.obtainx.data.AppRelease
import dev.bikram.obtainx.data.CheckResult
import dev.bikram.obtainx.data.SourceType
import dev.bikram.obtainx.data.TrackedApp
import dev.bikram.obtainx.data.UpdateStatus
import dev.bikram.obtainx.data.canInstall
import dev.bikram.obtainx.data.checkInOrder
import dev.bikram.obtainx.data.uiState
import dev.bikram.obtainx.data.withRelease
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun checkMergesMetadataWithoutResettingUserEdits() {
        val current = app.copy(pinned = true, categories = listOf("A", "B"), skipVersion = "3", lastError = "old")
        val result = current.withRelease(AppRelease("3", "https://example.org/3.apk", "", ""))
        assertTrue(result.pinned)
        assertEquals(current.categories, result.categories)
        assertEquals(null, result.lastError)
        assertEquals("Example", result.name)
        assertEquals(UpdateStatus.UP_TO_DATE, result.uiState(versions).status)
    }
}
