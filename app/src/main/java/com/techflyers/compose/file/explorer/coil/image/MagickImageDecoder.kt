package com.techflyers.compose.file.explorer.coil.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import coil3.Extras
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.getExtra
import coil3.request.Options
import coil3.size.Dimension
import com.techflyers.compose.file.explorer.App
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType
import com.techflyers.compose.file.explorer.screen.preferences.constant.ImageDecoderMode
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.EpsPreviewExtractor
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale

/**
 * Coil [Decoder] powered by the optional on-demand ImageMagick (`libMagickWand`) engine.
 *
 * Thumbnail previews are strictly gated:
 * - Only activates when user preferences permit ImageMagick ([canUseMagickInCoil] /
 *   [canDecodeSpecialtyThumbnails]) and [MagickEngine.isInstalledFast] is true.
 * - Built-in Android/Coil formats (`png`, `jpg`, `webp`, `gif`, `heic`, `avif`, `jxl`, `svg`, `jp2`, ...)
 *   never fall back to ImageMagick during thumbnail previews.
 * - Specialty thumbnail formats are validated against binary headers in Kotlin and dimension-checked
 *   via `ping` before pixel decoding.
 * - Arbitrary-format probing (`ALLOW_ANY_FORMAT_KEY`) is restricted to explicit full-viewer requests.
 */
