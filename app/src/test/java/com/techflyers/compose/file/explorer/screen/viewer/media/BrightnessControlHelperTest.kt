package com.techflyers.compose.file.explorer.screen.viewer.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrightnessControlHelperTest {

    @Test
    fun snapsNearTopToFullMax() {
        val step = BrightnessControlHelper.computeNextBrightness(
            baseBrightness = 0.90f,
            deltaFraction = -0.07f,
            systemBrightness = 0.5f,
            wasAutomatic = false,
            reachedAutoDuringGesture = false
        )
        assertFalse(step.isAutomatic)
        assertEquals(1.0f, step.appliedValue, 0.0001f)
        assertEquals(1.0f, step.hudFraction, 0.0001f)
        assertEquals(255, BrightnessControlHelper.toSystemBrightnessInt(step.appliedValue))
    }

    @Test
    fun entersAutomaticBelowZeroAndStaysManualAtMin() {
        val minStep = BrightnessControlHelper.computeNextBrightness(
            baseBrightness = 0.015f,
            deltaFraction = 0.004f,
            systemBrightness = 0.4f,
            wasAutomatic = false,
            reachedAutoDuringGesture = false
        )
        assertFalse(minStep.isAutomatic)
        assertEquals(BrightnessControlHelper.MIN_MANUAL_BRIGHTNESS, minStep.appliedValue, 0.0001f)
        assertTrue(BrightnessControlHelper.toSystemBrightnessInt(minStep.appliedValue) >= 1)

        val autoStep = BrightnessControlHelper.computeNextBrightness(
            baseBrightness = 0.01f,
            deltaFraction = 0.05f,
            systemBrightness = 0.4f,
            wasAutomatic = false,
            reachedAutoDuringGesture = false
        )
        assertTrue(autoStep.isAutomatic)
        assertEquals(-1f, autoStep.appliedValue, 0.0001f)
    }

    @Test
    fun reachesFullBrightnessInLessThanHalfScreenSwipe() {
        val step = BrightnessControlHelper.computeNextBrightness(
            baseBrightness = 0.0f,
            deltaFraction = -0.42f,
            systemBrightness = 0.5f,
            wasAutomatic = false,
            reachedAutoDuringGesture = false
        )
        assertFalse(step.isAutomatic)
        assertEquals(1.0f, step.appliedValue, 0.0001f)
        assertEquals(1.0f, step.hudFraction, 0.0001f)
    }
}
