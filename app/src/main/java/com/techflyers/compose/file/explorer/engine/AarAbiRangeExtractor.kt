package com.techflyers.compose.file.explorer.engine

import android.os.Build
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream
import kotlin.coroutines.cancellation.CancellationException

/**
 * Downloads only the required ABI native `.so` library entries directly from official
 * Maven Central `.aar` archives via HTTP `Range` ZIP Central Directory reads, with automatic
 * single-pass full-stream fallback when a proxy does not support `206 Partial Content`.
 */
object AarAbiRangeExtractor {

    data class ArchiveTarget(
        val aarUrl: String,
        val archiveSizeBytes: Long,
        val entryPath: String,
        val outputFileName: String,
        val compressedSizeBytes: Long,
        val uncompressedSizeBytes: Long,
        val expectedSha256: String
    )

    interface HttpTransport {
        fun head(url: String): ProbeResult
        fun openGet(url: String, rangeHeader: String?): GetResponse
    }

    data class ProbeResult(
        val contentLength: Long,
        val acceptsRanges: Boolean
    )

    data class GetResponse(
        val statusCode: Int,
        val contentLength: Long,
        val contentRange: String?,
        val inputStream: InputStream,
        private val closeAction: () -> Unit
    ) : AutoCloseable {
        override fun close() {
            runCatching { inputStream.close() }
            runCatching { closeAction() }
        }
    }

    object DefaultHttpTransport : HttpTransport {
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 60_000
        private const val MAX_REDIRECTS = 5

        private fun openConnectedFollowingRedirects(
            initialUrl: String,
            method: String,
            rangeHeader: String?
        ): HttpURLConnection {
            if (!initialUrl.startsWith("https://", ignoreCase = true)) {
                throw IOException("Refusing non-HTTPS download URL: $initialUrl")
            }
            var currentUrl = initialUrl
            for (hop in 0..MAX_REDIRECTS) {
                val parsed = URL(currentUrl)
                val conn = (parsed.openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    // Follow redirects manually so cross-host HTTPS redirects (e.g. GitHub Releases -> CDN)
                    // reliably preserve Range and Accept-Encoding headers across all Android HTTP stacks.
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept-Encoding", "identity")
                    if (rangeHeader != null) {
                        setRequestProperty("Range", rangeHeader)
                    }
                }
                conn.connect()
                val code = conn.responseCode
                if (code in setOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) {
                        throw IOException("HTTP $code redirect missing Location for $currentUrl")
                    }
                    val next = URL(parsed, location)
                    if (parsed.protocol.equals("https", ignoreCase = true) &&
                        !next.protocol.equals("https", ignoreCase = true)
                    ) {
                        throw IOException("Refusing insecure redirect from HTTPS to ${next.protocol}")
                    }
                    currentUrl = next.toString()
                    continue
                }
                return conn
            }
            throw IOException("Too many redirects for $initialUrl")
        }

        override fun head(url: String): ProbeResult {
            val conn = openConnectedFollowingRedirects(url, "HEAD", rangeHeader = null)
            return try {
                val length = conn.contentLengthLong
                val acceptRanges = conn.getHeaderField("Accept-Ranges")
                    ?.contains("bytes", ignoreCase = true) == true
                ProbeResult(contentLength = length, acceptsRanges = acceptRanges)
            } finally {
                conn.disconnect()
            }
        }

