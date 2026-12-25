package dev.bikram.obtainnext.data

import android.content.Context
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/** Tiny in-memory remote image loader for app icons (no external image library needed). */
object ImageLoader {
    private val cache = LruCache<String, ImageBitmap>(96)
    private val failed = HashSet<String>()

    fun peek(url: String?): ImageBitmap? = url?.let { cache.get(it) }

    suspend fun load(url: String): ImageBitmap? {
        cache.get(url)?.let { return it }
        synchronized(failed) { if (url in failed) return null }
        return withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(url).header("User-Agent", HttpClient.USER_AGENT).build()
                HttpClient.client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }.getOrNull()?.also { cache.put(url, it) } ?: run {
                synchronized(failed) { failed.add(url) }
                null
            }
        }
    }
}

@Composable
fun rememberRemoteImage(url: String?): ImageBitmap? {
    var bitmap by remember(url) { mutableStateOf(ImageLoader.peek(url)) }
    LaunchedEffect(url) {
        if (url != null && bitmap == null) {
            bitmap = ImageLoader.load(url)
        }
    }
    return bitmap
}

/** Cached launcher icons of installed packages. */
object InstalledIconCache {
    private val cache = HashMap<String, ImageBitmap?>()

    fun get(context: Context, pkg: String?): ImageBitmap? {
        if (pkg.isNullOrBlank()) return null
        synchronized(cache) {
            if (cache.containsKey(pkg)) return cache[pkg]
        }
        val bmp = runCatching {
            val d = context.packageManager.getApplicationIcon(pkg)
            d.toBitmap(128, 128).asImageBitmap()
        }.getOrNull()
        synchronized(cache) { cache[pkg] = bmp }
        return bmp
    }

    fun clear() = synchronized(cache) { cache.clear() }
}
