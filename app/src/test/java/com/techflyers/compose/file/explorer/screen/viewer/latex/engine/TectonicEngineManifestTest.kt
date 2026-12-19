package com.techflyers.compose.file.explorer.screen.viewer.latex.engine

import com.techflyers.compose.file.explorer.engine.AarAbiRangeExtractor
import com.techflyers.compose.file.explorer.engine.TarGzBinaryExtractor
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class TectonicEngineManifestTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val hexSha256Regex = Regex("^[0-9a-f]{64}$")

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun buildSampleTarGz(entries: List<Pair<String, ByteArray>>): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            TarArchiveOutputStream(gz).use { tar ->
                for ((name, payload) in entries) {
                    val entry = TarArchiveEntry(name).apply {
                        size = payload.size.toLong()
                    }
                    tar.putArchiveEntry(entry)
                    tar.write(payload)
                    tar.closeArchiveEntry()
                }
                tar.finish()
            }
        }
        return baos.toByteArray()
    }

    private class FakeTarTransport(private val bytes: ByteArray) : AarAbiRangeExtractor.HttpTransport {
        var getCalls = 0

        override fun head(url: String): AarAbiRangeExtractor.ProbeResult =
            AarAbiRangeExtractor.ProbeResult(contentLength = bytes.size.toLong(), acceptsRanges = false)

        override fun openGet(url: String, rangeHeader: String?): AarAbiRangeExtractor.GetResponse {
            getCalls++
            return AarAbiRangeExtractor.GetResponse(
                statusCode = 200,
                contentLength = bytes.size.toLong(),
                contentRange = null,
                inputStream = ByteArrayInputStream(bytes),
                closeAction = {}
            )
        }
    }

    @Test
    fun supportedAbisExposeVerifiedTarGzTargets() {
        val abis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        for (abi in abis) {
            val tarTarget = TectonicEngineManifest.tarTargetForAbi(abi)
            assertNotNull("Expected tar target for $abi", tarTarget)
            tarTarget!!
            assertTrue(
                "Unexpected download URL for $abi: ${tarTarget.url}",
                tarTarget.url.startsWith(
                    "https://github.com/tectonic-typesetting/tectonic/releases/download/tectonic%40${TectonicEngineManifest.VERSION}/"
                )
            )
            assertTrue(tarTarget.url.endsWith(".tar.gz"))
            assertEquals("tectonic", tarTarget.entryPath)
            assertEquals(TectonicEngineManifest.BINARY_FILE_NAME, tarTarget.outputFileName)
            assertTrue(tarTarget.archiveSizeBytes > 0L)
            assertTrue(tarTarget.uncompressedSizeBytes > tarTarget.archiveSizeBytes)
            assertTrue(hexSha256Regex.matches(tarTarget.archiveSha256))
            assertTrue(hexSha256Regex.matches(tarTarget.expectedSha256))

            val archiveTargets = TectonicEngineManifest.targetsForAbi(abi)
            assertEquals(1, archiveTargets.size)
            assertEquals(tarTarget.archiveSizeBytes, archiveTargets[0].compressedSizeBytes)
            assertEquals(tarTarget.expectedSha256, archiveTargets[0].expectedSha256)
        }
    }

    @Test
    fun unsupportedAbisReturnEmptyOrNull() {
        assertNull(TectonicEngineManifest.tarTargetForAbi("x86"))
        assertTrue(TectonicEngineManifest.targetsForAbi("x86").isEmpty())
        assertTrue(TectonicEngineManifest.targetsForAbi("mips").isEmpty())
        assertTrue(TectonicEngineManifest.targetsForAbi("").isEmpty())
    }

    @Test
    fun extractsBinaryFromTarGzVerifiesBothHashesAndSkipsCached() {
        val binary = "FAKE_ELF_TECTONIC_".repeat(400).toByteArray()
        val archive = buildSampleTarGz(
            listOf(
                "./README.txt" to "ignore me".toByteArray(),
                "./tectonic" to binary,
                "./trailing.bin" to ByteArray(4096) { 0x55 }
            )
        )
        val target = TarGzBinaryExtractor.TarGzTarget(
            url = "https://example.test/tectonic.tar.gz",
            archiveSizeBytes = archive.size.toLong(),
            archiveSha256 = sha256Hex(archive),
            entryPath = "tectonic",
            outputFileName = "libtectonic.so",
            uncompressedSizeBytes = binary.size.toLong(),
            expectedSha256 = sha256Hex(binary)
        )

        val staging = tempFolder.newFolder("staging_ok")
        val transport = FakeTarTransport(archive)
        TarGzBinaryExtractor.extract(target, staging, transport = transport)

        val outFile = File(staging, "libtectonic.so")
        assertTrue(outFile.isFile)
        assertArrayEquals(binary, outFile.readBytes())
        assertEquals(1, transport.getCalls)

        // Second call should verify cached binary and skip network download.
        TarGzBinaryExtractor.extract(target, staging, transport = transport)
        assertEquals(1, transport.getCalls)
    }

    @Test
    fun rejectsTamperedArchiveSha256AndCleansPartFile() {
        val binary = ByteArray(256) { 0x2A }
        val archive = buildSampleTarGz(listOf("tectonic" to binary))
        val target = TarGzBinaryExtractor.TarGzTarget(
            url = "https://example.test/tectonic.tar.gz",
            archiveSizeBytes = archive.size.toLong(),
            archiveSha256 = "0".repeat(64),
            entryPath = "tectonic",
            outputFileName = "libtectonic.so",
            uncompressedSizeBytes = binary.size.toLong(),
            expectedSha256 = sha256Hex(binary)
        )

        val staging = tempFolder.newFolder("staging_bad_archive")
        assertThrows(IOException::class.java) {
            TarGzBinaryExtractor.extract(target, staging, transport = FakeTarTransport(archive))
        }
        assertFalse(File(staging, "libtectonic.so").exists())
        assertFalse(File(staging, "libtectonic.so.part").exists())
    }

    @Test
    fun rejectsTamperedBinarySha256AndMissingEntry() {
        val binary = ByteArray(128) { 0x7F }
        val archive = buildSampleTarGz(listOf("tectonic" to binary))

        val badBinTarget = TarGzBinaryExtractor.TarGzTarget(
            url = "https://example.test/tectonic.tar.gz",
            archiveSizeBytes = archive.size.toLong(),
            archiveSha256 = sha256Hex(archive),
            entryPath = "tectonic",
            outputFileName = "libtectonic.so",
            uncompressedSizeBytes = binary.size.toLong(),
            expectedSha256 = "f".repeat(64)
        )
        val staging1 = tempFolder.newFolder("staging_bad_bin")
        assertThrows(IOException::class.java) {
            TarGzBinaryExtractor.extract(badBinTarget, staging1, transport = FakeTarTransport(archive))
        }
        assertFalse(File(staging1, "libtectonic.so").exists())
        assertFalse(File(staging1, "libtectonic.so.part").exists())

        val missingTarget = badBinTarget.copy(entryPath = "missing_bin", expectedSha256 = sha256Hex(binary))
        val staging2 = tempFolder.newFolder("staging_missing")
        assertThrows(IOException::class.java) {
            TarGzBinaryExtractor.extract(missingTarget, staging2, transport = FakeTarTransport(archive))
        }
        assertFalse(File(staging2, "libtectonic.so").exists())
        assertFalse(File(staging2, "libtectonic.so.part").exists())
    }
}
