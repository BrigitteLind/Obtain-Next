package dev.bikram.obtainx

import dev.bikram.obtainx.data.Settings
import dev.bikram.obtainx.data.SourceType
import dev.bikram.obtainx.data.TrackedApp
import dev.bikram.obtainx.data.shouldNotify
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
        assertFalse(app.shouldNotify(null, null))
        assertFalse(app.shouldNotify(" ", null))
        assertFalse(app.copy(packageName = null).shouldNotify("1.0", null))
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
        assertTrue(app.copy(latestVersion = "2.1").shouldNotify("1.0", "2.0"))
    }
}
