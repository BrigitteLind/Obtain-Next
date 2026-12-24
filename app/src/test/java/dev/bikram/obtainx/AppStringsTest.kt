package dev.bikram.obtainx

import dev.bikram.obtainx.data.AppLanguageTags
import dev.bikram.obtainx.data.AppStrings
import dev.bikram.obtainx.data.LANGUAGE_EN
import dev.bikram.obtainx.data.LANGUAGE_SYSTEM
import dev.bikram.obtainx.data.LANGUAGE_ZH_CN
import org.junit.Assert.assertEquals
import org.junit.Test

class AppStringsTest {

    @Test
    fun languageTagOrderMatchesSettingsDropdown() {
        assertEquals(listOf(LANGUAGE_SYSTEM, LANGUAGE_ZH_CN, LANGUAGE_EN), AppLanguageTags)
    }

    @Test
    fun normalizeLanguageFallsBackToSystem() {
        assertEquals(LANGUAGE_ZH_CN, AppStrings.normalizeLanguage("zh-CN"))
        assertEquals(LANGUAGE_EN, AppStrings.normalizeLanguage("en"))
        assertEquals(LANGUAGE_SYSTEM, AppStrings.normalizeLanguage("system"))
        assertEquals(LANGUAGE_SYSTEM, AppStrings.normalizeLanguage(null))
        assertEquals(LANGUAGE_SYSTEM, AppStrings.normalizeLanguage(""))
        assertEquals(LANGUAGE_SYSTEM, AppStrings.normalizeLanguage("fr-FR"))
    }
}
