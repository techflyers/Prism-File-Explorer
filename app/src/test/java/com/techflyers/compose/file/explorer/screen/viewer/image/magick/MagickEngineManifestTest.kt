package com.techflyers.compose.file.explorer.screen.viewer.image.magick

import com.techflyers.compose.file.explorer.coil.image.Jp2CoilDecoder
import com.techflyers.compose.file.explorer.common.MimeTypeDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MagickEngineManifestTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val hexSha256Regex = Regex("^[0-9a-f]{64}$")

    @Test
    fun supportedAbisExposeVerifiedArchiveTargets() {
        val abis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        for (abi in abis) {
            val targets = MagickEngineManifest.targetsForAbi(abi)
            assertEquals("Expected 4 targets for $abi", 4, targets.size)
            assertEquals(MagickEngineManifest.requiredFiles, targets.map { it.outputFileName })
            for (target in targets) {
                assertTrue(
                    "Unexpected download URL for $abi: ${target.aarUrl}",
                    target.aarUrl.startsWith(
                        "https://github.com/MolotovCherry/Android-ImageMagick7/releases/download/${MagickEngineManifest.VERSION}/"
                    )
                )
                assertTrue(
                    "Expected shared/ ZIP entry prefix for ${target.entryPath}",
                    target.entryPath.startsWith("shared/")
                )
                assertTrue(target.archiveSizeBytes > target.compressedSizeBytes)
                assertTrue(target.compressedSizeBytes > 0L)
                assertTrue(target.uncompressedSizeBytes >= target.compressedSizeBytes)
                assertTrue(
                    "Expected 64-char lowercase SHA-256 for ${target.outputFileName}",
                    hexSha256Regex.matches(target.expectedSha256)
                )
            }
        }
    }

    @Test
    fun unsupportedAbisReturnEmptyTargetList() {
        assertTrue(MagickEngineManifest.targetsForAbi("x86").isEmpty())
        assertTrue(MagickEngineManifest.targetsForAbi("mips").isEmpty())
        assertTrue(MagickEngineManifest.targetsForAbi("").isEmpty())
    }

    @Test
    fun classifiesSpecialtyAndWritableImageExtensions() {
        assertTrue(MagickEngine.isSpecialtyImageExtension("PSD"))
        assertTrue(MagickEngine.isSpecialtyImageExtension("tiff"))
        assertTrue(MagickEngine.isSpecialtyImageExtension("xcf"))
        assertTrue(MagickEngine.isSpecialtyImageExtension("hdr"))
        assertTrue(MagickEngine.isSpecialtyImageExtension("jp2"))
        assertTrue(MagickEngine.isSpecialtyImageExtension("qoi"))
        assertTrue(MagickEngine.isSpecialtyImageExtension("eps"))
        assertTrue(MagickEngine.isSpecialtyImageExtension("epsi"))
        assertTrue(MagickEngine.isSpecialtyImageExtension("ept"))
        assertFalse(MagickEngine.isSpecialtyImageExtension("jpg"))
        assertFalse(MagickEngine.isSpecialtyImageExtension("png"))
        assertFalse(MagickEngine.isSpecialtyImageExtension("jxl"))

        assertFalse(MagickEngine.requiresMagickForSaving("png"))
        assertFalse(MagickEngine.requiresMagickForSaving("JPG"))
        assertFalse(MagickEngine.requiresMagickForSaving("webp"))
        assertTrue(MagickEngine.requiresMagickForSaving("tiff"))
        assertTrue(MagickEngine.requiresMagickForSaving("bmp"))
        assertTrue(MagickEngine.requiresMagickForSaving("tga"))
        assertTrue(MagickEngine.requiresMagickForSaving("psd"))
        assertTrue(MagickEngine.requiresMagickForSaving("qoi"))
        assertFalse(MagickEngine.requiresMagickForSaving(""))
        assertFalse(MagickEngine.requiresMagickForSaving("unknownfmt"))
    }

    @Test
    fun parsesPingResponseSafely() {
        val valid = MagickEngine.parsePingResponse("ok|1920|1080|4|16|TIFF|sRGB")
        assertNotNull(valid)
        assertEquals(1920, valid!!.width)
        assertEquals(1080, valid.height)
        assertEquals(4, valid.frameCount)
        assertEquals(16, valid.depth)
        assertEquals("TIFF", valid.format)
        assertEquals("sRGB", valid.colorspace)

        val clamped = MagickEngine.parsePingResponse("ok|800|600|0|0|PSD|CMYK")
        assertNotNull(clamped)
        assertEquals(1, clamped!!.frameCount)
        assertEquals(1, clamped.depth)

        assertNull(MagickEngine.parsePingResponse("err|Read failed"))
        assertNull(MagickEngine.parsePingResponse("ok|0|100|1|8|PNG|sRGB"))
        assertNull(MagickEngine.parsePingResponse("ok|100|200"))
        assertNull(MagickEngine.parsePingResponse(""))
    }

    @Test
    fun detectsJpeg2000BoxAndCodestreamRegardlessOfExtension() {
        val jp2Header = byteArrayOf(
            0x00, 0x00, 0x00, 0x0C,
            0x6A, 0x50, 0x20, 0x20,
            0x0D, 0x0A, 0x87.toByte(), 0x0A
        )
        val j2kHeader = byteArrayOf(
            0xFF.toByte(), 0x4F, 0xFF.toByte(), 0x51,
            0x00, 0x2F, 0x00, 0x00,
            0x00, 0x00, 0x01, 0x00
        )

        assertTrue(Jp2CoilDecoder.isJpeg2000Magic(jp2Header))
        assertTrue(Jp2CoilDecoder.isJpeg2000Magic(j2kHeader))
        assertFalse(Jp2CoilDecoder.isJpeg2000Magic(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 0, 0, 0, 0, 0, 0, 0)))

        val extensionlessJp2 = File(tempFolder.root, "sample_noext").apply { writeBytes(jp2Header + ByteArray(32)) }
        val weirdExtJ2k = File(tempFolder.root, "sample.jx").apply { writeBytes(j2kHeader + ByteArray(32)) }

        assertTrue(Jp2CoilDecoder.hasJpeg2000Signature(extensionlessJp2))
        assertTrue(Jp2CoilDecoder.hasJpeg2000Signature(weirdExtJ2k))
        assertEquals("image/jp2", MimeTypeDetector.detect(extensionlessJp2)?.mimeType)
        assertEquals("image/jp2", MimeTypeDetector.detect(weirdExtJ2k)?.mimeType)
    }

    @Test
    fun detectsExoticAndExtensionlessImageMagicSignatures() {
        val ppmFile = File(tempFolder.root, "ppm_noext").apply {
            writeBytes("P6\n2 2\n255\n".toByteArray(Charsets.US_ASCII) + ByteArray(12))
        }
        val dpxFile = File(tempFolder.root, "frame.unknown").apply {
            writeBytes("SDPX".toByteArray(Charsets.US_ASCII) + ByteArray(32))
        }
        val svgFile = File(tempFolder.root, "vector_noext").apply {
            writeText("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\"/>")
        }
        val unknownBin = File(tempFolder.root, "opaque_blob").apply {
            writeBytes(byteArrayOf(0x00, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x00, 0x12, 0x34, 0x56))
        }

        assertEquals("image/x-portable-anymap", MimeTypeDetector.detect(ppmFile)?.mimeType)
        assertEquals("image/x-dpx", MimeTypeDetector.detect(dpxFile)?.mimeType)
        assertEquals("image/svg+xml", MimeTypeDetector.detect(svgFile)?.mimeType)
        assertEquals("application/octet-stream", MimeTypeDetector.detect(unknownBin)?.mimeType)
    }
}
