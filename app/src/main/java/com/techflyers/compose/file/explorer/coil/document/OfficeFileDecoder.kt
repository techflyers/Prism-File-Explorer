package com.techflyers.compose.file.explorer.coil.document

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.Html
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.techflyers.compose.file.explorer.ebook.rtf.RtfParser
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType
import com.techflyers.compose.file.explorer.utils.LegacyOfficeParser
import com.techflyers.compose.file.explorer.utils.PptxRenderer
import com.techflyers.compose.file.explorer.utils.UniversalDocumentConverter
import com.techflyers.compose.file.explorer.utils.xlsx.XlsxPdfRenderer
import com.techflyers.compose.file.explorer.utils.xlsx.XlsxReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/**
 * Coil [Decoder] that renders first-page thumbnails for all supported office document formats
 * using the app's built-in viewers and renderers (no external LibreOffice engine required):
 *
 * - Word OOXML (`.docx`, `.docm`, `.dotx`, `.dotm`): embedded `docProps/thumbnail.*`, then
 *   [UniversalDocumentConverter.renderDocxFirstPageBitmap] (fast pure-Canvas renderer with
 *   headings, formatting, tables, and inline images), then embedded media fallback.
 * - Excel OOXML (`.xlsx`, `.xlsm`, `.xltx`, `.xltm`): [XlsxReader] + [XlsxPdfRenderer.renderFirstPageBitmap],
 *   then [UniversalDocumentConverter.renderXlsxFirstPageBitmap].
 * - PowerPoint OOXML (`.pptx`, `.pptm`, `.ppsx`, `.potx`, `.potm`): [PptxRenderer.renderFirstSlideBitmap],
 *   then [UniversalDocumentConverter.renderPptxFirstPageBitmap], then `docProps/thumbnail.*`.
 * - OpenDocument (`.odt`, `.ott`, `.ods`, `.ots`, `.odp`, `.otp`): embedded `Thumbnails/thumbnail.png`,
 *   then built-in ODT/ODS/ODP XML renderers.
 * - Rich Text (`.rtf`, `.rtx`): [RtfParser] + [UniversalDocumentConverter.renderTextPageBitmap].
 * - Legacy Binary Office (`.doc`, `.dot`, `.xls`, `.xlt`, `.ppt`, `.pps`, `.pot`):
 *   [LegacyOfficeParser] OLE2/CFB extractors + built-in page/table/slide Canvas renderers.
 *
 * Rendered thumbnails are cached on disk as compact JPEGs (`office_thumbs_v2`, 30 MB LRU cap)
 * keyed by `(canonicalPath, fileSize, lastModified)` so scrolling is instant after first render.
 */
