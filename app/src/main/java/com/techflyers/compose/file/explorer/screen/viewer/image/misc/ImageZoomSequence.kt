package com.techflyers.compose.file.explorer.screen.viewer.image.misc

/**
 * Shared 3-step double-tap zoom sequence for Image Viewer across all decoding backends
 * (Hardware, SW built-in, and SW ImageMagick): 1.0x -> 1.85x -> 3.0x -> reset.
 */
internal object ImageZoomSequence {
    const val STEP_1_USER_ZOOM = 1.85f
    const val STEP_2_USER_ZOOM = 3.0f
    private const val STEP_1_THRESHOLD = 1.3f
    private const val STEP_2_THRESHOLD = 2.3f

    /**
     * Returns the next target user zoom factor, or `null` when the viewer should reset to 1.0x.
     */
    fun nextUserZoom(currentUserZoom: Float): Float? = when {
        !currentUserZoom.isFinite() || currentUserZoom < STEP_1_THRESHOLD -> STEP_1_USER_ZOOM
        currentUserZoom < STEP_2_THRESHOLD -> STEP_2_USER_ZOOM
        else -> null
    }

    /**
     * Converts a desired relative `userZoom` into the absolute `zoomFactor` expected by
     * telephoto's `ZoomableState.zoomTo(zoomFactor)` (`AbsoluteZoomFactor.forFinalZoom`).
     */
    fun toTelephotoFinalZoom(
        targetUserZoom: Float,
        initialScaleX: Float,
        initialScaleY: Float
    ): Float? {
        if (!targetUserZoom.isFinite() || targetUserZoom <= 0f ||
            !initialScaleX.isFinite() || !initialScaleY.isFinite()
        ) {
            return null
        }
        val baseMax = maxOf(initialScaleX, initialScaleY)
        if (baseMax <= 0f || !baseMax.isFinite()) return null
        val result = targetUserZoom * baseMax
        return if (result.isFinite() && result > 0f) result else null
    }
}
