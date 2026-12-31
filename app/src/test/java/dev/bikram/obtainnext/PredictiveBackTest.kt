package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.AppStore
import dev.bikram.obtainnext.data.PredictiveBackStyle
import dev.bikram.obtainnext.data.Settings
import dev.bikram.obtainnext.ui.predictiveBackBackSpec
import dev.bikram.obtainnext.ui.predictiveBackFrontSpec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictiveBackTest {

    @Test
    fun predictiveBackDefaultsAreEnabledWithMiuixStyle() {
        val defaults = Settings()
        assertTrue(defaults.predictiveBackEnabled)
        assertEquals("miuix", defaults.predictiveBackStyle)
        val fromEmpty = AppStore.settingsFromJson(JSONObject())
        assertTrue(fromEmpty.predictiveBackEnabled)
        assertEquals(PredictiveBackStyle.MIUIX.id, fromEmpty.predictiveBackStyle)
    }

    @Test
    fun predictiveBackSettingsRoundTripAndInvalidValuesNormalize() {
        val custom = Settings(predictiveBackEnabled = false, predictiveBackStyle = PredictiveBackStyle.AOSP.id)
        val json = AppStore.settingsToJson(custom)
        assertEquals(custom, AppStore.settingsFromJson(json))

        val invalid = AppStore.settingsFromJson(
            JSONObject().put("predictiveBackEnabled", false).put("predictiveBackStyle", "bogus"),
        )
        assertEquals(PredictiveBackStyle.MIUIX.id, invalid.predictiveBackStyle)
        assertFalse(invalid.predictiveBackEnabled)
    }

    @Test
    fun miuixCurveMatchesReferenceParallaxAndRestingEndpoints() {
        val startFront = predictiveBackFrontSpec(PredictiveBackStyle.MIUIX, 0f, rtl = false)
        val startBack = predictiveBackBackSpec(PredictiveBackStyle.MIUIX, 0f, rtl = false)
        assertEquals(0f, startFront.translationXFraction, 1e-5f)
        assertEquals(-0.25f, startBack.translationXFraction, 1e-5f)
        assertEquals(0.9f, startBack.alpha, 1e-5f)
        assertEquals(0.5f, startBack.scrimAlpha, 1e-5f)

        // Endpoints must match an unmodified resting page so commit handoff is seamless.
        val endBack = predictiveBackBackSpec(PredictiveBackStyle.MIUIX, 1f, rtl = false)
        assertEquals(0f, endBack.translationXFraction, 1e-5f)
        assertEquals(1f, endBack.scale, 1e-5f)
        assertEquals(1f, endBack.alpha, 1e-5f)
        assertEquals(0f, endBack.scrimAlpha, 1e-5f)
        assertEquals(1f, predictiveBackFrontSpec(PredictiveBackStyle.MIUIX, 1f, rtl = false).translationXFraction, 1e-5f)
        assertEquals(-1f, predictiveBackFrontSpec(PredictiveBackStyle.MIUIX, 1f, rtl = true).translationXFraction, 1e-5f)
    }

    @Test
    fun aospCurveScalesAndCrossfadesWithProgressClamped() {
        val midFront = predictiveBackFrontSpec(PredictiveBackStyle.AOSP, 0.5f, rtl = false)
        assertEquals(0.5f, midFront.alpha, 1e-5f)
        assertEquals(1f - 0.06f, midFront.scale, 1e-5f)

        val endFront = predictiveBackFrontSpec(PredictiveBackStyle.AOSP, 1f, rtl = false)
        assertEquals(0f, endFront.alpha, 1e-5f)
        val endBack = predictiveBackBackSpec(PredictiveBackStyle.AOSP, 1f, rtl = false)
        assertEquals(1f, endBack.scale, 1e-5f)
        assertEquals(1f, endBack.alpha, 1e-5f)
        assertEquals(0f, endBack.scrimAlpha, 1e-5f)

        assertEquals(
            predictiveBackFrontSpec(PredictiveBackStyle.AOSP, 0f, false),
            predictiveBackFrontSpec(PredictiveBackStyle.AOSP, -0.4f, false),
        )
        assertEquals(
            predictiveBackFrontSpec(PredictiveBackStyle.MIUIX, 1f, false),
            predictiveBackFrontSpec(PredictiveBackStyle.MIUIX, 1.6f, false),
        )
    }
}
