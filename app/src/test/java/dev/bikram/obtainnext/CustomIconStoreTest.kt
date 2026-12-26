package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.CustomIconStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

/** Pure-JVM tests for the custom icon store (no Android framework calls). */
class CustomIconStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val png = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4,
    )

    private fun newStore(): Pair<CustomIconStore, File> {
        val dir = File(tmp.root, CustomIconStore.DIR_NAME)
        return CustomIconStore.forDirectory(dir) to dir
    }

    // ------------------------------------------------------------------ keys

    @Test
    fun keyForUsesTrimmedPackageNameWhenItIsAValidPackage() {
        assertEquals("com.example.app", CustomIconStore.keyFor("com.example.app", "https://example.com", "id1"))
        assertEquals("com.example.app", CustomIconStore.keyFor(" com.example.app ", "x", "id2"))
    }

    @Test
    fun keyForFallsBackToStableNormalizedUrlHash() {
        val key = CustomIconStore.keyFor("", "https://Example.com/App/", "id-A")
        assertEquals("url-" + CustomIconStore.sha256Hex("https://example.com/app").take(24), key)
        // Independent from TrackedApp.id, trailing slash and host case.
        assertEquals(key, CustomIconStore.keyFor(null, "https://example.com/app", "id-B"))
        assertEquals(key, CustomIconStore.keyFor("not a package", " https://example.com/App ", "id-C"))
        assertTrue(CustomIconStore.isValidKey(key))
    }

    @Test
    fun keyForBlankUrlUsesIdHashAndRejectsTraversalPackages() {
        assertEquals(
            "url-" + CustomIconStore.sha256Hex("id:abc").take(24),
            CustomIconStore.keyFor(null, "", "abc"),
        )
        assertTrue(CustomIconStore.keyFor("../evil", "https://example.com", "i").startsWith("url-"))
        assertTrue(CustomIconStore.keyFor("a..b", "https://example.com", "i").startsWith("url-"))
    }

    @Test
    fun isValidKeyRejectsTraversalAndSeparators() {
        assertTrue(CustomIconStore.isValidKey("com.example.app"))
        assertTrue(CustomIconStore.isValidKey("url-0123abcd"))
        assertFalse(CustomIconStore.isValidKey(""))
        assertFalse(CustomIconStore.isValidKey("../x"))
        assertFalse(CustomIconStore.isValidKey("a/b"))
        assertFalse(CustomIconStore.isValidKey("a\\b"))
        assertFalse(CustomIconStore.isValidKey("a b"))
        assertFalse(CustomIconStore.isValidKey(".hidden"))
        assertNull(CustomIconStore.forDirectory(tmp.root).iconFile("../x"))
    }

    // --------------------------------------------------------------- geometry

    @Test
    fun centerSquareBoundsCropsTheLongestSide() {
        assertArrayEquals(intArrayOf(0, 50, 100, 100), CustomIconStore.centerSquareBounds(100, 200))
        assertArrayEquals(intArrayOf(50, 0, 100, 100), CustomIconStore.centerSquareBounds(200, 100))
        assertArrayEquals(intArrayOf(0, 0, 64, 64), CustomIconStore.centerSquareBounds(64, 64))
    }

    @Test
    fun sampleSizeKeepsDecodedImageAboveMaxPx() {
        assertEquals(1, CustomIconStore.sampleSizeFor(0, 128, 128))
        // inSampleSize doubles while the longest side stays >= maxPx.
        assertEquals(1, CustomIconStore.sampleSizeFor(128, 128, 128))
        assertEquals(2, CustomIconStore.sampleSizeFor(256, 256, 128))
        assertEquals(4, CustomIconStore.sampleSizeFor(512, 512, 128))
        assertEquals(16, CustomIconStore.sampleSizeFor(1024, 2048, 128))
    }

    // ------------------------------------------------------------------ bytes

    @Test
    fun pngMagicDetection() {
        assertTrue(CustomIconStore.isPngBytes(png))
        assertFalse(CustomIconStore.isPngBytes(byteArrayOf(1, 2, 3)))
        assertFalse(CustomIconStore.isPngBytes(ByteArray(0)))
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4, 5)
        assertFalse(CustomIconStore.isPngBytes(jpeg))
    }

    @Test
    fun readBoundedBytesRejectsOversizedStreams() {
        val data = ByteArray(10) { it.toByte() }
        assertArrayEquals(data, CustomIconStore.readBoundedBytes(ByteArrayInputStream(data), 10))
        assertNull(CustomIconStore.readBoundedBytes(ByteArrayInputStream(data), 9))
        assertArrayEquals(ByteArray(0), CustomIconStore.readBoundedBytes(ByteArrayInputStream(ByteArray(0)), 0))
    }

    // ------------------------------------------------------------- persistence

    @Test
    fun setVerifiedIconPersistsIncrementsVersionAndResetsCleanly() = runBlocking {
        val (store, dir) = newStore()
        assertFalse(store.hasCustomIcon("com.example.app"))
        assertTrue(store.versions.value.isEmpty())

        assertTrue(store.setCustomIconPngVerified("com.example.app", png))
        assertTrue(store.hasCustomIcon("com.example.app"))
        val file = File(dir, "com.example.app.user.png")
        assertTrue(file.isFile)
        assertArrayEquals(png, file.readBytes())
        assertArrayEquals(png, store.readCustomIconPng("com.example.app"))
        val v1 = store.versions.value["com.example.app"]
        assertNotNull(v1)

        // Overwriting bumps the revision so Compose/bitmap caches are invalidated.
        val second = png + byteArrayOf(9, 9)
        assertTrue(store.setCustomIconPngVerified("com.example.app", second))
        val v2 = store.versions.value["com.example.app"]
        assertTrue(v2!! > v1!!)

        store.resetCustomIcon("com.example.app")
        assertFalse(store.hasCustomIcon("com.example.app"))
        assertFalse(file.exists())
        assertNull(store.versions.value["com.example.app"])
        assertNull(store.readCustomIconPng("com.example.app"))
    }

    @Test
    fun rejectsNonPngOversizedAndEmptyIconsWithoutWriting() = runBlocking {
        val (store, dir) = newStore()
        assertFalse(store.setCustomIconPngVerified("com.example.app", ByteArray(0)))
        assertFalse(store.setCustomIconPngVerified("com.example.app", byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)))
        assertFalse(store.setCustomIconPngVerified("com.example.app", png + ByteArray(CustomIconStore.MAX_ICON_ENTRY_BYTES)))
        assertFalse(store.hasCustomIcon("com.example.app"))
        assertTrue(store.listCustomIcons().isEmpty())
        assertNull(dir.listFiles()?.firstOrNull { it.name.endsWith(".user.png") })
    }

    @Test
    fun rejectsUnsafeKeys() = runBlocking {
        val (store, dir) = newStore()
        var threw = false
        try {
            store.setCustomIconPngVerified("../escape", png)
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
        assertFalse(File(tmp.root, "escape.user.png").exists())
        assertTrue(store.listCustomIcons().isEmpty())
        assertFalse(dir.listFiles()?.any { it.name.contains("escape") } == true)
    }

    @Test
    fun listCustomIconsAndScanOnReopen() = runBlocking {
        val (store, dir) = newStore()
        assertTrue(store.setCustomIconPngVerified("com.example.b", png))
        assertTrue(store.setCustomIconPngVerified("com.example.a", png + byteArrayOf(7)))
        assertEquals(listOf("com.example.a", "com.example.b"), store.listCustomIcons().keys.toList())

        val reopened = CustomIconStore.forDirectory(dir)
        assertEquals(setOf("com.example.a", "com.example.b"), reopened.versions.value.keys)
        assertTrue(reopened.hasCustomIcon("com.example.a"))
    }

    @Test
    fun clearAllRemovesEveryIconAndVersion() = runBlocking {
        val (store, _) = newStore()
        store.setCustomIconPngVerified("com.example.a", png)
        store.setCustomIconPngVerified("com.example.b", png)
        store.clearAll()
        assertTrue(store.listCustomIcons().isEmpty())
        assertTrue(store.versions.value.isEmpty())
    }
}
