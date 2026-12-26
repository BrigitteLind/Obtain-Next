package dev.bikram.obtainnext.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure-Kotlin icon color extraction used by the "match app colors to icon" appearance option.
 * All color math works on ARGB [Int]s (no android.graphics.Color), so everything except the two
 * Bitmap helpers is directly unit-testable on the JVM.
 */
data class SeedPalette(
    val primary: Int,
    val onPrimary: Int,
    val primaryVariant: Int,
    val onPrimaryVariant: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val outline: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
)

/**
 * Picks a representative, vivid-enough seed color from [pixels] (ARGB).
 *
 * Pixels are bucketed into 5-bit RGB cubes. Each bucket is scored by
 * `count * (0.2 + 1.8 * averageSaturation)` so a small saturated accent color can win over a
 * large white/gray background. Returns null for empty / fully transparent images and for images
 * whose winning bucket is essentially neutral (average saturation < 0.08) — in that case the page
 * keeps the normal theme instead of a muddy tint.
 */
fun extractSeedArgb(pixels: IntArray): Int? {
    if (pixels.isEmpty()) return null
    class Bucket {
        var count = 0
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var satSum = 0.0
    }

    val buckets = HashMap<Int, Bucket>()
    for (pixel in pixels) {
        val alpha = (pixel ushr 24) and 0xFF
        if (alpha < 128) continue
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val sat = if (mx == 0) 0.0 else (mx - mn).toDouble() / mx
        val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
        val bucket = buckets.getOrPut(key) { Bucket() }
        bucket.count++
        bucket.rSum += r
        bucket.gSum += g
        bucket.bSum += b
        bucket.satSum += sat
    }
    if (buckets.isEmpty()) return null

    var best: Bucket? = null
    var bestScore = -1.0
    for (bucket in buckets.values) {
        val avgSat = bucket.satSum / bucket.count
        // Near-gray buckets (e.g. a white page behind the logo) would otherwise win on count and
        // turn the page into a muddy tint; skip them entirely.
        if (avgSat < MIN_BUCKET_SATURATION) continue
        val score = bucket.count * (0.2 + 1.8 * avgSat)
        if (score > bestScore) {
            bestScore = score
            best = bucket
        }
    }
    val chosen = best ?: return null
    val chosenSat = chosen.satSum / chosen.count
    if (chosenSat < MIN_BUCKET_SATURATION) return null
    val r = (chosen.rSum.toDouble() / chosen.count).roundToInt().coerceIn(0, 255)
    val g = (chosen.gSum.toDouble() / chosen.count).roundToInt().coerceIn(0, 255)
    val b = (chosen.bSum.toDouble() / chosen.count).roundToInt().coerceIn(0, 255)
    return argb(255, r, g, b)
}

private const val MIN_BUCKET_SATURATION = 0.08

