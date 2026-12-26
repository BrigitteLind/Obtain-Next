package dev.bikram.obtainnext.data

import dev.bikram.obtainnext.R
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** One downloadable APK candidate discovered in a release or an HTML page. */
data class ApkCandidate(
    val name: String,
    val url: String,
    val size: Long? = null,
)

/** A release together with its raw APK candidates, newest first. */
data class ReleaseWithApks(
    val version: String,
    val candidates: List<ApkCandidate>,
)

/** The chosen release and its compatible APKs in preference order. */
data class SelectedRelease(
    val version: String,
    val apks: List<ApkCandidate>,
    /** Number of older releases that were not inspected. */
    val olderReleasesSkipped: Int,
)

/**
 * Pure JVM APK filtering and ABI ranking. Android callers only supply [supportedAbis]
 * (Build.SUPPORTED_ABIS) and candidate names/URLs; no Android framework classes are used here.
 */
object ApkSelection {

    /** Filename aliases for Android ABIs, in addition to the canonical ABI names themselves. */
    private val ABI_ALIASES: Map<String, Set<String>> = mapOf(
        "arm64-v8a" to setOf("arm64-v8a", "arm64v8a", "arm64", "aarch64"),
        "armeabi-v7a" to setOf("armeabi-v7a", "armeabiv7a", "armeabi", "armv7", "armv7a"),
        "x86_64" to setOf("x86_64", "x8664", "x64"),
        "x86" to setOf("x86", "i686", "i386"),
    )
    private val UNIVERSAL_TOKENS = setOf("universal", "noarch", "all", "any", "fat")
    private val STANDALONE_ARM32 = Regex("(^|[^a-z0-9])arm([^a-z0-9]|$)")
    private val DEBUG_MARKERS = listOf("debug", "test", "unsigned")

    /** Canonical ABI name for a device ABI or a filename alias, or null if unknown. */
    fun canonicalAbi(raw: String?): String? {
        val value = raw?.trim()?.lowercase()?.replace('_', '-') ?: return null
        ABI_ALIASES.forEach { (abi, aliases) ->
            if (value in aliases || value.replace("-", "") in aliases) return abi
        }
        return null
    }

    /** Filter regex with optional inversion; an invalid regex still throws [SourceException]. */
    fun matchesFilter(name: String, regex: String?, invert: Boolean = false): Boolean {
        if (regex.isNullOrBlank()) return true
        val matched = try {
            Regex(regex, RegexOption.IGNORE_CASE).containsMatchIn(name)
        } catch (e: Exception) {
            throw SourceException(AppStrings.get(R.string.err_invalid_apk_filter_regex, e.message ?: ""))
        }
        return if (invert) !matched else matched
    }

    /** ABIs explicitly named in a filename; empty means ABI-agnostic (universal). */
    fun detectAbis(name: String): Set<String> {
        val tokens = name.substringBefore('?').lowercase().split(Regex("[^a-z0-9_]+"))
            .filter { it.isNotEmpty() }
        val result = mutableSetOf<String>()
        for (token in tokens) {
            val compact = token.replace("_", "")
            when {
                token == "x86_64" || compact == "x8664" || compact == "x64" -> result += "x86_64"
                "arm64" in compact || "aarch64" in compact -> result += "arm64-v8a"
                "armeabi" in compact || "armv7" in compact || compact == "arm" -> result += "armeabi-v7a"
                "x86" in compact || "i686" in compact || "i386" in compact -> result += "x86"
                token in UNIVERSAL_TOKENS -> result += "universal"
            }
        }
        return result
    }

    /** Whether a filename can run on any of [supportedAbis]; empty ABI list means no filtering. */
    fun isCompatible(name: String, supportedAbis: List<String>): Boolean {
        if (supportedAbis.isEmpty()) return true
        val detected = detectAbis(name)
        if (detected.isEmpty() || "universal" in detected) return true
        val device = supportedAbis.mapNotNull(::canonicalAbi).toSet()
        return detected.any { it in device }
    }

