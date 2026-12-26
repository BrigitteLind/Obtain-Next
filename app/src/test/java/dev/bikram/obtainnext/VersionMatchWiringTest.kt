package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.CheckResult
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.UpdateStatus
import dev.bikram.obtainnext.data.canInstall
import dev.bikram.obtainnext.data.shouldNotify
import dev.bikram.obtainnext.data.uiState
import dev.bikram.obtainnext.data.updateStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regression guard for the production wiring of installedVersionMatch = "versionCode".
 * InstalledVersionMatch/updateStatus are correct in isolation, but the aggregation layer used
 * to pass no versionCodes at all, silently falling back to a versionName comparison. These tests
 * pin both the production call sites and the resulting behavior when live versionCodes flow in.
 */
class VersionMatchWiringTest {
    private val pkg = "org.example.app"
    private val app = TrackedApp(
        "id", "https://example.org", SourceType.GITHUB, "Example",
        packageName = pkg, installedVersion = "1", latestVersion = "1.0", latestVersionCode = 105L,
        latestApkUrl = "https://example.org/app.apk", installedVersionMatch = "versionCode",
    )

    private fun repoRoot(): File =
        generateSequence(File(".").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/java/dev/bikram/obtainnext/ObtainXViewModel.kt").isFile }
            ?: error("Cannot locate Obtain-Next checkout from working directory ${File(".").absoluteFile}")

    private fun source(relativePath: String): String = File(repoRoot(), relativePath).readText()

    @Test
    fun viewModelTracksLiveVersionCodesAndFeedsEveryAggregationCallSite() {
        val vm = source("app/src/main/java/dev/bikram/obtainnext/ObtainXViewModel.kt")

        assertTrue("VM must expose installedVersionCodes state",
            vm.contains("val installedVersionCodes = MutableStateFlow<Map<String, Long?>>(emptyMap())"))
        assertTrue("refreshInstalledVersions must populate versionCodes from PackageManager",
            vm.contains("installedVersionCodes.value = packages.associateWith(pm::installedVersionCodeOf)"))
        assertTrue("appStates must combine live versionCodes",
            vm.contains("combine(store.apps, installedVersions, installedVersionCodes) { list, versions, codes ->"))
        assertTrue("appStates must pass versionCodes into uiState", vm.contains("app.uiState(versions, codes)"))
        assertTrue("refresh result message must evaluate the live code map",
            vm.contains("updated.uiState(installedVersions.value, installedVersionCodes.value).status"))
        assertTrue("install queue must pass versionCodes to canInstall",
            vm.contains("it.canInstall(it.app, installedVersions.value, installedVersionCodes.value)"))
        assertTrue("re-check before each queued install must pass versionCodes",
            vm.contains("result.canInstall(current, installedVersions.value, installedVersionCodes.value)"))
        assertTrue("downloadAndInstall guard must use the same status as the UI",
            vm.contains("target.uiState(installedVersions.value, installedVersionCodes.value)"))
        assertTrue("trackOnly stays blocked before download", vm.contains("if (target.trackOnly)"))

        // No production aggregation call may keep relying on the empty-map default.
        assertFalse("uiState must not be called without live versionCodes",
            Regex("""\.uiState\(installedVersions\.value\)""").containsMatchIn(vm))
        assertFalse("canInstall must not be called without live versionCodes",
            Regex("""\.canInstall\([^)]*installedVersions\.value\)""").containsMatchIn(vm))
    }

    @Test
    fun productionAggregationWithLiveVersionCodesEnablesVersionCodeMatching() {
        // installedVersionMatch = "versionCode"; remote code 105 beats installed code 100 even
        // though the installed versionName "99.0" looks newer than the remote "1.0".
        val versions = mapOf(pkg to "99.0")
        val codes = mapOf<String, Long?>(pkg to 100L)
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, app.uiState(versions, codes).status)
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, app.updateStatus("99.0", "versionCode", 100L))
        assertTrue(CheckResult(app).canInstall(app, versions, codes))

        // Same code, even with a much older installed name: up to date and not installable.
        val sameCodes = mapOf<String, Long?>(pkg to 105L)
        assertEquals(UpdateStatus.UP_TO_DATE, app.uiState(versions, sameCodes).status)
        assertFalse(CheckResult(app).canInstall(app, versions, sameCodes))

        // Newer installed code: up to date.
        val newerCodes = mapOf<String, Long?>(pkg to 110L)
        assertEquals(UpdateStatus.UP_TO_DATE, app.uiState(versions, newerCodes).status)
        assertFalse(CheckResult(app).canInstall(app, versions, newerCodes))

        // Without versionCodes the same entry falls back to versionName and reports up to date:
        // this is exactly why production has to pass the live map.
        assertEquals(UpdateStatus.UP_TO_DATE, app.uiState(versions).status)

        // versionName preference still compares names and ignores codes.
        val byName = app.copy(installedVersionMatch = "versionName")
        assertEquals(UpdateStatus.UP_TO_DATE, byName.uiState(versions, codes).status)
        assertFalse(CheckResult(byName).canInstall(byName, versions, codes))
        assertEquals(
            UpdateStatus.UPDATE_AVAILABLE,
            byName.uiState(mapOf(pkg to "0.9"), mapOf<String, Long?>(pkg to 200L)).status,
        )
    }

    @Test
    fun offMatchNeverOffersAnUpdateEvenWhenVersionCodesAreSupplied() {
        val off = app.copy(installedVersionMatch = "off")
        val versions = mapOf(pkg to "0.9")
        val codes = mapOf<String, Long?>(pkg to 1L)
        assertEquals(UpdateStatus.UP_TO_DATE, off.uiState(versions, codes).status)
        assertEquals(UpdateStatus.UP_TO_DATE, off.updateStatus("0.9", "off", 1L))
        assertFalse(CheckResult(off).canInstall(off, versions, codes))
        assertFalse(off.shouldNotify("0.9", null, 1L, "off"))
    }
}
