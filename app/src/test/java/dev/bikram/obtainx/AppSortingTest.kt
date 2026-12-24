package dev.bikram.obtainx

import dev.bikram.obtainx.data.AppSort
import dev.bikram.obtainx.data.AppStore
import dev.bikram.obtainx.data.AppUiState
import dev.bikram.obtainx.data.BackupCodec
import dev.bikram.obtainx.data.Settings
import dev.bikram.obtainx.data.SourceType
import dev.bikram.obtainx.data.TrackedApp
import dev.bikram.obtainx.data.UpdateStatus
import dev.bikram.obtainx.data.sortApps
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class AppSortingTest {
    private fun state(
        id: String,
        name: String,
        pinned: Boolean = false,
        addedAt: Long = 0L,
        lastCheckedAt: Long? = null,
        status: UpdateStatus = UpdateStatus.UP_TO_DATE,
    ) = AppUiState(
        app = TrackedApp(
            id = id,
            url = "https://example.org/$id",
            sourceType = SourceType.HTML,
            name = name,
            pinned = pinned,
            addedAt = addedAt,
            lastCheckedAt = lastCheckedAt,
        ),
        installedVersion = null,
        status = status,
    )

    private fun names(states: List<AppUiState>) = states.map { it.app.name }

    @Test
    fun defaultNameAscendingPutsPinnedFirstThenCaseInsensitiveName() {
        assertEquals(AppSort.NAME_ASC, AppSort.DEFAULT)
        val input = listOf(state("1", "zeta"), state("2", "Beta"), state("3", "alpha"), state("4", "pinned-z", pinned = true))
        val sorted = sortApps(input, AppSort.DEFAULT)
        assertEquals(listOf("pinned-z", "alpha", "Beta", "zeta"), names(sorted))
        // Input order must not be mutated.
        assertEquals(listOf("zeta", "Beta", "alpha", "pinned-z"), names(input))
    }

    @Test
    fun pinnedAppsStayOnTopForEverySortMode() {
        val input = listOf(
            state("1", "aaa-update", addedAt = 100L, lastCheckedAt = 100L, status = UpdateStatus.UPDATE_AVAILABLE),
            state("2", "mmm-recent", addedAt = 90L, lastCheckedAt = 90L),
            state("3", "zzz-pinned", pinned = true, addedAt = 1L, lastCheckedAt = null, status = UpdateStatus.UP_TO_DATE),
        )
        AppSort.entries.forEach { mode ->
            val sorted = sortApps(input, mode)
            assertEquals("pinned app must lead for $mode", "zzz-pinned", sorted.first().app.name)
            assertEquals(input.size, sorted.size)
        }
    }

    @Test
    fun pinnedFirstOptionIsRemoved() {
        assertEquals(
            listOf("name_asc", "name_desc", "recently_added", "recently_checked", "update_available_first"),
            AppSort.entries.map { it.id },
        )
    }

    @Test
    fun nameDescendingKeepsPinnedOnTop() {
        val input = listOf(state("1", "alpha"), state("2", "Beta"), state("3", "zeta"), state("4", "pinned-a", pinned = true))
        assertEquals(listOf("pinned-a", "zeta", "Beta", "alpha"), names(sortApps(input, AppSort.NAME_DESC)))
        assertEquals(listOf("pinned-a", "alpha", "Beta", "zeta"), names(sortApps(input, AppSort.NAME_ASC)))
    }

    @Test
    fun recentlyAddedUsesNewestFirstAndNameTieBreak() {
        val input = listOf(
            state("1", "old", addedAt = 10L),
            state("2", "new-b", addedAt = 30L),
            state("3", "new-a", addedAt = 30L),
            state("4", "middle", addedAt = 20L),
        )
        assertEquals(listOf("new-a", "new-b", "middle", "old"), names(sortApps(input, AppSort.RECENTLY_ADDED)))
    }

    @Test
    fun recentlyCheckedPutsNeverCheckedLast() {
        val input = listOf(
            state("1", "never"),
            state("2", "old-check", lastCheckedAt = 10L),
            state("3", "new-check", lastCheckedAt = 30L),
            state("4", "mid-check", lastCheckedAt = 20L),
        )
        assertEquals(
            listOf("new-check", "mid-check", "old-check", "never"),
            names(sortApps(input, AppSort.RECENTLY_CHECKED)),
        )
    }

    @Test
    fun updatesFirstRanksUpdateThenNotInstalledThenUpToDate() {
        val input = listOf(
            state("1", "a-uptodate", status = UpdateStatus.UP_TO_DATE),
            state("2", "b-notinstalled", status = UpdateStatus.NOT_INSTALLED),
            state("3", "c-update", status = UpdateStatus.UPDATE_AVAILABLE),
            state("4", "z-pinned", pinned = true, status = UpdateStatus.UP_TO_DATE),
        )
        assertEquals(
            listOf("z-pinned", "c-update", "b-notinstalled", "a-uptodate"),
            names(sortApps(input, AppSort.UPDATE_AVAILABLE_FIRST)),
        )
    }

    @Test
    fun unknownSortIdsFallBackToDefault() {
        assertEquals(AppSort.DEFAULT, AppSort.fromId(null))
        assertEquals(AppSort.DEFAULT, AppSort.fromId(""))
        assertEquals(AppSort.DEFAULT, AppSort.fromId("no-such-sort"))
        assertEquals(AppSort.NAME_ASC, AppSort.fromId(AppSort.LEGACY_PINNED_FIRST_ID))
        assertEquals(AppSort.NAME_DESC, AppSort.fromId(AppSort.NAME_DESC.id))
    }

    @Test
    fun sortModeRoundTripsThroughSettingsAndUnknownStoredValueIsNormalized() {
        val settings = Settings(sortMode = AppSort.RECENTLY_ADDED.id)
        assertEquals(settings, AppStore.settingsFromJson(AppStore.settingsToJson(settings)))
        val legacy = AppStore.settingsFromJson(JSONObject())
        assertEquals(AppSort.DEFAULT.id, legacy.sortMode)
        val retired = AppStore.settingsFromJson(JSONObject().put("sortMode", AppSort.LEGACY_PINNED_FIRST_ID))
        assertEquals(AppSort.NAME_ASC.id, retired.sortMode)
        val corrupt = AppStore.settingsFromJson(JSONObject().put("sortMode", "future-mode"))
        assertEquals(AppSort.DEFAULT.id, corrupt.sortMode)
        assertEquals(AppSort.NAME_ASC.id, AppStore.settingsToJson(Settings(sortMode = AppSort.LEGACY_PINNED_FIRST_ID)).getString("sortMode"))
        assertEquals(AppSort.DEFAULT.id, AppStore.settingsToJson(Settings(sortMode = "future-mode")).getString("sortMode"))
    }

    @Test
    fun backupRoundTripsSortModeAndDefaultsMissingValue() {
        val settings = Settings(sortMode = AppSort.NAME_DESC.id)
        val encoded = BackupCodec.encode(emptyList(), settings)
        assertEquals(AppSort.NAME_DESC.id, BackupCodec.decode(encoded, emptyList()).settings?.sortMode)
        val legacy = """{"apps":[],"settings":{"themeMode":0}}"""
        assertEquals(AppSort.DEFAULT.id, BackupCodec.decode(legacy, emptyList()).settings?.sortMode)
        val legacyPinned = """{"apps":[],"settings":{"themeMode":0,"sortMode":"pinned_first"}}"""
        assertEquals(AppSort.NAME_ASC.id, BackupCodec.decode(legacyPinned, emptyList()).settings?.sortMode)
        val defaultEncoded = JSONObject(BackupCodec.encode(emptyList(), Settings()))
        assertEquals(AppSort.NAME_ASC.id, defaultEncoded.getJSONObject("settings").getString("sortMode"))
    }
}
