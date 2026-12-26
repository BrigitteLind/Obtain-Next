package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.AppStore
import dev.bikram.obtainnext.data.BackupCodec
import dev.bikram.obtainnext.data.Settings
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.UpdateStatus
import dev.bikram.obtainnext.data.uiState
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {
    private val app = TrackedApp(
        id = "original", url = "https://github.com/demo/example", sourceType = SourceType.GITHUB,
        name = "Example", author = "demo", packageName = "demo.example", latestVersion = "1.2",
        latestVersionCode = 41L, latestApkUrl = "https://example.org/demo.apk", latestNotes = "a\nb",
        latestReleaseDate = "2026-01-01", latestApkSize = 4_500_000_000L, iconUrl = "https://example.org/icon.png",
        installedVersion = "1.1", includePrereleases = true, versionRegex = "v(.*)", apkFilterRegex = "arm64",
        skipVersion = "1.2", pinned = true, addedAt = 100L,
        lastCheckedAt = 200L, lastError = "offline",
        trackOnly = true, onDemandOnly = true, allowedSigningCertHashes = "AA:BB:CC:DD",
        minUpdateAgeDays = 3, versionSource = "releaseTitle", installedVersionMatch = "versionCode",
        apkFilterInvert = true, fallbackToOlderReleases = false, consecutiveFailedChecks = 2,
        latestVersionChangedAt = 300L, lastSuccessAt = 400L, updateHealthDismissedVersion = "1.2",
        availableApkUrls = listOf("https://example.org/demo.apk", "https://example.org/demo-arm64.apk"),
        preferredApkIndex = 1,
    )

    @Test
    fun nativeRoundTripPreservesAllFieldsExceptIdentityAndDevicePreferences() {
        val settings = Settings(
            themeMode = 2, language = "zh-CN", checkOnLaunch = false,
            includePrereleasesDefault = true, rootInstall = true, backgroundChecks = true, blurEnabled = false,
            minUpdateAgeDays = 5,
        )
        val encoded = BackupCodec.encode(listOf(app), settings)
        val root = JSONObject(encoded)
        assertFalse(root.getJSONObject("settings").has("rootInstall"))
        assertFalse(root.getJSONObject("settings").has("backgroundChecks"))
        val full = root.getJSONObject("obtainNext").getJSONArray("apps").getJSONObject(0)
        assertFalse(full.has("category"))
        assertFalse(full.has("categories"))
        assertEquals(app, AppStore.appFromJson(full))
        val decoded = BackupCodec.decode(encoded, emptyList())
        assertEquals(settings.copy(rootInstall = false, backgroundChecks = false), decoded.settings)
        val restored = decoded.apps.single()
        assertNotEquals(app.id, restored.id)
        assertEquals(app, restored.copy(id = app.id))
        assertTrue(BackupCodec.decode(encoded, decoded.apps).apps.isEmpty())
    }

    @Test
    fun compatibleSectionWorksWithoutNativeExtension() {
        val root = JSONObject(BackupCodec.encode(listOf(app), Settings()))
        val compatible = root.getJSONArray("apps")
        val decoded = BackupCodec.decode(compatible.toString(), emptyList())
        assertNull(decoded.settings)
        val restored = decoded.apps.single()
        assertFalse(compatible.getJSONObject(0).has("categories"))
        assertFalse(compatible.getJSONObject(0).has("category"))
        assertEquals(app.sourceType, restored.sourceType)
        assertEquals(app.latestApkUrl, restored.latestApkUrl)
        assertEquals(app.latestNotes, restored.latestNotes)
        assertEquals(app.versionRegex, restored.versionRegex)
        assertEquals(app.apkFilterRegex, restored.apkFilterRegex)
        assertEquals(app.packageName, restored.packageName)
        assertTrue(restored.includePrereleases && restored.pinned)
        val additional = JSONObject(compatible.getJSONObject(0).getString("additionalSettings"))
        assertEquals(app.trackOnly, additional.getBoolean("trackOnly"))
        assertEquals(app.minUpdateAgeDays, additional.getInt("minUpdateAgeDays"))
        assertEquals(app.apkFilterInvert, additional.getBoolean("apkFilterInvert"))
        assertEquals(app.fallbackToOlderReleases, additional.getBoolean("fallbackToOlderReleases"))
        assertEquals(app.versionSource, additional.getString("versionSource"))
        assertEquals(app.installedVersionMatch, additional.getString("installedVersionMatch"))
        assertEquals(app.allowedSigningCertHashes, additional.getString("allowedSigningCertHashes"))
        assertEquals(app.trackOnly, restored.trackOnly)
        assertEquals(app.minUpdateAgeDays, restored.minUpdateAgeDays)
        assertEquals(app.apkFilterInvert, restored.apkFilterInvert)
        assertEquals(app.fallbackToOlderReleases, restored.fallbackToOlderReleases)
        assertEquals(app.versionSource, restored.versionSource)
        assertEquals(app.installedVersionMatch, restored.installedVersionMatch)
        assertEquals(app.allowedSigningCertHashes, restored.allowedSigningCertHashes)
    }

    @Test
    fun nativeLegacyCategoryKeysAreIgnoredAndNeverEnableDeviceFeatures() {
        val backup = """{
            "apps":[{"url":"https://ignored.example"}],
            "obtainxMiuix":{"version":1,"apps":[
                {"url":"https://old.example", "category":"  Old ","latestVersion":null,"author":null},
                {"url":null}, null, {}
            ]},
            "settings":{"themeMode":2,"rootInstall":true,"backgroundChecks":true}
        }"""
        val decoded = BackupCodec.decode(backup, emptyList())
        val restored = decoded.apps.single()
        assertEquals("https://old.example", restored.url)
        assertNull(restored.latestVersion)
        assertEquals("", restored.author)
        assertEquals(Settings(themeMode = 2), decoded.settings)
        val reencoded = JSONObject(BackupCodec.encode(listOf(restored), Settings()))
        val full = reencoded.getJSONObject("obtainNext").getJSONArray("apps").getJSONObject(0)
        assertFalse(full.has("categories"))
        assertFalse(full.has("category"))
        assertFalse(reencoded.getJSONArray("apps").getJSONObject(0).has("categories"))
    }

    @Test
    fun appendOnlySkipsDuplicateUrlsEmptyAndMalformedRows() {
        val backup = """{"apps":[null, 3, {}, {"url":null}, {"url":42}, {"url":"  "},
            {"url":" HTTPS://github.com/DEMO/example/// "},
            {"url":" org.example.app ","name":"First"}, {"url":"org.EXAMPLE.app/","name":"Second"}
        ], "settings":{"themeMode":99}}"""
        val decoded = BackupCodec.decode(backup, listOf(app))
        val restored = decoded.apps.single()
        assertNull(decoded.settings)
        assertEquals("First", restored.name)
        assertEquals("org.example.app", restored.url)
        assertEquals(SourceType.FDROID, restored.sourceType)
    }

    @Test
    fun obtainiumSupportsNativeObjectsAndArraysAndIgnoresMalformedNestedJson() {
        val backup = """[
            {"url":"https://a.example", "categories":[" One ",null,3,"","Two","One"],
             "additionalSettings":{"appId":"a.example","includePrereleases":true},
             "apkUrls":[{"url":"https://a.example/a.apk"}]},
            {"url":"https://b.example", "apkUrls":["https://b.example/b.apk"]},
            {"url":"https://c.example", "additionalSettings":"{", "apkUrls":"["}
        ]"""
        val (first, second, third) = BackupCodec.decode(backup, emptyList()).apps
        assertEquals("a.example", first.packageName)
        assertTrue(first.includePrereleases)
        assertEquals("https://a.example/a.apk", first.latestApkUrl)
        assertEquals("https://b.example/b.apk", second.latestApkUrl)
        assertNull(third.latestApkUrl)
        assertNull(third.packageName)
    }

    @Test
    fun jsonNullDoesNotBecomeTextOrNumericZero() {
        val minimal = TrackedApp("id", "https://example.org", SourceType.HTML, "Example")
        val encoded = BackupCodec.encode(listOf(minimal), Settings())
        assertEquals(minimal, BackupCodec.decode(encoded, emptyList()).apps.single().copy(id = minimal.id))
        val record = JSONObject(encoded).getJSONArray("apps").getJSONObject(0)
        record.put("apkUrls", JSONArray().put(JSONArray().put(JSONObject.NULL)))
        record.put("additionalSettings", JSONObject().put("appId", JSONObject.NULL))
        val decoded = BackupCodec.decode(JSONArray().put(record).toString(), emptyList()).apps.single()
        assertNull(decoded.installedVersion)
        assertNull(decoded.latestVersion)
        assertNull(decoded.latestNotes)
        assertNull(decoded.latestApkUrl)
        assertNull(decoded.packageName)
    }

    @Test
    fun missingValuesAreCleanedInLocalStorageAndAllBackupFormats() {
        for (missing in listOf(JSONObject.NULL, "null", "  NuLL\n", "undefined", "", " \t")) {
            val row = JSONObject().put("url", app.url)
                .put("packageName", missing).put("installedVersion", missing).put("latestVersion", missing)
                .put("skipVersion", missing).put("additionalSettings", JSONObject().put("appId", missing))
            val records = JSONArray().put(row)
            val restored = listOf(
                AppStore.appFromJson(row),
                BackupCodec.decode(records.toString(), emptyList()).apps.single(),
                BackupCodec.decode("""{"obtainNext":{"apps":$records}}""", emptyList()).apps.single(),
                BackupCodec.decode("""{"obtainxMiuix":{"apps":$records}}""", emptyList()).apps.single(),
            )
            restored.forEach { item ->
                assertNull(item.packageName)
                assertNull(item.installedVersion)
                assertNull(item.latestVersion)
                assertNull(item.skipVersion)
                assertEquals(UpdateStatus.NOT_INSTALLED, item.uiState(emptyMap()).status)
            }
        }
    }

    @Test
    fun exportsSanitizeVersionsButPreserveFreeFormText() {
        val item = app.copy(packageName = "null", installedVersion = "NULL", latestVersion = " ",
            versionRegex = "null", apkFilterRegex = "undefined", latestNotes = "  release notes\n")
        val root = JSONObject(BackupCodec.encode(listOf(item), Settings()))
        val full = root.getJSONObject("obtainNext").getJSONArray("apps").getJSONObject(0)
        val compatible = root.getJSONArray("apps").getJSONObject(0)
        listOf(full, compatible).forEach { row ->
            assertTrue(row.isNull("installedVersion"))
            assertTrue(row.isNull("latestVersion"))
        }
        assertTrue(full.isNull("packageName"))
        assertFalse(JSONObject(compatible.getString("additionalSettings")).has("appId"))
        listOf(root, root.getJSONArray("apps")).forEach { document ->
            val restored = BackupCodec.decode(document.toString(), emptyList()).apps.single()
            assertEquals(item.latestNotes, restored.latestNotes)
            assertEquals(item.versionRegex, restored.versionRegex)
            assertEquals(item.apkFilterRegex, restored.apkFilterRegex)
        }
    }

    @Test
    fun restoredVersionIsHistoricalUntilTheDeviceConfirmsInstallation() {
        val old = """{"obtainxMiuix":{"apps":[{"url":"https://old.example", "packageName":"demo.example",
            "installedVersion":"1.1", "latestVersion":"1.2"}]}}"""
        val restored = BackupCodec.decode(old, emptyList()).apps.single()
        assertEquals("1.1", restored.installedVersion)
        assertEquals(UpdateStatus.NOT_INSTALLED, restored.uiState(emptyMap()).status)
        assertEquals(UpdateStatus.NOT_INSTALLED, restored.uiState(mapOf("demo.example" to null)).status)
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, restored.uiState(mapOf("demo.example" to "1.0")).status)
        assertEquals(UpdateStatus.UP_TO_DATE, restored.uiState(mapOf("demo.example" to "1.2")).status)
        val compatible = """[{"url":"https://example.org","installedVersion":"1.1","latestVersion":"1.2"}]"""
        val unknown = BackupCodec.decode(compatible, emptyList()).apps.single().uiState(emptyMap())
        assertNull(unknown.installedVersion)
        assertEquals(UpdateStatus.NOT_INSTALLED, unknown.status)
    }

    @Test
    fun emptyArrayIsValidButUnexpectedDocumentsFail() {
        assertTrue(BackupCodec.decode("\uFEFF[]", emptyList()).apps.isEmpty())
        listOf("", "{", "{}", "null", "[] trailing", "{\"apps\":null}").forEach { invalid ->
            assertThrows(JSONException::class.java) { BackupCodec.decode(invalid, emptyList()) }
        }
    }

    @Test
    fun newFieldsFallBackToDefaultsForLegacyJsonAndBackups() {
        val legacy = JSONObject().put("id", "old").put("url", "https://old.example")
        val parsed = AppStore.appFromJson(legacy)
        assertFalse(parsed.trackOnly)
        assertFalse(parsed.onDemandOnly)
        assertNull(parsed.allowedSigningCertHashes)
        assertNull(parsed.minUpdateAgeDays)
        assertNull(parsed.versionSource)
        assertNull(parsed.installedVersionMatch)
        assertFalse(parsed.apkFilterInvert)
        assertTrue(parsed.fallbackToOlderReleases)
        assertEquals(0, parsed.consecutiveFailedChecks)
        assertNull(parsed.latestVersionChangedAt)
        assertNull(parsed.lastSuccessAt)
        assertNull(parsed.updateHealthDismissedVersion)
        assertEquals(emptyList<String>(), parsed.availableApkUrls)
        assertEquals(0, parsed.preferredApkIndex)
        assertEquals(0, AppStore.settingsFromJson(JSONObject()).minUpdateAgeDays)

        val oldBackup = """{"obtainxMiuix":{"apps":[{"url":"https://old.example"}]},"settings":{"themeMode":2}}"""
        val fromMiuix = BackupCodec.decode(oldBackup, emptyList())
        assertEquals(parsed.copy(id = fromMiuix.apps.single().id, addedAt = fromMiuix.apps.single().addedAt),
            fromMiuix.apps.single())
        assertEquals(Settings(themeMode = 2), fromMiuix.settings)
        val fromObtainium = BackupCodec.decode("""[{"url":"https://a.example"}]""", emptyList()).apps.single()
        assertTrue(fromObtainium.fallbackToOlderReleases)
        assertFalse(fromObtainium.trackOnly)
        assertNull(fromObtainium.minUpdateAgeDays)
        assertEquals(emptyList<String>(), fromObtainium.availableApkUrls)
    }

    @Test
    fun malformedNewFieldsUseSafeDefaults() {
        val malformed = JSONObject().put("id", "m").put("url", "https://m.example")
            .put("trackOnly", "invalid").put("onDemandOnly", JSONObject.NULL)
            .put("allowedSigningCertHashes", "null").put("minUpdateAgeDays", "bad")
            .put("versionSource", "undefined").put("installedVersionMatch", "   ")
            .put("apkFilterInvert", 42).put("fallbackToOlderReleases", JSONObject.NULL)
            .put("consecutiveFailedChecks", "oops").put("latestVersionChangedAt", "none")
            .put("lastSuccessAt", "null").put("updateHealthDismissedVersion", JSONObject.NULL)
            .put("availableApkUrls", "not-an-array").put("preferredApkIndex", -3)
        val parsed = AppStore.appFromJson(malformed)
        assertFalse(parsed.trackOnly)
        assertFalse(parsed.onDemandOnly)
        assertNull(parsed.allowedSigningCertHashes)
        assertNull(parsed.minUpdateAgeDays)
        assertNull(parsed.versionSource)
        assertNull(parsed.installedVersionMatch)
        assertFalse(parsed.apkFilterInvert)
        assertTrue(parsed.fallbackToOlderReleases)
        assertEquals(0, parsed.consecutiveFailedChecks)
        assertNull(parsed.latestVersionChangedAt)
        assertNull(parsed.lastSuccessAt)
        assertNull(parsed.updateHealthDismissedVersion)
        assertEquals(emptyList<String>(), parsed.availableApkUrls)
        assertEquals(0, parsed.preferredApkIndex)
        assertEquals(0, AppStore.settingsFromJson(JSONObject().put("minUpdateAgeDays", "invalid")).minUpdateAgeDays)

        val compatible = JSONArray().put(JSONObject().put("url", "https://m.example")
            .put("additionalSettings", JSONObject().put("minUpdateAgeDays", "bad")
                .put("fallbackToOlderReleases", JSONObject.NULL).put("trackOnly", "invalid")))
        val restored = BackupCodec.decode(compatible.toString(), emptyList()).apps.single()
        assertNull(restored.minUpdateAgeDays)
        assertTrue(restored.fallbackToOlderReleases)
        assertFalse(restored.trackOnly)
    }
}
