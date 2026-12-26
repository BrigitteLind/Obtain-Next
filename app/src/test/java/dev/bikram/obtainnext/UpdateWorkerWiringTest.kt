package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.shouldNotify
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regression guard for the background check wiring of installedVersionMatch.
 * UpdateWorker used to call shouldNotify(installed, lastNotified) only, so "off" entries still
 * notified and "versionCode" entries compared version names and de-duplicated by version string.
 */
class UpdateWorkerWiringTest {
    private val pkg = "org.example.app"
    private val app = TrackedApp(
        "id", "https://example.org", SourceType.GITHUB, "Example",
        packageName = pkg, installedVersion = "99.0", latestVersion = "1.0", latestVersionCode = 105L,
        latestApkUrl = "https://example.org/app.apk", installedVersionMatch = "versionCode",
    )

    private fun repoRoot(): File =
        generateSequence(File(".").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/java/dev/bikram/obtainnext/ObtainXViewModel.kt").isFile }
            ?: error("Cannot locate Obtain-Next checkout from working directory ${File(".").absoluteFile}")

    private fun source(relativePath: String): String = File(repoRoot(), relativePath).readText()

    @Test
    fun workerReadsInstalledVersionCodeAndPassesMatchAndCodeIntoDecision() {
        val worker = source("app/src/main/java/dev/bikram/obtainnext/data/UpdateWorker.kt")
        assertTrue("worker must read the live installed versionCode",
            worker.contains("val installedCode = context.packageManager.installedVersionCodeOf(pkg)"))
        assertTrue("worker must pass the code and the app's match preference",
            worker.contains(
                "app.shouldNotify(installed, history.getString(pkg, null), installedCode, app.installedVersionMatch)",
            ))
        assertTrue("notification history must store the versionCode key in versionCode mode",
            worker.contains("editor.putString(pkg, app.notificationVersionKey())"))

        val checks = source("app/src/main/java/dev/bikram/obtainnext/data/VersionDetection.kt")
        assertTrue("versionCode mode must compare numeric codes when both are available",
            checks.contains("if (match == InstalledVersionMatch.VERSION_CODE && latestCode != null && installedVersionCode != null)"))
        assertTrue("OFF mode must never report an update",
            checks.contains("if (match == InstalledVersionMatch.OFF) return false"))
    }

    @Test
    fun workerDecisionUsesVersionCodeAndHonorsOffAndTrackOnly() {
        // Worker passes the live code (100) and app.installedVersionMatch: numeric 105 > 100 wins
        // even though versionName "99.0" looks newer than "1.0".
        assertTrue(app.shouldNotify("99.0", null, 100L, app.installedVersionMatch))
        // The history stores the remote versionCode "105", so the same release is announced once.
        assertFalse(app.shouldNotify("99.0", "105", 100L, app.installedVersionMatch))
        assertTrue(app.shouldNotify("99.0", "104", 100L, app.installedVersionMatch))
        // An installed code >= remote code means no update, though the versionName is older.
        assertFalse(app.shouldNotify("0.9", null, 105L, app.installedVersionMatch))
        assertFalse(app.shouldNotify("0.9", null, 110L, app.installedVersionMatch))

        // OFF never produces a background notification, even without an explicit override.
        val off = app.copy(installedVersionMatch = "off")
        assertFalse(off.shouldNotify("0.9", null, 1L, off.installedVersionMatch))
        // Track-only and on-demand-only entries never notify.
        assertFalse(app.copy(trackOnly = true).shouldNotify("0.9", null, 1L, "versionCode"))
        assertFalse(app.copy(onDemandOnly = true).shouldNotify("0.9", null, 1L, "versionCode"))
        // versionName preference still works through the same worker decision.
        val byName = app.copy(installedVersionMatch = "versionName")
        assertTrue(byName.shouldNotify("0.9", null, 105L, byName.installedVersionMatch))
        assertFalse(byName.shouldNotify("99.0", null, 1L, byName.installedVersionMatch))
    }
}
