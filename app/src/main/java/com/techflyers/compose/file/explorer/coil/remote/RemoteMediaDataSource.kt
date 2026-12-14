package com.techflyers.compose.file.explorer.coil.remote

import android.media.MediaDataSource
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.RemoteRandomAccess
import java.io.Closeable
import java.io.IOException

/**
 * Pure-JVM buffered chunk-caching reader over [RemoteRandomAccess].
 *
 * MediaMetadataRetriever typically issues dozens of small (4–16 KB) reads when probing container
 * headers (MP4 moov/ftyp, MKV EBML, AVI idx1) and seeking to the first keyframe. Aligning reads
 * into [chunkSize]-byte blocks with a small LRU cache turns those into 2–4 network range reads
 * while capping total network traffic at [maxNetworkBytes].
 */
internal class BufferedRandomAccessReader(
    private val source: RemoteRandomAccess,
    private val chunkSize: Int = DEFAULT_CHUNK_SIZE,
    private val maxCachedChunks: Int = DEFAULT_MAX_CACHED_CHUNKS,
    private val maxNetworkBytes: Long = DEFAULT_MAX_NETWORK_BYTES
) : Closeable {

    private val lock = Any()
    private val cache = object : LinkedHashMap<Long, ByteArray>(maxCachedChunks + 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?): Boolean =
            size > maxCachedChunks
    }

    @Volatile
    private var closed = false
    private var networkBytesRead = 0L

    val size: Long get() = source.size

    fun readAt(position: Long, buffer: ByteArray, offset: Int, sizeToRead: Int): Int {
        if (closed) return -1
        if (position < 0L || sizeToRead <= 0) return 0
        val fileSize = source.size
        if (fileSize >= 0L && position >= fileSize) return -1

        val clampedLen = if (fileSize >= 0L) {
            minOf(sizeToRead.toLong(), fileSize - position).toInt()
        } else {
            sizeToRead
        }
        if (clampedLen <= 0) return -1

        var copied = 0
        var curPos = position
        synchronized(lock) {
            if (closed) return -1
            while (copied < clampedLen) {
                val chunkIndex = curPos / chunkSize
                val chunkOffset = (curPos % chunkSize).toInt()
                val chunk = loadChunkLocked(chunkIndex) ?: break
                if (chunkOffset >= chunk.size) break
                val avail = minOf(chunk.size - chunkOffset, clampedLen - copied)
                System.arraycopy(chunk, chunkOffset, buffer, offset + copied, avail)
                copied += avail
                curPos += avail
                if (chunk.size < chunkSize) break
            }
        }
        return if (copied == 0) -1 else copied
    }

    private fun loadChunkLocked(chunkIndex: Long): ByteArray? {
        cache[chunkIndex]?.let { return it }
        if (networkBytesRead >= maxNetworkBytes) {
            throw IOException("Remote video thumbnail byte budget exceeded ($maxNetworkBytes bytes)")
        }
        val start = chunkIndex * chunkSize
        val fileSize = source.size
        if (fileSize >= 0L && start >= fileSize) return null
        val want = if (fileSize >= 0L) minOf(chunkSize.toLong(), fileSize - start).toInt() else chunkSize
        if (want <= 0) return null

        val buf = ByteArray(want)
        var filled = 0
        while (filled < want) {
            val n = source.readAt(start + filled, buf, filled, want - filled)
            if (n <= 0) break
            filled += n
        }
        if (filled <= 0) return null
        networkBytesRead += filled
        val exact = if (filled == want) buf else buf.copyOf(filled)
        cache[chunkIndex] = exact
        return exact
    }

    override fun close() {
        if (!closed) {
            closed = true
            synchronized(lock) {
                cache.clear()
            }
            try {
                source.close()
            } catch (_: Throwable) {
            }
        }
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE = 256 * 1024 // 256 KB
        const val DEFAULT_MAX_CACHED_CHUNKS = 8 // 2 MB RAM max
        const val DEFAULT_MAX_NETWORK_BYTES = 8L * 1024 * 1024 // 8 MB network budget max
    }
}

/**
 * [MediaDataSource] backed by [BufferedRandomAccessReader] so Android's [android.media.MediaMetadataRetriever]
 * can extract a video thumbnail from FTP, SFTP, SMB, or WebDAV without downloading the full file.
 */
internal class RemoteMediaDataSource(
    source: RemoteRandomAccess
) : MediaDataSource() {

    private val reader = BufferedRandomAccessReader(source)

    override fun getSize(): Long = reader.size

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        return reader.readAt(position, buffer, offset, size)
    }

    override fun close() {
        reader.close()
    }
}