fun argb(alpha: Int, r: Int, g: Int, b: Int): Int =
    ((alpha and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

fun alphaOf(color: Int): Int = (color ushr 24) and 0xFF
fun redOf(color: Int): Int = (color shr 16) and 0xFF
fun greenOf(color: Int): Int = (color shr 8) and 0xFF
fun blueOf(color: Int): Int = color and 0xFF

/** RGB (0..255) -> HSV with h in 0..360, s/v in 0..1. */
fun rgbToHsv(r: Int, g: Int, b: Int): FloatArray {
    val rf = r / 255f
    val gf = g / 255f
    val bf = b / 255f
    val mx = max(rf, max(gf, bf))
    val mn = min(rf, min(gf, bf))
    val delta = mx - mn
    val h = when {
        delta == 0f -> 0f
        mx == rf -> 60f * (((gf - bf) / delta) % 6f)
        mx == gf -> 60f * (((bf - rf) / delta) + 2f)
        else -> 60f * (((rf - gf) / delta) + 4f)
    }
    return floatArrayOf(if (h < 0f) h + 360f else h, if (mx == 0f) 0f else delta / mx, mx)
}

fun hsvToArgb(h: Float, s: Float, v: Float): Int {
    val hue = ((h % 360f) + 360f) % 360f
    val sat = s.coerceIn(0f, 1f)
    val value = v.coerceIn(0f, 1f)
    val c = value * sat
    val x = c * (1f - kotlin.math.abs((hue / 60f) % 2f - 1f))
    val m = value - c
    val (r1, g1, b1) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return argb(
        255,
        ((r1 + m) * 255f).roundToInt().coerceIn(0, 255),
        ((g1 + m) * 255f).roundToInt().coerceIn(0, 255),
        ((b1 + m) * 255f).roundToInt().coerceIn(0, 255),
    )
}

/** WCAG relative luminance of an opaque ARGB color. */
fun relativeLuminance(color: Int): Double {
    fun channel(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(redOf(color)) + 0.7152 * channel(greenOf(color)) + 0.0722 * channel(blueOf(color))
}

fun contrastRatio(a: Int, b: Int): Double {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    val hi = max(la, lb)
    val lo = min(la, lb)
    return (hi + 0.05) / (lo + 0.05)
}

/**
 * Picks the text color (white or dark) with the higher WCAG contrast against [bgArgb]. Choosing
 * pure black when neither meets WCAG AA ensures at least 4.5:1 contrast.
 */
fun contrastTextOn(bgArgb: Int): Int {
    val white = argb(255, 255, 255, 255)
    val dark = argb(255, 0x1B, 0x1B, 0x1F)
    val preferred = if (contrastRatio(white, bgArgb) >= contrastRatio(dark, bgArgb)) white else dark
    return if (contrastRatio(preferred, bgArgb) >= 4.5) preferred else argb(255, 0, 0, 0)
}

/** Linear ARGB blend; fraction 0 returns [baseArgb], 1 returns [accentArgb]. */
fun blendColor(baseArgb: Int, accentArgb: Int, fraction: Float): Int {
    val f = fraction.coerceIn(0f, 1f)
    fun mix(a: Int, b: Int): Int = (a + (b - a) * f).roundToInt().coerceIn(0, 255)
    return argb(
        mix(alphaOf(baseArgb), alphaOf(accentArgb)),
        mix(redOf(baseArgb), redOf(accentArgb)),
        mix(greenOf(baseArgb), greenOf(accentArgb)),
        mix(blueOf(baseArgb), blueOf(accentArgb)),
    )
}

/**
 * Derives a Miuix-compatible palette from one seed color. Primary colors are vivid, containers
 * are soft, and on-colors are chosen for contrast. Light mode uses a brighter primary; dark mode
 * uses a slightly darkened primary with deep containers and light on-container text.
 */
fun buildSeedPalette(seedArgb: Int, dark: Boolean): SeedPalette {
    val hsv = rgbToHsv(redOf(seedArgb), greenOf(seedArgb), blueOf(seedArgb))
    val h = hsv[0]
    val sat = hsv[1]
    return if (!dark) {
        val primary = hsvToArgb(h, sat.coerceIn(0.35f, 0.85f), 0.78f)
        val primaryVariant = hsvToArgb(h, sat.coerceIn(0.35f, 0.85f), 0.68f)
        val primaryContainer = hsvToArgb(h, 0.28f, 0.95f)
        val onPrimaryContainer = hsvToArgb(h, 0.45f, 0.25f)
        SeedPalette(
            primary = primary,
            onPrimary = contrastTextOn(primary),
            primaryVariant = primaryVariant,
            onPrimaryVariant = contrastTextOn(primaryVariant),
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            surface = blendColor(0xFFFBF8FD.toInt(), primary, 0.04f),
            onSurface = 0xFF1B1B1F.toInt(),
            surfaceVariant = blendColor(0xFFE7E0EC.toInt(), primary, 0.10f),
            surfaceContainer = blendColor(0xFFF3EFF5.toInt(), primary, 0.08f),
            surfaceContainerHigh = blendColor(0xFFECE6F0.toInt(), primary, 0.08f),
            outline = blendColor(0xFF79747E.toInt(), primary, 0.25f),
            secondaryContainer = blendColor(0xFFE8DEF8.toInt(), primary, 0.20f),
            onSecondaryContainer = 0xFF1D192B.toInt(),
        )
    } else {
        val primary = hsvToArgb(h, sat.coerceIn(0.30f, 0.70f), 0.80f)
        val primaryVariant = hsvToArgb(h, sat.coerceIn(0.30f, 0.70f), 0.70f)
        val primaryContainer = hsvToArgb(h, 0.35f, 0.30f)
        val onPrimaryContainer = hsvToArgb(h, 0.20f, 0.92f)
        SeedPalette(
            primary = primary,
            onPrimary = contrastTextOn(primary),
            primaryVariant = primaryVariant,
            onPrimaryVariant = contrastTextOn(primaryVariant),
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            surface = blendColor(0xFF141218.toInt(), primary, 0.10f),
            onSurface = 0xFFE6E0E9.toInt(),
            surfaceVariant = blendColor(0xFF49454F.toInt(), primary, 0.12f),
            surfaceContainer = blendColor(0xFF1D1B20.toInt(), primary, 0.14f),
            surfaceContainerHigh = blendColor(0xFF2B2930.toInt(), primary, 0.14f),
            outline = blendColor(0xFF938F99.toInt(), primary, 0.25f),
            secondaryContainer = blendColor(0xFF4A4458.toInt(), primary, 0.20f),
            onSecondaryContainer = 0xFFE8DEF8.toInt(),
        )
    }
}

/** Downsamples [bmp] to at most [maxDim] per side and returns its ARGB pixels (Android only). */
fun bitmapToSamplePixels(bmp: Bitmap, maxDim: Int = 64): IntArray {
    val largest = max(bmp.width, bmp.height)
    val scaled = if (largest > maxDim && largest > 0) {
        val ratio = maxDim.toFloat() / largest
        val w = max(1, (bmp.width * ratio).roundToInt())
        val h = max(1, (bmp.height * ratio).roundToInt())
        Bitmap.createScaledBitmap(bmp, w, h, true)
    } else {
        bmp
    }
    val pixels = IntArray(scaled.width * scaled.height)
    scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
    if (scaled !== bmp) scaled.recycle()
    return pixels
}

/** Extracts a seed from an icon bitmap; null means "no usable color". */
fun extractSeedFromBitmap(bitmap: ImageBitmap): Int? = extractSeedArgb(bitmapToSamplePixels(bitmap.asAndroidBitmap()))

/** Full palette for an icon bitmap; null when the icon has no usable color. */
fun paletteForBitmap(bitmap: ImageBitmap, dark: Boolean): SeedPalette? =
    extractSeedFromBitmap(bitmap)?.let { buildSeedPalette(it, dark) }
