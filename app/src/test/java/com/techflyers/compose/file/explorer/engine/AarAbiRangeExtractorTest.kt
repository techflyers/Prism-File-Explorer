package com.techflyers.compose.file.explorer.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AarAbiRangeExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildSampleAar(
        deflatedPayload: ByteArray,
        storedPayload: ByteArray
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            // Dummy classes.jar first
            zos.putNextEntry(ZipEntry("classes.jar"))
            zos.write(ByteArray(1024) { 0x5A })
            zos.closeEntry()

            // Deflated target entry
            zos.putNextEntry(ZipEntry("jni/arm64-v8a/libalpha.so"))
            zos.write(deflatedPayload)
            zos.closeEntry()

            // Unused ABI entry
            zos.putNextEntry(ZipEntry("jni/x86/libalpha.so"))
            zos.write(ByteArray(4096) { 0x11 })
            zos.closeEntry()

            // Stored (uncompressed) entry
            val crc = java.util.zip.CRC32().apply { update(storedPayload) }.value
            val storedEntry = ZipEntry("jni/arm64-v8a/libbeta.so").apply {
                method = ZipEntry.STORED
                size = storedPayload.size.toLong()
                compressedSize = storedPayload.size.toLong()
                this.crc = crc
            }
            zos.putNextEntry(storedEntry)
            zos.write(storedPayload)
            zos.closeEntry()
        }
        return baos.toByteArray()
    }

    private fun zipEntryCompressedSize(aar: ByteArray, entryPath: String): Long {
        val tmp = tempFolder.newFile("probe_${System.nanoTime()}.aar")
        tmp.writeBytes(aar)
        return java.util.zip.ZipFile(tmp).use { zf ->
            zf.getEntry(entryPath)?.compressedSize ?: error("Missing $entryPath in test AAR")
        }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class FakeRangeTransport(
        private val bytes: ByteArray,
        private val supportRange: Boolean,
        private val badContentRange: Boolean = false
    ) : AarAbiRangeExtractor.HttpTransport {
        var totalTransferredBytes = 0L
        var fullFallbackCalls = 0

        override fun head(url: String): AarAbiRangeExtractor.ProbeResult {
            return AarAbiRangeExtractor.ProbeResult(
                contentLength = bytes.size.toLong(),
                acceptsRanges = supportRange
            )
        }

        override fun openGet(url: String, rangeHeader: String?): AarAbiRangeExtractor.GetResponse {
            if (!supportRange || rangeHeader == null || !rangeHeader.startsWith("bytes=")) {
                fullFallbackCalls++
                totalTransferredBytes += bytes.size
                return AarAbiRangeExtractor.GetResponse(
                    statusCode = 200,
                    contentLength = bytes.size.toLong(),
                    contentRange = null,
                    inputStream = ByteArrayInputStream(bytes),
                    closeAction = {}
                )
            }
            val (startStr, endStr) = rangeHeader.removePrefix("bytes=").split('-')
            val start = startStr.toInt()
            val end = endStr.toInt().coerceAtMost(bytes.lastIndex)
            val slice = bytes.copyOfRange(start, end + 1)
            totalTransferredBytes += slice.size
            val contentRangeHeader = if (badContentRange) {
                "bytes ${start + 1}-$end/${bytes.size}"
            } else {
                "bytes $start-$end/${bytes.size}"
            }
            return AarAbiRangeExtractor.GetResponse(
                statusCode = 206,
                contentLength = slice.size.toLong(),
                contentRange = contentRangeHeader,
                inputStream = ByteArrayInputStream(slice),
                closeAction = {}
            )
        }
    }

    @Test
    fun extractsViaHttpRangePartialContentAndVerifiesSha256() {
        val alphaBytes = "ELF_ALPHA_PAYLOAD_".repeat(500).toByteArray()
        val betaBytes = ByteArray(512) { (it * 7).toByte() }
        val aar = buildSampleAar(alphaBytes, betaBytes)

        val targets = listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = "https://example.test/lib.aar",
                archiveSizeBytes = aar.size.toLong(),
                entryPath = "jni/arm64-v8a/libalpha.so",
                outputFileName = "libalpha.so",
                compressedSizeBytes = zipEntryCompressedSize(aar, "jni/arm64-v8a/libalpha.so"),
                uncompressedSizeBytes = alphaBytes.size.toLong(),
                expectedSha256 = sha256Hex(alphaBytes)
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = "https://example.test/lib.aar",
                archiveSizeBytes = aar.size.toLong(),
                entryPath = "jni/arm64-v8a/libbeta.so",
                outputFileName = "libbeta.so",
                compressedSizeBytes = zipEntryCompressedSize(aar, "jni/arm64-v8a/libbeta.so"),
                uncompressedSizeBytes = betaBytes.size.toLong(),
                expectedSha256 = sha256Hex(betaBytes)
            )
        )

        val staging = tempFolder.newFolder("staging_range")
        val transport = FakeRangeTransport(aar, supportRange = true)
        AarAbiRangeExtractor.extractAll(targets, staging, transport = transport)

        val alphaOut = File(staging, "libalpha.so")
        val betaOut = File(staging, "libbeta.so")
        assertTrue(alphaOut.isFile)
        assertTrue(betaOut.isFile)
        assertArrayEquals(alphaBytes, alphaOut.readBytes())
        assertArrayEquals(betaBytes, betaOut.readBytes())
        assertEquals(alphaOut.length(), alphaBytes.size.toLong())
        assertEquals(0, transport.fullFallbackCalls)
    }

    @Test
    fun fallsBackToFull200StreamWhenProxyIgnoresRange() {
        val alphaBytes = "DEFLATED_STREAM_FALLBACK_".repeat(200).toByteArray()
        val betaBytes = ByteArray(256) { (it xor 0x33).toByte() }
        val aar = buildSampleAar(alphaBytes, betaBytes)

        val targets = listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = "https://example.test/lib.aar",
                archiveSizeBytes = aar.size.toLong(),
                entryPath = "jni/arm64-v8a/libalpha.so",
                outputFileName = "libalpha.so",
                compressedSizeBytes = zipEntryCompressedSize(aar, "jni/arm64-v8a/libalpha.so"),
                uncompressedSizeBytes = alphaBytes.size.toLong(),
                expectedSha256 = sha256Hex(alphaBytes)
            )
        )

        val staging = tempFolder.newFolder("staging_200")
        val transport = FakeRangeTransport(aar, supportRange = false)
        AarAbiRangeExtractor.extractAll(targets, staging, transport = transport)

        assertArrayEquals(alphaBytes, File(staging, "libalpha.so").readBytes())
        assertEquals(1, transport.fullFallbackCalls)
    }

    @Test
    fun fallsBackWhenContentRangeStartMismatches() {
        val alphaBytes = "RANGE_MISMATCH_PAYLOAD_".repeat(120).toByteArray()
        val aar = buildSampleAar(alphaBytes, ByteArray(16))

        val targets = listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = "https://example.test/lib.aar",
                archiveSizeBytes = aar.size.toLong(),
                entryPath = "jni/arm64-v8a/libalpha.so",
                outputFileName = "libalpha.so",
                compressedSizeBytes = zipEntryCompressedSize(aar, "jni/arm64-v8a/libalpha.so"),
                uncompressedSizeBytes = alphaBytes.size.toLong(),
                expectedSha256 = sha256Hex(alphaBytes)
            )
        )

        val staging = tempFolder.newFolder("staging_bad_range")
        val transport = FakeRangeTransport(aar, supportRange = true, badContentRange = true)
        AarAbiRangeExtractor.extractAll(targets, staging, transport = transport)

        assertArrayEquals(alphaBytes, File(staging, "libalpha.so").readBytes())
        assertEquals(1, transport.fullFallbackCalls)
    }

    @Test
    fun rejectsOversizedDecompressionAndCleansPartFile() {
        val alphaBytes = ByteArray(2048) { 0x41 }
        val aar = buildSampleAar(alphaBytes, ByteArray(16))

        val targets = listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = "https://example.test/lib.aar",
                archiveSizeBytes = aar.size.toLong(),
                entryPath = "jni/arm64-v8a/libalpha.so",
                outputFileName = "libalpha.so",
                compressedSizeBytes = zipEntryCompressedSize(aar, "jni/arm64-v8a/libalpha.so"),
                uncompressedSizeBytes = 512L,
                expectedSha256 = sha256Hex(alphaBytes)
            )
        )

        val stagingRange = tempFolder.newFolder("staging_bomb_range")
        assertThrows(IOException::class.java) {
            AarAbiRangeExtractor.extractAll(targets, stagingRange, transport = FakeRangeTransport(aar, supportRange = true))
        }
        assertFalse(File(stagingRange, "libalpha.so").exists())
        assertFalse(File(stagingRange, "libalpha.so.part").exists())

        val stagingFull = tempFolder.newFolder("staging_bomb_full")
        assertThrows(IOException::class.java) {
            AarAbiRangeExtractor.extractAll(targets, stagingFull, transport = FakeRangeTransport(aar, supportRange = false))
        }
        assertFalse(File(stagingFull, "libalpha.so").exists())
        assertFalse(File(stagingFull, "libalpha.so.part").exists())
    }

    @Test
    fun rejectsNonHttpsUrlInDefaultTransport() {
        assertThrows(IOException::class.java) {
            AarAbiRangeExtractor.DefaultHttpTransport.openGet("http://example.test/lib.aar", null)
        }
    }

    @Test
    fun rejectsTamperedSha256AndCleansPartFile() {
        val alphaBytes = ByteArray(128) { 0x42 }
        val aar = buildSampleAar(alphaBytes, ByteArray(16))

        val targets = listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = "https://example.test/lib.aar",
                archiveSizeBytes = aar.size.toLong(),
                entryPath = "jni/arm64-v8a/libalpha.so",
                outputFileName = "libalpha.so",
                compressedSizeBytes = zipEntryCompressedSize(aar, "jni/arm64-v8a/libalpha.so"),
                uncompressedSizeBytes = alphaBytes.size.toLong(),
                expectedSha256 = "0".repeat(64)
            )
        )

        val staging = tempFolder.newFolder("staging_bad_sha")
        val transport = FakeRangeTransport(aar, supportRange = true)
        assertThrows(IOException::class.java) {
            AarAbiRangeExtractor.extractAll(targets, staging, transport = transport)
        }
        assertFalse(File(staging, "libalpha.so").exists())
        assertFalse(File(staging, "libalpha.so.part").exists())
    }

    @Test
    fun rejectsMissingZipEntryAndLeavesStagingClean() {
        val alphaBytes = ByteArray(128) { 0x11 }
        val aar = buildSampleAar(alphaBytes, ByteArray(16))

        val targets = listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = "https://example.test/lib.aar",
                archiveSizeBytes = aar.size.toLong(),
                entryPath = "shared/libdoes_not_exist.so",
                outputFileName = "libdoes_not_exist.so",
                compressedSizeBytes = 64L,
                uncompressedSizeBytes = alphaBytes.size.toLong(),
                expectedSha256 = sha256Hex(alphaBytes)
            )
        )

        val staging = tempFolder.newFolder("staging_missing_entry")
        val transport = FakeRangeTransport(aar, supportRange = true)
        assertThrows(IOException::class.java) {
            AarAbiRangeExtractor.extractAll(targets, staging, transport = transport)
        }
        assertFalse(File(staging, "libdoes_not_exist.so").exists())
        assertFalse(File(staging, "libdoes_not_exist.so.part").exists())
    }
}
