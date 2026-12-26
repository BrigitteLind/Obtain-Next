package dev.bikram.obtainnext.data

import org.json.JSONException
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Self-contained backup archive: the unchanged [BackupCodec] JSON (`backup.json`) plus custom
 * icons stored as `icons/<key>.user.png`.
 *
 * Pure JVM (java.util.zip + byte arrays), so the whole format is unit-testable. Decoding never
 * writes entries to disk by their archive names; only strict `backup.json` and
 * `icons/<safe-key>.user.png` entries are read, everything else is skipped (Zip Slip safe).
 */
object IconBackupZip {
    const val MANIFEST_ENTRY = "backup.json"
    const val ICON_DIR_PREFIX = "icons/"
    const val MAX_JSON_ENTRY_BYTES = 32 * 1024 * 1024
    const val MAX_ICON_ENTRY_BYTES = 2 * 1024 * 1024
    const val MAX_ICONS = 512
    const val MAX_TOTAL_ICON_BYTES = 32L * 1024 * 1024
    const val MAX_ENTRIES = 2048

    private val ICON_ENTRY = Regex("^icons/[A-Za-z0-9_][A-Za-z0-9_.-]{0,255}\\.user\\.png$")

    data class DecodedZip(val json: String, val icons: Map<String, ByteArray>)

    fun isZipBytes(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
            bytes[2] == 3.toByte() && bytes[3] == 4.toByte()

    /** Archive entry name for an icon key, or null when the key is unsafe. */
    fun iconEntryName(key: String): String? {
        if (!CustomIconStore.isValidKey(key)) return null
        val name = "$ICON_DIR_PREFIX$key${CustomIconStore.ICON_SUFFIX}"
        return if (ICON_ENTRY.matches(name)) name else null
    }

    /**
     * Builds the archive. Icons with unsafe keys, non-PNG bytes or more than [MAX_ICON_ENTRY_BYTES]
     * are skipped instead of failing the whole backup.
     */
    fun encodeZip(json: String, icons: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
            zip.write(json.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            var written = 0
            for (key in icons.keys.sorted()) {
                if (written >= MAX_ICONS) break
                val data = icons[key] ?: continue
                if (data.isEmpty() || data.size > MAX_ICON_ENTRY_BYTES) continue
                if (!CustomIconStore.isPngBytes(data)) continue
                val name = iconEntryName(key) ?: continue
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
                written++
            }
        }
        return out.toByteArray()
    }

    /**
     * Parses an archive previously produced by [encodeZip] (or a compatible one). Throws
     * [JSONException] when the archive is unreadable or has no valid `backup.json`.
     */
    fun decodeZip(bytes: ByteArray): DecodedZip {
        if (bytes.isEmpty()) throw JSONException("Empty backup archive")
        val tmp = File.createTempFile("obtain-backup-", ".zip")
        try {
            tmp.writeBytes(bytes)
            ZipFile(tmp).use { zip ->
                var count = 0
                var manifest: String? = null
                val icons = LinkedHashMap<String, ByteArray>()
                var totalIconBytes = 0L
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    count++
                    if (count > MAX_ENTRIES) throw JSONException("Backup archive has too many entries")
                    if (entry.isDirectory) continue
                    val name = entry.name
                    when {
                        name == MANIFEST_ENTRY -> {
                            if (manifest != null) throw JSONException("Backup archive has duplicate manifest")
                            val data = readEntry(zip, entry, MAX_JSON_ENTRY_BYTES)
                                ?: throw JSONException("Backup manifest is too large")
                            manifest = String(data, Charsets.UTF_8)
                        }
                        ICON_ENTRY.matches(name) -> {
                            val key = name.removePrefix(ICON_DIR_PREFIX).removeSuffix(CustomIconStore.ICON_SUFFIX)
                            if (!CustomIconStore.isValidKey(key)) continue
                            if (icons.containsKey(key) || icons.size >= MAX_ICONS) continue
                            val data = readEntry(zip, entry, MAX_ICON_ENTRY_BYTES) ?: continue
                            if (!CustomIconStore.isPngBytes(data)) continue
                            if (totalIconBytes + data.size > MAX_TOTAL_ICON_BYTES) continue
                            icons[key] = data
                            totalIconBytes += data.size
                        }
                        else -> Unit // Unknown / unsafe names (Zip Slip attempts) are skipped.
                    }
                }
                val json = manifest ?: throw JSONException("Backup archive is missing $MANIFEST_ENTRY")
                return DecodedZip(json, icons)
            }
        } catch (e: JSONException) {
            throw e
        } catch (e: Exception) {
            throw JSONException("Invalid backup archive: ${e.message}")
        } finally {
            runCatching { tmp.delete() }
        }
    }

    /** Reads one entry with a hard byte cap; returns null as soon as the cap would be exceeded. */
    private fun readEntry(zip: ZipFile, entry: ZipEntry, maxBytes: Int): ByteArray? {
        if (entry.size > maxBytes) return null
        zip.getInputStream(entry).use { input ->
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
    }
}
