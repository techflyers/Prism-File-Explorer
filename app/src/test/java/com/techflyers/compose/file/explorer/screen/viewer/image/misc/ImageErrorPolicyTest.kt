package com.techflyers.compose.file.explorer.screen.viewer.image.misc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ImageErrorPolicyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun extractsNormalizedExtensionAcrossPathsAndUris() {
        assertEquals("webp", ImageErrorPolicy.extractExtension("/storage/emulated/0/broken.WEBP"))
        assertEquals("jpg", ImageErrorPolicy.extractExtension("content://authority/path/photo.jpg?foo=1#bar"))
        assertEquals("psd", ImageErrorPolicy.extractExtension("artwork.psd"))
        assertEquals("", ImageErrorPolicy.extractExtension("/storage/emulated/0/folder.with.dots/noext"))
        assertEquals("", ImageErrorPolicy.extractExtension(null))
    }

    @Test
    fun suppressesMagickDownloadPromptOnEmptyOrStandardBuiltInImages() {
        // 0-byte files must go straight to Close dialog, even for specialty formats or explicit mode
        for (ext in listOf("jpg", "png", "webp", "psd", "tiff", "")) {
            assertFalse(
                "0-byte .$ext should never prompt for Magick download",
                ImageErrorPolicy.shouldPromptMagickDownload(
                    extension = ext,
                    isEmptyFile = true,
                    isMagickInstalled = false,
                    magickFallbackPolicy = 0,
                    explicitMagickRequested = true
                )
            )
        }

        // Standard formats should go straight to Close dialog instead of nagging for ImageMagick
        for (ext in listOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "jxl", "svg", "ico")) {
            assertFalse(
                "Broken standard .$ext must not prompt for Magick download",
                ImageErrorPolicy.shouldPromptMagickDownload(
                    extension = ext,
                    isEmptyFile = false,
                    isMagickInstalled = false,
                    magickFallbackPolicy = 0,
                    explicitMagickRequested = false
                )
            )
        }

        // Non-empty specialty or unknown formats still prompt when policy == 0 and Magick isn't installed
        for (ext in listOf("psd", "tiff", "xcf", "hdr", "tga", "eps", "")) {
            assertTrue(
                "Non-empty specialty .$ext should prompt when policy allows",
                ImageErrorPolicy.shouldPromptMagickDownload(
                    extension = ext,
                    isEmptyFile = false,
                    isMagickInstalled = false,
                    magickFallbackPolicy = 0,
                    explicitMagickRequested = false
                )
            )
        }

        // Never prompt when already installed or policy == 2 (disabled)
        assertFalse(
            ImageErrorPolicy.shouldPromptMagickDownload(
                extension = "psd",
                isEmptyFile = false,
                isMagickInstalled = true,
                magickFallbackPolicy = 0,
                explicitMagickRequested = true
            )
        )
        assertFalse(
            ImageErrorPolicy.shouldPromptMagickDownload(
                extension = "psd",
                isEmptyFile = false,
                isMagickInstalled = false,
                magickFallbackPolicy = 2,
                explicitMagickRequested = true
            )
        )
    }

    @Test
    fun detectsEmptyLocalFilesSafely() {
        val emptyFile = File(tempFolder.root, "empty.webp").apply { writeBytes(ByteArray(0)) }
        val validFile = File(tempFolder.root, "valid.webp").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val missingFile = File(tempFolder.root, "missing.webp")

        assertTrue(ImageErrorPolicy.isEmptyLocalFile(emptyFile.absolutePath))
        assertFalse(ImageErrorPolicy.isEmptyLocalFile(validFile.absolutePath))
        assertFalse(ImageErrorPolicy.isEmptyLocalFile(missingFile.absolutePath))
        assertFalse(ImageErrorPolicy.isEmptyLocalFile(tempFolder.root.absolutePath))
        assertFalse(ImageErrorPolicy.isEmptyLocalFile(null))
        assertFalse(ImageErrorPolicy.isEmptyLocalFile("   "))
    }

    @Test
    fun formatsFaultyImageErrorsReadably() {
        assertEquals(
            "This image file is empty (0 bytes).",
            ImageErrorPolicy.formatReadableError("anything", isEmptyFile = true)
        )
        assertEquals(
            "This image file could not be opened. It may be corrupted or in an unsupported format.",
            ImageErrorPolicy.formatReadableError("   ")
        )
        assertEquals(
            "This image file could not be opened. It may be corrupted or damaged.",
            ImageErrorPolicy.formatReadableError("android.graphics.ImageDecoder\$DecodeException: Failed to create image decoder with message 'unimplemented'")
        )
        assertEquals(
            "This image is too large or malformed to open safely.",
            ImageErrorPolicy.formatReadableError("java.lang.OutOfMemoryError: Failed to allocate")
        )
        assertEquals(
            "This image file could not be found.",
            ImageErrorPolicy.formatReadableError("java.io.FileNotFoundException: open failed: ENOENT")
        )
        assertEquals(
            "Permission was denied while trying to open this image.",
            ImageErrorPolicy.formatReadableError("java.lang.SecurityException: Permission Denial")
        )

        val sandboxMsg = "ImageMagick crashed while processing this damaged image file."
        assertEquals(sandboxMsg, ImageErrorPolicy.formatReadableError(sandboxMsg))

        val pluginTrustMsg = "Plugin unavailable: SecurityException: Caller UID 10312 not trusted: NeedsUserConsent"
        assertEquals(pluginTrustMsg, ImageErrorPolicy.formatReadableError(pluginTrustMsg))

        val missingCodersMsg = "ImageMagick native coder libraries are not bundled in this plugin build (run plugins/magick/build-native.sh)."
        assertEquals(missingCodersMsg, ImageErrorPolicy.formatReadableError(missingCodersMsg))
    }
}