class MagickImageDecoder(
    private val context: Context,
    private val source: File,
    private val targetMaxDimension: Int,
    private val isThumbnail: Boolean
) : Decoder {

    override suspend fun decode(): DecodeResult? = withContext(Dispatchers.IO) {
        if (!source.isFile || !source.canRead() || source.length() <= 0L) return@withContext null
        if (isThumbnail && source.length() > MAX_THUMBNAIL_FILE_BYTES) return@withContext null
        if (!canUseMagickInCoil(context)) return@withContext null

        val isEps = EpsPreviewExtractor.isEpsFile(source)
        val magickInstalled = MagickEngine.isEngineAvailableFast(context)
        if (!magickInstalled && !isEps) return@withContext null

        if (isThumbnail) {
            if (!isEps && !canDecodeSpecialtyThumbnails(context)) return@withContext null
            val cacheFile = cacheFileFor(context, source)
            if (cacheFile.isFile && cacheFile.length() > 0L) {
                cacheFile.setLastModified(System.currentTimeMillis())
                val cached = runCatching {
                    BitmapFactory.decodeFile(cacheFile.absolutePath, BitmapFactory.Options())
                }.getOrNull()
                if (cached != null) {
                    markDecodedBackend(source, if (magickInstalled) BACKEND_MAGICK else BACKEND_BUILTIN_SW)
                    return@withContext DecodeResult(cached.asImage(), isSampled = true)
                }
                cacheFile.delete()
            }

            if (!isEps) {
                val meta = MagickEngine.pingFile(context, source) ?: return@withContext null
                if (meta.width !in 1..MAX_THUMBNAIL_SOURCE_DIM ||
                    meta.height !in 1..MAX_THUMBNAIL_SOURCE_DIM ||
                    meta.width.toLong() * meta.height.toLong() > MAX_THUMBNAIL_SOURCE_PIXELS
                ) {
                    return@withContext null
                }
            }
        }

        val decoded = MagickEngine.decodeFile(
            context = context,
            file = source,
            maxDimension = targetMaxDimension,
            frameIndex = 0,
            allowBlobFallback = !isThumbnail
        )
        if (decoded == null) {
            if (!isThumbnail) {
                val nativeErr = MagickEngine.lastErrorFor(explicitPath = source.absolutePath)
                throw MagickDecodeException(
                    nativeErr ?: if (isEps) {
                        EpsPreviewExtractor.UNSUPPORTED_VECTOR_EPS_MESSAGE
                    } else {
                        "ImageMagick could not decode ${source.name}"
                    }
                )
            }
            return@withContext null
        }

        markDecodedBackend(source, if (magickInstalled) BACKEND_MAGICK else BACKEND_BUILTIN_SW)
        val sampled = decoded.bitmap.width < decoded.originalWidth ||
            decoded.bitmap.height < decoded.originalHeight

        if (isThumbnail) {
            saveToDiskCache(cacheFileFor(context, source), decoded.bitmap)
        }
        DecodeResult(decoded.bitmap.asImage(), isSampled = sampled)
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader
        ): Decoder? {
            if (options.getExtra(BYPASS_MAGICK_KEY)) return null
            val ctx = options.context
            if (!canUseMagickInCoil(ctx)) return null

            val explicitThumb = options.getExtra(IS_THUMBNAIL_KEY)
            val allowAnyFormat = options.getExtra(ALLOW_ANY_FORMAT_KEY) && !explicitThumb
            val isThumb = explicitThumb || !allowAnyFormat

            val mime = result.mimeType?.lowercase(Locale.ROOT).orEmpty()
            val directFile = runCatching { result.source.fileOrNull()?.toFile() }.getOrNull()
            val file = directFile ?: if (
                allowAnyFormat ||
                mime in SPECIALTY_MIMES ||
                mime in EPS_MIMES
            ) {
                runCatching { result.source.file().toFile() }.getOrNull()
            } else {
                null
            } ?: return null

            val maxBytes = if (isThumb) MAX_THUMBNAIL_FILE_BYTES else MAX_MAGICK_COIL_FILE_BYTES
            if (!file.isFile || !file.canRead() || file.length() <= 0L || file.length() > maxBytes) {
                return null
            }

            val pxW = (options.size.width as? Dimension.Pixels)?.px
            val pxH = (options.size.height as? Dimension.Pixels)?.px
            val maxDim = if (isThumb) {
                listOfNotNull(pxW, pxH).maxOrNull()?.coerceIn(128, MAX_THUMBNAIL_DIM) ?: MAX_THUMBNAIL_DIM
            } else {
                maxOf(pxW ?: DEFAULT_FULL_DIM, pxH ?: DEFAULT_FULL_DIM).coerceIn(256, DEFAULT_FULL_DIM)
            }

            val ext = file.extension.lowercase(Locale.ROOT)
            val magickInstalled = MagickEngine.isEngineAvailableFast(ctx)

            if (isThumb) {
                // Never hijack or fall back on standard/built-in image formats during thumbnail loading.
                if (ext in FileMimeType.builtInThumbnailImageExtensions) return null

                val isEps = (EpsPreviewExtractor.isEpsExtension(ext) || mime in EPS_MIMES) &&
                    EpsPreviewExtractor.isEpsFile(file)
                val specialtyThumbsAllowed = canDecodeSpecialtyThumbnails(ctx)
                if (!specialtyThumbsAllowed && !isEps) return null

                val isAllowedSpecialty = ext in FileMimeType.magickThumbnailImageExtensions ||
                    (ext.isEmpty() && mime in SPECIALTY_MIMES)
                val shouldClaim = when {
                    isEps -> specialtyThumbsAllowed || canExtractEmbeddedEpsWithoutMagick(file)
                    isAllowedSpecialty && specialtyThumbsAllowed -> hasValidSpecialtyThumbnailHeader(file, ext, mime)
                    else -> false
                }
                if (!shouldClaim) return null
                if (canAndroidBoundsDecode(file, ext, mime)) return null
                return MagickImageDecoder(ctx, file, maxDim, isThumbnail = true)
            }

            // Explicit full-viewer probing mode (ALLOW_ANY_FORMAT_KEY == true)
            val isEps = EpsPreviewExtractor.isEpsFile(file) || mime in EPS_MIMES
            if (!magickInstalled && !isEps) return null
            if (canAndroidBoundsDecode(file, ext, mime)) return null
            return MagickImageDecoder(ctx, file, maxDim, isThumbnail = false)
        }

        private fun canAndroidBoundsDecode(file: File, ext: String, mime: String): Boolean {
            // SVG / JXL / AVIF / HEIC / GIF are handled by dedicated Coil decoders only when their
            // extension/MIME or binary magic genuinely matches them — never skip renamed/mismatched files!
            if (mime in DEDICATED_COIL_MIMES && matchesDedicatedCoilMimeMagic(file, mime)) return true
            if (ext in DEDICATED_COIL_EXTS && matchesDedicatedCoilMagic(file, ext)) return true
            if (Jp2CoilDecoder.hasJpeg2000Signature(file)) return true
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }
            return opts.outWidth > 0 && opts.outHeight > 0
        }

        private fun matchesDedicatedCoilMimeMagic(file: File, mime: String): Boolean = when (mime) {
            "image/gif" -> matchesDedicatedCoilMagic(file, "gif")
            "image/svg+xml" -> matchesDedicatedCoilMagic(file, "svg")
            "image/jxl" -> matchesDedicatedCoilMagic(file, "jxl")
            "image/avif", "image/heif", "image/heic" -> matchesDedicatedCoilMagic(file, "avif")
            else -> false
        }

        private fun matchesDedicatedCoilMagic(file: File, ext: String): Boolean {
            if (ext == "svg") {
                return hasSvgHeader(file)
            }
            val h = ByteArray(16)
            val n = runCatching { file.inputStream().use { it.read(h) } }.getOrDefault(0)
            if (n <= 0) return false
            return when (ext) {
                "gif" -> n >= 4 && h[0] == 'G'.code.toByte() && h[1] == 'I'.code.toByte() && h[2] == 'F'.code.toByte()
                "jxl" -> (n >= 2 && h[0] == 0xFF.toByte() && h[1] == 0x0A.toByte()) ||
                    (n >= 12 && h[4] == 'J'.code.toByte() && h[5] == 'X'.code.toByte() && h[6] == 'L'.code.toByte())
                "avif", "heif", "heic" -> n >= 12 && h[4] == 'f'.code.toByte() && h[5] == 't'.code.toByte() &&
                    h[6] == 'y'.code.toByte() && h[7] == 'p'.code.toByte()
                else -> false
            }
        }

        private fun canExtractEmbeddedEpsWithoutMagick(file: File): Boolean {
            val h = ByteArray(16)
            val n = runCatching { file.inputStream().use { it.read(h) } }.getOrDefault(0)
            if (n < 5) return false
            return h[0] == 0x25.toByte() && h[1] == 0x50.toByte() &&
                h[2] == 0x44.toByte() && h[3] == 0x46.toByte() && h[4] == 0x2D.toByte()
        }
    }

    class MagickDecodeException(message: String) : IllegalStateException(message)

    companion object {
        private const val DEFAULT_FULL_DIM = 4096
        private const val MAX_MAGICK_COIL_FILE_BYTES = 128L * 1024L * 1024L
        const val MAX_THUMBNAIL_FILE_BYTES = 32L * 1024L * 1024L
        const val MAX_THUMBNAIL_DIM = 512
        const val MAX_THUMBNAIL_SOURCE_DIM = 16384
        const val MAX_THUMBNAIL_SOURCE_PIXELS = 64_000_000L
        private const val CACHE_DIR_NAME = "magick_thumbs_v1"
        private const val MAX_CACHE_BYTES = 30L * 1024L * 1024L
        const val BACKEND_MAGICK = "MAGICK"
        const val BACKEND_BUILTIN_SW = "BUILTIN_SW"
        val IS_THUMBNAIL_KEY = Extras.Key(default = false)
        val BYPASS_MAGICK_KEY = Extras.Key(default = false)
        val ALLOW_ANY_FORMAT_KEY = Extras.Key(default = false)

        private val decodedBackendCache = LruCache<String, String>(128)

        init {
            if (App.isInitialized) {
                App.globalClass.registerTrimCallback { trimMemory() }
            }
        }

        fun trimMemory() {
            decodedBackendCache.evictAll()
        }

        fun canUseMagickInCoil(context: Context): Boolean {
            val prefs = runCatching { App.globalClass.preferencesManager }.getOrNull() ?: return false
            val mode = ImageDecoderMode.fromOrdinal(prefs.imageDecoderMode)
            if (mode == ImageDecoderMode.BUILTIN) return false
            if (mode != ImageDecoderMode.MAGICK && prefs.magickFallbackPolicy == 2) return false
            return true
        }

        fun canDecodeSpecialtyThumbnails(context: Context): Boolean {
            val prefs = runCatching { App.globalClass.preferencesManager }.getOrNull() ?: return false
            if (!prefs.magickThumbnailPreviews) return false
            if (!canUseMagickInCoil(context)) return false
            return MagickEngine.isEngineAvailableFast(context)
        }

        fun wasDecodedByMagick(filePath: String?, uri: Uri?): Boolean =
            lastDecoderBackend(filePath, uri) == BACKEND_MAGICK

        fun lastDecoderBackend(filePath: String?, uri: Uri?): String? {
            filePath?.let { path ->
                decodedBackendCache.get(path)?.let { return it }
                runCatching { File(path).canonicalPath }.getOrNull()?.let { canon ->
                    decodedBackendCache.get(canon)?.let { return it }
                }
            }
            return uri?.toString()?.let { decodedBackendCache.get(it) }
        }

        private fun markDecodedBackend(file: File, backend: String) {
            decodedBackendCache.put(file.absolutePath, backend)
            runCatching { file.canonicalPath }.getOrNull()?.let { canon ->
                decodedBackendCache.put(canon, backend)
            }
            decodedBackendCache.put(Uri.fromFile(file).toString(), backend)
        }

        internal fun hasSvgHeader(file: File): Boolean = runCatching {
            val h = ByteArray(512)
            val n = file.inputStream().use { it.read(h) }
            if (n <= 0) return@runCatching false
            val text = String(h, 0, n, Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
            text.contains("<svg", ignoreCase = true) || text.startsWith("<?xml", ignoreCase = true)
        }.getOrDefault(false)

        /**
         * Verifies that [file] carries a structurally plausible binary header for its declared
         * specialty format before passing it into native `libmagickcore`.
         */
        internal fun hasValidSpecialtyThumbnailHeader(
            file: File,
            ext: String,
            mime: String = ""
        ): Boolean {
            val len = file.length()
            if (len <= 0L) return false
            val fmt = ext.lowercase(Locale.ROOT).ifBlank { specialtyFormatFromMime(mime) ?: return false }
            val h = ByteArray(64)
            val n = runCatching { file.inputStream().use { it.read(h) } }.getOrDefault(0)
            if (n < 3) return false

            return when (fmt) {
                "psd", "psb" -> len >= 26L && n >= 6 &&
                    h[0] == '8'.code.toByte() && h[1] == 'B'.code.toByte() &&
                    h[2] == 'P'.code.toByte() && h[3] == 'S'.code.toByte() &&
                    h[4] == 0x00.toByte() && (h[5] == 0x01.toByte() || h[5] == 0x02.toByte())

                "tiff", "tif" -> len >= 8L && n >= 4 && (
                    (h[0] == 0x49.toByte() && h[1] == 0x49.toByte() &&
                        (h[2] == 0x2A.toByte() || h[2] == 0x2B.toByte()) && h[3] == 0x00.toByte()) ||
                        (h[0] == 0x4D.toByte() && h[1] == 0x4D.toByte() &&
                            h[2] == 0x00.toByte() && (h[3] == 0x2A.toByte() || h[3] == 0x2B.toByte()))
                    )

                "xcf" -> len >= 14L && n >= 9 &&
                    String(h, 0, 9, Charsets.US_ASCII) == "gimp xcf "

                "dds" -> len >= 128L && n >= 20 &&
                    h[0] == 'D'.code.toByte() && h[1] == 'D'.code.toByte() &&
                    h[2] == 'S'.code.toByte() && h[3] == ' '.code.toByte() &&
                    leInt(h, 4) == 124 &&
                    leInt(h, 12) in 1..MAX_THUMBNAIL_SOURCE_DIM &&
                    leInt(h, 16) in 1..MAX_THUMBNAIL_SOURCE_DIM

                "qoi" -> len >= 14L && n >= 14 &&
                    h[0] == 'q'.code.toByte() && h[1] == 'o'.code.toByte() &&
                    h[2] == 'i'.code.toByte() && h[3] == 'f'.code.toByte() &&
                    beInt(h, 4) in 1..MAX_THUMBNAIL_SOURCE_DIM &&
                    beInt(h, 8) in 1..MAX_THUMBNAIL_SOURCE_DIM &&
                    (h[12].toInt() and 0xFF) in 3..4 &&
                    (h[13].toInt() and 0xFF) in 0..1

                "hdr" -> len >= 16L && (
                    (n >= 10 && String(h, 0, 10, Charsets.US_ASCII) == "#?RADIANCE") ||
                        (n >= 6 && String(h, 0, 6, Charsets.US_ASCII) == "#?RGBE")
                    )

                "dpx" -> len >= 64L && n >= 4 && (
                    (h[0] == 'S'.code.toByte() && h[1] == 'D'.code.toByte() &&
                        h[2] == 'P'.code.toByte() && h[3] == 'X'.code.toByte()) ||
                        (h[0] == 'X'.code.toByte() && h[1] == 'P'.code.toByte() &&
                            h[2] == 'D'.code.toByte() && h[3] == 'S'.code.toByte())
                    )

                "fits", "fts" -> len >= 80L && n >= 9 &&
                    String(h, 0, 9, Charsets.US_ASCII) == "SIMPLE  ="

                "pbm", "pgm", "ppm", "pam", "pfm", "pnm" -> len >= 7L && n >= 3 &&
                    h[0] == 'P'.code.toByte() &&
                    (h[1] in '1'.code.toByte()..'7'.code.toByte() ||
                        h[1] == 'F'.code.toByte() || h[1] == 'f'.code.toByte()) &&
                    isAsciiWhitespace(h[2])

                "sgi" -> len >= 512L && n >= 10 &&
                    h[0] == 0x01.toByte() && h[1] == 0xDA.toByte() &&
                    (h[2].toInt() and 0xFF) in 0..1 &&
                    (h[3].toInt() and 0xFF) in 1..2 &&
                    beUShort(h, 4) in 1..3 &&
                    beUShort(h, 6) in 1..MAX_THUMBNAIL_SOURCE_DIM &&
                    beUShort(h, 8) in 1..MAX_THUMBNAIL_SOURCE_DIM

                "ico", "cur" -> len >= 22L && n >= 6 &&
                    h[0] == 0x00.toByte() && h[1] == 0x00.toByte() &&
                    (h[2] == 0x01.toByte() || h[2] == 0x02.toByte()) &&
                    h[3] == 0x00.toByte() &&
                    leUShort(h, 4).let { count -> count in 1..64 && len >= 6L + count * 16L }

                "pcx" -> len >= 128L && n >= 12 &&
                    h[0] == 0x0A.toByte() &&
                    (h[1].toInt() and 0xFF) in setOf(0, 2, 3, 4, 5) &&
                    (h[2].toInt() and 0xFF) in 0..1 &&
                    (h[3].toInt() and 0xFF) in setOf(1, 2, 4, 8) &&
                    (leUShort(h, 8) - leUShort(h, 4) + 1) in 1..MAX_THUMBNAIL_SOURCE_DIM &&
                    (leUShort(h, 10) - leUShort(h, 6) + 1) in 1..MAX_THUMBNAIL_SOURCE_DIM

                "dib" -> len >= 26L && n >= 4 && (
                    (h[0] == 'B'.code.toByte() && h[1] == 'M'.code.toByte()) ||
                        leInt(h, 0) in setOf(12, 40, 52, 56, 64, 108, 124)
                    )

                "tga" -> isValidTgaThumbnail(file, len, h, n)

                else -> false
            }
        }

        private fun isValidTgaThumbnail(file: File, len: Long, h: ByteArray, n: Int): Boolean {
            if (len < 18L || n < 18) return false
            val hasFooter = runCatching {
                val footer = ByteArray(18)
                RandomAccessFile(file, "r").use { raf ->
                    raf.seek(len - 18L)
                    raf.readFully(footer)
                }
                footer.contentEquals("TRUEVISION-XFILE.\u0000".toByteArray(Charsets.US_ASCII))
            }.getOrDefault(false)
            if (hasFooter) return true

            val idLen = h[0].toInt() and 0xFF
            val colorMapType = h[1].toInt() and 0xFF
            val imageType = h[2].toInt() and 0xFF
            if (colorMapType !in 0..1) return false
            if (imageType !in setOf(1, 2, 3, 9, 10, 11)) return false
            val colorMapLen = leUShort(h, 5)
            if (colorMapType == 0 && colorMapLen != 0) return false
            if (colorMapType == 1 && colorMapLen <= 0) return false
            val width = leUShort(h, 12)
            val height = leUShort(h, 14)
            val bpp = h[16].toInt() and 0xFF
            return width in 1..MAX_THUMBNAIL_SOURCE_DIM &&
                height in 1..MAX_THUMBNAIL_SOURCE_DIM &&
                bpp in setOf(8, 15, 16, 24, 32) &&
                len >= 18L + idLen
        }

        private fun specialtyFormatFromMime(mime: String): String? = when (mime.lowercase(Locale.ROOT)) {
            "image/tiff", "image/x-tiff" -> "tiff"
            "image/vnd.adobe.photoshop", "image/x-photoshop" -> "psd"
            "image/x-xcf" -> "xcf"
            "image/x-tga", "image/tga" -> "tga"
            "image/x-pcx" -> "pcx"
            "image/x-dds" -> "dds"
            "image/qoi" -> "qoi"
            "image/vnd.radiance" -> "hdr"
            "image/x-portable-pixmap",
            "image/x-portable-bitmap",
            "image/x-portable-graymap",
            "image/x-portable-anymap" -> "pnm"
            "image/x-sgi" -> "sgi"
            "image/x-icon", "image/vnd.microsoft.icon" -> "ico"
            "image/x-dpx" -> "dpx"
            "image/fits" -> "fits"
            else -> null
        }

        private fun isAsciiWhitespace(b: Byte): Boolean =
            b == ' '.code.toByte() || b == '\n'.code.toByte() ||
                b == '\r'.code.toByte() || b == '\t'.code.toByte()

        private fun leUShort(b: ByteArray, off: Int): Int =
            (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

        private fun beUShort(b: ByteArray, off: Int): Int =
            ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

        private fun leInt(b: ByteArray, off: Int): Int =
            (b[off].toInt() and 0xFF) or
                ((b[off + 1].toInt() and 0xFF) shl 8) or
                ((b[off + 2].toInt() and 0xFF) shl 16) or
                ((b[off + 3].toInt() and 0xFF) shl 24)

        private fun beInt(b: ByteArray, off: Int): Int =
            ((b[off].toInt() and 0xFF) shl 24) or
                ((b[off + 1].toInt() and 0xFF) shl 16) or
                ((b[off + 2].toInt() and 0xFF) shl 8) or
                (b[off + 3].toInt() and 0xFF)

        private val EPS_MIMES = setOf("application/postscript", "application/eps", "application/x-eps", "image/x-eps")

        private val DEDICATED_COIL_EXTS = setOf("svg", "jxl", "avif", "heif", "heic", "gif")
        private val DEDICATED_COIL_MIMES = setOf(
            "image/svg+xml", "image/jxl", "image/avif", "image/heif", "image/heic", "image/gif"
        )
        private val SPECIALTY_MIMES = setOf(
            "image/tiff", "image/x-tiff",
            "image/vnd.adobe.photoshop", "image/x-photoshop",
            "image/x-xcf", "image/x-tga", "image/tga",
            "image/x-pcx", "image/x-portable-pixmap",
            "image/x-portable-bitmap", "image/x-portable-graymap",
            "image/x-portable-anymap", "image/x-dds", "image/qoi",
            "image/vnd.radiance", "image/x-sgi", "image/x-dpx",
            "image/fits", "image/x-icon", "image/vnd.microsoft.icon"
        )

        private fun cacheFileFor(context: Context, source: File): File {
            val dir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
            val key = "${source.canonicalPath}|${source.length()}|${source.lastModified()}"
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(key.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            return File(dir, "$hash.png")
        }

        private fun saveToDiskCache(cacheFile: File, bitmap: Bitmap) {
            runCatching {
                val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
                FileOutputStream(tmp).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                }
                if (!tmp.renameTo(cacheFile)) {
                    tmp.delete()
                }
                trimDiskCacheIfNeeded(cacheFile.parentFile)
            }
        }

        private fun trimDiskCacheIfNeeded(dir: File?) {
            if (dir == null || !dir.isDirectory) return
            val files = dir.listFiles()?.filter { it.isFile } ?: return
            var total = files.sumOf { it.length() }
            if (total <= MAX_CACHE_BYTES) return
            val target = (MAX_CACHE_BYTES * 3L) / 4L
            for (f in files.sortedBy { it.lastModified() }) {
                if (total <= target) break
                val len = f.length()
                if (f.delete()) total -= len
            }
        }
    }
}
