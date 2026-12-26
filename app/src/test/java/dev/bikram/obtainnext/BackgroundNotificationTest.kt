package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.Settings
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.shouldNotify
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundNotificationTest {
    private val app = TrackedApp(
        id = "demo",
        name = "Example",
        sourceType = SourceType.FDROID,
        url = "org.example.app",
        packageName = "org.example.app",
        installedVersion = "1.0",
        latestVersion = "2.0",
    )

    @Test fun disabledByDefault() {
        assertFalse(Settings().backgroundChecks)
    }

    @Test fun requiresLiveInstalledVersionEvenIfACachedVersionExists() {
        for (missing in listOf(null, "", " ", "null", " NuLL ", "undefined")) {
            assertFalse(app.shouldNotify(missing, null))
            assertFalse(app.copy(packageName = missing).shouldNotify("1.0", null))
            assertFalse(app.copy(latestVersion = missing).shouldNotify("1.0", null))
        }
    }

    @Test fun ignoresErrorsSkipsAndNonUpdates() {
        assertFalse(app.copy(lastError = "offline").shouldNotify("1.0", null))
        assertFalse(app.copy(skipVersion = "2.0").shouldNotify("1.0", null))
        assertFalse(app.copy(latestVersion = null).shouldNotify("1.0", null))
        assertFalse(app.shouldNotify("2.0", null))
        assertFalse(app.shouldNotify("3.0", null))
    }

    @Test fun notifiesOncePerVersion() {
        assertTrue(app.shouldNotify("1.0", null))
        assertFalse(app.shouldNotify("1.0", "2.0"))
        assertFalse(app.shouldNotify("1.0", " 2.0 "))
        assertTrue(app.copy(latestVersion = "2.1").shouldNotify("1.0", "2.0"))
    }

    @Test fun versionCodeMatchingComparesNumbersAndDeduplicatesByRemoteCode() {
        val code = app.copy(installedVersionMatch = "versionCode", latestVersion = "1.0", latestVersionCode = 105L)
        // Numeric 105 > 100 wins even though the installed versionName "99.0" looks newer.
        assertTrue(code.shouldNotify("99.0", null, 100L, "versionCode"))
        // Same or newer installed code: no notification, whatever the version names say.
        assertFalse(code.shouldNotify("0.1", null, 105L, "versionCode"))
        assertFalse(code.shouldNotify("0.1", null, 110L, "versionCode"))
        // The history stores the remote versionCode: a renamed tag with the same code stays quiet.
        assertFalse(code.shouldNotify("99.0", "105", 100L, "versionCode"))
        assertTrue(code.shouldNotify("99.0", "104", 100L, "versionCode"))
        // Without a usable installed code, versionName comparison decides.
        assertTrue(code.shouldNotify("0.9", null, null, "versionCode"))
        // The per-app preference is honored when the worker does not override it.
        assertTrue(code.shouldNotify("0.9", null, 100L))
        assertFalse(code.shouldNotify("0.9", null, 105L))
        // versionName preference ignores the live versionCode.
        assertTrue(app.shouldNotify("0.9", null, 105L, "versionName"))
    }

    @Test fun offMatchNeverNotifiesInBackground() {
        val off = app.copy(installedVersionMatch = "off", latestVersion = "9.9", latestVersionCode = 99L)
        assertFalse(off.shouldNotify("1.0", null, 1L))
        assertFalse(off.shouldNotify("1.0", null, 1L, "off"))
        assertFalse(app.shouldNotify("1.0", null, 1L, "off"))
        assertFalse(off.copy(installedVersionMatch = "versionName").shouldNotify("1.0", null, 1L, "off"))
    }

    @Test fun trackOnlyAndOnDemandOnlyNeverNotifyInVersionCodeMode() {
        val tracked = app.copy(trackOnly = true, latestVersion = "9.0", latestVersionCode = 99L,
            installedVersionMatch = "versionCode")
        assertFalse(tracked.shouldNotify("1.0", null, 1L, "versionCode"))
        assertFalse(app.copy(onDemandOnly = true).shouldNotify("1.0", null, 1L, "versionCode"))
    }
}
