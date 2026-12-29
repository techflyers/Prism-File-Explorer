package com.techflyers.compose.file.explorer.engine

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlin.coroutines.cancellation.CancellationException

/**
 * Downloads a single native binary entry from a `.tar.gz` release archive in one streaming
 * HTTPS pass (reusing [AarAbiRangeExtractor.HttpTransport]), verifying both the compressed
 * archive SHA-256 and the extracted binary size + SHA-256 before moving it into place.
 */
object TarGzBinaryExtractor {

    data class TarGzTarget(
        val url: String,
        val archiveSizeBytes: Long,
        val archiveSha256: String,
        val entryPath: String,
        val outputFileName: String,
        val uncompressedSizeBytes: Long,
        val expectedSha256: String
    ) {
        fun asArchiveTarget(): AarAbiRangeExtractor.ArchiveTarget =
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = url,
                archiveSizeBytes = archiveSizeBytes,
                entryPath = entryPath,
                outputFileName = outputFileName,
                compressedSizeBytes = archiveSizeBytes,
                uncompressedSizeBytes = uncompressedSizeBytes,
                expectedSha256 = expectedSha256
            )
    }

    fun extract(
        target: TarGzTarget,
        stagingDir: File,
        isCancelled: () -> Boolean = { false },
        onProgress: (downloadedBytes: Long, totalBytes: Long, statusLabel: String) -> Unit = { _, _, _ -> },
        transport: AarAbiRangeExtractor.HttpTransport = AarAbiRangeExtractor.DefaultHttpTransport
    ) {
        stagingDir.mkdirs()
        val totalBytes = target.archiveSizeBytes.coerceAtLeast(1L)
        val finalFile = File(stagingDir, target.outputFileName)
        if (finalFile.isFile &&
            finalFile.length() == target.uncompressedSizeBytes &&
            AarAbiRangeExtractor.verifySha256(finalFile, target.expectedSha256)
        ) {
            onProgress(totalBytes, totalBytes, "Verified cached ${target.outputFileName}")
            return
        }
        finalFile.delete()

        val partFile = File(stagingDir, "${target.outputFileName}.part")
        partFile.delete()

        val archiveDigest = MessageDigest.getInstance("SHA-256")
        val binaryDigest = MessageDigest.getInstance("SHA-256")
        val normalizedWantedEntry = target.entryPath.removePrefix("./")

        try {
            transport.openGet(target.url, rangeHeader = null).use { resp ->
                val effectiveTotal = resp.contentLength.takeIf { it in 1L..target.archiveSizeBytes } ?: totalBytes
                val countingRaw = CountingDigestInputStream(
                    input = resp.inputStream,
                    digest = archiveDigest,
                    maxBytes = target.archiveSizeBytes,
                    onBytes = { readTotal ->
                        onProgress(
                            readTotal.coerceAtMost(effectiveTotal),
                            effectiveTotal,
                            "Downloading ${target.outputFileName}…"
                        )
                    }
                )
                var found = false
                var written = 0L

                val bufferedRaw = BufferedInputStream(countingRaw, 64 * 1024)
                val gz = GZIPInputStream(bufferedRaw, 64 * 1024)
                val tar = TarArchiveInputStream(gz)
                val buf = ByteArray(32 * 1024)
                while (true) {
                    if (isCancelled()) throw CancellationException("Cancelled")
                    val entry = tar.nextEntry ?: break
                    val normalizedName = entry.name.removePrefix("./")
                    // Commons Compress TarArchiveEntry.isFile() returns true for symlinks/hardlinks/FIFOs/devices,
                    // so explicitly require a plain regular file entry.
                    val isRegularFile = entry.isFile &&
                        !entry.isDirectory &&
                        !entry.isSymbolicLink &&
                        !entry.isLink &&
                        !entry.isFIFO &&
                        !entry.isCharacterDevice &&
                        !entry.isBlockDevice
                    if (!isRegularFile || normalizedName != normalizedWantedEntry) {
                        continue
                    }
                    found = true
                    FileOutputStream(partFile).use { out ->
                        while (true) {
                            if (isCancelled()) throw CancellationException("Cancelled")
                            val r = tar.read(buf)
                            if (r == -1) break
                            if (written + r > target.uncompressedSizeBytes) {
                                throw IOException(
                                    "Extracted size exceeds limit for ${target.outputFileName}: expected ${target.uncompressedSizeBytes}"
                                )
                            }
                            out.write(buf, 0, r)
                            binaryDigest.update(buf, 0, r)
                            written += r
                        }
                        out.fd.sync()
                    }
                    break
                }
                // Drain remaining raw bytes (tar end blocks / gzip trailer) before resp closes so
                // archiveDigest covers the entire downloaded .tar.gz file. Do not close tar/gz early
                // since closing them would close countingRaw.
                drain(bufferedRaw, isCancelled)

                if (!found) {
                    throw IOException("Entry '${target.entryPath}' missing from ${target.url}")
                }
                if (written != target.uncompressedSizeBytes) {
                    throw IOException(
                        "Size mismatch for ${target.outputFileName}: got $written expected ${target.uncompressedSizeBytes}"
                    )
                }
                val actualArchiveSha = archiveDigest.digest().toHexString()
                if (!actualArchiveSha.equals(target.archiveSha256, ignoreCase = true)) {
                    throw IOException("Archive SHA-256 mismatch for ${target.url}: $actualArchiveSha")
                }
                val actualBinarySha = binaryDigest.digest().toHexString()
                if (!actualBinarySha.equals(target.expectedSha256, ignoreCase = true)) {
                    throw IOException("SHA-256 mismatch for ${target.outputFileName}: $actualBinarySha")
                }
            }
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        }

        finalFile.delete()
        if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }
        onProgress(totalBytes, totalBytes, "Downloaded ${target.outputFileName}")
    }

    private fun drain(input: InputStream, isCancelled: () -> Boolean) {
        val scratch = ByteArray(16 * 1024)
        while (true) {
            if (isCancelled()) throw CancellationException("Cancelled")
            if (input.read(scratch) == -1) break
        }
    }

    private class CountingDigestInputStream(
        input: InputStream,
        private val digest: MessageDigest,
        private val maxBytes: Long,
        private val onBytes: (Long) -> Unit
    ) : FilterInputStream(input) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b != -1) {
                if (bytesRead + 1L > maxBytes) {
                    throw IOException("Archive stream exceeded expected size ($maxBytes bytes)")
                }
                digest.update(b.toByte())
                bytesRead++
                onBytes(bytesRead)
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) {
                if (bytesRead + n > maxBytes) {
                    throw IOException("Archive stream exceeded expected size ($maxBytes bytes)")
                }
                digest.update(b, off, n)
                bytesRead += n
                onBytes(bytesRead)
            }
            return n
        }
    }

    private fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }
}
