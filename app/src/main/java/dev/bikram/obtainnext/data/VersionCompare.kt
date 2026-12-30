package dev.bikram.obtainnext.data

import java.math.BigInteger

/**
 * Natural version comparison in the spirit of Obtainium's version logic:
 * numeric chunks compare numerically, pre-release keywords sort below a release,
 * and a leading "v" is ignored.
 */
object VersionCompare {

    private val PRE_RELEASE_RANK = mapOf(
        "dev" to 0, "snapshot" to 0, "nightly" to 0, "canary" to 0,
        "alpha" to 1, "a" to 1,
        "beta" to 2, "b" to 2,
        "pre" to 3, "preview" to 3, "m" to 3, "milestone" to 3,
        "rc" to 4,
    )

    private val RELEASE_WORDS = setOf("final", "release", "stable", "ga")

    /**
     * Some projects append the Android versionCode to the release tag, e.g. "v1.1(101000)"
     * while the installed versionName is "1.1". A pure numeric parenthesized suffix is
     * build metadata, not a version segment, so it must not make the tag look newer.
     * Parenthesized text such as "(beta)" or a mid-version "(2)" is left alone; a build
     * code is only removed when it sits at the very end and leaves a version behind it.
     */
    private val BUILD_CODE_SUFFIX = Regex("""\(\s*\d+\s*\)\s*$""")

    private fun normalize(v: String): String {
        val trimmed = v.trim().trimStart('v', 'V').trim()
        // SemVer build metadata after '+' (e.g. "1.0.1+a47b804", "1.0.0+build5") does not affect
        // version precedence and must not be tokenized into pre-release segments like "alpha".
        val withoutBuild = trimmed.substringBefore('+').trimEnd()
        val base = if (withoutBuild.isNotEmpty()) withoutBuild else trimmed
        val stripped = base.replace(BUILD_CODE_SUFFIX, "").trimEnd()
        return if (stripped.isNotEmpty()) stripped else base
    }

    private fun tokenize(v: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var lastDigit: Boolean? = null
        for (ch in v) {
            if (!ch.isLetterOrDigit()) {
                if (sb.isNotEmpty()) {
                    out.add(sb.toString())
                    sb.clear()
                }
                lastDigit = null
                continue
            }
            val isDigit = ch.isDigit()
            if (lastDigit != null && isDigit != lastDigit) {
                out.add(sb.toString())
                sb.clear()
            }
            sb.append(ch)
            lastDigit = isDigit
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    private fun compareNumeric(a: String, b: String): Int {
        val ba = BigInteger(a)
        val bb = BigInteger(b)
        return ba.compareTo(bb)
    }

    private fun textRank(t: String): Int? = PRE_RELEASE_RANK[t.lowercase()]

    private fun isReleaseWord(t: String) = RELEASE_WORDS.contains(t.lowercase())

    private fun compareText(a: String, b: String): Int {
        val la = a.lowercase()
        val lb = b.lowercase()
        if (la == lb) return 0
        val ra = textRank(la)
        val rb = textRank(lb)
        if (ra != null && rb != null) return ra.compareTo(rb)
        if (ra != null) return -1
        if (rb != null) return 1
        if (isReleaseWord(la)) return if (isReleaseWord(lb)) 0 else 1
        if (isReleaseWord(lb)) return -1
        return la.compareTo(lb)
    }

    fun compare(a: String?, b: String?): Int {
        // Treat JSON-null artifacts ("null", "undefined") exactly like a missing version.
        val left = cleanTextOrNull(a)
        val right = cleanTextOrNull(b)
        if (left == null) return if (right == null) 0 else -1
        if (right == null) return 1
        val ta = tokenize(normalize(left))
        val tb = tokenize(normalize(right))
        if (ta.isEmpty() && tb.isEmpty()) return 0
        if (ta.isEmpty()) return -1
        if (tb.isEmpty()) return 1

        val n = minOf(ta.size, tb.size)
        for (i in 0 until n) {
            val x = ta[i]
            val y = tb[i]
            val xNum = x.all { it.isDigit() }
            val yNum = y.all { it.isDigit() }
            val c = when {
                xNum && yNum -> compareNumeric(x, y)
                !xNum && !yNum -> compareText(x, y)
                xNum && !yNum -> {
                    // "1.0" vs "1.0-beta": numeric beats a pre-release keyword.
                    val ry = textRank(y)
                    if (ry != null) 1 else if (isReleaseWord(y)) 1 else 1
                }
                else -> {
                    val rx = textRank(x)
                    if (rx != null) -1 else if (isReleaseWord(x)) -1 else -1
                }
            }
            if (c != 0) return c
        }
        if (ta.size == tb.size) return 0

        // Remaining tokens on the longer side.
        val longer = if (ta.size > tb.size) ta else tb
        val sign = if (ta.size > tb.size) 1 else -1
        for (i in n until longer.size) {
            val t = longer[i]
            if (t.all { it.isDigit() }) {
                if (BigInteger(t) != BigInteger.ZERO) return sign
            } else {
                val lower = t.lowercase()
                // Dotted sha/build suffixes (-sha123) make the version newer; any other
                // suffix (beta, rc, foss, custom flavor) marks it as a pre-release / variant.
                // '+' build metadata is already stripped in normalize().
                if (lower.startsWith("build") || lower.startsWith("commit") || lower.startsWith("sha")) return sign
                if (isReleaseWord(t)) continue
                return -sign
            }
        }
        return 0
    }

    /**
     * Canonicalize a version label without discarding the raw tag used for display and
     * skipVersion matching. Removes common decoration ("Version ", "v", trailing ".apk",
     * parenthesized numeric build codes) so that tags and APK file names can be compared.
     */
    fun rationalize(raw: String?): String? {
        val cleaned = cleanTextOrNull(raw) ?: return null
        var text = cleaned.trim()
        text = text.replace(Regex("""(?i)^(?:version|release|ver)\s+"""), "")
        text = text.replace(Regex("""(?i)\.apk$"""), "")
        text = text.trim().trimStart('v', 'V').trim()
        text = text.replace(BUILD_CODE_SUFFIX, "").trimEnd()
        return cleanTextOrNull(if (text.isEmpty()) cleaned else text)
    }

    /**
     * Two labels describe the same release when they compare equal, including trailing
     * zero segments ("1.0" vs "1.0.0") and harmless decoration ("v1.0" vs "1.0-release").
     */
    fun equivalent(a: String?, b: String?): Boolean {
        val left = cleanTextOrNull(a) ?: return cleanTextOrNull(b) == null
        val right = cleanTextOrNull(b) ?: return false
        return compare(left, right) == 0 || compare(rationalize(left), rationalize(right)) == 0
    }

    /** Missing versions can be ordered by [compare] but cannot establish that an update exists. */
    fun isNewer(candidate: String?, current: String?): Boolean =
        cleanTextOrNull(current) != null && compare(candidate, current) > 0
}
