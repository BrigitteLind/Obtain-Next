package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.AppStore
import dev.bikram.obtainnext.data.BackupCodec
import dev.bikram.obtainnext.data.Settings
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Monet/dynamic-color settings were removed in v3; legacy values must keep working. */
class ThemeSettingsTest {
    @Test
    fun legacyMonetModesMapToPlainThemeModes() {
        assertEquals(0, AppStore.normalizeThemeMode(3)) // Monet · follow system -> follow system
        assertEquals(1, AppStore.normalizeThemeMode(4)) // Monet · light -> light
        assertEquals(2, AppStore.normalizeThemeMode(5)) // Monet · dark -> dark
    }

    @Test
    fun plainAndUnknownThemeModesAreNormalized() {
        assertEquals(0, AppStore.normalizeThemeMode(0))
        assertEquals(1, AppStore.normalizeThemeMode(1))
        assertEquals(2, AppStore.normalizeThemeMode(2))
        assertEquals(0, AppStore.normalizeThemeMode(-1))
        assertEquals(0, AppStore.normalizeThemeMode(6))
        assertEquals(0, AppStore.normalizeThemeMode(99))
    }

    @Test
    fun settingsFromJsonDropsRemovedMonetFieldsAndNormalizesTheme() {
        val legacy = JSONObject(
            """{"themeMode":4,"paletteStyle":3,"keyColorIndex":2,"checkOnLaunch":false,"language":"zh-CN"}""",
        )
        val settings = AppStore.settingsFromJson(legacy)
        assertEquals(1, settings.themeMode)
        assertEquals(false, settings.checkOnLaunch)
        assertEquals("zh-CN", settings.language)
    }

    @Test
    fun settingsToJsonNoLongerWritesMonetFields() {
        val json = AppStore.settingsToJson(Settings(themeMode = 2))
        assertEquals(2, json.getInt("themeMode"))
        assertFalse(json.has("paletteStyle"))
        assertFalse(json.has("keyColorIndex"))
    }

    @Test
    fun exportedBackupHasNoMonetFieldsAndLegacyBackupStillImports() {
        val encoded = JSONObject(BackupCodec.encode(emptyList(), Settings(themeMode = 5)))
        val exported = encoded.getJSONObject("settings")
        assertEquals(2, exported.getInt("themeMode"))
        assertFalse(exported.has("paletteStyle"))
        assertFalse(exported.has("keyColorIndex"))

        val legacy = """{"apps":[],"settings":{"themeMode":3,"paletteStyle":7,"keyColorIndex":6}}"""
        val decoded = BackupCodec.decode(legacy, emptyList()).settings
        assertEquals(Settings(themeMode = 0), decoded)

        val outOfRange = """{"apps":[],"settings":{"themeMode":99}}"""
        assertNull(BackupCodec.decode(outOfRange, emptyList()).settings)
    }

    @Test
    fun appearanceSettingsRoundTripLocallyAndInPortableBackups() {
        val custom = Settings(
            themeMode = 2, language = "en", blurEnabled = false, wideScreenBottomBar = true,
            showUpdateBadge = false, topBarBlur = false, topBarExpandable = false, cardCompact = true,
        )
        val json = AppStore.settingsToJson(custom)
        assertTrue(json.getBoolean("wideScreenBottomBar"))
        assertFalse(json.getBoolean("showUpdateBadge"))
        assertFalse(json.getBoolean("topBarBlur"))
        assertFalse(json.getBoolean("topBarExpandable"))
        assertTrue(json.getBoolean("cardCompact"))
        assertEquals(custom, AppStore.settingsFromJson(json))
        val encoded = BackupCodec.encode(emptyList(), custom.copy(backgroundChecks = true))
        assertEquals(custom, BackupCodec.decode(encoded, emptyList()).settings)
    }

    @Test
    fun legacyAndInvalidAppearanceSettingsUseCompatibleDefaults() {
        val defaults = Settings()
        assertFalse(defaults.wideScreenBottomBar)
        assertTrue(defaults.showUpdateBadge && defaults.topBarBlur && defaults.topBarExpandable)
        assertFalse(defaults.cardCompact)
        val legacy = """{"themeMode":0,"topBarBlur":null,"showUpdateBadge":"invalid","cardCompact":{}}"""
        assertEquals(defaults, AppStore.settingsFromJson(JSONObject(legacy)))
        assertEquals(defaults, BackupCodec.decode("""{"apps":[],"settings":$legacy}""", emptyList()).settings)
    }

    @Test
    fun defaultSettingsUseFollowSystemTheme() {
        val defaults = Settings()
        assertEquals(0, defaults.themeMode)
        assertTrue(AppStore.settingsFromJson(JSONObject()).themeMode == 0)
    }

    @Test
    fun matchAppIconColorsDefaultsOffAndRoundTripsLocallyAndInBackups() {
        // Off by default and for backups written before this flag existed.
        assertFalse(Settings().matchAppIconColors)
        assertFalse(AppStore.settingsFromJson(JSONObject()).matchAppIconColors)
        assertFalse(AppStore.settingsFromJson(JSONObject("""{"themeMode":1}""")).matchAppIconColors)
        assertFalse(AppStore.settingsFromJson(JSONObject("""{"matchAppIconColors":"yes"}""")).matchAppIconColors)
        val legacyBackup = """{"apps":[],"settings":{"themeMode":1,"cardCompact":true}}"""
        assertFalse(BackupCodec.decode(legacyBackup, emptyList()).settings!!.matchAppIconColors)

        // Local settings JSON keeps the flag.
        val on = Settings(themeMode = 2, cardCompact = true, matchAppIconColors = true)
        val json = AppStore.settingsToJson(on)
        assertTrue(json.getBoolean("matchAppIconColors"))
        assertTrue(AppStore.settingsFromJson(json).matchAppIconColors)
        assertEquals(on, AppStore.settingsFromJson(json))

        // Portable backups keep the flag too.
        val encoded = BackupCodec.encode(emptyList(), on)
        assertTrue(JSONObject(encoded).getJSONObject("settings").getBoolean("matchAppIconColors"))
        assertTrue(BackupCodec.decode(encoded, emptyList()).settings!!.matchAppIconColors)

        // Turning it off round-trips as false.
        val off = Settings(matchAppIconColors = false)
        val offJson = AppStore.settingsToJson(off)
        assertFalse(offJson.getBoolean("matchAppIconColors"))
        assertFalse(AppStore.settingsFromJson(offJson).matchAppIconColors)
    }
}
