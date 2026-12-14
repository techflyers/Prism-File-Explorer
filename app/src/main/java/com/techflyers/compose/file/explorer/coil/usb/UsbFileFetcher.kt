package com.techflyers.compose.file.explorer.coil.usb

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.UsbFileHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Streams an image from a userspace-mounted USB OTG drive into Coil's disk cache
 * so thumbnails render smoothly for NTFS / exFAT / FAT32 OTG drives.
 */
class UsbFileFetcher(
    private val data: UsbFileHolder,
    private val imageLoader: ImageLoader
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val diskCache = imageLoader.diskCache ?: error("Disk cache unavailable")
        val key = cacheKey(data)

        diskCache.openSnapshot(key)?.let { snapshot ->
            return SourceFetchResult(
                source = ImageSource(snapshot.data, diskCache.fileSystem, key, snapshot),
                mimeType = null,
                dataSource = DataSource.DISK
            )
        }

        transfers.withPermit {
            withContext(Dispatchers.IO) {
                val editor = diskCache.openEditor(key) ?: error("Disk cache busy")
                try {
                    data.volume.copyToLocalFile(data.usbPath, editor.data.toFile())
                    editor.commit()
                } catch (e: Throwable) {
                    editor.abort()
                    throw e
                }
            }
        }

        val snapshot = diskCache.openSnapshot(key) ?: error("Disk cache write failed")
        return SourceFetchResult(
            source = ImageSource(snapshot.data, diskCache.fileSystem, key, snapshot),
            mimeType = null,
            dataSource = DataSource.DISK
        )
    }

    class Factory : Fetcher.Factory<UsbFileHolder> {
        override fun create(data: UsbFileHolder, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (supports(data)) UsbFileFetcher(data, imageLoader) else null
    }

    class UsbKeyer : Keyer<UsbFileHolder> {
        override fun key(data: UsbFileHolder, options: Options): String = cacheKey(data)
    }

    companion object {
        private const val MAX_THUMB_SIZE = 32L * 1024 * 1024
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "jxl")
        private val transfers = Semaphore(2)

        private fun cacheKey(data: UsbFileHolder): String =
            "usb_thumb:${data.uniquePath}:${data.size}:${data.lastModified}"

        fun supports(holder: UsbFileHolder): Boolean =
            holder.volume.isMounted &&
                !holder.isFolder &&
                holder.size in 1..MAX_THUMB_SIZE &&
                holder.extension in IMAGE_EXTENSIONS
    }
}
