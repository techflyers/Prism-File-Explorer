package com.techflyers.compose.file.explorer.screen.viewer.image.magick

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class EpsPreviewExtractorTest {

    @Test
    fun detectsDosAndPostScriptMagicAndParsesDosEpsOffsets() {
        val buf = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(byteArrayOf(0xC5.toByte(), 0xD0.toByte(), 0xD3.toByte(), 0xC6.toByte()))
        buf.putInt(30)      // psOffset
        buf.putInt(512)     // psLength
        buf.putInt(0)       // wmfOffset
        buf.putInt(0)       // wmfLength
        buf.putInt(542)     // tiffOffset
        buf.putInt(1024)    // tiffLength
        buf.putShort(0xFFFF.toShort())

        val header = buf.array()
        assertTrue(EpsPreviewExtractor.isDosEpsMagic(header))
        assertFalse(EpsPreviewExtractor.isPostScriptMagic(header))

        val parsed = EpsPreviewExtractor.parseDosEpsHeader(header)
        assertNotNull(parsed)
        assertEquals(30L, parsed!!.psOffset)
        assertEquals(512L, parsed.psLength)
        assertEquals(542L, parsed.tiffOffset)
        assertEquals(1024L, parsed.tiffLength)
        assertTrue(parsed.hasValidTiffPreview(2000L))
        assertFalse(parsed.hasValidTiffPreview(1000L))

        val psHeader = "%!PS-Adobe-3.0 EPSF-3.0\n".toByteArray(Charsets.US_ASCII)
        assertTrue(EpsPreviewExtractor.isPostScriptMagic(psHeader))
        assertNull(EpsPreviewExtractor.parseDosEpsHeader(psHeader))
    }

    @Test
    fun parsesEpsiBeginPreviewHexBitmap() {
        val epsi = """
            %!PS-Adobe-3.0 EPSF-3.0
            %%BoundingBox: 0 0 8 2
            %%BeginPreview: 8 2 1 2
            % F0
            % 0F
            %%EndPreview
            %%EndComments
            showpage
        """.trimIndent()

        val preview = EpsPreviewExtractor.parseEpsiPreviewPixels(
            ByteArrayInputStream(epsi.toByteArray(Charsets.US_ASCII))
        )
        assertNotNull(preview)
        assertEquals(8, preview!!.width)
        assertEquals(2, preview.height)
        assertEquals(1, preview.depth)
        assertEquals(16, preview.argbPixels.size)

        // Row 0: 0xF0 -> 1,1,1,1, 0,0,0,0 -> first 4 black (0), next 4 white (255)
        assertEquals(0xFF000000.toInt(), preview.argbPixels[0])
        assertEquals(0xFF000000.toInt(), preview.argbPixels[3])
        assertEquals(0xFFFFFFFF.toInt(), preview.argbPixels[4])
        assertEquals(0xFFFFFFFF.toInt(), preview.argbPixels[7])

        // Row 1: 0x0F -> 0,0,0,0, 1,1,1,1 -> first 4 white, next 4 black
        assertEquals(0xFFFFFFFF.toInt(), preview.argbPixels[8])
        assertEquals(0xFF000000.toInt(), preview.argbPixels[12])
    }

    @Test
    fun returnsNullWhenPostScriptHasNoEpsiPreview() {
        val pureVectorEps = """
            %!PS-Adobe-3.0 EPSF-3.0
            %%BoundingBox: 0 0 100 100
            newpath 0 0 moveto 100 100 lineto stroke
            showpage
        """.trimIndent()

        val preview = EpsPreviewExtractor.parseEpsiPreviewPixels(
            ByteArrayInputStream(pureVectorEps.toByteArray(Charsets.US_ASCII))
        )
        assertNull(preview)
    }
}
