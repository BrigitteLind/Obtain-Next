package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.AppStore
import dev.bikram.obtainnext.data.AppUiState
import dev.bikram.obtainnext.data.BackupCodec
import dev.bikram.obtainnext.data.Settings
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.UpdateStatus
import dev.bikram.obtainnext.data.sortApps
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AppSortingTest {
    private fun state(
        id: String,
        name: String,
        pinned: Boolean = false,
        status: UpdateStatus = UpdateStatus.UP_TO_DATE,
    ) = AppUiState(
        app = TrackedApp(
            id = id,
            url = "https://example.org/$id",
            sourceType = SourceType.HTML,
            name = name,
            pinned = pinned,
        ),
        installedVersion = null,
        status = status,
    )

    private fun names(states: List<AppUiState>) = states.map { it.app.name }

    @Test
    fun fixedOrderRanksPinnedThenUpdatesThenInstalledThenNotInstalled() {
        val input = listOf(
            state("1", "not-installed", status = UpdateStatus.NOT_INSTALLED),
            state("2", "zeta-update", status = UpdateStatus.UPDATE_AVAILABLE),
            state("3", "alpha-update", status = UpdateStatus.UPDATE_AVAILABLE),
            state("4", "beta-installed", status = UpdateStatus.UP_TO_DATE),
            state("5", "pinned-not-installed", pinned = true, status = UpdateStatus.NOT_INSTALLED),
            state("6", "pinned-update", pinned = true, status = UpdateStatus.UPDATE_AVAILABLE),
            state("7", "pinned-installed", pinned = true, status = UpdateStatus.UP_TO_DATE),
        )
        assertEquals(
            listOf(
                "pinned-update",
                "pinned-installed",
                "pinned-not-installed",
                "alpha-update",
                "zeta-update",
                "beta-installed",
                "not-installed",
            ),
            names(sortApps(input)),
        )
    }

    @Test
    fun equalNamesKeepTheirOriginalOrderIgnoringCase() {
        val input = listOf(
            state("b", "alpha"),
            state("2", "Beta"),
            state("3", "alpha"),
            state("1", "ALPHA"),
            state("4", "gamma"),
        )
        assertEquals(
            listOf("b", "3", "1", "2", "4"),
            sortApps(input).map { it.app.id },
        )
    }

    @Test
    fun sortingDoesNotMutateTheInputAndKeepsEveryEntry() {
        val input = listOf(
            state("1", "zeta", status = UpdateStatus.NOT_INSTALLED),
            state("2", "Beta", status = UpdateStatus.UPDATE_AVAILABLE),
            state("3", "alpha", pinned = true, status = UpdateStatus.UP_TO_DATE),
        )
        val sorted = sortApps(input)
        assertEquals(listOf("zeta", "Beta", "alpha"), names(input))
        assertEquals(listOf("alpha", "Beta", "zeta"), names(sorted))
        assertEquals(input.map { it.app.id }.toSet(), sorted.map { it.app.id }.toSet())
    }

    @Test
    fun sortModeSettingIsRetiredAndIgnoredOnLoad() {
        val old = AppStore.settingsFromJson(
            JSONObject().put("themeMode", 2).put("sortMode", "name_desc").put("blurEnabled", false),
        )
        assertEquals(Settings(themeMode = 2, blurEnabled = false), old)
        assertFalse(AppStore.settingsToJson(Settings()).has("sortMode"))
        assertFalse(
            JSONObject(BackupCodec.encode(emptyList(), Settings(themeMode = 1)))
                .getJSONObject("settings").has("sortMode"),
        )
        val legacy = """{"apps":[],"settings":{"themeMode":0,"sortMode":"pinned_first"}}"""
        assertEquals(Settings(), BackupCodec.decode(legacy, emptyList()).settings)
    }
}
