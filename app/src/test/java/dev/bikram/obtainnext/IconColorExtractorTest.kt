package dev.bikram.obtainnext

import dev.bikram.obtainnext.ui.alphaOf
import dev.bikram.obtainnext.ui.argb
import dev.bikram.obtainnext.ui.blueOf
import dev.bikram.obtainnext.ui.blendColor
import dev.bikram.obtainnext.ui.buildSeedPalette
import dev.bikram.obtainnext.ui.contrastRatio
import dev.bikram.obtainnext.ui.contrastTextOn
import dev.bikram.obtainnext.ui.extractSeedArgb
import dev.bikram.obtainnext.ui.greenOf
import dev.bikram.obtainnext.ui.hsvToArgb
import dev.bikram.obtainnext.ui.redOf
import dev.bikram.obtainnext.ui.relativeLuminance
import dev.bikram.obtainnext.ui.rgbToHsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM tests for icon color extraction and the derived Miuix-compatible palette. */
class IconColorExtractorTest {

    private val red = 0xFFFF0000.toInt()
    private val green = 0xFF00C853.toInt()
    private val blue = 0xFF1E88E5.toInt()
    private val yellow = 0xFFFDD835.toInt()
    private val purple = 0xFF8E24AA.toInt()
    private val teal = 0xFF00897B.toInt()
    private val seeds = listOf(red, green, blue, yellow, purple, teal)

    // ------------------------------------------------------------- extraction

    @Test
    fun solidIconReturnsItsOwnColor() {
        val seed = extractSeedArgb(IntArray(100) { red })
        assertEquals(red, seed)
    }

    @Test
    fun dominantSaturatedColorWinsOverASmallerAccent() {
        val pixels = IntArray(400) { if (it < 300) green else blue }
        val seed = extractSeedArgb(pixels)!!
        assertTrue(redOf(seed) < 40)
        assertTrue(greenOf(seed) > 150)
        assertTrue(blueOf(seed) < 120)
        assertEquals(255, alphaOf(seed))
    }

    @Test
    fun saturatedColorBeatsALargerGrayBackground() {
        // 1000 neutral pixels vs 10 vivid ones: the vivid bucket must be chosen.
        val pixels = IntArray(1010) { if (it < 1000) 0xFF808080.toInt() else red }
        val seed = extractSeedArgb(pixels)!!
        assertTrue(redOf(seed) > 200)
        assertTrue(greenOf(seed) < 60)
    }

    @Test
    fun grayscaleTransparentAndEmptyIconsHaveNoUsableColor() {
        assertNull(extractSeedArgb(IntArray(0)))
        assertNull(extractSeedArgb(IntArray(10) { 0xFF808080.toInt() }))
        assertNull(extractSeedArgb(IntArray(10) { 0xFF000000.toInt() }))
        assertNull(extractSeedArgb(IntArray(10) { 0xFFFFFFFF.toInt() }))
        // Fully transparent pixels are ignored even when their RGB channels are vivid.
        assertNull(extractSeedArgb(IntArray(10) { 0x00FF0000 }))
        // Low-alpha pixels are ignored as well.
        assertNull(extractSeedArgb(IntArray(10) { 0x10FF0000 }))
    }

    @Test
    fun transparentPixelsDoNotDiluteOpaqueColors() {
        val pixels = IntArray(20) { if (it < 10) 0x0000FF00 else red }
        assertEquals(red, extractSeedArgb(pixels))
    }

    // ------------------------------------------------------------ color math

    @Test
    fun rgbHsvRoundTripAcceptsPrimaryAndMixedColors() {
        val samples = listOf(
            Triple(255, 0, 0), Triple(0, 255, 0), Triple(0, 0, 255),
            Triple(255, 255, 0), Triple(0, 255, 255), Triple(255, 0, 255),
            Triple(128, 64, 200), Triple(10, 20, 30),
        )
        for ((r, g, b) in samples) {
            val hsv = rgbToHsv(r, g, b)
            val back = hsvToArgb(hsv[0], hsv[1], hsv[2])
            assertTrue("${r},${g},${b} -> ${Integer.toHexString(back)}", kotlin.math.abs(redOf(back) - r) <= 1)
            assertTrue(kotlin.math.abs(greenOf(back) - g) <= 1)
            assertTrue(kotlin.math.abs(blueOf(back) - b) <= 1)
            assertEquals(255, alphaOf(back))
        }
    }

    @Test
    fun luminanceAndContrastFollowWcagBounds() {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        assertEquals(1.0, relativeLuminance(white), 0.001)
        assertEquals(0.0, relativeLuminance(black), 0.001)
        assertEquals(21.0, contrastRatio(white, black), 0.01)
        assertEquals(1.0, contrastRatio(red, red), 0.0001)
        // Contrast is symmetric.
        assertEquals(contrastRatio(white, red), contrastRatio(red, white), 0.0001)
    }

    @Test
    fun contrastTextPicksWhiteOnDarkAndDarkOnLight() {
        assertEquals(0xFFFFFFFF.toInt(), contrastTextOn(0xFF000000.toInt()))
        assertEquals(0xFF1B1B1F.toInt(), contrastTextOn(0xFFFFFFFF.toInt()))
        assertEquals(0xFF1B1B1F.toInt(), contrastTextOn(0xFFFFFF00.toInt()))
        // Mid-luma backgrounds may require pure black to meet AA.
        for (seed in seeds + listOf(0xFF808080.toInt(), 0xFF777777.toInt(), 0xFF7F7F7F.toInt())) {
            val text = contrastTextOn(seed)
            val ratio = contrastRatio(seed, text)
            assertTrue("contrast $ratio for ${Integer.toHexString(seed)}", ratio >= 4.5)
            assertTrue(ratio >= maxOf(contrastRatio(seed, 0xFFFFFFFF.toInt()), contrastRatio(seed, 0xFF1B1B1F.toInt())) - 0.0001)
        }
    }

