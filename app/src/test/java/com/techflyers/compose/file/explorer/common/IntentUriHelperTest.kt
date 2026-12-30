package com.techflyers.compose.file.explorer.common

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Test

class IntentUriHelperTest {

    @Test
    fun extractExtension_handlesDotsCaseAndNoExtension() {
        assertEquals("mp4", IntentUriHelper.extractExtension("video.MP4"))
        assertEquals("gz", IntentUriHelper.extractExtension("archive.tar.gz"))
        assertEquals("", IntentUriHelper.extractExtension("Makefile"))
        assertEquals("", IntentUriHelper.extractExtension("trailingdot."))
        assertEquals("", IntentUriHelper.extractExtension("/dir.with.dot/README"))
        assertEquals("", IntentUriHelper.extractExtension(".gitignore"))
        assertEquals("txt", IntentUriHelper.extractExtension("/dir.with.dot/.hidden.TXT"))
    }

    @Test
    fun resolveMimeTypeForFileName_usesLookupAndFallsBack() {
        val map = mapOf("pdf" to "application/pdf", "mp3" to "audio/mpeg", "blank" to "   ")
        assertEquals(
            "application/pdf",
            IntentUriHelper.resolveMimeTypeForFileName("DOC.PDF", fallback = "*/*", mimeLookup = map::get)
        )
        assertEquals(
            "audio/mpeg",
            IntentUriHelper.resolveMimeTypeForFileName("song.mp3", fallback = "audio/*", mimeLookup = map::get)
        )
        assertEquals(
            "application/octet-stream",
            IntentUriHelper.resolveMimeTypeForFileName("file.unknown", fallback = "application/octet-stream", mimeLookup = map::get)
        )
        assertEquals(
            "text/plain",
            IntentUriHelper.resolveMimeTypeForFileName("file.blank", fallback = "text/plain", mimeLookup = map::get)
        )
        assertEquals(
            "*/*",
            IntentUriHelper.resolveMimeTypeForFileName("README", fallback = "*/*", mimeLookup = map::get)
        )
    }

    @Test
    fun computeChooserGrantFlags_alwaysGrantsReadAndPreservesWriteOnly() {
        val readOnly = IntentUriHelper.computeChooserGrantFlags(0)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, readOnly)

        val readWrite = IntentUriHelper.computeChooserGrantFlags(
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
        )
        assertEquals(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            readWrite
        )
    }
}
