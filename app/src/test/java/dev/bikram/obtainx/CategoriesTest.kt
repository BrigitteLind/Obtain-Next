package dev.bikram.obtainx

import dev.bikram.obtainx.data.AppStore
import dev.bikram.obtainx.data.Categories
import dev.bikram.obtainx.data.Settings
import dev.bikram.obtainx.data.SourceType
import dev.bikram.obtainx.data.TrackedApp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CategoriesTest {
    @Test
    fun normalizeTrimsDropsBlanksAndKeepsOrderAndPunctuation() {
        val names = listOf(" Tools ", "", "  ", "a,b", "Tools", "日常")
        assertEquals(listOf("Tools", "a,b", "日常"), Categories.normalize(names))
    }

    @Test
    fun renamePreservesOtherLabelsAndMergesExistingNames() {
        val names = listOf("one", "two", "three")
        assertEquals(listOf("one", "work", "three"), Categories.rename(names, "two", " work "))
        assertEquals(listOf("one", "three"), Categories.rename(names, "two", "one"))
        assertEquals(names, Categories.rename(names, "one", " "))
    }

    @Test
    fun addAndRemoveMembershipAreIdempotent() {
        val names = listOf("one", "two")
        assertEquals(names, Categories.setMember(names, "two", true))
        assertEquals(names, Categories.setMember(names, "other", false))
        assertEquals(listOf("one"), Categories.setMember(names, "two", false))
        assertEquals(names + "three", Categories.setMember(names, "three", true))
    }

    @Test
    fun emptyArrayDoesNotResurrectOldCategory() {
        val record = JSONObject("""{"category":"old", "categories":[]}""")
        assertEquals(emptyList<String>(), AppStore.categoriesFromJson(record))
        record.put("categories", JSONObject.NULL)
        assertEquals(listOf("old"), AppStore.categoriesFromJson(record))
    }

    @Test
    fun latestSnapshotDeduplicationPreservesMetadataAndRepairsIdCollision() {
        val saved = TrackedApp("id", "https://a.example", SourceType.HTML, "A")
        val candidate = saved.copy(url = " https://b.example/ ", categories = listOf(" Test ", "Test"))
        val result = AppStore.uniqueApps(listOf(saved, candidate, candidate), listOf(saved)).single()
        assertNotEquals(saved.id, result.id)
        assertEquals("https://b.example/", result.url)
        assertEquals(listOf("Test"), result.categories)
    }

    @Test
    fun deviceSettingsDefaultOffButPersistExplicitChoicesLocally() {
        assertEquals(Settings(rootInstall = false, backgroundChecks = false), AppStore.settingsFromJson(JSONObject()))
        val settings = Settings(rootInstall = true, backgroundChecks = true)
        assertEquals(settings, AppStore.settingsFromJson(AppStore.settingsToJson(settings)))
    }
}
