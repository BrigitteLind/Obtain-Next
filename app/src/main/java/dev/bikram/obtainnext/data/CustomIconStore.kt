package dev.bikram.obtainnext.data

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min

/**
 * Persistent store for user-chosen app icons.
 *
 * Icons live in `filesDir/user_icons/<key>.user.png` (never in cache, so clearing the cache or
 * restarting the app keeps them). The [key] is the app's package name when it is a valid
 * package-like string, otherwise a stable hash derived from the normalized source URL. The key
 * never depends on [TrackedApp.id], because import/restore regenerates ids.
 *
 * The store exposes [versions] (key -> monotonically increasing revision). UI code observes it and
 * re-reads [peekBitmap]/[loadBitmap] whenever a revision changes, which gives instant refresh after
 * set/reset without restarting the app.
 */
class CustomIconStore private constructor(
    private val dir: File,
    private val prefs: SharedPreferences?,
) {
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, ImageBitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean = size > CACHE_CAPACITY
    }

    private val _versions = MutableStateFlow(scanVersions())
    /** key -> revision; absent keys have no custom icon. */
    val versions: StateFlow<Map<String, Long>> = _versions.asStateFlow()

    /** SAF tree URI used for mirroring icons to/from a user-chosen folder (device local). */
    var mirrorTreeUri: String?
        get() = prefs?.getString(PREF_MIRROR_TREE_URI, null)
        set(value) {
            prefs?.edit()?.putString(PREF_MIRROR_TREE_URI, value)?.apply()
        }

    private fun scanVersions(): Map<String, Long> {
        val files = dir.listFiles() ?: return emptyMap()
        val result = HashMap<String, Long>()
        for (file in files) {
            if (!file.isFile || !file.name.endsWith(ICON_SUFFIX)) continue
            val key = file.name.removeSuffix(ICON_SUFFIX)
            if (isValidKey(key)) result[key] = max(1L, file.lastModified())
        }
        return result
    }

    /** Returns the icon file for [key], or null when the key is unsafe. */
    fun iconFile(key: String): File? = if (isValidKey(key)) File(dir, "$key$ICON_SUFFIX") else null

    fun hasCustomIcon(key: String): Boolean = iconFile(key)?.isFile == true

    /**
     * Decodes any BitmapFactory-supported image (PNG/JPEG/WebP...), center-crops it to a square,
     * scales it down to [MAX_ICON_PX] and stores it as PNG. Returns true when the icon was saved.
     */
    suspend fun setCustomIcon(key: String, sourceBytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        val file = fileFor(key)
        if (sourceBytes.isEmpty() || sourceBytes.size > MAX_INPUT_BYTES) return@withContext false
        val png = normalizeIconBytes(sourceBytes) ?: return@withContext false
        writeAndPublish(file, png)
    }

    /**
     * Stores an icon coming from a backup. The PNG magic is validated and the bytes are written
     * as-is (no re-encoding) so pixel data round-trips exactly. Oversized or non-PNG data is
     * rejected.
     */
    suspend fun setCustomIconPngVerified(key: String, pngBytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        val file = fileFor(key)
        if (!isPngBytes(pngBytes) || pngBytes.size > MAX_ICON_ENTRY_BYTES) return@withContext false
        writeAndPublish(file, pngBytes)
    }

    suspend fun resetCustomIcon(key: String) = withContext(Dispatchers.IO) {
        val file = fileFor(key)
        file.delete()
        File(dir, file.name + TMP_SUFFIX).delete()
        invalidateCache(key)
        val current = _versions.value
        if (key in current) _versions.value = current - key
    }

    /** Removes every custom icon. Only call after a full backup was parsed successfully. */
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        dir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.endsWith(ICON_SUFFIX) || file.name.endsWith(TMP_SUFFIX))) file.delete()
        }
        synchronized(cacheLock) { cache.clear() }
        _versions.value = emptyMap()
    }

    suspend fun readCustomIconPng(key: String): ByteArray? = withContext(Dispatchers.IO) {
        val file = fileFor(key)
        if (!file.isFile || file.length() <= 0L || file.length() > MAX_ICON_ENTRY_BYTES.toLong()) null else file.readBytes()
    }

    /** Returns a cached bitmap only; never touches disk. */
    fun peekBitmap(key: String, version: Long): ImageBitmap? = synchronized(cacheLock) {
        cache["$key:$version"]
    }

    suspend fun loadBitmap(key: String, version: Long): ImageBitmap? {
        peekBitmap(key, version)?.let { return it }
        val file = fileFor(key)
        return withContext(Dispatchers.IO) {
            if (!file.isFile) return@withContext null
            val bitmap = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() ?: return@withContext null
            val image = bitmap.asImageBitmap()
            synchronized(cacheLock) { cache["$key:$version"] = image }
            image
        }
    }

    /** key -> file for every stored custom icon (sorted by key for deterministic archives). */
    fun listCustomIcons(): Map<String, File> {
        val files = dir.listFiles() ?: return emptyMap()
        return files
            .asSequence()
            .filter { it.isFile && it.name.endsWith(ICON_SUFFIX) }
            .map { it.name.removeSuffix(ICON_SUFFIX) to it }
            .filter { isValidKey(it.first) }
            .sortedBy { it.first }
            .toMap()
    }

    private fun fileFor(key: String): File {
        require(isValidKey(key)) { "Invalid custom icon key" }
        return File(dir, "$key$ICON_SUFFIX")
    }

    private fun invalidateCache(key: String) {
        synchronized(cacheLock) {
            val iterator = cache.keys.iterator()
            while (iterator.hasNext()) {
                if (iterator.next().startsWith("$key:")) iterator.remove()
            }
        }
    }

    private fun writeAndPublish(file: File, png: ByteArray): Boolean {
        val ok = writeAtomic(file, png)
        if (!ok) return false
        invalidateCache(file.name.removeSuffix(ICON_SUFFIX))
        val current = _versions.value
        val next = (current.values.maxOrNull() ?: 0L) + 1L
        _versions.value = current + (file.name.removeSuffix(ICON_SUFFIX) to next)
        return true
    }

    private fun writeAtomic(target: File, bytes: ByteArray): Boolean {
        val tmp = File(dir, target.name + TMP_SUFFIX)
        return try {
            dir.mkdirs()
            tmp.writeBytes(bytes)
            if (target.exists() && !target.delete()) {
                // Fall through: overwrite in place below.
            }
            val renamed = !target.exists() && tmp.renameTo(target)
            if (!renamed) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target.isFile && target.length() == bytes.size.toLong()
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            false
        }
    }

    companion object {
        const val DIR_NAME = "user_icons"
        const val ICON_SUFFIX = ".user.png"
        private const val TMP_SUFFIX = ".tmp"
        private const val CACHE_CAPACITY = 64
        const val MAX_ICON_PX = 128
        const val MAX_INPUT_BYTES = 20 * 1024 * 1024
        const val MAX_ICON_ENTRY_BYTES = 2 * 1024 * 1024
        private const val PREF_NAME = "custom_icons"
        private const val PREF_MIRROR_TREE_URI = "mirror_tree_uri"
        private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        private val PACKAGE_NAME = Regex("^[A-Za-z0-9_][A-Za-z0-9_.]{0,254}$")
        private val KEY_PATTERN = Regex("^[A-Za-z0-9_][A-Za-z0-9_.-]{0,255}$")

        @Volatile
        private var instance: CustomIconStore? = null

        fun get(context: Context): CustomIconStore {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: CustomIconStore(
                    File(context.filesDir, DIR_NAME),
                    context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE),
                ).also { instance = it }
            }
        }

        /** JVM-test friendly constructor that only needs a directory. */
        internal fun forDirectory(dir: File): CustomIconStore = CustomIconStore(dir, null)

        fun isPngBytes(bytes: ByteArray): Boolean {
            if (bytes.size < PNG_MAGIC.size) return false
            for (i in PNG_MAGIC.indices) {
                if (bytes[i] != PNG_MAGIC[i]) return false
            }
            return true
        }

        fun isValidKey(key: String): Boolean =
            key.isNotEmpty() && !key.contains("..") && !key.contains('/') && !key.contains('\\') && KEY_PATTERN.matches(key)

        /**
         * Storage key for an app: the package name when it looks like a real package, otherwise a
         * stable URL hash. Never uses the mutable [TrackedApp.id].
         */
        fun keyFor(packageName: String?, url: String, id: String): String {
            val pkg = packageName?.trim().orEmpty()
            if (pkg.isNotEmpty() && !pkg.contains("..") && PACKAGE_NAME.matches(pkg)) return pkg
            val normalizedUrl = url.trim().trimEnd('/').lowercase()
            val source = if (normalizedUrl.isEmpty()) "id:$id" else normalizedUrl
            return "url-" + sha256Hex(source).take(24)
        }

        fun sha256Hex(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) sb.append(String.format("%02x", b.toInt() and 0xFF))
            return sb.toString()
        }

        /**
         * Center square crop bounds for a [width] x [height] image: returns
         * `[left, top, side, side]`.
         */
        fun centerSquareBounds(width: Int, height: Int): IntArray {
            val side = min(width, height)
            val left = (width - side) / 2
            val top = (height - side) / 2
            return intArrayOf(left, top, side, side)
        }

        /** Power-of-two sample size so that the decoded image stays close to [maxPx]. */
        fun sampleSizeFor(width: Int, height: Int, maxPx: Int): Int {
            if (width <= 0 || height <= 0 || maxPx <= 0) return 1
            var sample = 1
            while (max(width, height) / (sample * 2) >= maxPx) sample *= 2
            return sample
        }

        /** Reads at most [maxBytes]; returns null when the stream is longer than that. */
        fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) return null
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }

        /** Decodes, center-crops, downscales and re-encodes [sourceBytes] as a PNG (Android only). */
        fun normalizeIconBytes(sourceBytes: ByteArray, maxPx: Int = MAX_ICON_PX): ByteArray? {
            if (sourceBytes.isEmpty()) return null
            return try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxPx)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, options) ?: return null
                val crop = centerSquareBounds(decoded.width, decoded.height)
                val square = Bitmap.createBitmap(decoded, crop[0], crop[1], crop[2], crop[3])
                val scaled = if (square.width == maxPx && square.height == maxPx) square else Bitmap.createScaledBitmap(square, maxPx, maxPx, true)
                val out = ByteArrayOutputStream()
                val compressed = scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                if (scaled !== square) scaled.recycle()
                if (square !== decoded) square.recycle()
                decoded.recycle()
                if (!compressed) null else out.toByteArray()
            } catch (e: Throwable) {
                null
            }
        }
    }
}
