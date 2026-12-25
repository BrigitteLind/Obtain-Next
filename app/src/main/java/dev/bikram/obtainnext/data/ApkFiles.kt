package dev.bikram.obtainnext.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Track the entire lifetime of a download, including permission and installer dialogs. */
internal object ApkFiles {
    private const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
    private val active = mutableSetOf<File>()

    suspend fun <T> use(directory: File, block: suspend (apk: File, part: File) -> T): T {
        val apk = File(directory, "${UUID.randomUUID()}.apk")
        val part = File(directory, "${apk.name}.part")
        synchronized(active) {
            active.add(apk)
            active.add(part)
        }
        return try {
            block(apk, part)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { part.delete() }
                runCatching { apk.delete() }
                synchronized(active) {
                    active.remove(apk)
                    active.remove(part)
                }
            }
        }
    }

    fun cleanup(directory: File, now: Long = System.currentTimeMillis()) {
        directory.listFiles()?.forEach { file ->
            if (!file.name.endsWith(".apk") && !file.name.endsWith(".apk.part")) return@forEach
            if (!file.isFile || file.lastModified() > now - MAX_AGE_MS) return@forEach
            synchronized(active) {
                if (file !in active) file.delete()
            }
        }
    }
}
