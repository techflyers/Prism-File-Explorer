package com.techflyers.compose.file.explorer.engine

import com.techflyers.compose.file.explorer.common.TectonicRelay
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickEngine
import com.techflyers.compose.file.explorer.screen.viewer.latex.sanitizeTexBaseName
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class Phase0SecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun singleFileTarGz(name: String, payload: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            TarArchiveOutputStream(gz).use { tar ->
                val entry = TarArchiveEntry(name).apply { size = payload.size.toLong() }
                tar.putArchiveEntry(entry)
                tar.write(payload)
                tar.closeArchiveEntry()
                tar.finish()
            }
        }
        return baos.toByteArray()
    }

    private fun symlinkTarGz(name: String, linkTarget: String): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            TarArchiveOutputStream(gz).use { tar ->
                val entry = TarArchiveEntry(name, TarConstants.LF_SYMLINK).apply {
                    linkName = linkTarget
                }
                tar.putArchiveEntry(entry)
                tar.closeArchiveEntry()
                tar.finish()
            }
        }
        return baos.toByteArray()
    }

    private class MemoryTransport(private val bytes: ByteArray) : AarAbiRangeExtractor.HttpTransport {
        override fun head(url: String) = AarAbiRangeExtractor.ProbeResult(bytes.size.toLong(), false)
        override fun openGet(url: String, rangeHeader: String?) = AarAbiRangeExtractor.GetResponse(
            statusCode = 200,
            contentLength = bytes.size.toLong(),
            contentRange = null,
            inputStream = ByteArrayInputStream(bytes),
            closeAction = {}
        )
    }

    @Test
    fun tarGzRejectsOversizedExtractedEntry() {
        val binary = ByteArray(4096) { 0x33 }
        val archive = singleFileTarGz("tectonic", binary)
        val target = TarGzBinaryExtractor.TarGzTarget(
            url = "https://example.test/tectonic.tar.gz",
            archiveSizeBytes = archive.size.toLong(),
            archiveSha256 = sha256Hex(archive),
            entryPath = "tectonic",
            outputFileName = "libtectonic.so",
            uncompressedSizeBytes = 1024L,
            expectedSha256 = sha256Hex(binary)
        )
        val staging = tempFolder.newFolder("tar_bomb_entry")
        assertThrows(IOException::class.java) {
            TarGzBinaryExtractor.extract(target, staging, transport = MemoryTransport(archive))
        }
        assertFalse(File(staging, "libtectonic.so").exists())
        assertFalse(File(staging, "libtectonic.so.part").exists())
    }

    @Test
    fun tarGzRejectsOversizedRawArchiveStream() {
        val binary = ByteArray(1024) { 0x12 }
        val archive = singleFileTarGz("tectonic", binary)
        val target = TarGzBinaryExtractor.TarGzTarget(
            url = "https://example.test/tectonic.tar.gz",
            archiveSizeBytes = (archive.size - 1).toLong(),
            archiveSha256 = sha256Hex(archive),
            entryPath = "tectonic",
            outputFileName = "libtectonic.so",
            uncompressedSizeBytes = binary.size.toLong(),
            expectedSha256 = sha256Hex(binary)
        )
        val staging = tempFolder.newFolder("tar_bomb_raw")
        assertThrows(IOException::class.java) {
            TarGzBinaryExtractor.extract(target, staging, transport = MemoryTransport(archive))
        }
        assertFalse(File(staging, "libtectonic.so").exists())
    }

    @Test
    fun tarGzIgnoresSymlinkEntryWithMatchingName() {
        val archive = symlinkTarGz("tectonic", "/system/bin/sh")
        val target = TarGzBinaryExtractor.TarGzTarget(
            url = "https://example.test/tectonic.tar.gz",
            archiveSizeBytes = archive.size.toLong(),
            archiveSha256 = sha256Hex(archive),
            entryPath = "tectonic",
            outputFileName = "libtectonic.so",
            uncompressedSizeBytes = 0L,
            expectedSha256 = sha256Hex(ByteArray(0))
        )
        val staging = tempFolder.newFolder("tar_symlink")
        assertThrows(IOException::class.java) {
            TarGzBinaryExtractor.extract(target, staging, transport = MemoryTransport(archive))
        }
        assertFalse(File(staging, "libtectonic.so").exists())
    }

    @Test
    fun tectonicRelayAllowsOnlyExactBundleAndIndexSuffixes() {
        assertEquals("", TectonicRelay.extractAllowedSuffix("/default_bundle_v33.tar"))
        assertEquals(".index.gz", TectonicRelay.extractAllowedSuffix("/default_bundle_v33.tar.index.gz"))
        assertEquals(".index", TectonicRelay.extractAllowedSuffix("/default_bundle_v33.tar.index"))

        assertNull(TectonicRelay.extractAllowedSuffix("/other_bundle.tar"))
        assertNull(TectonicRelay.extractAllowedSuffix("/default_bundle_v33.tar/../../secret"))
        assertNull(TectonicRelay.extractAllowedSuffix("/default_bundle_v33.tar?foo=bar"))
        assertNull(TectonicRelay.extractAllowedSuffix("/default_bundle_v33.tar.bak"))
        assertNull(TectonicRelay.extractAllowedSuffix(""))
    }

    @Test
    fun sanitizeTexBaseNameNeutralizesTraversalAndControlChars() {
        assertEquals("evil", sanitizeTexBaseName("../../evil.tex"))
        assertEquals("c", sanitizeTexBaseName("a/b/../c.tex"))
        assertEquals("win", sanitizeTexBaseName("C:\\temp\\win.tex"))
        assertEquals("document", sanitizeTexBaseName(".."))
        assertEquals("document", sanitizeTexBaseName("."))
        assertEquals("document", sanitizeTexBaseName("   "))
        assertEquals("document", sanitizeTexBaseName("a..b.tex"))
        assertEquals("foo_bar_baz", sanitizeTexBaseName("foo\u0000bar:baz.tex"))
        assertEquals(120, sanitizeTexBaseName("x".repeat(200) + ".tex").length)
        assertEquals("paper.final", sanitizeTexBaseName("paper.final.tex"))
    }

    @Test
    fun xmlEscapeAttrEscapesXmlSpecialCharacters() {
        assertEquals(
            "&amp;&quot;&apos;&lt;&gt;/tmp/a",
            MagickEngine.xmlEscapeAttr("&\"'<>/tmp/a")
        )
    }
}