    /** Legacy heuristic used when device ABIs are unavailable or as a stable tie-breaker. */
    fun legacyScore(name: String): Int {
        val n = name.substringBefore('?').lowercase()
        var s = 0
        if (n.contains("arm64") || n.contains("aarch64")) s += 100
        if (n.contains("universal") || n.contains("noarch") || n.contains("all")) s += 60
        if (n.contains("armeabi") || n.contains("armv7") || n.contains("arm-v7") ||
            STANDALONE_ARM32.containsMatchIn(n)
        ) s -= 50
        if (n.contains("x86") || n.contains("x64")) s -= 80
        if (n.contains("debug")) s -= 20
        return s
    }

    /**
     * Returns all compatible APKs for one release, ordered by preference (best first).
     * Universal/noarch builds stay in the list as fallbacks after ABI-specific matches.
     */
    fun select(
        supportedAbis: List<String>,
        candidates: List<ApkCandidate>,
        filterRegex: String? = null,
        invert: Boolean = false,
    ): List<ApkCandidate> {
        if (candidates.isEmpty()) return emptyList()
        val device = supportedAbis.mapNotNull(::canonicalAbi).distinct()
        val valid = candidates.asSequence()
            .filter { it.name.substringBefore('?').endsWith(".apk", ignoreCase = true) }
            .filter { it.url.toHttpUrlOrNull() != null }
            .filter { matchesFilter(it.name, filterRegex, invert) }
            .filter { isCompatible(it.name, supportedAbis) }
            .distinctBy { it.url }
            .toList()
        if (valid.isEmpty()) return emptyList()
        return valid.withIndex().sortedWith(
            compareBy<IndexedValue<ApkCandidate>> { if (isDebug(it.value.name)) 1 else 0 }
                .thenBy { rank(it.value, device) }
                .thenByDescending { legacyScore(it.value.name) }
                .thenBy { it.index },
        ).map { it.value }
    }

    /** Convenience helper returning only the preferred APK for a release. */
    fun choose(
        supportedAbis: List<String>,
        candidates: List<ApkCandidate>,
        filterRegex: String? = null,
        invert: Boolean = false,
    ): ApkCandidate? = select(supportedAbis, candidates, filterRegex, invert).firstOrNull()

    /**
     * Picks the first release (newest first) with at least one compatible APK.
     * When [fallbackToOlderReleases] is false, only the newest release is inspected.
     */
    fun selectRelease(
        supportedAbis: List<String>,
        releases: List<ReleaseWithApks>,
        filterRegex: String? = null,
        invert: Boolean = false,
        fallbackToOlderReleases: Boolean = true,
    ): SelectedRelease? {
        val first = releases.firstOrNull() ?: return null
        val firstApks = select(supportedAbis, first.candidates, filterRegex, invert)
        if (firstApks.isNotEmpty()) return SelectedRelease(first.version, firstApks, releases.size - 1)
        if (!fallbackToOlderReleases) return null
        for (i in 1 until releases.size) {
            val apks = select(supportedAbis, releases[i].candidates, filterRegex, invert)
            if (apks.isNotEmpty()) return SelectedRelease(releases[i].version, apks, releases.size - 1 - i)
        }
        return null
    }

    private fun rank(candidate: ApkCandidate, device: List<String>): Int {
        if (device.isEmpty()) return 0
        val detected = detectAbis(candidate.name)
        val exact = detected.mapNotNull { device.indexOf(it).takeIf { idx -> idx >= 0 } }
        // Exact ABI matches come first, ordered by the device's own ABI preference;
        // universal/noarch builds follow as fallbacks.
        return if (exact.isNotEmpty()) exact.min() else device.size
    }

    private fun isDebug(name: String): Boolean {
        val n = name.substringBefore('?').lowercase()
        return DEBUG_MARKERS.any { marker -> Regex("(^|[^a-z0-9])$marker([^a-z0-9]|$)").containsMatchIn(n) }
    }
}
