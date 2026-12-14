package com.techflyers.compose.file.explorer.coil.remote

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.coil.pdf.PdfFileDecoder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.RemoteFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.RemoteConnectionPool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Fetches and caches thumbnails for remote images, videos, and PDFs across FTP, SFTP, SMB, and WebDAV.
 *
 * - Images: streamed into Coil's disk cache with explicit MIME type so extensionless cache keys
 *   work with all decoders (JPEG/PNG/WebP/GIF/HEIC/AVIF/JXL/SVG).
 * - PDFs: downloaded to a temporary file, first page rendered via [PdfFileDecoder.renderFirstPage],
 *   and only the compact rendered JPEG thumbnail is stored in Coil's disk cache.
 * - Videos: for files > 4 MB, uses protocol-native random-access range reads via
 *   [RemoteMediaDataSource] + [MediaMetadataRetriever] (reading only container metadata & a keyframe)
 *   and caches the extracted JPEG frame; small videos (<= 4 MB) are downloaded directly to a temp file
 *   for maximum server compatibility.
 *
 * Only active when the connection has "Show Thumbnails" turned on.
 */
class RemoteFileFetcher(
    private val data: RemoteFileHolder,
    private val imageLoader: ImageLoader
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val diskCache = imageLoader.diskCache ?: error("Disk cache unavailable")
        val key = cacheKey(data)
        val kind = mediaKind(data.extension) ?: error("Unsupported remote thumbnail type: ${data.extension}")
        val resultMime = cachedMimeType(kind, data.extension)

        diskCache.openSnapshot(key)?.let { snapshot ->
            return SourceFetchResult(
                source = ImageSource(snapshot.data, diskCache.fileSystem, key, snapshot),
                mimeType = resultMime,
                dataSource = DataSource.DISK
            )
        }

        val permits = if (data.connection.type.equals("WebDav", ignoreCase = true)) 3 else 1
        val sem = connectionSemaphores.getOrPut(data.connection.id) { Semaphore(permits) }
        sem.withPermit {
            // Re-check disk cache after acquiring permit in case another request just populated it.
            diskCache.openSnapshot(key)?.let { snapshot ->
                return SourceFetchResult(
                    source = ImageSource(snapshot.data, diskCache.fileSystem, key, snapshot),
                    mimeType = resultMime,
                    dataSource = DataSource.DISK
                )
            }

            withContext(Dispatchers.IO) {
                val editor = diskCache.openEditor(key) ?: error("Disk cache busy")
                try {
                    val cacheFile = editor.data.toFile()
                    when (kind) {
                        MediaKind.IMAGE -> fetchImage(cacheFile)
                        MediaKind.PDF -> fetchPdfThumbnail(cacheFile)
                        MediaKind.VIDEO -> fetchVideoThumbnail(cacheFile)
                    }
                    if (!cacheFile.exists() || cacheFile.length() <= 0L) {
                        throw IOException("Empty remote thumbnail for ${data.displayName}")
                    }
                    editor.commit()
                } catch (e: Throwable) {
                    editor.abort()
                    runCatching { com.techflyers.compose.file.explorer.App.logger.logError(e) }
                    throw e
                }
            }
        }

        val snapshot = diskCache.openSnapshot(key) ?: error("Disk cache write failed")
        return SourceFetchResult(
            source = ImageSource(snapshot.data, diskCache.fileSystem, key, snapshot),
            mimeType = resultMime,
            dataSource = DataSource.NETWORK
        )
    }

    private fun fetchImage(destFile: File) {
        RemoteConnectionPool.thumbnailClientFor(data.connection)
            .downloadFile(data.remotePath, destFile.absolutePath) {}
    }

    private suspend fun fetchPdfThumbnail(destFile: File) {
        val tempDir = File(globalClass.cacheDir, "remote_thumb_tmp").apply { mkdirs() }
        val tempPdf = File(tempDir, "pdf_${System.nanoTime()}.pdf")
        try {
            RemoteConnectionPool.thumbnailClientFor(data.connection)
                .downloadFile(data.remotePath, tempPdf.absolutePath) {}
            val bitmap = PdfFileDecoder.renderFirstPage(tempPdf, targetWidth = THUMB_MAX_DIM)
                ?: throw IOException("Failed to render remote PDF thumbnail")
            try {
                writeBitmapAsJpeg(bitmap, destFile)
            } finally {
                bitmap.recycle()
            }
        } finally {
            runCatching { tempPdf.delete() }
        }
    }

    private fun fetchVideoThumbnail(destFile: File) {
        val client = RemoteConnectionPool.thumbnailClientFor(data.connection)
        val bitmap: Bitmap? = if (data.size in 1L..SMALL_VIDEO_DIRECT_LIMIT) {
            extractVideoFrameViaTempFile(client)
        } else {
            extractVideoFrameViaRandomAccess(client)
        }
        val frame = bitmap ?: throw IOException("Failed to extract remote video frame for ${data.displayName}")
        try {
            writeBitmapAsJpeg(frame, destFile)
        } finally {
            frame.recycle()
        }
    }

    private fun extractVideoFrameViaRandomAccess(
        client: com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.RemoteClient
    ): Bitmap? {
        val randomAccess = client.openRandomAccess(data.remotePath, data.size) ?: return null
        val retriever = MediaMetadataRetriever()
        return RemoteMediaDataSource(randomAccess).use { dataSource ->
            try {
                retriever.setDataSource(dataSource)
                extractBestFrame(retriever)
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    private fun extractVideoFrameViaTempFile(
        client: com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.RemoteClient
    ): Bitmap? {
        val tempDir = File(globalClass.cacheDir, "remote_thumb_tmp").apply { mkdirs() }
        val ext = data.extension.ifBlank { "mp4" }
        val tempVideo = File(tempDir, "vid_${System.nanoTime()}.$ext")
        val retriever = MediaMetadataRetriever()
        return try {
            client.downloadFile(data.remotePath, tempVideo.absolutePath) {}
            retriever.setDataSource(tempVideo.absolutePath)
            extractBestFrame(retriever)
        } finally {
            runCatching { retriever.release() }
            runCatching { tempVideo.delete() }
        }
    }

    private fun extractBestFrame(retriever: MediaMetadataRetriever): Bitmap? {
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L
        // Pick a representative frame ~10% in (capped at 5s) when duration is known, else default keyframe.
        val targetUs = if (durationMs > 2_000L) {
            minOf(durationMs / 10L, 5_000L) * 1_000L
        } else {
            -1L
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching {
                retriever.getScaledFrameAtTime(
                    targetUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    THUMB_MAX_DIM,
                    THUMB_MAX_DIM
                )
            }.getOrNull()?.let { return it }
            if (targetUs >= 0L) {
                runCatching {
                    retriever.getScaledFrameAtTime(
                        0L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        THUMB_MAX_DIM,
                        THUMB_MAX_DIM
                    )
                }.getOrNull()?.let { return it }
            }
        }
        return runCatching {
            retriever.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }.getOrNull() ?: runCatching {
            retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }.getOrNull()
    }

    private fun writeBitmapAsJpeg(bitmap: Bitmap, destFile: File) {
        FileOutputStream(destFile).use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)) {
                throw IOException("Failed to encode thumbnail bitmap")
            }
        }
    }

    class Factory : Fetcher.Factory<RemoteFileHolder> {
        override fun create(data: RemoteFileHolder, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (supports(data)) RemoteFileFetcher(data, imageLoader) else null
    }

    class RemoteKeyer : Keyer<RemoteFileHolder> {
        override fun key(data: RemoteFileHolder, options: Options) = cacheKey(data)
    }

    private enum class MediaKind { IMAGE, VIDEO, PDF }

    companion object {
        private const val MAX_IMAGE_SIZE = 25L * 1024 * 1024
        private const val MAX_PDF_SIZE = 50L * 1024 * 1024
        private const val SMALL_VIDEO_DIRECT_LIMIT = 4L * 1024 * 1024
        private const val THUMB_MAX_DIM = 512

        private val IMAGE_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "jxl", "svg"
        )

        // One active thumbnail job per remote connection so FTP/SFTP/SMB sessions don't contend on one socket,
        // while allowing independent connections to load concurrently.
        private val connectionSemaphores = ConcurrentHashMap<String, Semaphore>()

        // Size + mtime in the key so a changed file gets a fresh thumbnail.
        private fun cacheKey(data: RemoteFileHolder) =
            "remote_thumb_v2:${data.uniquePath}:${data.size}:${data.lastModified}"

        private fun mediaKind(ext: String): MediaKind? {
            val lower = ext.lowercase()
            return when {
                lower in IMAGE_EXTENSIONS -> MediaKind.IMAGE
                lower == FileMimeType.pdfFileType -> MediaKind.PDF
                lower in FileMimeType.videoFileType -> MediaKind.VIDEO
                else -> null
            }
        }

        private fun cachedMimeType(kind: MediaKind, ext: String): String? = when (kind) {
            MediaKind.PDF, MediaKind.VIDEO -> "image/jpeg"
            MediaKind.IMAGE -> when (ext.lowercase()) {
                "svg" -> "image/svg+xml"
                "gif" -> "image/gif"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "bmp" -> "image/bmp"
                "heic" -> "image/heic"
                "heif" -> "image/heif"
                "avif" -> "image/avif"
                "jxl" -> "image/jxl"
                "jpg", "jpeg" -> "image/jpeg"
                else -> null
            }
        }

        /**
         * Returns true when [holder] is a supported remote media/PDF file and thumbnails are enabled
         * on its connection. Allows unknown size (`0L`) for WebDAV servers (e.g. Koofr) that omit
         * `getcontentlength` on some PROPFIND entries; size caps are enforced whenever size > 0.
         */
        fun supports(holder: RemoteFileHolder): Boolean {
            if (!holder.connection.effectiveShowThumbnails || holder.isFolder) {
                return false
            }
            val size = holder.size
            return when (mediaKind(holder.extension)) {
                MediaKind.IMAGE -> size <= 0L || size <= MAX_IMAGE_SIZE
                MediaKind.PDF -> size <= 0L || size <= MAX_PDF_SIZE
                MediaKind.VIDEO -> true
                null -> false
            }
        }
    }
}
