package com.techflyers.compose.file.explorer.coil.image

import com.techflyers.compose.file.explorer.screen.main.tab.files.coil.isImageExtensionThumbnailable
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MagickImageThumbnailGatingTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun builtInAndMagickThumbnailExtensionSetsAreDisjoint() {
        val overlap = FileMimeType.builtInThumbnailImageExtensions.intersect(
            FileMimeType.magickThumbnailImageExtensions
        )
        assertTrue("Expected disjoint extension sets, found overlap: $overlap", overlap.isEmpty())
    }

    @Test
    fun gatesImageExtensionsByEngineAvailabilitySizeAndFormatSafety() {
        // Built-in formats are always eligible for thumbnails
        for (ext in listOf("jpg", "PNG", "webp", "gif", "heic", "avif", "jxl", "svg", "jp2", "bmp")) {
            assertTrue(isImageExtensionThumbnailable(ext, 1024L, allowMagickSpecialtyThumbs = false))
            assertTrue(isImageExtensionThumbnailable(ext, 1024L, allowMagickSpecialtyThumbs = true))
        }

        // Specialty formats require Magick thumbnail gating to be enabled + valid size bounds
        for (ext in listOf("psd", "TIFF", "xcf", "tga", "dds", "hdr", "qoi", "pcx", "ppm", "ico")) {
            assertFalse("$ext must be gated off when Magick thumbs disabled", isImageExtensionThumbnailable(ext, 4096L, allowMagickSpecialtyThumbs = false))
            assertTrue("$ext should be eligible when Magick thumbs enabled", isImageExtensionThumbnailable(ext, 4096L, allowMagickSpecialtyThumbs = true))
            assertFalse("$ext empty file rejected", isImageExtensionThumbnailable(ext, 0L, allowMagickSpecialtyThumbs = true))
            assertFalse(
                "$ext oversized file rejected",
                isImageExtensionThumbnailable(ext, MagickImageDecoder.MAX_THUMBNAIL_FILE_BYTES + 1L, allowMagickSpecialtyThumbs = true)
            )
        }

        // Headerless / error-prone legacy formats must never be auto-thumbnailed in lists
        for (ext in listOf("raw", "rgb", "rgba", "cin", "tim", "tm2", "fax", "wpg", "pcd", "pict", "mng", "viff")) {
            assertFalse("$ext must never auto-thumbnail", isImageExtensionThumbnailable(ext, 4096L, allowMagickSpecialtyThumbs = false))
            assertFalse("$ext must never auto-thumbnail", isImageExtensionThumbnailable(ext, 4096L, allowMagickSpecialtyThumbs = true))
        }
    }

    @Test
    fun validatesSpecialtyHeadersAndRejectsCorruptOrSpoofedFiles() {
        // PSD
        val validPsd = File(tempFolder.root, "layer.psd").apply {
            writeBytes("8BPS".toByteArray(Charsets.US_ASCII) + byteArrayOf(0, 1) + ByteArray(24))
        }
        val fakePsd = File(tempFolder.root, "fake.psd").apply {
            writeText("not actually a photoshop file at all")
        }
        assertTrue(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(validPsd, "psd"))
        assertFalse(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(fakePsd, "psd"))

        // TIFF (little-endian and MIME-only)
        val validTiff = File(tempFolder.root, "scan.tiff").apply {
            writeBytes(byteArrayOf(0x49, 0x49, 0x2A, 0x00, 0x08, 0x00, 0x00, 0x00, 0x00, 0x00))
        }
        val truncatedTiff = File(tempFolder.root, "trunc.tif").apply {
            writeBytes(byteArrayOf(0x49, 0x49, 0x2A, 0x00))
        }
        assertTrue(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(validTiff, "tiff"))
        assertTrue(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(validTiff, "", "image/tiff"))
        assertFalse(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(truncatedTiff, "tif"))

        // QOI: valid vs oversized dimensions
        val validQoiBytes = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN).apply {
            put("qoif".toByteArray(Charsets.US_ASCII))
            putInt(640)
            putInt(480)
            put(4)
            put(0)
        }.array()
        val validQoi = File(tempFolder.root, "img.qoi").apply { writeBytes(validQoiBytes) }
        val bombQoiBytes = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN).apply {
            put("qoif".toByteArray(Charsets.US_ASCII))
            putInt(99_999)
            putInt(99_999)
            put(4)
            put(0)
        }.array()
        val bombQoi = File(tempFolder.root, "bomb.qoi").apply { writeBytes(bombQoiBytes) }
        assertTrue(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(validQoi, "qoi"))
        assertFalse(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(bombQoi, "qoi"))

        // DDS
        val validDdsBytes = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("DDS ".toByteArray(Charsets.US_ASCII))
            putInt(124) // dwSize
            putInt(0)   // dwFlags
            putInt(512) // dwHeight
            putInt(512) // dwWidth
        }.array()
        val validDds = File(tempFolder.root, "tex.dds").apply { writeBytes(validDdsBytes) }
        val bogusDds = File(tempFolder.root, "bogus.dds").apply { writeBytes(ByteArray(128)) }
        assertTrue(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(validDds, "dds"))
        assertFalse(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(bogusDds, "dds"))

        // TGA v1 header + v2 footer vs text masquerading as .tga
        val validTgaV1 = ByteArray(64).apply {
            this[2] = 2 // uncompressed true-color
            this[12] = 32 // width lo
            this[14] = 32 // height lo
            this[16] = 32 // 32 bpp
        }
        val tgaV1File = File(tempFolder.root, "sprite.tga").apply { writeBytes(validTgaV1) }
        val textAsTga = File(tempFolder.root, "notes.tga").apply { writeText("hello world this is plain text") }
        assertTrue(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(tgaV1File, "tga"))
        assertFalse(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(textAsTga, "tga"))

        // ICO
        val validIco = File(tempFolder.root, "app.ico").apply {
            writeBytes(byteArrayOf(0, 0, 1, 0, 1, 0) + ByteArray(32))
        }
        val badIco = File(tempFolder.root, "bad.ico").apply {
            writeBytes(byteArrayOf(0, 0, 1, 0, 10, 0) + ByteArray(20)) // claims 10 entries in 26 bytes
        }
        assertTrue(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(validIco, "ico"))
        assertFalse(MagickImageDecoder.hasValidSpecialtyThumbnailHeader(badIco, "ico"))

        // SVG header check
        val validSvg = File(tempFolder.root, "icon.svg").apply {
            writeText("\uFEFF  <svg xmlns=\"http://www.w3.org/2000/svg\"></svg>")
        }
        val fakeSvg = File(tempFolder.root, "bad.svg").apply {
            writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x04))
        }
        assertTrue(MagickImageDecoder.hasSvgHeader(validSvg))
        assertFalse(MagickImageDecoder.hasSvgHeader(fakeSvg))
    }
}
