package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.ApkCandidate
import dev.bikram.obtainnext.data.ApkSelection
import dev.bikram.obtainnext.data.ReleaseWithApks
import dev.bikram.obtainnext.data.SourceException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkSelectionTest {
    private val arm64 = listOf("arm64-v8a", "armeabi-v7a")
    private val arm32 = listOf("armeabi-v7a")

    private fun apk(name: String, url: String = "https://cdn.example/$name") = ApkCandidate(name, url)

    @Test
    fun detectsAbiAliasesAndUniversalNames() {
        assertEquals(setOf("arm64-v8a"), ApkSelection.detectAbis("reader-arm64-v8a.apk"))
        assertEquals(setOf("arm64-v8a"), ApkSelection.detectAbis("reader_aarch64.apk"))
        assertEquals(setOf("arm64-v8a"), ApkSelection.detectAbis("reader-arm64.apk"))
        assertEquals(setOf("armeabi-v7a"), ApkSelection.detectAbis("reader-armeabi-v7a.apk"))
        assertEquals(setOf("armeabi-v7a"), ApkSelection.detectAbis("reader-armv7a.apk"))
        assertEquals(setOf("armeabi-v7a"), ApkSelection.detectAbis("reader-arm.apk"))
        assertEquals(setOf("x86_64"), ApkSelection.detectAbis("reader-x86_64.apk"))
        assertEquals(setOf("x86_64"), ApkSelection.detectAbis("reader-x64.apk"))
        assertEquals(setOf("x86"), ApkSelection.detectAbis("reader-x86.apk"))
        assertEquals(setOf("universal"), ApkSelection.detectAbis("reader-universal.apk"))
        assertEquals(setOf("universal"), ApkSelection.detectAbis("reader-noarch.apk"))
        assertTrue(ApkSelection.detectAbis("alarm-clock.apk").isEmpty())
        assertTrue(ApkSelection.detectAbis("reader.apk").isEmpty())
        assertEquals("arm64-v8a", ApkSelection.canonicalAbi("AARCH64"))
        assertEquals("x86_64", ApkSelection.canonicalAbi("x86_64"))
        assertNull(ApkSelection.canonicalAbi("mips"))
    }

    @Test
    fun compatibilityFollowsDeviceAbisAndKeepsUniversalBuilds() {
        assertTrue(ApkSelection.isCompatible("reader-arm64-v8a.apk", arm64))
        assertTrue(ApkSelection.isCompatible("reader-universal.apk", arm64))
        assertTrue(ApkSelection.isCompatible("reader.apk", arm64))
        assertFalse(ApkSelection.isCompatible("reader-x86.apk", arm64))
        assertFalse(ApkSelection.isCompatible("reader-arm64-v8a.apk", arm32))
        assertTrue(ApkSelection.isCompatible("reader-armeabi-v7a.apk", arm32))
        assertTrue(ApkSelection.isCompatible("reader-x86_64.apk", emptyList()))
    }

    @Test
    fun selectRanksExactAbiFirstAndUniversalAsFallback() {
        val candidates = listOf(
            apk("reader-x86.apk"),
            apk("reader-universal.apk"),
            apk("reader-armeabi-v7a.apk"),
            apk("reader-arm64-v8a.apk"),
            apk("reader-arm64-debug.apk"),
        )
        val selected = ApkSelection.select(arm64, candidates)
        assertEquals(
            listOf("reader-arm64-v8a.apk", "reader-armeabi-v7a.apk", "reader-universal.apk", "reader-arm64-debug.apk"),
            selected.map { it.name },
        )
        assertEquals("reader-arm64-v8a.apk", ApkSelection.choose(arm64, candidates)?.name)
        assertEquals(
            listOf("reader-armeabi-v7a.apk", "reader-universal.apk"),
            ApkSelection.select(arm32, candidates).map { it.name },
        )
    }

    @Test
    fun selectHonorsDeviceAbiOrderAndDropsInvalidUrlsAndDuplicates() {
        val candidates = listOf(
            apk("reader-x86.apk", "https://cdn.example/x86.apk"),
            apk("reader-arm64-v8a.apk", "https://cdn.example/arm64.apk"),
            apk("reader-arm64-v8a.apk", "https://cdn.example/arm64.apk"),
            apk("reader-armeabi-v7a.apk", "https://cdn.example/arm32.apk"),
            apk("reader-universal.apk", "not a url"),
            apk("readme.txt", "https://cdn.example/readme.txt"),
        )
        assertEquals(
            listOf("https://cdn.example/arm64.apk", "https://cdn.example/arm32.apk", "https://cdn.example/x86.apk"),
            ApkSelection.select(listOf("arm64-v8a", "armeabi-v7a", "x86"), candidates).map { it.url },
        )
        assertEquals(
            listOf("https://cdn.example/arm32.apk", "https://cdn.example/arm64.apk"),
            ApkSelection.select(listOf("armeabi-v7a", "arm64-v8a"), candidates).map { it.url },
        )
    }

    @Test
    fun filterRegexSupportsInversionAndRejectsInvalidPatterns() {
        val candidates = listOf(apk("reader-arm64-v8a.apk"), apk("reader-universal.apk"), apk("reader-arm64-debug.apk"))
        assertEquals(
            listOf("reader-arm64-v8a.apk", "reader-universal.apk"),
            ApkSelection.select(arm64, candidates, "debug", invert = true).map { it.name },
        )
        assertEquals(
            listOf("reader-arm64-debug.apk"),
            ApkSelection.select(arm64, candidates, "DEBUG", invert = false).map { it.name },
        )
        assertTrue(ApkSelection.matchesFilter("reader.apk", null, invert = true))
        assertThrows(SourceException::class.java) {
            ApkSelection.matchesFilter("reader.apk", "[", invert = true)
        }
    }

    @Test
    fun selectReleaseHonorsFallbackToOlderReleasesSwitch() {
        val releases = listOf(
            ReleaseWithApks("2.0", listOf(apk("reader-x86.apk"))),
            ReleaseWithApks("1.0", listOf(apk("reader-arm64-v8a.apk"), apk("reader-universal.apk"))),
        )
        val withFallback = ApkSelection.selectRelease(arm64, releases, fallbackToOlderReleases = true)
        assertEquals("1.0", withFallback?.version)
        assertEquals(listOf("reader-arm64-v8a.apk", "reader-universal.apk"), withFallback?.apks?.map { it.name })
        assertEquals(0, withFallback?.olderReleasesSkipped)
        assertNull(ApkSelection.selectRelease(arm64, releases, fallbackToOlderReleases = false))
        val newest = ApkSelection.selectRelease(
            arm64,
            listOf(
                ReleaseWithApks("2.0", listOf(apk("reader-arm64-v8a.apk"))),
                ReleaseWithApks("1.0", listOf(apk("reader-arm64-v8a.apk"))),
            ),
            fallbackToOlderReleases = false,
        )
        assertEquals("2.0", newest?.version)
        assertEquals(1, newest?.olderReleasesSkipped)
    }

    @Test
    fun legacyHeuristicPrefersArm64WithoutDeviceAbis() {
        val candidates = listOf(
            apk("reader-x86.apk"),
            apk("reader-universal.apk"),
            apk("reader-arm64-v8a.apk"),
            apk("reader-arm64-debug.apk"),
        )
        assertEquals(
            "reader-arm64-v8a.apk",
            ApkSelection.select(emptyList(), candidates).first().name,
        )
    }
}
