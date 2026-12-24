package dev.bikram.obtainx

import dev.bikram.obtainx.data.AppStore
import dev.bikram.obtainx.data.BackupCodec
import dev.bikram.obtainx.data.Settings
import dev.bikram.obtainx.data.SourceType
import dev.bikram.obtainx.data.TrackedApp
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
    )

    @Test
    fun nativeRoundTripPreservesAllFieldsExceptIdentityAndDevicePreferences() {
        val settings = Settings(
            themeMode = 2, language = "zh-CN", checkOnLaunch = false,
            includePrereleasesDefault = true, rootInstall = true, backgroundChecks = true, blurEnabled = false,
        )
        val encoded = BackupCodec.encode(listOf(app), settings)
        val root = JSONObject(encoded)
        assertFalse(root.getJSONObject("settings").has("rootInstall"))
        assertFalse(root.getJSONObject("settings").has("backgroundChecks"))
        val full = root.getJSONObject("obtainxMiuix").getJSONArray("apps").getJSONObject(0)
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
        val full = reencoded.getJSONObject("obtainxMiuix").getJSONArray("apps").getJSONObject(0)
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
    fun emptyArrayIsValidButUnexpectedDocumentsFail() {
        assertTrue(BackupCodec.decode("\uFEFF[]", emptyList()).apps.isEmpty())
        listOf("", "{", "{}", "null", "[] trailing", "{\"apps\":null}").forEach { invalid ->
            assertThrows(JSONException::class.java) { BackupCodec.decode(invalid, emptyList()) }
        }
    }
}
