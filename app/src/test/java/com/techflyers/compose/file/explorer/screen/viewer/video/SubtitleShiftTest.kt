package com.techflyers.compose.file.explorer.screen.viewer.video

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleShiftTest {

    @Test
    fun `srt cue times move and other lines stay`() {
        val srt = "1\r\n00:00:01,000 --> 00:59:59,500\r\nAt 00:00:01,000 sharp\r\n"
        assertEquals(
            "1\r\n00:00:02,500 --> 01:00:01,000\r\nAt 00:00:01,000 sharp\r\n",
            SubtitleShift.shift(srt, "srt", 1500)
        )
    }

    @Test
    fun `negative shift clamps at zero and vtt short form is kept`() {
        val vtt = "WEBVTT\n\n00:00.500 --> 00:03.000\nHi\n"
        assertEquals("WEBVTT\n\n00:00.000 --> 00:02.000\nHi\n", SubtitleShift.shift(vtt, "vtt", -1000))
    }

    @Test
    fun `ass dialogue start and end move, text commas untouched`() {
        val ass = "[Events]\nDialogue: 0,0:00:01.20,0:00:03.00,Default,,0,0,0,,Hello, 0:00:01.20\n"
        assertEquals(
            "[Events]\nDialogue: 0,0:00:01.70,0:00:03.50,Default,,0,0,0,,Hello, 0:00:01.20\n",
            SubtitleShift.shift(ass, "ass", 500)
        )
    }
}
