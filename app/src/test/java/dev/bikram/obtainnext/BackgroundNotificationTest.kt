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
}
