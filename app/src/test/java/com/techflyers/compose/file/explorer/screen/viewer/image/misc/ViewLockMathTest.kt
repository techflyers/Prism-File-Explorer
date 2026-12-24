package com.techflyers.compose.file.explorer.screen.viewer.image.misc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ViewLockMathTest {

    private fun applyTelephotoZoomTo(
        baseOffsetX: Float,
        baseOffsetY: Float,
        targetZoom: Float,
        centroidX: Float,
        centroidY: Float
    ): Pair<Float, Float> {
        // Matches RealZoomableState.retainCentroidPositionAfterZoom + calculateFrom:
        // offset = baseOffset * targetZoom - centroid * (targetZoom - 1)
        val ox = baseOffsetX * targetZoom - centroidX * (targetZoom - 1f)
        val oy = baseOffsetY * targetZoom - centroidY * (targetZoom - 1f)
        return ox to oy
    }

    @Test
    fun centeredZoomRoundTripsWithoutCornerDrift() {
        val viewerW = 1000f
        val viewerH = 2000f
        val contentW = 1000f
        val contentH = 1000f
        val baseScale = 1f
        val baseOx = 0f
        val baseOy = 500f
        val zoom = 3f

        // Centered 3x zoom yields offset = (-1000, -500).
        var (ox, oy) = applyTelephotoZoomTo(baseOx, baseOy, zoom, viewerW / 2f, viewerH / 2f)
        assertEquals(-1000f, ox, 0.01f)
        assertEquals(-500f, oy, 0.01f)

        // Repeat across 5 simulated swipes; focus and offset must remain exactly centered.
        repeat(5) {
            val focus = ViewLockMath.captureNormalizedFocus(
                offsetX = ox,
                offsetY = oy,
                scaleX = baseScale * zoom,
                scaleY = baseScale * zoom,
                contentWidth = contentW,
                contentHeight = contentH,
                viewerWidth = viewerW,
                viewerHeight = viewerH
            )
            assertNotNull(focus)
            assertEquals(0.5f, focus!!.x, 0.0001f)
            assertEquals(0.5f, focus.y, 0.0001f)

            val centroid = ViewLockMath.computeZoomToCentroid(
                focusX = focus.x,
                focusY = focus.y,
                contentWidth = contentW,
                contentHeight = contentH,
                baseScaleX = baseScale,
                baseScaleY = baseScale,
                baseOffsetX = baseOx,
                baseOffsetY = baseOy,
                targetZoom = zoom,
                viewerWidth = viewerW,
                viewerHeight = viewerH
            )
            assertNotNull(centroid)
            assertEquals(500f, centroid!!.first, 0.01f)
            assertEquals(1000f, centroid.second, 0.01f)

            val applied = applyTelephotoZoomTo(baseOx, baseOy, zoom, centroid.first, centroid.second)
            ox = applied.first
            oy = applied.second
            assertEquals(-1000f, ox, 0.01f)
            assertEquals(-500f, oy, 0.01f)
        }
    }

    @Test
    fun topLeftCornerZoomRoundTripsAndClampsToContentBounds() {
        val viewerW = 1080f
        val viewerH = 2400f
        val contentW = 1080f
        val contentH = 1620f
        val baseScale = 1f
        val baseOx = 0f
        val baseOy = 390f
        val zoom = 2f

        // Top-left corner anchored at viewport (0, 0): offset = (0, 0)
        val focus = ViewLockMath.captureNormalizedFocus(
            offsetX = 0f,
            offsetY = 0f,
            scaleX = baseScale * zoom,
            scaleY = baseScale * zoom,
            contentWidth = contentW,
            contentHeight = contentH,
            viewerWidth = viewerW,
            viewerHeight = viewerH
        )
        assertNotNull(focus)
        assertEquals(0.25f, focus!!.x, 0.0001f)
        assertEquals(1200f / (1620f * 2f), focus.y, 0.0001f)

        val centroid = ViewLockMath.computeZoomToCentroid(
            focusX = focus.x,
            focusY = focus.y,
            contentWidth = contentW,
            contentHeight = contentH,
            baseScaleX = baseScale,
            baseScaleY = baseScale,
            baseOffsetX = baseOx,
            baseOffsetY = baseOy,
            targetZoom = zoom,
            viewerWidth = viewerW,
            viewerHeight = viewerH
        )
        assertNotNull(centroid)
        val (ox, oy) = applyTelephotoZoomTo(baseOx, baseOy, zoom, centroid!!.first, centroid.second)
        assertEquals(0f, ox, 0.01f)
        assertEquals(0f, oy, 0.01f)
    }

    @Test
    fun extremeCornerAtNearUnitZoomClampsWithoutExplodingCentroid() {
        val centroid = ViewLockMath.computeZoomToCentroid(
            focusX = 0f,
            focusY = 0f,
            contentWidth = 1000f,
            contentHeight = 1000f,
            baseScaleX = 1f,
            baseScaleY = 1f,
            baseOffsetX = 0f,
            baseOffsetY = 500f,
            targetZoom = 1.03f,
            viewerWidth = 1000f,
            viewerHeight = 2000f
        )
        assertNotNull(centroid)
        assertEquals(0f, centroid!!.first, 0.01f)
        assertEquals(1000f, centroid.second, 0.01f)
    }

    @Test
    fun portraitCenterFocusStaysCenteredAfterLandscapeRotation() {
        val portraitFocus = ViewLockMath.captureNormalizedFocus(
            offsetX = -1080f,
            offsetY = -1200f,
            scaleX = 3f,
            scaleY = 3f,
            contentWidth = 1080f,
            contentHeight = 1600f,
            viewerWidth = 1080f,
            viewerHeight = 2400f
        )
        assertNotNull(portraitFocus)
        assertEquals(0.5f, portraitFocus!!.x, 0.0001f)
        assertEquals(0.5f, portraitFocus.y, 0.0001f)

        // Landscape viewport: 2400x1080; Fit scale for 1080x1600 = 1080/1600 = 0.675
        val landBaseScale = 1080f / 1600f
        val landBaseOx = (2400f - 1080f * landBaseScale) / 2f
        val landBaseOy = 0f
        val centroid = ViewLockMath.computeZoomToCentroid(
            focusX = portraitFocus.x,
            focusY = portraitFocus.y,
            contentWidth = 1080f,
            contentHeight = 1600f,
            baseScaleX = landBaseScale,
            baseScaleY = landBaseScale,
            baseOffsetX = landBaseOx,
            baseOffsetY = landBaseOy,
            targetZoom = 3f,
            viewerWidth = 2400f,
            viewerHeight = 1080f
        )
        assertNotNull(centroid)
        assertEquals(1200f, centroid!!.first, 0.01f)
        assertEquals(540f, centroid.second, 0.01f)
    }

    @Test
    fun computeRestorePanDeltaMatchesOffsetShiftAndClamps() {
        // Currently centered at 3x on 1000x1000 in 1000x2000 (offset = -1000, -500)
        // Want top-left (0, 0) -> target offset clamped to (0, 0)
        val delta = ViewLockMath.computeRestorePanDelta(
            focusX = 0f,
            focusY = 0f,
            contentWidth = 1000f,
            contentHeight = 1000f,
            scaleX = 3f,
            scaleY = 3f,
            offsetX = -1000f,
            offsetY = -500f,
            viewerWidth = 1000f,
            viewerHeight = 2000f
        )
        assertNotNull(delta)
        assertEquals(1000f, delta!!.first, 0.01f)
        assertEquals(500f, delta.second, 0.01f)
    }

    @Test
    fun differentAspectRatioAndShorterAxisRemainsCentered() {
        // Wide 4000x500 image in 1000x2000 viewport at 3x: scaledW=3000, scaledH=375
        val delta = ViewLockMath.computeRestorePanDelta(
            focusX = 0.25f,
            focusY = 0.0f,
            contentWidth = 4000f,
            contentHeight = 500f,
            scaleX = 0.75f,
            scaleY = 0.75f,
            offsetX = -1000f,
            offsetY = 812.5f,
            viewerWidth = 1000f,
            viewerHeight = 2000f
        )
        assertNotNull(delta)
        // desiredOx = 500 - 0.25 * 3000 = -250 -> dx = -250 - (-1000) = +750
        assertEquals(750f, delta!!.first, 0.01f)
        // scaledH = 375 <= 2000 -> centered at (2000 - 375) / 2 = 812.5 -> dy = 0
        assertEquals(0f, delta.second, 0.01f)
    }

    @Test
    fun invalidOrNonFiniteInputsReturnNull() {
        assertNull(ViewLockMath.captureNormalizedFocus(Float.NaN, 0f, 1f, 1f, 100f, 100f, 100f, 100f))
        assertNull(ViewLockMath.captureNormalizedFocus(0f, 0f, 0f, 1f, 100f, 100f, 100f, 100f))
        assertNull(ViewLockMath.captureNormalizedFocus(0f, 0f, 1f, 1f, 0f, 100f, 100f, 100f))
        assertNull(ViewLockMath.computeZoomToCentroid(0.5f, 0.5f, 100f, 100f, 1f, 1f, 0f, 0f, 1.0f, 100f, 100f))
        assertNull(ViewLockMath.computeZoomToCentroid(0.5f, 0.5f, 100f, 100f, 1f, 1f, 0f, 0f, Float.POSITIVE_INFINITY, 100f, 100f))
        assertNull(ViewLockMath.computeRestorePanDelta(0.5f, 0.5f, 100f, 100f, 1f, 0f, 0f, 0f, 100f, 100f))
    }
}
