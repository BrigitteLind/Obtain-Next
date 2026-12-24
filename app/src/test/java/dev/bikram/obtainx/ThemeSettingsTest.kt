package dev.bikram.obtainx

import dev.bikram.obtainx.data.AppStore
import dev.bikram.obtainx.data.BackupCodec
import dev.bikram.obtainx.data.Settings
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
    fun defaultSettingsUseFollowSystemTheme() {
        val defaults = Settings()
        assertEquals(0, defaults.themeMode)
        assertTrue(AppStore.settingsFromJson(JSONObject()).themeMode == 0)
    }
}
