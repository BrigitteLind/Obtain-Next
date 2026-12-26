package dev.bikram.obtainnext.data

import java.util.Locale

/** Android ApplicationInfo flags used to identify replaceable system components. */
const val BULK_FLAG_SYSTEM: Int = 0x1
const val BULK_FLAG_UPDATED_SYSTEM_APP: Int = 0x80

/** Normalize a source URL or package name for duplicate detection. */
fun normalizeBulkSource(raw: String): String =
    cleanTextOrNull(raw)?.trim()?.trimEnd('/')?.lowercase(Locale.US).let { normalized ->
        val pkg = FDROID_PACKAGE_URL_RE.find(normalized.orEmpty())?.groupValues?.get(1)
        pkg ?: normalized.orEmpty()
    }

private val FDROID_PACKAGE_URL_RE =
    Regex("^https?://(?:www\\.)?f-droid\\.org/(?:[a-z]{2}/)?packages/([a-z0-9_.]+)$")

/** Parse a pasted list of one URL or F-Droid package name per line, dropping blanks and comments. */
fun parseBulkUrls(raw: String): List<String> {
    val seen = HashSet<String>()
    return raw.lineSequence()
        .map { it.trim().trimEnd(',').trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("//") }
        .mapNotNull { cleanTextOrNull(it) }
        .filter { normalizeBulkSource(it).let { key -> key.isNotEmpty() && seen.add(key) } }
        .toList()
}

/** Return candidates that are not already tracked, preserving their order. */
fun uniqueBulkUrls(candidates: List<String>, existingUrls: List<String>): List<String> {
    val existing = existingUrls.mapTo(HashSet()) { normalizeBulkSource(it) }
    val seen = HashSet<String>()
    return candidates.mapNotNull { cleanTextOrNull(it) }
        .filter { candidate ->
            normalizeBulkSource(candidate).let { key -> key.isNotEmpty() && key !in existing && seen.add(key) }
        }
}

/** A device app offered by the installed-app picker. */
data class InstalledCandidate(
    val packageName: String,
    val label: String,
    val sourceDir: String? = null,
    val flags: Int = 0,
)

/**
 * True for immutable system partitions; an updated system app has a user data APK and is
 * replaceable through the normal install path.
 */
fun isSystemComponent(sourceDir: String?, flags: Int): Boolean {
    if (flags and BULK_FLAG_UPDATED_SYSTEM_APP != 0) return false
    val dir = sourceDir?.trim()?.lowercase(Locale.US).orEmpty()
    if (dir.isEmpty()) return flags and BULK_FLAG_SYSTEM != 0
    return dir.startsWith("/system/") ||
        dir.startsWith("/vendor/") ||
        dir.startsWith("/product/") ||
        dir.startsWith("/system_ext/") ||
        dir.startsWith("/odm/") ||
        dir.startsWith("/framework/") ||
        dir.startsWith("/apex/") ||
        dir.contains("/system/priv-app/") ||
        dir.contains("/system/app/")
}

private val PACKAGE_NAME_RE = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")

/** Filter installed apps down to valid, non-system, untracked F-Droid package entries. */
fun filterInstalledCandidates(
    candidates: List<InstalledCandidate>,
    existingUrls: List<String>,
): List<InstalledCandidate> {
    val existing = existingUrls.mapTo(HashSet()) { normalizeBulkSource(it) }
    val seen = HashSet<String>()
    return candidates.filter { candidate ->
        val pkg = candidate.packageName.trim()
        PACKAGE_NAME_RE.matches(pkg) &&
            !isSystemComponent(candidate.sourceDir, candidate.flags) &&
            normalizeBulkSource(pkg).let { key -> key.isNotEmpty() && key !in existing && seen.add(key) }
    }
}

/** Convert selected package names into F-Droid package URLs understood by [SourceResolver]. */
fun bulkSourcesFromPackages(packages: List<String>, existingUrls: List<String>): List<String> =
    uniqueBulkUrls(packages.map { it.trim() }, existingUrls)
