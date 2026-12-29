package com.techflyers.compose.file.explorer.screen.main.misc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureSensitivityTest {

    @Test
    fun defaultPercentMatchesBaseThresholds() {
        assertEquals(1.0f, GestureSensitivity.thresholdScale(100), 0.001f)
        assertEquals(160f, GestureSensitivity.scaledDistance(160f, 100), 0.001f)
        assertEquals(760f, GestureSensitivity.scaledVelocity(760f, 100), 0.001f)
        assertEquals(0.65f, GestureSensitivity.pagerSnapThreshold(100), 0.001f)
        assertEquals(0.25f, GestureSensitivity.pagerMinVelocityOffset(100), 0.001f)
    }

    @Test
    fun lowerSensitivityIncreasesThresholdsAndClampsPager() {
        assertEquals(2.0f, GestureSensitivity.thresholdScale(50), 0.001f)
        assertEquals(320f, GestureSensitivity.scaledDistance(160f, 50), 0.001f)
        assertEquals(0.90f, GestureSensitivity.pagerSnapThreshold(50), 0.001f)
        assertEquals(0.50f, GestureSensitivity.pagerMinVelocityOffset(50), 0.001f)
        assertEquals(0.60f, GestureSensitivity.pagerMinVelocityOffset(25), 0.001f)
    }

    @Test
    fun higherSensitivityDecreasesThresholdsAndClampsOutOfRangePercent() {
        assertEquals(0.5f, GestureSensitivity.thresholdScale(200), 0.001f)
        assertEquals(80f, GestureSensitivity.scaledDistance(160f, 200), 0.001f)
        assertEquals(0.325f, GestureSensitivity.pagerSnapThreshold(200), 0.01f)
        assertEquals(25, GestureSensitivity.normalizePercent(0))
        assertEquals(200, GestureSensitivity.normalizePercent(999))
        assertEquals(75, GestureSensitivity.roundPercent(73f))
        assertTrue(GestureSensitivity.scaledDistance(160f, 50) > GestureSensitivity.scaledDistance(160f, 100))
    }

    @Test
    fun drawerEdgeZoneClearsSystemGestureInsetAndClamps() {
        assertEquals(48f, GestureSensitivity.drawerEdgeZoneDp(0f), 0.001f)
        assertEquals(48f, GestureSensitivity.drawerEdgeZoneDp(-10f), 0.001f)
        assertEquals(48f, GestureSensitivity.drawerEdgeZoneDp(24f), 0.001f)
        assertEquals(52f, GestureSensitivity.drawerEdgeZoneDp(32f), 0.001f)
        assertEquals(72f, GestureSensitivity.drawerEdgeZoneDp(80f), 0.001f)
    }
}
