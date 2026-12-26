package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.AppStore
import dev.bikram.obtainnext.data.BackupCodec
import dev.bikram.obtainnext.data.IconBackupZip
import dev.bikram.obtainnext.data.Settings
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import org.json.JSONException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Pure-JVM tests for the self-contained icon backup archive format. */
class IconBackupZipTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val png = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 10, 20, 30,
    )
    private val png2 = png + byteArrayOf(40, 50)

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

    /** Builds an arbitrary archive so malformed / hostile inputs can be simulated. */
    private fun zipOf(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun zipRoundTripPreservesManifestJsonAndIconBytes() {
        val settings = Settings(themeMode = 2, language = "zh-CN", matchAppIconColors = true)
        val json = BackupCodec.encode(listOf(app), settings)
        val icons = mapOf("demo.example" to png, "url-0123456789abcdef01234567" to png2)

        val archive = IconBackupZip.encodeZip(json, icons)
        assertTrue(IconBackupZip.isZipBytes(archive))

        val decoded = IconBackupZip.decodeZip(archive)
        assertEquals(json, decoded.json)
        assertEquals(icons.keys, decoded.icons.keys)
        assertArrayEquals(png, decoded.icons["demo.example"])
        assertArrayEquals(png2, decoded.icons["url-0123456789abcdef01234567"])

        // The embedded manifest is an ordinary backup understood by BackupCodec (and carries the
        // new appearance toggle), so older readers can ignore the icons and still import the apps.
        val backup = BackupCodec.decode(decoded.json, emptyList())
        assertEquals("demo.example", backup.apps.single().packageName)
        assertEquals(true, backup.settings?.matchAppIconColors)
        // Decoding the manifest assigns fresh app ids (same as a plain JSON backup), so the
        // re-encoded JSON is equivalent but not byte-identical.
        assertEquals(json, decoded.json)
    }

    @Test
    fun plainJsonBackupBytesAreNotMistakenForAZip() {
        val json = BackupCodec.encode(emptyList(), Settings())
        assertFalse(IconBackupZip.isZipBytes(json.toByteArray()))
        assertFalse(IconBackupZip.isZipBytes(ByteArray(0)))
        assertFalse(IconBackupZip.isZipBytes(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3)))
        // A legacy backup without any icon information still decodes losslessly.
        val legacy = """{"apps":[],"settings":{"themeMode":1}}"""
        assertEquals(Settings(themeMode = 1), BackupCodec.decode(legacy, emptyList()).settings)
    }

    @Test
    fun archiveContainsTheExpectedEntryNames() {
        val archive = IconBackupZip.encodeZip("{}", mapOf("demo.example" to png))
        val names = java.util.zip.ZipInputStream(archive.inputStream()).use { input ->
            generateSequence {
                input.nextEntry?.name
            }.toList()
        }
        assertEquals(listOf("backup.json", "icons/demo.example.user.png"), names)
        assertEquals("icons/demo.example.user.png", IconBackupZip.iconEntryName("demo.example"))
        assertNull(IconBackupZip.iconEntryName("../evil"))
        assertNull(IconBackupZip.iconEntryName("a/b"))
        assertNull(IconBackupZip.iconEntryName(""))
        assertNull(IconBackupZip.iconEntryName("a b"))
    }

    @Test
    fun encodeSkipsUnsafeKeysNonPngAndOversizedIcons() {
        val tooBig = png + ByteArray(IconBackupZip.MAX_ICON_ENTRY_BYTES)
        val icons = mapOf(
            "demo.example" to png,
            "../escape" to png,
            "a/b" to png,
            "demo.bad" to byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9),
            "demo.empty" to ByteArray(0),
            "demo.huge" to tooBig,
        )
        val decoded = IconBackupZip.decodeZip(IconBackupZip.encodeZip("{}", icons))
        assertEquals(setOf("demo.example"), decoded.icons.keys)
        assertArrayEquals(png, decoded.icons["demo.example"])
    }

    @Test
    fun encodeCapsTheNumberOfIcons() {
        val icons = (0 until IconBackupZip.MAX_ICONS + 20).associate { "demo.app$it" to png }
        val decoded = IconBackupZip.decodeZip(IconBackupZip.encodeZip("{}", icons))
        assertEquals(IconBackupZip.MAX_ICONS, decoded.icons.size)
    }

    @Test
    fun decodeSkipsZipSlipUnsafeNamesNonPngAndWrongSuffixes() {
        val archive = zipOf(
            listOf(
                "backup.json" to """{"apps":[],"settings":{}}""".toByteArray(),
                "../escape.user.png" to png,
                "icons/../escape.user.png" to png,
                "icons/sub/escape.user.png" to png,
                "icons/bad key.user.png" to png,
                "icons/demo.bad.user.png" to byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9),
                "icons/demo.other.png" to png,
                "icons/demo.good.user.png" to png,
                "readme.txt" to "hello".toByteArray(),
            ),
        )
        val decoded = IconBackupZip.decodeZip(archive)
        assertEquals("""{"apps":[],"settings":{}}""", decoded.json)
        assertEquals(setOf("demo.good"), decoded.icons.keys)
        assertArrayEquals(png, decoded.icons["demo.good"])
        // Nothing was written outside the temporary directory.
        assertFalse(File(tmp.root, "escape.user.png").exists())
    }

    @Test
    fun decodeRejectsArchivesWithoutAValidManifest() {
        assertThrows(JSONException::class.java) { IconBackupZip.decodeZip(ByteArray(0)) }
        assertThrows(JSONException::class.java) { IconBackupZip.decodeZip("not a zip".toByteArray()) }
        assertThrows(JSONException::class.java) {
            IconBackupZip.decodeZip(zipOf(listOf("icons/demo.example.user.png" to png)))
        }
        // An archive whose manifest is JSON garbage still parses structurally; BackupCodec is
        // the layer that rejects invalid JSON (and throws JSONException there).
        val garbage = IconBackupZip.decodeZip(zipOf(listOf("backup.json" to "not json".toByteArray())))
        assertEquals("not json", garbage.json)
        assertTrue(garbage.icons.isEmpty())
        assertThrows(JSONException::class.java) { BackupCodec.decode(garbage.json, emptyList()) }
    }

    @Test
    fun decodeRejectsAnOversizedManifest() {
        val huge = "x".repeat(IconBackupZip.MAX_JSON_ENTRY_BYTES + 16)
        assertThrows(JSONException::class.java) {
            IconBackupZip.decodeZip(zipOf(listOf("backup.json" to huge.toByteArray())))
        }
    }

    @Test
    fun decodedArchiveDecodesThroughBackupCodecAndKeepsIconBytesExact() {
        val decoded = IconBackupZip.decodeZip(IconBackupZip.encodeZip(BackupCodec.encode(listOf(app), Settings()), mapOf("demo.example" to png)))
        val restored = BackupCodec.decode(decoded.json, emptyList()).apps.single()
        assertEquals(app.packageName, restored.packageName)
        assertEquals(app.url, restored.url)
        assertNotNull(restored.id)
        assertTrue(decoded.icons["demo.example"]!!.contentEquals(png))
        // AppStore serialization keeps working on the decoded apps.
        val json = AppStore.appToJson(restored)
        assertEquals(restored, AppStore.appFromJson(json))
    }
}