        override fun openGet(url: String, rangeHeader: String?): GetResponse {
            val conn = openConnectedFollowingRedirects(url, "GET", rangeHeader)
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = runCatching { conn.errorStream?.bufferedReader()?.readText()?.take(200) }
                    .getOrNull().orEmpty()
                conn.disconnect()
                throw IOException("HTTP $code for $url${if (errBody.isNotEmpty()) ": $errBody" else ""}")
            }
            return GetResponse(
                statusCode = code,
                contentLength = conn.contentLengthLong,
                contentRange = conn.getHeaderField("Content-Range"),
                inputStream = BufferedInputStream(conn.inputStream, 64 * 1024),
                closeAction = { conn.disconnect() }
            )
        }
    }

    internal data class ZipCentralRecord(
        val entryName: String,
        val method: Int,
        val crc32: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val nameLength: Int,
        val extraLength: Int,
        val localHeaderOffset: Long
    )

    internal data class ZipEocd(
        val centralDirSize: Long,
        val centralDirOffset: Long
    )

    fun selectSupportedAbi(supportedAppAbis: Set<String> = setOf("arm64-v8a", "armeabi-v7a", "x86_64")): String? {
        return Build.SUPPORTED_ABIS.firstOrNull { it in supportedAppAbis }
    }

    fun extractAll(
        targets: List<ArchiveTarget>,
        stagingDir: File,
        isCancelled: () -> Boolean = { false },
        onProgress: (downloadedBytes: Long, totalBytes: Long, statusLabel: String) -> Unit = { _, _, _ -> },
        transport: HttpTransport = DefaultHttpTransport
    ) {
        if (targets.isEmpty()) return
        stagingDir.mkdirs()

        val totalBytes = targets.sumOf { it.compressedSizeBytes }.coerceAtLeast(1L)
        var completedBytes = 0L

        // Skip entries already verified in staging from an interrupted attempt.
        val pendingTargets = ArrayList<ArchiveTarget>(targets.size)
        for (target in targets) {
            if (isCancelled()) throw CancellationException("Cancelled")
            val destFile = File(stagingDir, target.outputFileName)
            if (destFile.isFile && destFile.length() == target.uncompressedSizeBytes &&
                verifySha256(destFile, target.expectedSha256)
            ) {
                completedBytes += target.compressedSizeBytes
                onProgress(completedBytes, totalBytes, "Verified cached ${target.outputFileName}")
            } else {
                destFile.delete()
                pendingTargets.add(target)
            }
        }
        if (pendingTargets.isEmpty()) {
            onProgress(totalBytes, totalBytes, "Verified native binaries")
            return
        }

        // Group pending entries per AAR URL so we only fetch EOCD / CD (or fallback stream) once per AAR.
        val groupedByAar = pendingTargets.groupBy { it.aarUrl }
        for ((aarUrl, aarTargets) in groupedByAar) {
            if (isCancelled()) throw CancellationException("Cancelled")
            val downloadedFromAar = downloadFromSingleAar(
                aarUrl = aarUrl,
                targets = aarTargets,
                stagingDir = stagingDir,
                baseCompletedBytes = completedBytes,
                totalBytes = totalBytes,
                isCancelled = isCancelled,
                onProgress = onProgress,
                transport = transport
            )
            completedBytes += downloadedFromAar
        }
    }

    private fun downloadFromSingleAar(
        aarUrl: String,
        targets: List<ArchiveTarget>,
        stagingDir: File,
        baseCompletedBytes: Long,
        totalBytes: Long,
        isCancelled: () -> Boolean,
        onProgress: (Long, Long, String) -> Unit,
        transport: HttpTransport
    ): Long {
        val knownSize = targets.first().archiveSizeBytes
        val probe = runCatching { transport.head(aarUrl) }.getOrNull()
        val archiveSize = probe?.contentLength?.takeIf { it > 0L } ?: knownSize

        if (probe?.acceptsRanges != false && archiveSize > 22L) {
            val rangeSucceeded = tryRangeExtraction(
                aarUrl = aarUrl,
                archiveSize = archiveSize,
                targets = targets,
                stagingDir = stagingDir,
                baseCompletedBytes = baseCompletedBytes,
                totalBytes = totalBytes,
                isCancelled = isCancelled,
                onProgress = onProgress,
                transport = transport
            )
            if (rangeSucceeded) {
                return targets.sumOf { it.compressedSizeBytes }
            }
        }

        // Fallback: server ignored Range or didn't return 206 -> stream entire AAR once via ZipInputStream.
        streamFullAarFallback(
            aarUrl = aarUrl,
            targets = targets,
            stagingDir = stagingDir,
            baseCompletedBytes = baseCompletedBytes,
            totalBytes = totalBytes,
            isCancelled = isCancelled,
            onProgress = onProgress,
            transport = transport
        )
        return targets.sumOf { it.compressedSizeBytes }
    }

    private fun tryRangeExtraction(
        aarUrl: String,
        archiveSize: Long,
        targets: List<ArchiveTarget>,
        stagingDir: File,
        baseCompletedBytes: Long,
        totalBytes: Long,
        isCancelled: () -> Boolean,
        onProgress: (Long, Long, String) -> Unit,
        transport: HttpTransport
    ): Boolean {
        val tailStart = (archiveSize - MAX_EOCD_SEARCH_BYTES).coerceAtLeast(0L)
        val tailEnd = archiveSize - 1L
        val expectedTailLen = tailEnd - tailStart + 1L

        val tailBytes = transport.openGet(aarUrl, "bytes=$tailStart-$tailEnd").use { resp ->
            if (resp.statusCode != HttpURLConnection.HTTP_PARTIAL ||
                !isContentRangeStartingAt(resp.contentRange, tailStart)
            ) {
                return false
            }
            readBoundedBytes(resp.inputStream, expectedTailLen + 16_384L)
        }

        val eocd = findEocd(tailBytes) ?: return false
        if (eocd.centralDirOffset < 0L ||
            eocd.centralDirSize < 0L ||
            eocd.centralDirSize > MAX_CENTRAL_DIR_BYTES ||
            eocd.centralDirOffset > archiveSize - eocd.centralDirSize
        ) {
            return false
        }
        val cdEnd = eocd.centralDirOffset + eocd.centralDirSize
        val cdBytes = if (eocd.centralDirOffset >= tailStart && cdEnd <= archiveSize) {
            val localStart = (eocd.centralDirOffset - tailStart).toInt()
            tailBytes.copyOfRange(localStart, localStart + eocd.centralDirSize.toInt())
        } else {
            transport.openGet(
                aarUrl,
                "bytes=${eocd.centralDirOffset}-${cdEnd - 1L}"
            ).use { resp ->
                if (resp.statusCode != HttpURLConnection.HTTP_PARTIAL ||
                    !isContentRangeStartingAt(resp.contentRange, eocd.centralDirOffset)
                ) {
                    return false
                }
                readBoundedBytes(resp.inputStream, eocd.centralDirSize + 16_384L)
            }
        }

        val wantedPaths = targets.map { it.entryPath }.toSet()
        val records = parseCentralDirectory(cdBytes, wantedPaths)
        var currentDone = baseCompletedBytes

        for (target in targets) {
            if (isCancelled()) throw CancellationException("Cancelled")
            val rec = records[target.entryPath]
                ?: throw IOException("Missing expected entry ${target.entryPath} in $aarUrl")
            if (rec.compressedSize < 0L ||
                rec.compressedSize > target.compressedSizeBytes ||
                rec.uncompressedSize != target.uncompressedSizeBytes ||
                rec.localHeaderOffset < 0L ||
                rec.localHeaderOffset >= archiveSize
            ) {
                throw IOException("Unexpected ZIP metadata for ${target.entryPath} in $aarUrl")
            }

            // Local header + name + possible extra padding + compressed data (+4 KB headroom for differing extra lengths).
            val headerOverhead = 30L + rec.nameLength + maxOf(rec.extraLength, 1024) + 4096L
            val requestEnd = if (archiveSize - 1L - rec.localHeaderOffset <= headerOverhead + rec.compressedSize) {
                archiveSize - 1L
            } else {
                rec.localHeaderOffset + headerOverhead + rec.compressedSize
            }
            transport.openGet(aarUrl, "bytes=${rec.localHeaderOffset}-$requestEnd").use { resp ->
                if (resp.statusCode != HttpURLConnection.HTTP_PARTIAL ||
                    !isContentRangeStartingAt(resp.contentRange, rec.localHeaderOffset)
                ) {
                    return false
                }
                extractSingleRangedEntry(
                    stream = resp.inputStream,
                    record = rec,
                    target = target,
                    stagingDir = stagingDir,
                    isCancelled = isCancelled
                ) { compRead ->
                    onProgress(
                        (currentDone + compRead).coerceAtMost(totalBytes),
                        totalBytes,
                        "Downloading ${target.outputFileName}…"
                    )
                }
            }
            currentDone += target.compressedSizeBytes
        }
        return true
    }

    private fun extractSingleRangedEntry(
        stream: InputStream,
        record: ZipCentralRecord,
        target: ArchiveTarget,
        stagingDir: File,
        isCancelled: () -> Boolean,
        onCompressedProgress: (Long) -> Unit
    ) {
        val localHdr = readExactBytes(stream, 30)
        if (le32(localHdr, 0) != 0x04034b50L) {
            throw IOException("Invalid ZIP local header for ${target.entryPath}")
        }
        val localNameLen = le16(localHdr, 26)
        val localExtraLen = le16(localHdr, 28)
        skipExactBytes(stream, (localNameLen + localExtraLen).toLong())

        val countingBounded = CountingBoundedInputStream(stream, record.compressedSize)
        val payloadStream: InputStream = when (record.method) {
            0 -> countingBounded
            8 -> InflaterInputStream(countingBounded, Inflater(true), 32 * 1024)
            else -> throw IOException("Unsupported ZIP compression method ${record.method} for ${target.entryPath}")
        }

        val partFile = File(stagingDir, "${target.outputFileName}.part")
        val finalFile = File(stagingDir, target.outputFileName)
        partFile.delete()

        val crc = CRC32()
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(32 * 1024)
        var written = 0L

        try {
            FileOutputStream(partFile).use { out ->
                while (true) {
                    if (isCancelled()) throw CancellationException("Cancelled")
                    val read = payloadStream.read(buf)
                    if (read == -1) break
                    if (written + read > target.uncompressedSizeBytes) {
                        throw IOException(
                            "Decompressed size exceeds limit for ${target.outputFileName}: expected ${target.uncompressedSizeBytes}"
                        )
                    }
                    out.write(buf, 0, read)
                    crc.update(buf, 0, read)
                    digest.update(buf, 0, read)
                    written += read
                    onCompressedProgress(countingBounded.bytesRead)
                }
                out.fd.sync()
            }
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        } finally {
            if (record.method == 8) {
                runCatching { payloadStream.close() }
            }
        }

        if (written != record.uncompressedSize) {
            partFile.delete()
            throw IOException("Size mismatch for ${target.outputFileName}: got $written expected ${record.uncompressedSize}")
        }
        if (crc.value != record.crc32) {
            partFile.delete()
            throw IOException("CRC32 mismatch for ${target.outputFileName}")
        }
        val actualSha = digest.digest().toHexString()
        if (!actualSha.equals(target.expectedSha256, ignoreCase = true)) {
            partFile.delete()
            throw IOException("SHA-256 mismatch for ${target.outputFileName}: $actualSha")
        }
        finalFile.delete()
        if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }
    }

    private fun streamFullAarFallback(
        aarUrl: String,
        targets: List<ArchiveTarget>,
        stagingDir: File,
        baseCompletedBytes: Long,
        totalBytes: Long,
        isCancelled: () -> Boolean,
        onProgress: (Long, Long, String) -> Unit,
        transport: HttpTransport
    ) {
        val pendingMap = targets.associateBy { it.entryPath }.toMutableMap()
        var currentDone = baseCompletedBytes

        transport.openGet(aarUrl, rangeHeader = null).use { resp ->
            ZipInputStream(BufferedInputStream(resp.inputStream, 64 * 1024)).use { zis ->
                val buf = ByteArray(32 * 1024)
                while (pendingMap.isNotEmpty()) {
                    if (isCancelled()) throw CancellationException("Cancelled")
                    val entry = zis.nextEntry ?: break
                    val target = pendingMap.remove(entry.name)
                    if (target == null) {
                        zis.closeEntry()
                        continue
                    }

                    val partFile = File(stagingDir, "${target.outputFileName}.part")
                    val finalFile = File(stagingDir, target.outputFileName)
                    partFile.delete()
                    val digest = MessageDigest.getInstance("SHA-256")
                    var written = 0L

                    try {
                        FileOutputStream(partFile).use { out ->
                            while (true) {
                                if (isCancelled()) throw CancellationException("Cancelled")
                                val read = zis.read(buf)
                                if (read == -1) break
                                if (written + read > target.uncompressedSizeBytes) {
                                    throw IOException(
                                        "Decompressed size exceeds limit for ${target.outputFileName}: expected ${target.uncompressedSizeBytes}"
                                    )
                                }
                                out.write(buf, 0, read)
                                digest.update(buf, 0, read)
                                written += read
                                val approxFraction = if (target.uncompressedSizeBytes > 0L) {
                                    (written.toDouble() / target.uncompressedSizeBytes.toDouble())
                                        .coerceIn(0.0, 1.0)
                                } else 0.0
                                onProgress(
                                    (currentDone + (target.compressedSizeBytes * approxFraction).toLong())
                                        .coerceAtMost(totalBytes),
                                    totalBytes,
                                    "Downloading ${target.outputFileName}…"
                                )
                            }
                            out.fd.sync()
                        }
                    } catch (t: Throwable) {
                        partFile.delete()
                        throw t
                    } finally {
                        zis.closeEntry()
                    }

                    if (written != target.uncompressedSizeBytes) {
                        partFile.delete()
                        throw IOException(
                            "Size mismatch for ${target.outputFileName}: got $written expected ${target.uncompressedSizeBytes}"
                        )
                    }

                    val actualSha = digest.digest().toHexString()
                    if (!actualSha.equals(target.expectedSha256, ignoreCase = true)) {
                        partFile.delete()
                        throw IOException("SHA-256 mismatch for ${target.outputFileName}: $actualSha")
                    }
                    finalFile.delete()
                    if (!partFile.renameTo(finalFile)) {
                        partFile.copyTo(finalFile, overwrite = true)
                        partFile.delete()
                    }
                    currentDone += target.compressedSizeBytes
                }
            }
        }

        if (pendingMap.isNotEmpty()) {
            throw IOException("Entries missing from AAR stream: ${pendingMap.keys.joinToString()}")
        }
    }

    internal fun findEocd(bytes: ByteArray): ZipEocd? {
        if (bytes.size < 22) return null
        for (i in bytes.size - 22 downTo 0) {
            if (le32(bytes, i) == 0x06054b50L) {
                val commentLen = le16(bytes, i + 20)
                if (i + 22 + commentLen == bytes.size) {
                    return ZipEocd(
                        centralDirSize = le32(bytes, i + 12),
                        centralDirOffset = le32(bytes, i + 16)
                    )
                }
            }
        }
        return null
    }

    internal fun parseCentralDirectory(
        cdBytes: ByteArray,
        wantedNames: Set<String>
    ): Map<String, ZipCentralRecord> {
        val result = HashMap<String, ZipCentralRecord>(wantedNames.size)
        var pos = 0
        while (pos + 46 <= cdBytes.size) {
            val sig = le32(cdBytes, pos)
            if (sig != 0x02014b50L) {
                throw IOException("Invalid ZIP Central Directory signature at $pos: 0x${sig.toString(16)}")
            }
            val method = le16(cdBytes, pos + 10)
            val crc32 = le32(cdBytes, pos + 16)
            val compSize = le32(cdBytes, pos + 20)
            val uncompSize = le32(cdBytes, pos + 24)
            val nameLen = le16(cdBytes, pos + 28)
            val extraLen = le16(cdBytes, pos + 30)
            val commentLen = le16(cdBytes, pos + 32)
            val localOffset = le32(cdBytes, pos + 42)
            if (pos + 46 + nameLen > cdBytes.size) break
            val name = String(cdBytes, pos + 46, nameLen, Charsets.UTF_8)
            if (name in wantedNames) {
                result[name] = ZipCentralRecord(
                    entryName = name,
                    method = method,
                    crc32 = crc32,
                    compressedSize = compSize,
                    uncompressedSize = uncompSize,
                    nameLength = nameLen,
                    extraLength = extraLen,
                    localHeaderOffset = localOffset
                )
            }
            pos += 46 + nameLen + extraLen + commentLen
        }
        return result
    }

    fun verifySha256(file: File, expectedHex: String): Boolean {
        if (!file.isFile) return false
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(32 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val r = fis.read(buf)
                if (r == -1) break
                digest.update(buf, 0, r)
            }
        }
        return digest.digest().toHexString().equals(expectedHex, ignoreCase = true)
    }

    private class CountingBoundedInputStream(
        input: InputStream,
        private val limit: Long
    ) : FilterInputStream(input) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            if (bytesRead >= limit) return -1
            val b = super.read()
            if (b != -1) bytesRead++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (bytesRead >= limit) return -1
            val maxToRead = minOf(len.toLong(), limit - bytesRead).toInt()
            val n = super.read(b, off, maxToRead)
            if (n > 0) bytesRead += n
            return n
        }
    }

    private fun readExactBytes(stream: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var off = 0
        while (off < count) {
            val r = stream.read(buf, off, count - off)
            if (r == -1) throw EOFException("Unexpected EOF reading $count bytes")
            off += r
        }
        return buf
    }

    private fun skipExactBytes(stream: InputStream, count: Long) {
        var remaining = count
        val scratch = ByteArray(4096)
        while (remaining > 0) {
            val skipped = stream.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val r = stream.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
                if (r == -1) throw EOFException("Unexpected EOF skipping $count bytes")
                remaining -= r
            }
        }
    }

    private const val MAX_EOCD_SEARCH_BYTES = 65_557L
    private const val MAX_CENTRAL_DIR_BYTES = 2L * 1024L * 1024L

    internal fun isContentRangeStartingAt(contentRange: String?, expectedStart: Long): Boolean {
        if (contentRange.isNullOrBlank()) return false
        return contentRange.trim().startsWith("bytes $expectedStart-", ignoreCase = true)
    }

    private fun readBoundedBytes(stream: InputStream, maxBytes: Long): ByteArray {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val r = stream.read(buf)
            if (r == -1) break
            total += r
            if (total > maxBytes) {
                throw IOException("HTTP range response exceeded safety limit ($maxBytes bytes)")
            }
            baos.write(buf, 0, r)
        }
        return baos.toByteArray()
    }

    private fun le16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun le32(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFFL) or
            ((b[off + 1].toLong() and 0xFFL) shl 8) or
            ((b[off + 2].toLong() and 0xFFL) shl 16) or
            ((b[off + 3].toLong() and 0xFFL) shl 24)

    private fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }
}
