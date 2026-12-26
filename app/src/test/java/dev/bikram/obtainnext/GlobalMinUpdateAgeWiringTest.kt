package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.AppRelease
import dev.bikram.obtainnext.data.Settings
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.UpdateStatus
import dev.bikram.obtainnext.data.updateStatus
import dev.bikram.obtainnext.data.withRelease
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regression guard for the production wiring of global Settings.minUpdateAgeDays.
 * A pure unit test of MinUpdateAge alone cannot detect a production call site that
 * relies on the zeroed default argument of withRelease, so this checks both the
 * call sites and the resulting suppression/override behavior.
 */
class GlobalMinUpdateAgeWiringTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L
    private val app = TrackedApp("id", "https://example.org/repo", SourceType.GITHUB, "Example", packageName = "example.org")
    private val young = AppRelease("9.0", "https://example.org/9.apk", "", "", releaseDateEpoch = now - 12 * 3_600_000L)
    private val aged = AppRelease("9.0", "https://example.org/9.apk", "", "", releaseDateEpoch = now - 5 * day)

    private fun repoRoot(): File =
        generateSequence(File(".").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/java/dev/bikram/obtainnext/ObtainXViewModel.kt").isFile }
            ?: error("Cannot locate Obtain-Next checkout from working directory ${File(".").absolutePath}")

    private fun source(relativePath: String): String =
        File(repoRoot(), relativePath).readText()

    @Test
    fun productionCallSitesPassGlobalMinimumUpdateAge() {
        val vm = source("app/src/main/java/dev/bikram/obtainnext/ObtainXViewModel.kt")
        val worker = source("app/src/main/java/dev/bikram/obtainnext/data/UpdateWorker.kt")

        assertTrue("manual/refresh check must pass global minimum age",
            vm.contains("current.withRelease(release, settings.value.minUpdateAgeDays)"))
        assertEquals("addApp and bulkAddSources seeds must pass global minimum age",
            2, Regex(Regex.escape("seed.withRelease(rel, settings.value.minUpdateAgeDays)")).findAll(vm).count())
        assertTrue("background check must pass global minimum age",
            worker.contains("current.withRelease(release, store.settings.value.minUpdateAgeDays)"))

        val unconfigured = Regex("""\.withRelease\((release|rel)\)""")
        assertFalse("no production call site may rely on the zero default",
            unconfigured.containsMatchIn(vm) || unconfigured.containsMatchIn(worker))
    }

    @Test
    fun globalMinimumAgeSuppressesYoungReleaseAndPerAppOverrideWins() {
        val global = Settings(minUpdateAgeDays = 3)

        // Global value suppresses a release published today: no version/APK/notes leak.
        val suppressed = app.withRelease(young, global.minUpdateAgeDays, now)
        assertNull(suppressed.latestVersion)
        assertNull(suppressed.latestApkUrl)
        assertTrue(suppressed.availableApkUrls.isEmpty())
        assertEquals(UpdateStatus.UP_TO_DATE, suppressed.updateStatus("1.0"))

        // Per-app 0 overrides the global 3-day threshold.
        val allowed = app.copy(minUpdateAgeDays = 0).withRelease(young, global.minUpdateAgeDays, now)
        assertEquals("9.0", allowed.latestVersion)
        assertEquals("https://example.org/9.apk", allowed.latestApkUrl)
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, allowed.updateStatus("1.0"))

        // Per-app 7 overrides a disabled global threshold.
        val stricter = app.copy(minUpdateAgeDays = 7).withRelease(aged, Settings().minUpdateAgeDays, now)
        assertNull(stricter.latestVersion)

        // Once the release is old enough, the global threshold allows it again.
        val agedResult = app.withRelease(aged, global.minUpdateAgeDays, now)
        assertEquals("9.0", agedResult.latestVersion)
    }

    @Test
    fun trackOnlyAndOnDemandOnlyAreDowngradedToUpToDateInAppStates() {
        val vm = source("app/src/main/java/dev/bikram/obtainnext/ObtainXViewModel.kt")
        val list = source("app/src/main/java/dev/bikram/obtainnext/ui/AppListScreen.kt")
        val main = source("app/src/main/java/dev/bikram/obtainnext/MainActivity.kt")

        assertTrue("appStates must downgrade both trackOnly and onDemandOnly",
            vm.contains("if ((app.onDemandOnly || app.trackOnly) && state.status == UpdateStatus.UPDATE_AVAILABLE)"))
        assertTrue("update badge must count appStates statuses",
            main.contains("val updateCount = states.count { it.status == UpdateStatus.UPDATE_AVAILABLE }"))
        assertTrue("list update counter must count visibleStates from appStates",
            list.contains("val updateCount = visibleStates.count { it.status == UpdateStatus.UPDATE_AVAILABLE }"))
        assertTrue("list update button must additionally guard trackOnly",
            list.contains("state.status == UpdateStatus.UPDATE_AVAILABLE && !app.trackOnly ->"))
    }
}
