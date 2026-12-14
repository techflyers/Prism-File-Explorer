package com.techflyers.compose.file.explorer.screen.viewer.pdf.operations

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfCompressionHelpersTest {

    @Test
    fun `rgbRowToArgbPixels packs tight 3-byte RGB rows into opaque ARGB ints`() {
        val samples = byteArrayOf(
            0xFF.toByte(), 0x00, 0x10,
            0x00, 0x80.toByte(), 0xFE.toByte(),
            0x12, 0x34, 0x56,
            0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte()
        )
        val row0 = IntArray(2)
        val row1 = IntArray(2)

        PdfOperations.rgbRowToArgbPixels(samples = samples, rowOffset = 0, width = 2, dest = row0)
        PdfOperations.rgbRowToArgbPixels(samples = samples, rowOffset = 6, width = 2, dest = row1)

        assertArrayEquals(intArrayOf(0xFFFF0010.toInt(), 0xFF0080FE.toInt()), row0)
        assertArrayEquals(intArrayOf(0xFF123456.toInt(), 0xFFABCDEF.toInt()), row1)
    }

    @Test
    fun `rgbRowToArgbPixels respects padded row stride via row offset`() {
        val stride = 5
        val samples = byteArrayOf(
            0x10, 0x20, 0x30, 0x99.toByte(), 0x99.toByte(), // row 0 + 2 padding bytes
            0x40, 0x50, 0x60, 0x88.toByte(), 0x88.toByte()  // row 1 + 2 padding bytes
        )
        val row0 = IntArray(1)
        val row1 = IntArray(1)

        PdfOperations.rgbRowToArgbPixels(samples = samples, rowOffset = 0 * stride, width = 1, dest = row0)
        PdfOperations.rgbRowToArgbPixels(samples = samples, rowOffset = 1 * stride, width = 1, dest = row1)

        assertArrayEquals(intArrayOf(0xFF102030.toInt()), row0)
        assertArrayEquals(intArrayOf(0xFF405060.toInt()), row1)
    }

    @Test
    fun `rgbRowToArgbPixels packs a single row at non-zero offset into reusable dest`() {
        val samples = byteArrayOf(
            0x01, 0x02, 0x03, 0x04, // prefix bytes before rowOffset
            0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(),
            0x00, 0xFF.toByte(), 0x7F
        )
        val dest = IntArray(3) { -1 }

        PdfOperations.rgbRowToArgbPixels(
            samples = samples,
            rowOffset = 4,
            width = 2,
            dest = dest
        )

        assertArrayEquals(
            intArrayOf(0xFFAABBCC.toInt(), 0xFF00FF7F.toInt(), -1),
            dest
        )
    }

    @Test
    fun `parsePageRanges reads single pages, ranges and open-ended ranges as zero-based`() {
        assertEquals(listOf(0..2, 4..4, 7..9), PdfOperations.parsePageRanges(" 1-3, 5 ,8- ", 10))
    }

    @Test
    fun `parsePageRanges rejects malformed or out-of-range input`() {
        for (bad in listOf("", "0", "11", "3-2", "1-2-3", "a", "1,,x", "-3")) {
            assertNull(bad, PdfOperations.parsePageRanges(bad, 10))
        }
    }

    @Test
    fun `annotColorToArgb converts grayscale, RGB, CMYK, and empty arrays`() {
        assertNull(PdfOperations.annotColorToArgb(null))
        assertNull(PdfOperations.annotColorToArgb(floatArrayOf()))
        assertNull(PdfOperations.annotColorToArgb(floatArrayOf(0.5f, 0.5f)))
        assertEquals(0xFF808080.toInt(), PdfOperations.annotColorToArgb(floatArrayOf(0.5f)))
        assertEquals(0xFFFF0080.toInt(), PdfOperations.annotColorToArgb(floatArrayOf(1f, 0f, 0.5f)))
        assertEquals(0xFF0000FF.toInt(), PdfOperations.annotColorToArgb(floatArrayOf(1f, 1f, 0f, 0f)))
    }

    @Test
    fun `rectsOverlap detects touching and intersecting rectangles`() {
        assertTrue(PdfOperations.rectsOverlap(0f, 0f, 10f, 10f, 5f, 5f, 15f, 15f))
        assertTrue(PdfOperations.rectsOverlap(0f, 0f, 10f, 10f, 10f, 0f, 20f, 10f))
        assertFalse(PdfOperations.rectsOverlap(0f, 0f, 10f, 10f, 11f, 0f, 20f, 10f))
        assertFalse(PdfOperations.rectsOverlap(0f, 0f, 10f, 10f, 0f, 12f, 10f, 20f))
    }
}
