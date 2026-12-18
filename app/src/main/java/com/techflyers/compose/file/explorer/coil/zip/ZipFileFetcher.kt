package com.techflyers.compose.file.explorer.coil.zip

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.coil.image.MagickImageDecoder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ZipFileHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.FileSystem
import java.util.Locale
import java.util.zip.ZipFile

class ZipFileFetcher(
    private val data: ZipFileHolder,
    private val options: Options
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        return withContext(Dispatchers.IO) {
            try {
                // First check if it's a supported image type
                val mimeType = getMimeTypeFromExtension(data.uniquePath)

                if (mimeType == null || !mimeType.startsWith("image/")) {
                    throw IllegalArgumentException("Unsupported file type: ${data.uniquePath}")
                }
                val ext = data.uniquePath.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if ((ext == "tiff" || ext == "tif") && !MagickImageDecoder.canDecodeSpecialtyThumbnails(globalClass)) {
                    throw IllegalArgumentException("Specialty thumbnail decoding is disabled for ${data.uniquePath}")
                }

                val bytes = ZipFile(data.zipTree.source.file).use { zip ->
                    val entry = zip.getEntry(data.uniquePath)
                        ?: throw IllegalArgumentException("Entry '${data.uniquePath}' not found in zip file")

                    if (entry.isDirectory) {
                        throw IllegalArgumentException("Cannot load directory entry: ${data.uniquePath}")
                    }

                    // Check file size to prevent OOM (limit to 10MB for images)
                    if (entry.size <= 0L || entry.size > MAX_ZIP_IMAGE_BYTES) {
                        throw IllegalArgumentException("Image file too large or empty: ${entry.size} bytes (max 10MB)")
                    }

                    zip.getInputStream(entry).use { inputStream -> inputStream.readBytes() }
                }

                SourceFetchResult(
                    source = ImageSource(
                        source = Buffer().write(bytes),
                        fileSystem = FileSystem.SYSTEM,
                        metadata = null
                    ),
                    mimeType = mimeType,
                    dataSource = DataSource.DISK
                )
            } catch (e: Exception) {
                throw e
            }
        }
    }

    // Factory for creating ZipFileFetcher instances
    class Factory : Fetcher.Factory<ZipFileHolder> {
        override fun create(
            data: ZipFileHolder,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher? {
            return if (supports(data)) ZipFileFetcher(data, options) else null
        }
    }

    companion object {
        private const val MAX_ZIP_IMAGE_BYTES = 10L * 1024L * 1024L

        fun getMimeTypeFromExtension(path: String): String? {
            val extension = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return when (extension) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "bmp" -> "image/bmp"
                "svg" -> "image/svg+xml"
                "tiff", "tif" -> "image/tiff"
                "heic", "heif" -> "image/heic"
                "avif" -> "image/avif"
                "jxl" -> "image/jxl"
                else -> null
            }
        }

        fun supports(holder: ZipFileHolder): Boolean {
            if (holder.isFolder || holder.size <= 0L || holder.size > MAX_ZIP_IMAGE_BYTES) return false
            val ext = holder.extension.lowercase(Locale.ROOT)
            val mime = getMimeTypeFromExtension(holder.uniquePath) ?: return false
            if (mime == "image/tiff") {
                return MagickImageDecoder.canDecodeSpecialtyThumbnails(globalClass)
            }
            return ext.isNotEmpty()
        }
    }
}