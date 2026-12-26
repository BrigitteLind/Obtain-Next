package dev.bikram.obtainnext.data

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Obtainium-style minimum update age. A freshly published release can be suppressed for a
 * configurable number of days so that broken or compromised releases are not offered immediately.
 */
object MinUpdateAge {
    private const val DAY_MILLIS = 86_400_000L
    private val DATE_ONLY = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val EPOCH_MILLIS = Regex("""^\d{10,16}$""")

    /** Per-app setting overrides the global setting; negative values behave as "no delay". */
    fun effectiveDays(appMinDays: Int?, globalMinDays: Int): Int =
        (appMinDays ?: globalMinDays).coerceAtLeast(0)

    fun effectiveDays(app: TrackedApp, settings: Settings): Int =
        effectiveDays(app.minUpdateAgeDays, settings.minUpdateAgeDays)

    /**
     * Parse a release date into epoch millis. A date-only string ("yyyy-MM-dd") is resolved to
     * local midnight, so a release published today has an age of 0 days.
     */
    fun parseReleaseDateEpoch(raw: String?): Long? {
        val text = cleanTextOrNull(raw) ?: return null
        if (DATE_ONLY.matches(text)) {
            return runCatching {
                LocalDate.parse(text).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()
        }
        if (EPOCH_MILLIS.matches(text)) return text.toLongOrNull()
        return runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching {
                ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            }.getOrNull()
    }

    /**
     * True when the release is fewer than [minAgeDays] old. A missing date or a non-positive
     * threshold never suppresses an update. Future-dated releases count as 0 days old.
     */
    fun isReleaseTooYoung(
        releaseDateEpoch: Long?,
        minAgeDays: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        if (releaseDateEpoch == null || minAgeDays <= 0) return false
        if (releaseDateEpoch >= nowMillis) return true
        val ageDays = (nowMillis - releaseDateEpoch) / DAY_MILLIS
        return ageDays < minAgeDays
    }

    /** Resolve the release date from a fetched release, preferring an explicit epoch. */
    fun releaseDateEpochOf(release: AppRelease): Long? =
        release.releaseDateEpoch ?: parseReleaseDateEpoch(release.releaseDate)

    fun isReleaseTooYoung(
        release: AppRelease,
        app: TrackedApp,
        settings: Settings,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean = isReleaseTooYoung(releaseDateEpochOf(release), effectiveDays(app, settings), nowMillis)
}
