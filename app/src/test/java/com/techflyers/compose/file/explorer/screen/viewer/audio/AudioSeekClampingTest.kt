package com.techflyers.compose.file.explorer.screen.viewer.audio

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioSeekClampingTest {

    @Test
    fun clampsNegativeTargetToZero() {
        assertEquals(4_000L to 0L, AudioPlayerInstance.computeSeekTargetMs(4_000L, -10_000L, 60_000L))
        assertEquals(0L to 0L, AudioPlayerInstance.computeSeekTargetMs(-500L, -1_000L, 60_000L))
    }

    @Test
    fun clampsForwardTargetToKnownDuration() {
        assertEquals(55_000L to 60_000L, AudioPlayerInstance.computeSeekTargetMs(55_000L, 10_000L, 60_000L))
        assertEquals(60_000L to 60_000L, AudioPlayerInstance.computeSeekTargetMs(60_000L, 5_000L, 60_000L))
        assertEquals(0L to 0L, AudioPlayerInstance.computeSeekTargetMs(0L, 10_000L, 0L))
    }

    @Test
    fun allowsUnboundedForwardSeekWhenDurationUnknown() {
        assertEquals(12_000L to 22_000L, AudioPlayerInstance.computeSeekTargetMs(12_000L, 10_000L, C.TIME_UNSET))
        assertEquals(12_000L to 22_000L, AudioPlayerInstance.computeSeekTargetMs(12_000L, 10_000L, -1L))
    }

    @Test
    fun handlesZeroOffsetAndOverflowSafely() {
        assertEquals(15_000L to 15_000L, AudioPlayerInstance.computeSeekTargetMs(15_000L, 0L, 60_000L))
        assertEquals(Long.MAX_VALUE - 5 to Long.MAX_VALUE, AudioPlayerInstance.computeSeekTargetMs(Long.MAX_VALUE - 5, 100L, C.TIME_UNSET))
        assertEquals(5L to 0L, AudioPlayerInstance.computeSeekTargetMs(5L, Long.MIN_VALUE, 60_000L))
    }
}