class OfficeFileDecoder(
    private val context: Context,
    private val source: File,
    private val targetWidth: Int
) : Decoder {

    override suspend fun decode(): DecodeResult? = withContext(Dispatchers.IO) {
        if (!source.exists() || !source.isFile) return@withContext null
        val fileLen = source.length()
        if (fileLen <= 0L || fileLen > MAX_OFFICE_FILE_BYTES) return@withContext null

        purgeLegacyCacheOnce(context)

        val cacheFile = cacheFileFor(context, source)
        if (cacheFile.exists() && cacheFile.length() > 0L) {
            cacheFile.setLastModified(System.currentTimeMillis())
            val cached = runCatching { BitmapFactory.decodeFile(cacheFile.absolutePath) }.getOrNull()
            if (cached != null && !isVisuallyBlank(cached)) {
                return@withContext DecodeResult(cached.asImage(), isSampled = true)
            } else {
                cached?.recycle()
                runCatching { cacheFile.delete() }
            }
        }

        val ext = source.extension.lowercase()
        val width = targetWidth.coerceIn(240, 512)
        val bitmap = renderOfficeThumbnail(source, ext, width) ?: return@withContext null
        if (isVisuallyBlank(bitmap)) {
            bitmap.recycle()
            return@withContext null
        }

        saveToDiskCache(cacheFile, bitmap)
        DecodeResult(bitmap.asImage(), isSampled = true)
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader
        ): Decoder? {
            val file = runCatching { result.source.file().toFile() }.getOrNull() ?: return null
            val ext = file.extension.lowercase()
            if (file.exists() && ext in FileMimeType.officeThumbnailFileType) {
                return OfficeFileDecoder(
                    context = options.context,
                    source = file,
                    targetWidth = DEFAULT_THUMB_WIDTH
                )
            }
            return null
        }
    }

    companion object {
        private const val DEFAULT_THUMB_WIDTH = 480
        private const val MAX_OFFICE_FILE_BYTES = 50L * 1024L * 1024L
        private const val LEGACY_CACHE_DIR_NAME = "office_thumbs_v1"
        private const val CACHE_DIR_NAME = "office_thumbs_v2"
        private const val MAX_CACHE_BYTES = 30L * 1024L * 1024L
        private const val CACHE_VERSION = "v2"

        private val legacyCachePurged = AtomicBoolean(false)

        private val imageEntryRegex = Regex(
            """(word|ppt|xl)/media/.+\.(png|jpe?g|webp|gif)$""",
            RegexOption.IGNORE_CASE
        )

        private val docPropsThumbnailNames = listOf(
            "docProps/thumbnail.jpeg",
            "docProps/thumbnail.jpg",
            "docProps/thumbnail.png",
            "docProps/thumbnail.webp"
        )

        private fun purgeLegacyCacheOnce(context: Context) {
            if (legacyCachePurged.compareAndSet(false, true)) {
                runCatching {
                    val oldDir = File(context.cacheDir, LEGACY_CACHE_DIR_NAME)
                    if (oldDir.exists()) oldDir.deleteRecursively()
                }
            }
        }

        private fun renderOfficeThumbnail(
            source: File,
            ext: String,
            targetWidth: Int
        ): Bitmap? {
            return when (ext) {
                "docx", "docm", "dotx", "dotm" -> renderDocx(source, targetWidth)
                "xlsx", "xlsm", "xltx", "xltm" -> renderXlsx(source, targetWidth)
                "pptx", "pptm", "ppsx", "potx", "potm" -> renderPptx(source, targetWidth)
                "odt", "ott" -> renderOdt(source, targetWidth)
                "ods", "ots" -> renderOds(source, targetWidth)
                "odp", "otp" -> renderOdp(source, targetWidth)
                "rtf", "rtx" -> renderRtf(source, targetWidth)
                "doc", "dot" -> renderLegacyDoc(source, targetWidth)
                "xls", "xlt" -> renderLegacyXls(source, targetWidth)
                "ppt", "pps", "pot" -> renderLegacyPpt(source, targetWidth)
                else -> extractFirstEmbeddedImage(source)
            }
        }

        private fun renderDocx(source: File, targetWidth: Int): Bitmap? {
            // Fast path: if Word saved a non-blank package thumbnail, decode it directly.
            extractZipThumbnail(source, docPropsThumbnailNames, targetWidth)?.let { bmp ->
                if (!isVisuallyBlank(bmp)) return bmp
                bmp.recycle()
            }

            val bytes = runCatching { source.readBytes() }.getOrNull() ?: return null
            // Built-in Canvas renderer (headings, styled runs, tables, inline images).
            // Avoids detached offscreen WebView.draw() which paints blank frames on Android.
            UniversalDocumentConverter.renderDocxFirstPageBitmap(bytes, targetWidth)?.let { bmp ->
                if (!isVisuallyBlank(bmp)) return bmp
                bmp.recycle()
            }
            return extractFirstEmbeddedImage(source)
        }

        private fun renderXlsx(source: File, targetWidth: Int): Bitmap? {
            val bytes = runCatching { source.readBytes() }.getOrNull() ?: return null
            // Primary built-in XLSX viewer: styled XlsxReader + XlsxPainter.
            val styled = runCatching {
                val wb = XlsxReader.read(bytes)
                XlsxPdfRenderer.renderFirstPageBitmap(wb, targetWidth)
            }.getOrNull()
            if (styled != null) {
                if (!isVisuallyBlank(styled)) return styled
                styled.recycle()
            }

            // Fallback: SpreadsheetParser + UniversalDocumentConverter table renderer.
            UniversalDocumentConverter.renderXlsxFirstPageBitmap(bytes, targetWidth)?.let { bmp ->
                if (!isVisuallyBlank(bmp)) return bmp
                bmp.recycle()
            }
            extractZipThumbnail(source, docPropsThumbnailNames, targetWidth)?.let { return it }
            return extractFirstEmbeddedImage(source)
        }

        private fun renderPptx(source: File, targetWidth: Int): Bitmap? {
            val bytes = runCatching { source.readBytes() }.getOrNull() ?: return null
            // Primary built-in PPTX viewer: PptxRenderer drawing slide 1 shapes/theme/tables/media.
            val slide = runCatching {
                PptxRenderer.renderFirstSlideBitmap(bytes, targetWidth)
            }.getOrNull()
            if (slide != null) {
                if (!isVisuallyBlank(slide)) return slide
                slide.recycle()
            }

            extractZipThumbnail(source, docPropsThumbnailNames, targetWidth)?.let { return it }
            UniversalDocumentConverter.renderPptxFirstPageBitmap(bytes, targetWidth)?.let { return it }
            return extractFirstEmbeddedImage(source)
        }

        private fun renderOdt(source: File, targetWidth: Int): Bitmap? {
            extractZipThumbnail(source, listOf("Thumbnails/thumbnail.png", "Thumbnails/thumbnail.jpeg"), targetWidth)
                ?.let { return it }
            val bytes = runCatching { source.readBytes() }.getOrNull() ?: return null
            return UniversalDocumentConverter.renderOdtFirstPageBitmap(bytes, targetWidth)
        }

        private fun renderOds(source: File, targetWidth: Int): Bitmap? {
            extractZipThumbnail(source, listOf("Thumbnails/thumbnail.png", "Thumbnails/thumbnail.jpeg"), targetWidth)
                ?.let { return it }
            val bytes = runCatching { source.readBytes() }.getOrNull() ?: return null
            val preview = runCatching { LegacyOfficeParser.extractOdsPreview(bytes) }.getOrNull() ?: return null
            return UniversalDocumentConverter.renderTablePageBitmap(preview.sheetName, preview.rows, targetWidth)
        }

        private fun renderOdp(source: File, targetWidth: Int): Bitmap? {
            extractZipThumbnail(source, listOf("Thumbnails/thumbnail.png", "Thumbnails/thumbnail.jpeg"), targetWidth)
                ?.let { return it }
            val bytes = runCatching { source.readBytes() }.getOrNull() ?: return null
            val preview = runCatching { LegacyOfficeParser.extractOdpPreview(bytes) }.getOrNull() ?: return null
            val img = preview.embeddedImageBytes?.let { decodeSampledBitmap(it, targetWidth) }
            val result = UniversalDocumentConverter.renderSlidePageBitmap(preview.title, preview.lines, img, targetWidth)
            img?.recycle()
            return result
        }

        private fun renderRtf(source: File, targetWidth: Int): Bitmap? {
            val book = runCatching { RtfParser.parse(source) }.getOrNull() ?: return null
            val firstChapterHtml = book.chapters.firstOrNull()?.htmlContent.orEmpty()
            val plain = Html.fromHtml(firstChapterHtml, Html.FROM_HTML_MODE_COMPACT).toString()
            val paragraphs = plain.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.take(35)
            if (paragraphs.isNotEmpty()) {
                return UniversalDocumentConverter.renderTextPageBitmap(null, paragraphs, targetWidth)
            }
            return book.coverBytes?.let { decodeSampledBitmap(it, targetWidth) }
        }

        private fun renderLegacyDoc(source: File, targetWidth: Int): Bitmap? {
            val bytes = runCatching { source.readBytes() }.getOrNull() ?: return null
            val paragraphs = runCatching { LegacyOfficeParser.extractDocParagraphs(bytes) }.getOrDefault(emptyList())
            if (paragraphs.isEmpty()) return null
            return UniversalDocumentConverter.renderTextPageBitmap(null, paragraphs, targetWidth)
        }

        private fun renderLegacyXls(source: File, targetWidth: Int): Bitmap? {
            val bytes = runCatching { source.readBytes() }.getOrNull() ?: return null
            val preview = runCatching { LegacyOfficeParser.extractXlsPreview(bytes) }.getOrNull() ?: return null
            return UniversalDocumentConverter.renderTablePageBitmap(preview.sheetName, preview.rows, targetWidth)
        }

        private fun renderLegacyPpt(source: File, targetWidth: Int): Bitmap? {
            val bytes = runCatching { source.readBytes() }.getOrNull() ?: return null
            val preview = runCatching { LegacyOfficeParser.extractPptPreview(bytes) }.getOrNull() ?: return null
            val img = preview.embeddedImageBytes?.let { decodeSampledBitmap(it, targetWidth) }
            val result = UniversalDocumentConverter.renderSlidePageBitmap(preview.title, preview.lines, img, targetWidth)
            img?.recycle()
            return result
        }

        /**
         * Samples a 16x16 grid of pixels to detect completely solid/blank bitmaps so we never
         * display or cache an empty white square.
         */
        private fun isVisuallyBlank(bitmap: Bitmap): Boolean {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return true
            val first = bitmap.getPixel(0, 0)
            val stepX = (bitmap.width / 16).coerceAtLeast(1)
            val stepY = (bitmap.height / 16).coerceAtLeast(1)
            var y = 0
            while (y < bitmap.height) {
                var x = 0
                while (x < bitmap.width) {
                    if (bitmap.getPixel(x, y) != first) return false
                    x += stepX
                }
                y += stepY
            }
            return true
        }

        private fun extractZipThumbnail(
            file: File,
            candidateNames: List<String>,
            targetWidth: Int
        ): Bitmap? {
            return runCatching {
                ZipFile(file).use { zip ->
                    for (name in candidateNames) {
                        val entry = zip.getEntry(name) ?: continue
                        val bytes = zip.getInputStream(entry).use { it.readBytes() }
                        val bmp = decodeSampledBitmap(bytes, targetWidth)
                        if (bmp != null) return@use bmp
                    }
                    null
                }
            }.getOrNull()
        }

        fun extractFirstEmbeddedImage(file: File): Bitmap? {
            return try {
                ZipFile(file).use { zip ->
                    val entry = zip.entries().asSequence()
                        .firstOrNull { !it.isDirectory && imageEntryRegex.matches(it.name) }
                        ?: return null
                    val bytes = zip.getInputStream(entry).use { it.readBytes() }
                    decodeSampledBitmap(bytes, DEFAULT_THUMB_WIDTH)
                }
            } catch (_: Exception) {
                null
            }
        }

        private fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            while ((w / sample) > maxDim * 2 || (h / sample) > maxDim * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }

        private fun cacheFileFor(context: Context, source: File): File {
            val dir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
            val key = "${source.canonicalPath}|${source.length()}|${source.lastModified()}|$CACHE_VERSION"
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(key.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            return File(dir, "$hash.jpg")
        }

        private fun saveToDiskCache(cacheFile: File, bitmap: Bitmap) {
            runCatching {
                val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
                FileOutputStream(tmp).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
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