    @Test
    fun blendColorInterpolatesAndClamps() {
        assertEquals(0xFF000000.toInt(), blendColor(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0f))
        assertEquals(0xFFFFFFFF.toInt(), blendColor(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 1f))
        val half = blendColor(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f)
        assertEquals(255, alphaOf(half))
        assertTrue(redOf(half) in 126..129)
        assertEquals(128, greenOf(half))
        assertEquals(128, blueOf(half))
        // Out-of-range fractions and channel differences never overflow.
        assertEquals(0xFF112233.toInt(), blendColor(0xFF112233.toInt(), 0xFFFFFFFF.toInt(), -1f))
        assertEquals(0xFF112233.toInt(), blendColor(0xFF112233.toInt(), 0xFFFFFFFF.toInt(), 0f))
        val tinted = blendColor(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0.10f)
        assertTrue(redOf(tinted) in 228..230)
    }

    // -------------------------------------------------------------- palettes

    @Test
    fun lightPaletteKeepsTheHueAndIsOpaque() {
        for (seed in seeds) {
            val palette = buildSeedPalette(seed, dark = false)
            val all = listOf(
                palette.primary, palette.onPrimary, palette.primaryVariant, palette.onPrimaryVariant,
                palette.primaryContainer, palette.onPrimaryContainer, palette.surface, palette.onSurface,
                palette.surfaceVariant, palette.surfaceContainer, palette.surfaceContainerHigh,
                palette.outline, palette.secondaryContainer, palette.onSecondaryContainer,
            )
            assertTrue(all.all { alphaOf(it) == 255 })
            // Derived primary stays close to the seed hue (allow small rounding drift).
            val seedHue = rgbToHsv(redOf(seed), greenOf(seed), blueOf(seed))[0]
            val primaryHsv = rgbToHsv(redOf(palette.primary), greenOf(palette.primary), blueOf(palette.primary))
            val distance = kotlin.math.min(
                kotlin.math.abs(primaryHsv[0] - seedHue),
                360f - kotlin.math.abs(primaryHsv[0] - seedHue),
            )
            assertTrue("hue drift $distance for ${Integer.toHexString(seed)}", distance <= 6f)
            assertTrue("primary should stay vivid", primaryHsv[1] >= 0.30f)
        }
    }

    @Test
    fun darkAndLightPalettesAreDifferentAndSurfaceStaysNearNeutral() {
        for (seed in seeds) {
            val light = buildSeedPalette(seed, dark = false)
            val dark = buildSeedPalette(seed, dark = true)
            assertNotEquals(light.primary, dark.primary)
            assertNotEquals(light.primaryContainer, dark.primaryContainer)
            assertNotEquals(light.surface, dark.surface)
            // Light surfaces stay light, dark surfaces stay dark.
            assertTrue(relativeLuminance(light.surface) > 0.7)
            assertTrue(relativeLuminance(dark.surface) < 0.15)
            // Tint is subtle: surfaces do not turn into the accent color.
            assertTrue(relativeLuminance(light.surfaceContainer) > 0.6)
            assertTrue(relativeLuminance(dark.surfaceContainer) < 0.15)
        }
    }

    @Test
    fun primaryAndContainerTextPairsMeetWcagAaContrast() {
        for (seed in seeds) {
            for (dark in listOf(false, true)) {
                val p = buildSeedPalette(seed, dark)
                val tag = "${Integer.toHexString(seed)} dark=$dark"
                assertTrue("$tag primary ${contrastRatio(p.primary, p.onPrimary)}", contrastRatio(p.primary, p.onPrimary) >= 4.5)
                assertTrue(
                    "$tag primaryVariant ${contrastRatio(p.primaryVariant, p.onPrimaryVariant)}",
                    contrastRatio(p.primaryVariant, p.onPrimaryVariant) >= 4.5,
                )
                assertTrue(
                    "$tag primaryContainer ${contrastRatio(p.primaryContainer, p.onPrimaryContainer)}",
                    contrastRatio(p.primaryContainer, p.onPrimaryContainer) >= 4.5,
                )
                assertTrue(
                    "$tag surface ${contrastRatio(p.surface, p.onSurface)}",
                    contrastRatio(p.surface, p.onSurface) >= 7.0,
                )
                assertTrue(
                    "$tag secondaryContainer ${contrastRatio(p.secondaryContainer, p.onSecondaryContainer)}",
                    contrastRatio(p.secondaryContainer, p.onSecondaryContainer) >= 4.5,
                )
            }
        }
    }

    @Test
    fun grayscaleSeedsStillProduceReadablePalettes() {
        val gray = 0xFF808080.toInt()
        for (dark in listOf(false, true)) {
            val p = buildSeedPalette(gray, dark)
            assertTrue(contrastRatio(p.primary, p.onPrimary) >= 4.5)
            assertTrue(alphaOf(p.primary) == 255)
            assertNotEquals(0, p.primary and 0xFFFFFF)
            assertEquals(contrastRatio(p.primaryContainer, p.onPrimaryContainer) >= 4.5, true)
        }
    }

    @Test
    fun argbHelperPacksAndUnpacksChannels() {
        val color = argb(0x80, 0x12, 0x34, 0x56)
        assertEquals(0x80123456.toInt(), color)
        assertEquals(0x80, alphaOf(color))
        assertEquals(0x12, redOf(color))
        assertEquals(0x34, greenOf(color))
        assertEquals(0x56, blueOf(color))
    }
}
