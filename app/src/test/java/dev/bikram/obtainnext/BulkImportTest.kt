package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.BULK_FLAG_SYSTEM
import dev.bikram.obtainnext.data.BULK_FLAG_UPDATED_SYSTEM_APP
import dev.bikram.obtainnext.data.InstalledCandidate
import dev.bikram.obtainnext.data.bulkSourcesFromPackages
import dev.bikram.obtainnext.data.filterInstalledCandidates
import dev.bikram.obtainnext.data.isSystemComponent
import dev.bikram.obtainnext.data.parseBulkUrls
import dev.bikram.obtainnext.data.uniqueBulkUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BulkImportTest {
    @Test
    fun parseBulkUrlsDropsCommentsBlanksAndDuplicates() {
        val raw = """
            # comment
            https://github.com/a/app,
            
            https://github.com/a/app/
            org.example.fdroid
            // another comment
            https://f-droid.org/packages/org.example.fdroid
        """.trimIndent()
        assertEquals(
            listOf("https://github.com/a/app", "org.example.fdroid"),
            parseBulkUrls(raw),
        )
    }

    @Test
    fun uniqueBulkUrlsSkipsExistingSources() {
        val result = uniqueBulkUrls(
            listOf("https://github.com/a/app", "https://github.com/b/app", "org.example.app"),
            listOf("https://github.com/a/app/", "ORG.EXAMPLE.APP"),
        )
        assertEquals(listOf("https://github.com/b/app"), result)
    }

    @Test
    fun systemComponentsAreExcludedUnlessUpdated() {
        assertTrue(isSystemComponent("/system/priv-app/Setup/Setup.apk", 0))
        assertTrue(isSystemComponent("/system/app/Browser/Browser.apk", 0))
        assertTrue(isSystemComponent("/vendor/app/Foo/Foo.apk", 0))
        assertTrue(isSystemComponent("/framework/framework-res.apk", 0))
        assertTrue(isSystemComponent("/apex/com.android.art/app/jart.apk", 0))
        assertTrue(isSystemComponent(null, BULK_FLAG_SYSTEM))
        assertFalse(isSystemComponent("/data/app/org.example.app-1/base.apk", BULK_FLAG_SYSTEM))
        assertFalse(isSystemComponent("/system/priv-app/Updated/Updated.apk", BULK_FLAG_UPDATED_SYSTEM_APP))
        assertFalse(isSystemComponent("/data/app/org.example.app-1/base.apk", 0))
    }

    @Test
    fun filterInstalledCandidatesKeepsOnlyUserAppsNotYetTracked() {
        val candidates = listOf(
            InstalledCandidate("com.android.settings", "Settings", "/system/priv-app/Settings/settings.apk", BULK_FLAG_SYSTEM),
            InstalledCandidate("org.example.app", "Example", "/data/app/org.example.app-1/base.apk", 0),
            InstalledCandidate("org.example.app", "Example duplicate", "/data/app/org.example.app-2/base.apk", 0),
            InstalledCandidate("com.android.updated", "Updated", "/system/priv-app/Updated/u.apk", BULK_FLAG_UPDATED_SYSTEM_APP),
            InstalledCandidate("invalid", "Invalid", "/data/app/invalid/base.apk", 0),
            InstalledCandidate("org.example.tracked", "Tracked", "/data/app/org.example.tracked-1/base.apk", 0),
        )
        val filtered = filterInstalledCandidates(candidates, listOf("org.example.tracked"))
        assertEquals(listOf("org.example.app", "com.android.updated"), filtered.map { it.packageName })
    }

    @Test
    fun bulkSourcesFromPackagesReturnsFreshDeduplicatedUrls() {
        assertEquals(
            listOf("org.example.app", "org.example.other"),
            bulkSourcesFromPackages(
                listOf("org.example.app", " org.example.other ", "org.example.tracked"),
                listOf("org.example.tracked"),
            ),
        )
    }
}
