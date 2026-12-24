package com.techflyers.compose.file.explorer.screen.viewer.image.misc

/**
 * Pure math helpers for persisting and restoring image viewer lock zoom & pan
 * in normalized content coordinates, matching telephoto's `TransformOrigin(0, 0)`
 * transformation (`screen = local * scale + offset`).
 */
internal object ViewLockMath {

    data class NormalizedFocus(val x: Float, val y: Float)

    /**
     * Captures the content point currently visible at the viewport center as fractions in `[0f, 1f]`.
     */
    fun captureNormalizedFocus(
        offsetX: Float,
        offsetY: Float,
        scaleX: Float,
        scaleY: Float,
        contentWidth: Float,
        contentHeight: Float,
        viewerWidth: Float,
        viewerHeight: Float
    ): NormalizedFocus? {
        if (!allFinite(offsetX, offsetY, scaleX, scaleY, contentWidth, contentHeight, viewerWidth, viewerHeight)) {
            return null
        }
        if (scaleX <= 0f || scaleY <= 0f || contentWidth <= 0f || contentHeight <= 0f ||
            viewerWidth <= 0f || viewerHeight <= 0f
        ) {
            return null
        }
        val contentX = (viewerWidth / 2f - offsetX) / scaleX
        val contentY = (viewerHeight / 2f - offsetY) / scaleY
        val fx = (contentX / contentWidth).coerceIn(0f, 1f)
        val fy = (contentY / contentHeight).coerceIn(0f, 1f)
        return if (fx.isFinite() && fy.isFinite()) NormalizedFocus(fx, fy) else null
    }

    /**
     * Computes the viewport-space centroid to pass to telephoto's `zoomTo(targetZoom, centroid)`
     * when starting from an unzoomed (`userZoom == 1f`) state so that `(focusX, focusY)` lands
     * at the viewport center in a single transform step (clamped to content bounds).
     */
    fun computeZoomToCentroid(
        focusX: Float,
        focusY: Float,
        contentWidth: Float,
        contentHeight: Float,
        baseScaleX: Float,
        baseScaleY: Float,
        baseOffsetX: Float,
        baseOffsetY: Float,
        targetZoom: Float,
        viewerWidth: Float,
        viewerHeight: Float
    ): Pair<Float, Float>? {
        if (!allFinite(
                focusX, focusY, contentWidth, contentHeight,
                baseScaleX, baseScaleY, baseOffsetX, baseOffsetY,
                targetZoom, viewerWidth, viewerHeight
            )
        ) {
            return null
        }
        if (targetZoom <= 1.01f || contentWidth <= 0f || contentHeight <= 0f ||
            baseScaleX <= 0f || baseScaleY <= 0f || viewerWidth <= 0f || viewerHeight <= 0f
        ) {
            return null
        }
        val fx = focusX.coerceIn(0f, 1f)
        val fy = focusY.coerceIn(0f, 1f)
        val scaledW = contentWidth * baseScaleX * targetZoom
        val scaledH = contentHeight * baseScaleY * targetZoom
        val desiredOx = viewerWidth / 2f - fx * scaledW
        val desiredOy = viewerHeight / 2f - fy * scaledH
        val targetOx = clampAxisOffset(desiredOx, scaledW, viewerWidth)
        val targetOy = clampAxisOffset(desiredOy, scaledH, viewerHeight)
        val denom = targetZoom - 1f
        val centroidX = (baseOffsetX * targetZoom - targetOx) / denom
        val centroidY = (baseOffsetY * targetZoom - targetOy) / denom
        return if (centroidX.isFinite() && centroidY.isFinite()) centroidX to centroidY else null
    }

    /**
     * Computes the viewport-pixel pan delta to pass to telephoto's `panBy(offset)` so that
     * `(focusX, focusY)` moves to the viewport center from the current transform state.
     */
    fun computeRestorePanDelta(
        focusX: Float,
        focusY: Float,
        contentWidth: Float,
        contentHeight: Float,
        scaleX: Float,
        scaleY: Float,
        offsetX: Float,
        offsetY: Float,
        viewerWidth: Float,
        viewerHeight: Float
    ): Pair<Float, Float>? {
        if (!allFinite(
                focusX, focusY, contentWidth, contentHeight,
                scaleX, scaleY, offsetX, offsetY, viewerWidth, viewerHeight
            )
        ) {
            return null
        }
        if (contentWidth <= 0f || contentHeight <= 0f || scaleX <= 0f || scaleY <= 0f ||
            viewerWidth <= 0f || viewerHeight <= 0f
        ) {
            return null
        }
        val fx = focusX.coerceIn(0f, 1f)
        val fy = focusY.coerceIn(0f, 1f)
        val scaledW = contentWidth * scaleX
        val scaledH = contentHeight * scaleY
        val desiredOx = viewerWidth / 2f - fx * scaledW
        val desiredOy = viewerHeight / 2f - fy * scaledH
        val targetOx = clampAxisOffset(desiredOx, scaledW, viewerWidth)
        val targetOy = clampAxisOffset(desiredOy, scaledH, viewerHeight)
        val dx = targetOx - offsetX
        val dy = targetOy - offsetY
        return if (dx.isFinite() && dy.isFinite()) dx to dy else null
    }

    private fun clampAxisOffset(desired: Float, scaledSize: Float, viewportSize: Float): Float {
        return if (scaledSize <= viewportSize) {
            (viewportSize - scaledSize) / 2f
        } else {
            desired.coerceIn(viewportSize - scaledSize, 0f)
        }
    }

    private fun allFinite(vararg values: Float): Boolean = values.all { it.isFinite() }
}
