package com.vibeplayer.app.ui.player

import com.vibeplayer.app.player.volumeFractionToStep
import com.vibeplayer.app.player.volumeStepToFraction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerGesturesMathTest {

    @Test
    fun normalizeSystemBrightnessPrefersValidFloatSetting() {
        assertEquals(0.42f, normalizeSystemBrightness(0.42f, 2000, 4095), 0.0001f)
        // Invalid float settings fall back to integer normalization.
        assertEquals(0.5f, normalizeSystemBrightness(-1f, 128, 255), 0.01f)
        assertEquals(0.5f, normalizeSystemBrightness(Float.NaN, 128, 255), 0.01f)
    }

    @Test
    fun normalizeSystemBrightnessHandlesOemExtendedScalesWithoutOverflow() {
        // Xiaomi / OPPO / vivo 0..4095 with matching configMax
        assertEquals(2048f / 4095f, normalizeSystemBrightness(null, 2048, 4095), 0.001f)
        // OEM reporting 1800 while configMax still claims 255 must not divide by 255 (= 7.05)
        val xiaomiFallback = normalizeSystemBrightness(null, 1800, 255)
        assertTrue("extended OEM brightness must stay in 0..1: $xiaomiFallback", xiaomiFallback in 0f..1f)
        assertEquals(1800f / 2047f, xiaomiFallback, 0.001f)
        // Huawei 0..10000 scale
        val huawei = normalizeSystemBrightness(null, 8500, 255)
        assertEquals(0.85f, huawei, 0.001f)
        // Unreadable settings fall back to neutral 0.5 instead of blinding 1.0
        assertEquals(0.5f, normalizeSystemBrightness(null, null, null), 0.0001f)
    }

    @Test
    fun brightnessFractionRoundTripsMonotonicallyIncludingTopOfRange() {
        val low = fractionToWindowBrightness(0f)
        val mid = fractionToWindowBrightness(0.5f)
        val nearTop = fractionToWindowBrightness(0.99f)
        val top = fractionToWindowBrightness(1f)
        assertEquals(PlayerBrightnessController.MIN_BRIGHTNESS, low, 0.0001f)
        assertEquals(PlayerBrightnessController.MAX_BRIGHTNESS, top, 0.0001f)
        assertTrue(low < mid && mid < nearTop && nearTop < top)
        assertEquals(0f, windowBrightnessToFraction(low), 0.0001f)
        assertEquals(0.5f, windowBrightnessToFraction(mid), 0.0001f)
        assertEquals(0.99f, windowBrightnessToFraction(nearTop), 0.0001f)
        assertEquals(1f, windowBrightnessToFraction(top), 0.0001f)
    }

    @Test
    fun verticalGestureFractionIsRelativeAndGuardsInvalidDimensions() {
        // Zero movement preserves the exact initial baseline (no sudden jump to max).
        assertEquals(0.25f, verticalGestureFraction(0.25f, 500f, 500f, 1000f), 0.0001f)
        // Moving down decreases value; moving up increases value.
        val down = verticalGestureFraction(0.5f, 400f, 660f, 1000f)
        assertEquals(0.1f, down, 0.001f)
        val up = verticalGestureFraction(0.5f, 600f, 340f, 1000f)
        assertEquals(0.9f, up, 0.001f)
        // Zero or NaN height never produces Infinity -> 1.0 jump.
        assertEquals(0.3f, verticalGestureFraction(0.3f, 500f, 400f, 0f), 0.0001f)
        assertEquals(0.3f, verticalGestureFraction(0.3f, 500f, Float.NaN, 1000f), 0.0001f)
    }

    @Test
    fun volumeStepMappingRespectsMinAndMaxBounds() {
        assertEquals(0f, volumeStepToFraction(0, 0, 15), 0.0001f)
        assertEquals(1f, volumeStepToFraction(15, 0, 15), 0.0001f)
        assertEquals(0.2f, volumeStepToFraction(3, 0, 15), 0.0001f)
        assertEquals(3, volumeFractionToStep(0.2f, 0, 15))
        // Non-zero stream minimum on API 28+ devices
        assertEquals(0f, volumeStepToFraction(1, 1, 15), 0.0001f)
        assertEquals(1, volumeFractionToStep(0f, 1, 15))
        assertEquals(8, volumeFractionToStep(0.5f, 1, 15))
        assertEquals(15, volumeFractionToStep(1f, 1, 15))
    }
}
