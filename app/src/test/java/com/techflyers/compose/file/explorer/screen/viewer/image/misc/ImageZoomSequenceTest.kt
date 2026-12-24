package com.techflyers.compose.file.explorer.screen.viewer.image.misc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageZoomSequenceTest {

    @Test
    fun nextUserZoom_followsThreeStepCycleIdentically() {
        assertEquals(1.85f, ImageZoomSequence.nextUserZoom(1.0f)!!, 0.0001f)
        assertEquals(1.85f, ImageZoomSequence.nextUserZoom(1.29f)!!, 0.0001f)
        assertEquals(3.0f, ImageZoomSequence.nextUserZoom(1.3f)!!, 0.0001f)
        assertEquals(3.0f, ImageZoomSequence.nextUserZoom(1.85f)!!, 0.0001f)
        assertEquals(3.0f, ImageZoomSequence.nextUserZoom(2.29f)!!, 0.0001f)
        assertNull(ImageZoomSequence.nextUserZoom(2.3f))
        assertNull(ImageZoomSequence.nextUserZoom(3.0f))
        assertNull(ImageZoomSequence.nextUserZoom(8.5f))
        assertEquals(1.85f, ImageZoomSequence.nextUserZoom(Float.NaN)!!, 0.0001f)
    }

    @Test
    fun toTelephotoFinalZoom_yieldsSameUserZoomAcrossAllBackends() {
        val backends = listOf(
            0.27f to 0.27f, // Large HW subsampled 4000px photo
            0.50f to 0.50f, // ImageMagick decoded 2160px bitmap
            1.00f to 1.00f, // Screen-fitted bitmap
            1.80f to 1.80f  // Small icon/image upscaled to fit
        )
        for ((baseX, baseY) in backends) {
            val finalStep1 = ImageZoomSequence.toTelephotoFinalZoom(1.85f, baseX, baseY)!!
            assertEquals(1.85f, finalStep1 / maxOf(baseX, baseY), 0.0001f)
            val finalStep2 = ImageZoomSequence.toTelephotoFinalZoom(3.0f, baseX, baseY)!!
            assertEquals(3.0f, finalStep2 / maxOf(baseX, baseY), 0.0001f)
        }
    }

    @Test
    fun toTelephotoFinalZoom_returnsNullForInvalidScales() {
        assertNull(ImageZoomSequence.toTelephotoFinalZoom(1.85f, 0f, 0f))
        assertNull(ImageZoomSequence.toTelephotoFinalZoom(1.85f, -1f, -1f))
        assertNull(ImageZoomSequence.toTelephotoFinalZoom(Float.NaN, 1f, 1f))
        assertNull(ImageZoomSequence.toTelephotoFinalZoom(1.85f, Float.POSITIVE_INFINITY, 1f))
    }
}
