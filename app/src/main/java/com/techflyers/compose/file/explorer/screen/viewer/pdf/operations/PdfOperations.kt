package com.techflyers.compose.file.explorer.screen.viewer.pdf.operations

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.pdf.PdfRect
import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Font
import com.artifex.mupdf.fitz.Image
import com.artifex.mupdf.fitz.Outline
import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFGraftMap
import com.artifex.mupdf.fitz.PDFObject
import com.artifex.mupdf.fitz.PDFPage
import com.artifex.mupdf.fitz.Pixmap
import com.artifex.mupdf.fitz.Quad
import com.artifex.mupdf.fitz.Rect
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.artifex.mupdf.fitz.StructuredText
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PlatformPdf
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickEngine
import com.techflyers.compose.file.explorer.screen.viewer.pdf.core.MuPdfEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class PdfStrokePoint(val x: Float, val y: Float)

data class PdfStrokeItem(
    val points: List<PdfStrokePoint>,
    val colorArgb: Int,
    val strokeWidth: Float
)

enum class AnnotationType {
    HIGHLIGHT,
    UNDERLINE,
    STRIKETHROUGH
}

data class PdfAnnotationItem(
    val type: AnnotationType,
    val bounds: List<PdfRect>,
    val colorArgb: Int
)

enum class CompressionLevel(val title: String, val targetDpi: Int, val jpegQuality: Int) {
    HIGH("High Compression (Smallest size)", 120, 58),
    RECOMMENDED("Recommended (Balanced)", 150, 72),
    LOW("Low Compression (High quality)", 200, 82)
}

enum class PageNumberAlign { LEFT, CENTER, RIGHT }

/** One table-of-contents entry; [pageIndex] is zero-based, or -1 if the entry points nowhere. */
data class PdfOutlineItem(val title: String, val pageIndex: Int, val level: Int)

/** One annotation summary shown inside the Contents/Bookmarks/Annotations sheet. */
data class PdfAnnotationEntry(
    val pageIndex: Int,
    val typeLabel: String,
    val previewText: String = "",
    val colorArgb: Int? = null
)

enum class TargetImageFormat(val extension: String, val mimeType: String, val compressFormat: Bitmap.CompressFormat) {
    JPEG("jpg", "image/jpeg", Bitmap.CompressFormat.JPEG),
    PNG("png", "image/png", Bitmap.CompressFormat.PNG),
    WEBP("webp", "image/webp", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP)
}

data class ImageConvertResult(
    val success: Boolean,
    val requiresMagickEngine: Boolean = false,
    val message: String? = null
)

object PdfOperations {

    private const val TAG = "PdfOperations"

    private data class PdfPageBounds(
        val originX: Float,
        val originY: Float,
        val width: Float,
        val height: Float
    )

    /**
     * Apply highlights, underlines, and strikethroughs to [targetPdfFile] using native MuPDF
     * annotations with synthesized appearance streams so they render consistently across viewers.
     */
    suspend fun applyAnnotations(
        context: Context,
        targetPdfFile: File,
        annotations: List<PdfAnnotationItem>
    ): Boolean = withContext(Dispatchers.IO) {
        if (annotations.isEmpty()) return@withContext true
        val tempOut = File(targetPdfFile.parentFile, "${targetPdfFile.name}.tmp_${System.currentTimeMillis()}")
        try {
            MuPdfEngine.usePdfDocument(targetPdfFile) { doc ->
                val pageCount = doc.countPages()
                val annotationsByPage = annotations.flatMap { item ->
                    item.bounds.map { rect -> rect to item }
                }.groupBy { it.first.pageNum }

                for ((pageNum, items) in annotationsByPage) {
                    if (pageNum !in 0 until pageCount) continue
                    val page = doc.loadPage(pageNum) as? PDFPage ?: continue
                    try {
                        for ((rect, annotation) in items) {
                            val annotType = when (annotation.type) {
                                AnnotationType.HIGHLIGHT -> PDFAnnotation.TYPE_HIGHLIGHT
                                AnnotationType.UNDERLINE -> PDFAnnotation.TYPE_UNDERLINE
                                AnnotationType.STRIKETHROUGH -> PDFAnnotation.TYPE_STRIKE_OUT
                            }
                            val annot = page.createAnnotation(annotType)
                            try {
                                val c = AndroidColor.valueOf(annotation.colorArgb)
                                annot.addQuadPoint(
                                    Quad(
                                        rect.left, rect.top,
                                        rect.right, rect.top,
                                        rect.left, rect.bottom,
                                        rect.right, rect.bottom
                                    )
                                )
                                annot.setColor(floatArrayOf(c.red(), c.green(), c.blue()))
                                annot.setOpacity(
                                    if (annotation.type == AnnotationType.HIGHLIGHT) 0.38f else 0.95f
                                )
                                annot.update()
                            } finally {
                                try { annot.destroy() } catch (_: Throwable) {}
                            }
                        }
                        page.update()
                    } finally {
                        try { page.destroy() } catch (_: Throwable) {}
                    }
                }
                doc.save(tempOut.absolutePath, "compress")
            }
            replaceAtomically(tempOut, targetPdfFile)
        } catch (e: Exception) {
            Log.e(TAG, "applyAnnotations error", e)
            tempOut.delete()
            false
        }
    }

    /**
     * Compress PDF by downsampling/recompressing embedded raster images at [level.targetDpi]
     * while preserving selectable vector text, fonts, and annotations, followed by MuPDF stream compaction.
     */
    suspend fun compressPdf(
        context: Context,
        sourceUri: Uri,
        destinationFile: File,
        level: CompressionLevel,
        grayscaleScan: Boolean = false,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val sourceSize = querySourceSize(context, sourceUri)
            MuPdfEngine.usePdfDocument(context, sourceUri) { doc ->
                val root = doc.getTrailer().get("Root")
                if (!root.isNull && root.isDictionary) {
                    root.delete("PieceInfo")
                }

                val total = doc.countPages()
                val visitedXrefs = HashSet<Int>()

                for (i in 0 until total) {
                    val pageObj = doc.findPage(i)
                    if (!pageObj.isNull && pageObj.isDictionary) {
                        pageObj.delete("PieceInfo")
                        pageObj.delete("Thumb")
                    }
                    val box = readPageBox(pageObj)
                    val maxWidthPx = (box.width / 72f * level.targetDpi).roundToInt().coerceAtLeast(1)
                    val maxHeightPx = (box.height / 72f * level.targetDpi).roundToInt().coerceAtLeast(1)

                    val resources = pageObj.getInheritable("Resources")
                    if (!resources.isNull && resources.isDictionary) {
                        compressResourcesImages(
                            doc = doc,
                            resources = resources,
                            maxWidthPx = maxWidthPx,
                            maxHeightPx = maxHeightPx,
                            jpegQuality = level.jpegQuality,
                            grayscaleScan = grayscaleScan,
                            visitedXrefs = visitedXrefs
                        )
                    }
                    onProgress?.invoke(i + 1, total)
                }

                doc.save(
                    destinationFile.absolutePath,
                    "compress,compress-images,compress-fonts,garbage=deduplicate,objstms"
                )
            }
            if (!grayscaleScan && sourceSize > 0L && destinationFile.exists() && destinationFile.length() > sourceSize) {
                if (copySourceToFile(context, sourceUri, destinationFile)) {
                    return@withContext destinationFile.exists() && destinationFile.length() > 0L
                }
            }
            destinationFile.exists() && destinationFile.length() > 0L
        } catch (e: Exception) {
            Log.e(TAG, "compressPdf error", e)
            destinationFile.delete()
            false
        }
    }

    private fun compressResourcesImages(
        doc: PDFDocument,
        resources: PDFObject,
        maxWidthPx: Int,
        maxHeightPx: Int,
        jpegQuality: Int,
        grayscaleScan: Boolean,
        visitedXrefs: MutableSet<Int>
    ) {
        val xobjDict = resources.get("XObject")
        if (xobjDict.isNull || !xobjDict.isDictionary) return

        val keys = ArrayList<String>(xobjDict.size())
        for (k in xobjDict) {
            k.asName()?.let { keys.add(it) }
        }

        for (key in keys) {
            val obj = xobjDict.get(key)
            if (obj.isNull) continue
            val xref = if (obj.isIndirect) obj.asIndirect() else 0
            if (xref != 0 && !visitedXrefs.add(xref)) continue

            val subtype = obj.get("Subtype").let { if (!it.isNull && it.isName) it.asName() else null }
            when (subtype) {
                "Form" -> {
                    if (obj.isDictionary) {
                        obj.delete("PieceInfo")
                    }
                    val nested = obj.get("Resources")
                    if (!nested.isNull && nested.isDictionary) {
                        compressResourcesImages(
                            doc = doc,
                            resources = nested,
                            maxWidthPx = maxWidthPx,
                            maxHeightPx = maxHeightPx,
                            jpegQuality = jpegQuality,
                            grayscaleScan = grayscaleScan,
                            visitedXrefs = visitedXrefs
                        )
                    }
                }

                "Image" -> {
                    val isMask = obj.get("ImageMask").let { !it.isNull && it.isBoolean && it.asBoolean() }
                    if (isMask || !obj.get("SMask").isNull || !obj.get("Mask").isNull) continue

                    val origW = obj.get("Width").let { if (!it.isNull && it.isNumber) it.asInteger() else 0 }
                    val origH = obj.get("Height").let { if (!it.isNull && it.isNumber) it.asInteger() else 0 }
                    if (origW < 64 || origH < 64) continue

                    val declaredLength = obj.get("Length").let { if (!it.isNull && it.isNumber) it.asInteger() else 0 }
                    val originalStreamLen = if (declaredLength > 0) {
                        declaredLength
                    } else {
                        runCatching { obj.readRawStream()?.size ?: 0 }.getOrDefault(0)
                    }
                    var decoded: Bitmap? = null
                    var working: Bitmap? = null
                    try {
                        decoded = decodePdfImageToOpaqueBitmap(doc, obj, maxWidthPx, maxHeightPx) ?: continue

                        val scale = min(
                            1f,
                            min(maxWidthPx.toFloat() / decoded.width, maxHeightPx.toFloat() / decoded.height)
                        )
                        val targetW = (decoded.width * scale).roundToInt().coerceAtLeast(1)
                        val targetH = (decoded.height * scale).roundToInt().coerceAtLeast(1)

                        working = if (scale < 0.98f) {
                            Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
                        } else {
                            decoded
                        }

                        if (grayscaleScan) {
                            val grayBitmap = applyGrayscaleScanClean(working)
                            if (working !== decoded) working.recycle()
                            working = grayBitmap
                        }

                        val jpegOut = ByteArrayOutputStream()
                        working.compress(Bitmap.CompressFormat.JPEG, jpegQuality, jpegOut)
                        val jpegBytes = jpegOut.toByteArray()

                        if (jpegBytes.isNotEmpty() && (grayscaleScan || originalStreamLen <= 0 || jpegBytes.size < originalStreamLen)) {
                            if (obj.isIndirect) {
                                replaceIndirectImageWithJpeg(
                                    doc = doc,
                                    imgObj = obj,
                                    width = working.width,
                                    height = working.height,
                                    jpegBytes = jpegBytes
                                )
                            } else {
                                val replacementImage = Image(jpegBytes)
                                try {
                                    val newObj = doc.addImage(replacementImage)
                                    if (newObj.isIndirect) {
                                        visitedXrefs.add(newObj.asIndirect())
                                    }
                                    xobjDict.put(key, newObj)
                                } finally {
                                    try { replacementImage.destroy() } catch (_: Throwable) {}
                                }
                            }
                        }
                    } catch (oom: OutOfMemoryError) {
                        Log.w(TAG, "Skipping oversized PDF image due to OOM (${origW}x$origH)", oom)
                    } finally {
                        if (working != null && working !== decoded) {
                            working.recycle()
                        }
                        decoded?.recycle()
                    }
                }
            }
        }
    }

    private fun replaceIndirectImageWithJpeg(
        doc: PDFDocument,
        imgObj: PDFObject,
        width: Int,
        height: Int,
        jpegBytes: ByteArray
    ) {
        val newDict = doc.newDictionary()
        newDict.put("Type", doc.newName("XObject"))
        newDict.put("Subtype", doc.newName("Image"))
        newDict.put("Width", width)
        newDict.put("Height", height)
        newDict.put("BitsPerComponent", 8)
        newDict.put("ColorSpace", doc.newName("DeviceRGB"))
        newDict.put("Filter", doc.newName("DCTDecode"))
        newDict.put("Length", jpegBytes.size)
        for (key in arrayOf("OC", "Interpolate", "Intent")) {
            val value = imgObj.get(key)
            if (!value.isNull) newDict.put(key, value)
        }
        imgObj.writeObject(newDict)

        val streamBuf = Buffer(jpegBytes.size)
        try {
            streamBuf.writeBytes(jpegBytes)
            imgObj.writeRawStream(streamBuf)
        } finally {
            try { streamBuf.destroy() } catch (_: Throwable) {}
        }
    }

    private fun querySourceSize(context: Context, sourceUri: Uri): Long {
        if (sourceUri.scheme == "file") {
            val path = sourceUri.path
            if (!path.isNullOrEmpty()) {
                val f = File(path)
                if (f.exists()) return f.length()
            }
        }
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(sourceUri, "r")?.use { it.length } ?: -1L
        }.getOrDefault(-1L)
    }

    private fun copySourceToFile(context: Context, sourceUri: Uri, destinationFile: File): Boolean {
        if (sourceUri.scheme == "file") {
            val srcPath = sourceUri.path
            if (!srcPath.isNullOrEmpty()) {
                val sameTarget = runCatching {
                    File(srcPath).canonicalPath == destinationFile.canonicalPath
                }.getOrDefault(false)
                if (sameTarget) return false
            }
        }
        val tempOrig = File(destinationFile.parentFile, "${destinationFile.name}.orig_${System.currentTimeMillis()}")
        return try {
            val copied = if (sourceUri.scheme == "file" && !sourceUri.path.isNullOrEmpty()) {
                File(sourceUri.path!!).inputStream().use { input ->
                    FileOutputStream(tempOrig).use { output -> input.copyTo(output) }
                }
                true
            } else {
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(tempOrig).use { output -> input.copyTo(output) }
                    true
                } ?: false
            }
            if (!copied) {
                tempOrig.delete()
                false
            } else {
                replaceAtomically(tempOrig, destinationFile)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to restore original PDF after size check", e)
            tempOrig.delete()
            false
        }
    }

    private fun decodePdfImageToOpaqueBitmap(
        doc: PDFDocument,
        imgObj: PDFObject,
        maxWidthPx: Int,
        maxHeightPx: Int
    ): Bitmap? {
        // Fast path: decode standard RGB/Grayscale JPEG streams with power-of-2 subsampling
        // so large scans don't allocate unnecessary full-size intermediate buffers.
        tryDecodeStandardJpeg(imgObj, maxWidthPx, maxHeightPx)?.let { return it }

        var image: Image? = null
        var pixmap: Pixmap? = null
        var rgbPixmap: Pixmap? = null
        var bmp: Bitmap? = null
        return try {
            image = doc.loadImage(imgObj)
            pixmap = image.toPixmap()
            if (pixmap.alpha) return null

            // Identity, not isRGB: ICC-tagged RGB (e.g. Adobe RGB) must be converted to DeviceRGB.
            val alreadyRgb = pixmap.colorSpace === ColorSpace.DeviceRGB && pixmap.numberOfComponents == 3
            rgbPixmap = if (alreadyRgb) {
                pixmap
            } else {
                pixmap.convertToColorSpace(ColorSpace.DeviceRGB, null, null, 0, false)
            }

            val w = rgbPixmap.width
            val h = rgbPixmap.height
            val stride = rgbPixmap.stride
            val samples = rgbPixmap.samples

            if (rgbPixmap !== pixmap) {
                try { rgbPixmap.destroy() } catch (_: Throwable) {}
            }
            rgbPixmap = null
            try { pixmap.destroy() } catch (_: Throwable) {}
            pixmap = null
            try { image.destroy() } catch (_: Throwable) {}
            image = null

            require(w > 0 && h > 0 && stride >= w * 3) {
                "Invalid RGB pixmap dimensions: ${w}x$h stride=$stride"
            }
            val requiredBytes = (h - 1) * stride + w * 3
            require(samples.size >= requiredBytes) {
                "Sample buffer too small: ${samples.size} < $requiredBytes"
            }

            bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.setHasAlpha(false)
            val rowPixels = IntArray(w)
            for (y in 0 until h) {
                rgbRowToArgbPixels(samples, y * stride, w, rowPixels)
                bmp.setPixels(rowPixels, 0, w, 0, y, w, 1)
            }
            val result = bmp
            bmp = null
            result
        } catch (oom: OutOfMemoryError) {
            Log.w(TAG, "Skipping oversized PDF image due to OOM", oom)
            null
        } catch (e: Exception) {
            Log.w(TAG, "Failed to decode PDF image for compression", e)
            null
        } finally {
            bmp?.recycle()
            if (rgbPixmap != null && rgbPixmap !== pixmap) {
                try { rgbPixmap.destroy() } catch (_: Throwable) {}
            }
            try { pixmap?.destroy() } catch (_: Throwable) {}
            try { image?.destroy() } catch (_: Throwable) {}
        }
    }

    private fun tryDecodeStandardJpeg(
        imgObj: PDFObject,
        maxWidthPx: Int,
        maxHeightPx: Int
    ): Bitmap? {
        val filterObj = imgObj.get("Filter")
        val isJpeg = when {
            filterObj.isNull -> false
            filterObj.isName -> filterObj.asName() == "DCTDecode"
            filterObj.isArray && filterObj.size() == 1 -> filterObj.get(0).let { !it.isNull && it.isName && it.asName() == "DCTDecode" }
            else -> false
        }
        if (!isJpeg || !imgObj.get("Decode").isNull) return null

        val csObj = imgObj.get("ColorSpace")
        val csName = if (!csObj.isNull && csObj.isName) csObj.asName() else null
        if (csName != "DeviceRGB" && csName != "DeviceGray") return null

        return try {
            val raw = imgObj.readRawStream() ?: return null
            if (raw.isEmpty()) return null
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, boundsOpts)
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

            var sampleSize = 1
            while ((boundsOpts.outWidth / (sampleSize * 2)) >= maxWidthPx &&
                (boundsOpts.outHeight / (sampleSize * 2)) >= maxHeightPx
            ) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, decodeOpts)?.apply {
                setHasAlpha(false)
            }
        } catch (oom: OutOfMemoryError) {
            Log.w(TAG, "JPEG fast-path OOM, skipping fast path", oom)
            null
        } catch (e: Exception) {
            Log.w(TAG, "JPEG fast-path decode failed, falling back to MuPDF", e)
            null
        }
    }

    internal fun rgbRowToArgbPixels(
        samples: ByteArray,
        rowOffset: Int,
        width: Int,
        dest: IntArray
    ) {
        require(width > 0 && rowOffset >= 0 && dest.size >= width) {
            "Invalid RGB row conversion args: width=$width rowOffset=$rowOffset dest=${dest.size}"
        }
        require(samples.size >= rowOffset + width * 3) {
            "Sample buffer too small for row: ${samples.size} < ${rowOffset + width * 3}"
        }
        var inIdx = rowOffset
        for (x in 0 until width) {
            val r = samples[inIdx].toInt() and 0xFF
            val g = samples[inIdx + 1].toInt() and 0xFF
            val b = samples[inIdx + 2].toInt() and 0xFF
            dest[x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            inIdx += 3
        }
    }

    internal fun applyGrayscaleScanClean(source: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val grayMatrix = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.25f
        val translate = (-0.5f * contrast + 0.5f + 0.06f) * 255f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        grayMatrix.postConcat(contrastMatrix)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(grayMatrix)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }

    /**
     * Render each PDF page to an image file (JPEG / PNG / WEBP) at the target DPI.
     */
    private fun saveRasterPageBitmap(
        outDir: File,
        pageIndex: Int,
        bitmap: Bitmap,
        format: TargetImageFormat,
        quality: Int
    ): File {
        val file = File(outDir, "page_${pageIndex + 1}.${format.extension}")
        try {
            FileOutputStream(file).use { out ->
                bitmap.compress(format.compressFormat, quality.coerceIn(10, 100), out)
            }
        } finally {
            bitmap.recycle()
        }
        return file
    }

    suspend fun rasterizePdf(
        context: Context,
        sourceUri: Uri,
        format: TargetImageFormat,
        dpi: Int = 150,
        quality: Int = 90,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): List<File> = withContext(Dispatchers.IO) {
        val outDir = File(context.cacheDir, "pdf_raster_${System.currentTimeMillis()}").apply { mkdirs() }
        val outputFiles = mutableListOf<File>()
        val scale = dpi / 72f

        val renderedWithPlatform = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            runCatching {
                val pfd = context.contentResolver.openFileDescriptor(sourceUri, "r") ?: return@runCatching false
                pfd.use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        val total = renderer.pageCount
                        for (i in 0 until total) {
                            renderer.openPage(i).use { page ->
                                val w = (page.width * scale).toInt().coerceAtLeast(1)
                                val h = (page.height * scale).toInt().coerceAtLeast(1)
                                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                bitmap.eraseColor(AndroidColor.WHITE)
                                PlatformPdf.renderPageBitmap(page, bitmap)
                                outputFiles.add(saveRasterPageBitmap(outDir, i, bitmap, format, quality))
                            }
                            onProgress?.invoke(i + 1, total)
                        }
                    }
                }
                outputFiles.isNotEmpty()
            }.getOrElse { err ->
                Log.w(TAG, "Platform rasterizePdf failed, falling back to MuPDF", err)
                outputFiles.forEach { runCatching { it.delete() } }
                outputFiles.clear()
                false
            }
        } else {
            false
        }

        if (!renderedWithPlatform) {
            try {
                MuPdfEngine.useDocument(context, sourceUri) { doc ->
                    if (doc.needsPassword()) return@useDocument
                    val total = doc.countPages()
                    for (i in 0 until total) {
                        val page = doc.loadPage(i)
                        val targetW = try {
                            val b = page.bounds
                            ((b.x1 - b.x0) * scale).toInt().coerceAtLeast(1)
                        } finally {
                            try { page.destroy() } catch (_: Throwable) {}
                        }
                        val bitmap = MuPdfEngine.renderPageBitmap(doc, i, targetWidth = targetW)
                        outputFiles.add(saveRasterPageBitmap(outDir, i, bitmap, format, quality))
                        onProgress?.invoke(i + 1, total)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "rasterizePdf error", e)
                outputFiles.forEach { runCatching { it.delete() } }
                outputFiles.clear()
            }
        }

        if (outputFiles.isEmpty()) {
            outDir.deleteRecursively()
        }
        outputFiles
    }

    /**
     * Merge multiple PDF files into [destinationFile] while preserving vector text and shared resources.
     */
    suspend fun mergePdfs(
        sourceFiles: List<File>,
        destinationFile: File
    ): Boolean = withContext(Dispatchers.IO) {
        if (sourceFiles.isEmpty()) return@withContext false
        MuPdfEngine.ensureInit()
        val outputDoc = PDFDocument()
        try {
            for (srcFile in sourceFiles) {
                MuPdfEngine.usePdfDocument(srcFile) { srcDoc ->
                    val graftMap: PDFGraftMap = outputDoc.newPDFGraftMap()
                    try {
                        val count = srcDoc.countPages()
                        for (p in 0 until count) {
                            graftMap.graftPage(-1, srcDoc, p)
                        }
                    } finally {
                        try { graftMap.destroy() } catch (_: Throwable) {}
                    }
                }
            }
            if (outputDoc.countPages() == 0) return@withContext false
            outputDoc.save(destinationFile.absolutePath, "compress,garbage=compact")
            destinationFile.exists() && destinationFile.length() > 0L
        } catch (e: Exception) {
            Log.e(TAG, "mergePdfs error", e)
            destinationFile.delete()
            false
        } finally {
            try { outputDoc.destroy() } catch (_: Throwable) {}
        }
    }

    /**
     * Reorder, rotate, or delete pages while preserving the vector & text fidelity of the document.
     */
    suspend fun organizePages(
        context: Context,
        sourceUri: Uri,
        order: List<Int>,
        rotationByOriginalIndex: Map<Int, Int>,
        destinationFile: File
    ): Boolean = withContext(Dispatchers.IO) {
        if (order.isEmpty()) return@withContext false
        MuPdfEngine.ensureInit()
        val outputDoc = PDFDocument()
        try {
            MuPdfEngine.usePdfDocument(context, sourceUri) { srcDoc ->
                val pageCount = srcDoc.countPages()
                val graftMap = outputDoc.newPDFGraftMap()
                try {
                    for (orig in order) {
                        if (orig !in 0 until pageCount) continue
                        val srcRotate = srcDoc.findPage(orig).getInheritable("Rotate")
                            .let { if (!it.isNull && it.isInteger) it.asInteger() else 0 }
                        graftMap.graftPage(-1, srcDoc, orig)
                        val extraRotation = rotationByOriginalIndex[orig] ?: 0
                        if (extraRotation != 0) {
                            val newRotate = (((srcRotate + extraRotation) % 360) + 360) % 360
                            val destPage = outputDoc.findPage(outputDoc.countPages() - 1)
                            destPage.put("Rotate", newRotate)
                        }
                    }
                } finally {
                    try { graftMap.destroy() } catch (_: Throwable) {}
                }
                if (outputDoc.countPages() == 0) return@withContext false
                outputDoc.save(destinationFile.absolutePath, "compress,garbage=compact")
            }
            destinationFile.exists() && destinationFile.length() > 0L
        } catch (e: Exception) {
            Log.e(TAG, "organizePages error", e)
            destinationFile.delete()
            false
        } finally {
            try { outputDoc.destroy() } catch (_: Throwable) {}
        }
    }

    /**
     * Apply a centered text watermark on all pages of the PDF.
     */
    suspend fun applyWatermark(
        context: Context,
        sourceUri: Uri,
        destinationFile: File,
        text: String,
        opacity: Float = 0.25f,
        diagonal: Boolean = true,
        colorArgb: Int = 0xFF8A8A8A.toInt()
    ): Boolean = withContext(Dispatchers.IO) {
        val sanitized = text.trim().replace(Regex("\\s+"), " ")
        if (sanitized.isEmpty()) return@withContext false
        // Helvetica only covers Latin-1; any other script is drawn by Android (which shapes it) and stamped as an image.
        val vectorText = sanitized.all { it in ' '..'~' || it in ' '..'ÿ' }
        val c = AndroidColor.valueOf(colorArgb)
        val alpha = opacity.coerceIn(0.05f, 1f)

        try {
            MuPdfEngine.usePdfDocument(context, sourceUri) { doc ->
                val font = Font("Helvetica-Bold")
                try {
                    val fontObj = if (vectorText) doc.addSimpleFont(font, Font.SIMPLE_ENCODING_LATIN) else null
                    var imageAspect = 1f // width / height of the rendered text
                    val imageObj = if (vectorText) null else {
                        val bitmap = renderWatermarkText(sanitized, colorArgb)
                        imageAspect = bitmap.width.toFloat() / bitmap.height
                        val png = ByteArrayOutputStream()
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, png)
                        bitmap.recycle()
                        val image = Image(png.toByteArray())
                        try { doc.addImage(image) } finally { try { image.destroy() } catch (_: Throwable) {} }
                    }
                    val gsDict = doc.newDictionary().apply {
                        put("Type", doc.newName("ExtGState"))
                        put("ca", alpha)
                        put("CA", alpha)
                    }
                    val gsObj = doc.addObject(gsDict)

                    val pageCount = doc.countPages()
                    val escapedText = escapePdfLiteralString(sanitized)

                    for (i in 0 until pageCount) {
                        val pageObj = doc.findPage(i)
                        val box = readPageBox(pageObj)
                        val fontSize = (min(box.width, box.height) * 0.11f).coerceIn(18f, 120f)

                        var emWidth = 0f
                        for (ch in sanitized) {
                            val gid = font.encodeCharacter(ch.code)
                            emWidth += font.advanceGlyph(gid)
                        }
                        val textWidth = if (emWidth > 0f) emWidth * fontSize else sanitized.length * fontSize * 0.56f

                        val cx = box.originX + box.width / 2f
                        val cy = box.originY + box.height / 2f
                        val baselineOffset = fontSize / 2.6f

                        val resources = ensureOwnResources(doc, pageObj)
                        val gsResDict = ensureSubDict(doc, resources, "ExtGState")
                        gsResDict.put("PrismWmGs", gsObj)

                        if (imageObj != null) {
                            ensureSubDict(doc, resources, "XObject").put("PrismWmImg", imageObj)
                            val drawH = fontSize * 1.2f
                            val drawW = drawH * imageAspect
                            val rad = if (diagonal) Math.toRadians(45.0) else 0.0
                            val cosA = cos(rad).toFloat()
                            val sinA = sin(rad).toFloat()
                            // Image space is the unit square; rotate it about the page centre.
                            val tx = cx - (drawW * cosA - drawH * sinA) / 2f
                            val ty = cy - (drawW * sinA + drawH * cosA) / 2f
                            appendPageContentStream(
                                doc, pageObj,
                                String.format(
                                    Locale.US,
                                    "q\n/PrismWmGs gs\n%.5f %.5f %.5f %.5f %.2f %.2f cm\n/PrismWmImg Do\nQ\n",
                                    drawW * cosA, drawW * sinA, -drawH * sinA, drawH * cosA, tx, ty
                                )
                            )
                            continue
                        }
                        ensureSubDict(doc, resources, "Font").put("PrismWmFont", fontObj)

                        val tm = if (diagonal) {
                            val rad = Math.toRadians(45.0)
                            val cosA = cos(rad).toFloat()
                            val sinA = sin(rad).toFloat()
                            val dx = -textWidth / 2f
                            val dy = -baselineOffset
                            val tx = cx + dx * cosA - dy * sinA
                            val ty = cy + dx * sinA + dy * cosA
                            String.format(
                                Locale.US,
                                "%.5f %.5f %.5f %.5f %.2f %.2f Tm",
                                cosA, sinA, -sinA, cosA, tx, ty
                            )
                        } else {
                            val tx = cx - textWidth / 2f
                            val ty = cy - baselineOffset
                            String.format(Locale.US, "1 0 0 1 %.2f %.2f Tm", tx, ty)
                        }

                        val contentStr = String.format(
                            Locale.US,
                            "q\n/PrismWmGs gs\n%.4f %.4f %.4f rg\nBT\n/PrismWmFont %.2f Tf\n%s\n(%s) Tj\nET\nQ\n",
                            c.red(), c.green(), c.blue(), fontSize, tm, escapedText
                        )
                        appendPageContentStream(doc, pageObj, contentStr)
                    }
                    doc.save(destinationFile.absolutePath, "compress")
                } finally {
                    try { font.destroy() } catch (_: Throwable) {}
                }
            }
            destinationFile.exists() && destinationFile.length() > 0L
        } catch (e: Exception) {
            Log.e(TAG, "applyWatermark error", e)
            destinationFile.delete()
            false
        }
    }

    /**
     * Convert multiple image files into a single PDF document.
     */
    suspend fun imagesToPdf(
        context: Context,
        imageUris: List<Uri>,
        destinationFile: File,
        fitToA4: Boolean = true,
        jpegQuality: Int = 85,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): Boolean = withContext(Dispatchers.IO) {
        if (imageUris.isEmpty()) return@withContext false
        MuPdfEngine.ensureInit()
        val doc = PDFDocument()
        var pagesAdded = 0
        try {
            imageUris.forEachIndexed { index, uri ->
                val bitmap = decodeBitmap(context, uri) ?: return@forEachIndexed
                val finalBitmap = flattenAlphaToWhite(bitmap)
                try {
                    val jpegStream = ByteArrayOutputStream()
                    finalBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(10, 100), jpegStream)
                    val jpegBytes = jpegStream.toByteArray()
                    val imgW = finalBitmap.width.toFloat()
                    val imgH = finalBitmap.height.toFloat()

                    val pageW = if (fitToA4) 595f else imgW
                    val pageH = if (fitToA4) 842f else imgH
                    val drawW: Float
                    val drawH: Float
                    val drawX: Float
                    val drawY: Float
                    if (fitToA4) {
                        val scale = minOf(pageW / imgW, pageH / imgH)
                        drawW = imgW * scale
                        drawH = imgH * scale
                        drawX = (pageW - drawW) / 2f
                        drawY = (pageH - drawH) / 2f
                    } else {
                        drawW = pageW
                        drawH = pageH
                        drawX = 0f
                        drawY = 0f
                    }

                    val image = Image(jpegBytes)
                    try {
                        val imageObj = doc.addImage(image)
                        val xobjDict = doc.newDictionary().apply { put("Im0", imageObj) }
                        val resources = doc.newDictionary().apply { put("XObject", xobjDict) }
                        val contents = String.format(
                            Locale.US,
                            "q\n%.2f 0 0 %.2f %.2f %.2f cm\n/Im0 Do\nQ\n",
                            drawW, drawH, drawX, drawY
                        )
                        val pageObj = doc.addPage(Rect(0f, 0f, pageW, pageH), 0, resources, contents)
                        doc.insertPage(-1, pageObj)
                    } finally {
                        try { image.destroy() } catch (_: Throwable) {}
                    }

                    pagesAdded++
                    onProgress?.invoke(index + 1, imageUris.size)
                } finally {
                    if (finalBitmap !== bitmap) {
                        finalBitmap.recycle()
                    }
                    bitmap.recycle()
                }
            }

            if (pagesAdded == 0) return@withContext false
            doc.save(destinationFile.absolutePath, "compress")
            destinationFile.exists() && destinationFile.length() > 0L
        } catch (e: Exception) {
            Log.e(TAG, "imagesToPdf error", e)
            destinationFile.delete()
            false
        } finally {
            try { doc.destroy() } catch (_: Throwable) {}
        }
    }

    /**
     * If the bitmap has alpha/transparency and target format does not support it (e.g. JPEG),
     * composite it over a solid white background so transparent areas do not become black.
     */
    fun flattenAlphaToWhite(bitmap: Bitmap): Bitmap {
        if (!bitmap.hasAlpha()) return bitmap
        val whiteBitmap = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(whiteBitmap)
        canvas.drawColor(AndroidColor.WHITE)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        return whiteBitmap
    }

    /**
     * Convert an image from one format to another (JPEG, PNG, WEBP).
     */
    suspend fun convertImageFormat(
        context: Context,
        sourceUri: Uri,
        destinationFile: File,
        targetFormat: TargetImageFormat,
        quality: Int = 90
    ): Boolean = withContext(Dispatchers.IO) {
        val bitmap = decodeBitmap(context, sourceUri)
        if (bitmap == null) {
            if (MagickEngine.isEngineAvailable(context)) {
                val res = MagickEngine.convertFile(
                    context = context,
                    sourceUri = sourceUri,
                    destFile = destinationFile,
                    targetFormat = targetFormat.extension,
                    quality = quality.coerceIn(10, 100)
                )
                return@withContext res.success && destinationFile.exists()
            }
            return@withContext false
        }
        val finalBitmap = if (targetFormat == TargetImageFormat.JPEG) {
            flattenAlphaToWhite(bitmap)
        } else {
            bitmap
        }
        try {
            FileOutputStream(destinationFile).use { out ->
                finalBitmap.compress(targetFormat.compressFormat, quality.coerceIn(10, 100), out)
                out.flush()
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "convertImageFormat error", e)
            destinationFile.delete()
            false
        } finally {
            if (finalBitmap !== bitmap) {
                finalBitmap.recycle()
            }
            bitmap.recycle()
        }
    }

    /**
     * Convert [sourceFile] to [targetExtension], seamlessly supporting both Android built-in
     * formats (PNG, JPG, WEBP) and on-demand ImageMagick formats (TIFF, BMP, GIF, TGA, JP2, ICO, PSD, QOI).
     */
    suspend fun convertImageFormatAny(
        context: Context,
        sourceFile: File,
        destinationFile: File,
        targetExtension: String,
        quality: Int = 90
    ): ImageConvertResult = withContext(Dispatchers.IO) {
        val normalizedExt = targetExtension.lowercase(Locale.ROOT).trimStart('.')
        val clampedQuality = quality.coerceIn(10, 100)
        val sourceExt = sourceFile.extension.lowercase(Locale.ROOT)
        val nativeTarget = when (normalizedExt) {
            "jpg", "jpeg" -> TargetImageFormat.JPEG
            "png" -> TargetImageFormat.PNG
            "webp" -> TargetImageFormat.WEBP
            else -> null
        }

        val needsMagickTarget = nativeTarget == null
        val sourceIsSpecialty = MagickEngine.isSpecialtyImageExtension(sourceExt)

        // When Magick is installed and either source or destination benefits from ImageMagick,
        // execute a direct native conversion (preserves full resolution and avoids unnecessary Bitmap copies).
        if (MagickEngine.isEngineAvailable(context) && (needsMagickTarget || sourceIsSpecialty)) {
            val res = MagickEngine.convertFile(
                context = context,
                sourceUri = Uri.fromFile(sourceFile),
                destFile = destinationFile,
                targetFormat = normalizedExt,
                quality = clampedQuality,
                explicitSourcePath = sourceFile.absolutePath
            )
            if (res.success && destinationFile.exists() && destinationFile.length() > 0L) {
                return@withContext ImageConvertResult(success = true, message = res.error)
            }
        }

        // Decode bitmap via built-in / Coil decoders (handles JXL, AVIF, SVG, HEIC, JPEG, PNG, WEBP, etc.)
        val decoded = decodeBitmapWithoutRecycleSharing(context, Uri.fromFile(sourceFile), sourceFile)
        if (decoded == null) {
            if (!MagickEngine.isEngineAvailable(context)) {
                return@withContext ImageConvertResult(
                    success = false,
                    requiresMagickEngine = true,
                    message = "ImageMagick SW engine is needed to decode ${sourceExt.uppercase().ifBlank { "this" }} image."
                )
            }
            val magickRes = MagickEngine.convertFile(
                context = context,
                sourceUri = Uri.fromFile(sourceFile),
                destFile = destinationFile,
                targetFormat = normalizedExt,
                quality = clampedQuality,
                explicitSourcePath = sourceFile.absolutePath
            )
            return@withContext ImageConvertResult(
                success = magickRes.success && destinationFile.exists(),
                requiresMagickEngine = false,
                message = magickRes.error
            )
        }

        try {
            if (nativeTarget != null) {
                val finalBitmap = if (nativeTarget == TargetImageFormat.JPEG) {
                    flattenAlphaToWhite(decoded)
                } else {
                    decoded
                }
                try {
                    FileOutputStream(destinationFile).use { out ->
                        finalBitmap.compress(nativeTarget.compressFormat, clampedQuality, out)
                        out.flush()
                    }
                    return@withContext ImageConvertResult(success = true)
                } finally {
                    if (finalBitmap !== decoded) finalBitmap.recycle()
                }
            }

            if (!MagickEngine.isEngineAvailable(context)) {
                return@withContext ImageConvertResult(
                    success = false,
                    requiresMagickEngine = true,
                    message = "ImageMagick SW engine is needed to encode ${normalizedExt.uppercase()} images."
                )
            }

            val encodeRes = MagickEngine.encodeBitmapToFile(
                context = context,
                bitmap = decoded,
                destFile = destinationFile,
                formatHint = normalizedExt,
                quality = clampedQuality
            )
            ImageConvertResult(
                success = encodeRes.success && destinationFile.exists(),
                requiresMagickEngine = false,
                message = encodeRes.error
            )
        } catch (e: Exception) {
            Log.e(TAG, "convertImageFormatAny error", e)
            destinationFile.delete()
            ImageConvertResult(success = false, message = e.message)
        } finally {
            decoded.recycle()
        }
    }

    internal suspend fun decodeBitmap(context: Context, uri: Uri): Bitmap? =
        decodeBitmapWithoutRecycleSharing(context, uri, explicitFile = null)

    private suspend fun decodeBitmapWithoutRecycleSharing(
        context: Context,
        uri: Uri,
        explicitFile: File?
    ): Bitmap? {
        try {
            val streamBitmap = if (explicitFile != null) {
                BitmapFactory.decodeFile(explicitFile.absolutePath)
            } else {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }
            if (streamBitmap != null) return streamBitmap
        } catch (e: Exception) {
            Log.w(TAG, "BitmapFactory decode failed for uri: $uri", e)
        }

        // Fall back to Coil (supports AVIF, JXL, SVG, HEIC, GIF, WebP, and MagickImageDecoder if installed)
        try {
            val request = ImageRequest.Builder(context)
                .data(explicitFile ?: uri)
                .allowHardware(false)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .build()
            val result = SingletonImageLoader.get(context).execute(request)
            if (result is SuccessResult) {
                val bmp = result.image.toBitmap()
                return bmp.copy(Bitmap.Config.ARGB_8888, false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Coil fallback decode failed for uri: $uri", e)
        }

        // Direct MagickEngine fallback when installed
        if (MagickEngine.isEngineAvailable(context)) {
            val magickFrame = MagickEngine.decodeToBitmap(
                context = context,
                uri = uri,
                explicitPath = explicitFile?.absolutePath,
                maxDimension = 4096
            )
            if (magickFrame != null) return magickFrame.bitmap
        }
        return null
    }

    /**
     * Stamp an image or signature bitmap onto a specific page of [targetPdfFile].
     * Coordinates (pdfX, pdfY) are in top-left PDF points matching `androidx.pdf` view coordinates.
     */
    suspend fun stampBitmap(
        context: Context,
        targetPdfFile: File,
        pageIndex: Int,
        bitmap: Bitmap,
        pdfX: Float,
        pdfY: Float,
        widthPdf: Float,
        heightPdf: Float
    ): Boolean = withContext(Dispatchers.IO) {
        val tempOut = File(targetPdfFile.parentFile, "${targetPdfFile.name}.tmp_stamp_${System.currentTimeMillis()}")
        try {
            val pngStream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, pngStream)
            val pngBytes = pngStream.toByteArray()

            MuPdfEngine.usePdfDocument(targetPdfFile) { doc ->
                if (pageIndex !in 0 until doc.countPages()) return@withContext false
                val pageObj = doc.findPage(pageIndex)
                val box = readPageBox(pageObj)
                val drawX = box.originX + pdfX
                val drawY = box.originY + (box.height - pdfY - heightPdf).coerceAtLeast(0f)

                val image = Image(pngBytes)
                try {
                    val imageObj = doc.addImage(image)
                    val resources = ensureOwnResources(doc, pageObj)
                    val xobjDict = ensureSubDict(doc, resources, "XObject")
                    val imgKey = "PrismStamp_${System.currentTimeMillis()}"
                    xobjDict.put(imgKey, imageObj)

                    val contentStr = String.format(
                        Locale.US,
                        "q\n%.2f 0 0 %.2f %.2f %.2f cm\n/%s Do\nQ\n",
                        widthPdf, heightPdf, drawX, drawY, imgKey
                    )
                    appendPageContentStream(doc, pageObj, contentStr)
                } finally {
                    try { image.destroy() } catch (_: Throwable) {}
                }
                doc.save(tempOut.absolutePath, "compress")
            }
            replaceAtomically(tempOut, targetPdfFile)
        } catch (e: Exception) {
            Log.e(TAG, "stampBitmap error", e)
            tempOut.delete()
            false
        }
    }

    /**
     * Add drawn pen strokes onto a specific page of [targetPdfFile].
     * Coordinates are in top-left PDF points matching `androidx.pdf` view coordinates.
     */
    suspend fun addStrokes(
        context: Context,
        targetPdfFile: File,
        pageIndex: Int,
        strokes: List<PdfStrokeItem>
    ): Boolean = withContext(Dispatchers.IO) {
        if (strokes.isEmpty()) return@withContext true
        val tempOut = File(targetPdfFile.parentFile, "${targetPdfFile.name}.tmp_strokes_${System.currentTimeMillis()}")
        try {
            MuPdfEngine.usePdfDocument(targetPdfFile) { doc ->
                if (pageIndex !in 0 until doc.countPages()) return@withContext false
                val page = doc.loadPage(pageIndex) as? PDFPage ?: return@withContext false
                try {
                    for (stroke in strokes) {
                        if (stroke.points.size < 2) continue
                        val c = AndroidColor.valueOf(stroke.colorArgb)
                        val annot = page.createAnnotation(PDFAnnotation.TYPE_INK)
                        try {
                            annot.addInkListStroke()
                            for (pt in stroke.points) {
                                annot.addInkListStrokeVertex(pt.x, pt.y)
                            }
                            annot.setColor(floatArrayOf(c.red(), c.green(), c.blue()))
                            annot.setOpacity(c.alpha())
                            annot.setBorderWidth(stroke.strokeWidth)
                            annot.update()
                        } finally {
                            try { annot.destroy() } catch (_: Throwable) {}
                        }
                    }
                    page.update()
                } finally {
                    try { page.destroy() } catch (_: Throwable) {}
                }
                doc.save(tempOut.absolutePath, "compress")
            }
            replaceAtomically(tempOut, targetPdfFile)
        } catch (e: Exception) {
            Log.e(TAG, "addStrokes error", e)
            tempOut.delete()
            false
        }
    }

    /**
     * Save an AES-256 encrypted copy of the PDF that needs [password] to open.
     */
    suspend fun protectPdf(
        context: Context,
        sourceUri: Uri,
        destinationFile: File,
        password: String
    ): Boolean = withContext(Dispatchers.IO) {
        // MuPDF's save options are comma separated, so a comma can't be part of the password.
        if (password.isEmpty() || ',' in password) return@withContext false
        try {
            MuPdfEngine.usePdfDocument(context, sourceUri) { doc ->
                doc.save(
                    destinationFile.absolutePath,
                    "compress,encrypt=aes-256,user-password=$password,owner-password=$password"
                )
            }
            // Never report success for a copy that opens without the password.
            val locked = MuPdfEngine.useDocument(destinationFile) { it.needsPassword() }
            if (!locked) destinationFile.delete()
            locked
        } catch (e: Exception) {
            Log.e(TAG, "protectPdf error", e)
            destinationFile.delete()
            false
        }
    }

    /**
     * Parses "1-3, 5, 8-" into zero-based page ranges ("8-" runs to the last page).
     * @return null if any part is malformed or outside 1..[pageCount]
     */
    internal fun parsePageRanges(input: String, pageCount: Int): List<IntRange>? {
        val parts = input.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        return parts.map { part ->
            val ends = part.split('-').map { it.trim() }
            val first = ends[0].toIntOrNull() ?: return null
            val last = when {
                ends.size == 1 -> first
                ends.size == 2 && ends[1].isEmpty() -> pageCount
                ends.size == 2 -> ends[1].toIntOrNull() ?: return null
                else -> return null
            }
            if (first < 1 || last > pageCount || first > last) return null
            (first - 1)..(last - 1)
        }
    }

    /**
     * Stamp a page number on every page, upright even on pages stored with /Rotate.
     */
    suspend fun addPageNumbers(
        context: Context,
        sourceUri: Uri,
        destinationFile: File,
        align: PageNumberAlign = PageNumberAlign.CENTER,
        atTop: Boolean = false,
        showTotal: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            MuPdfEngine.usePdfDocument(context, sourceUri) { doc ->
                val font = Font("Helvetica")
                try {
                    val fontObj = doc.addSimpleFont(font, Font.SIMPLE_ENCODING_LATIN)
                    val total = doc.countPages()
                    val size = 10f
                    val margin = 28f
                    for (i in 0 until total) {
                        val pageObj = doc.findPage(i)
                        val box = readPageBox(pageObj)
                        val label = if (showTotal) "${i + 1} / $total" else "${i + 1}"
                        var textW = 0f
                        for (ch in label) textW += font.advanceGlyph(font.encodeCharacter(ch.code)) * size

                        val rotate = pageObj.getInheritable("Rotate")
                            .let { if (!it.isNull && it.isInteger) ((it.asInteger() % 360) + 360) % 360 else 0 }
                        val sideways = rotate == 90 || rotate == 270
                        val viewW = if (sideways) box.height else box.width
                        val viewH = if (sideways) box.width else box.height
                        // (u, v): where the text starts as the reader sees the page, from its bottom-left.
                        val u = when (align) {
                            PageNumberAlign.LEFT -> margin
                            PageNumberAlign.CENTER -> (viewW - textW) / 2f
                            PageNumberAlign.RIGHT -> viewW - margin - textW
                        }
                        val v = if (atTop) viewH - margin - size * 0.7f else margin
                        // Map that back into the unrotated page space the content stream draws in.
                        val cosA: Int
                        val sinA: Int
                        val x: Float
                        val y: Float
                        when (rotate) {
                            90 -> { cosA = 0; sinA = 1; x = box.width - v; y = u }
                            180 -> { cosA = -1; sinA = 0; x = box.width - u; y = box.height - v }
                            270 -> { cosA = 0; sinA = -1; x = v; y = box.height - u }
                            else -> { cosA = 1; sinA = 0; x = u; y = v }
                        }

                        ensureSubDict(doc, ensureOwnResources(doc, pageObj), "Font").put("PrismPnFont", fontObj)
                        appendPageContentStream(
                            doc, pageObj,
                            String.format(
                                Locale.US,
                                "q\n0 g\nBT\n/PrismPnFont %.0f Tf\n%d %d %d %d %.2f %.2f Tm\n(%s) Tj\nET\nQ\n",
                                size, cosA, sinA, -sinA, cosA, box.originX + x, box.originY + y, label
                            )
                        )
                    }
                    doc.save(destinationFile.absolutePath, "compress")
                } finally {
                    try { font.destroy() } catch (_: Throwable) {}
                }
            }
            destinationFile.exists() && destinationFile.length() > 0L
        } catch (e: Exception) {
            Log.e(TAG, "addPageNumbers error", e)
            destinationFile.delete()
            false
        }
    }

    /**
     * The PDF's own table of contents, flattened depth-first; empty if it has none or can't be read.
     */
    suspend fun readOutline(
        context: Context,
        uri: Uri,
        password: String? = null
    ): List<PdfOutlineItem> = withContext(Dispatchers.IO) {
        runCatching {
            MuPdfEngine.useDocument(context, uri) { doc ->
                if (doc.needsPassword() && (password == null || !doc.authenticatePassword(password))) {
                    return@useDocument emptyList()
                }
                val out = ArrayList<PdfOutlineItem>()
                fun walk(items: Array<Outline>?, level: Int) {
                    items?.forEach { item ->
                        val page = runCatching { doc.pageNumberFromLocation(doc.resolveLink(item)) }.getOrDefault(-1)
                        out += PdfOutlineItem(item.title?.trim().orEmpty().ifEmpty { "Untitled" }, page, level)
                        walk(item.down, level + 1)
                    }
                }
                walk(doc.loadOutline(), 0)
                out
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Lists visible non-link/non-widget annotations in the PDF, with extracted text snippets where available.
     */
    suspend fun readAnnotations(
        context: Context,
        uri: Uri,
        password: String? = null
    ): List<PdfAnnotationEntry> = withContext(Dispatchers.IO) {
        runCatching {
            MuPdfEngine.usePdfDocument(context, uri, password) { doc ->
                val out = ArrayList<PdfAnnotationEntry>()
                val pageCount = doc.countPages()
                for (pageIndex in 0 until pageCount) {
                    val pageObj = doc.findPage(pageIndex)
                    val annotsObj = if (!pageObj.isNull) pageObj.get("Annots") else null
                    if (annotsObj == null || annotsObj.isNull || !annotsObj.isArray || annotsObj.size() == 0) {
                        continue
                    }
                    val page = doc.loadPage(pageIndex) as? PDFPage ?: continue
                    var stext: StructuredText? = null
                    var annots: Array<PDFAnnotation>? = null
                    try {
                        annots = page.annotations ?: continue
                        val visible = annots.filter { annot ->
                            val type = annot.type
                            val flags = annot.flags
                            type != PDFAnnotation.TYPE_LINK &&
                                type != PDFAnnotation.TYPE_WIDGET &&
                                type != PDFAnnotation.TYPE_POPUP &&
                                (flags and (PDFAnnotation.IS_HIDDEN or PDFAnnotation.IS_INVISIBLE)) == 0
                        }
                        if (visible.isEmpty()) continue

                        val needsText = visible.any { annot ->
                            isTextMarkupAnnotation(annot.type) &&
                                runCatching { annot.contents.orEmpty().trim().isEmpty() }.getOrDefault(false)
                        }
                        if (needsText) {
                            stext = runCatching { page.toStructuredText() }.getOrNull()
                        }

                        for (annot in visible) {
                            val type = annot.type
                            val rawContents = runCatching { annot.contents.orEmpty().trim() }.getOrDefault("")
                            val preview = when {
                                rawContents.isNotEmpty() -> rawContents.replace(Regex("\\s+"), " ").take(140)
                                isTextMarkupAnnotation(type) -> extractAnnotationCoveredText(stext, annot)
                                type == PDFAnnotation.TYPE_STAMP && runCatching { annot.hasIcon() }.getOrDefault(false) ->
                                    runCatching { annot.icon.orEmpty().trim() }.getOrDefault("")
                                else -> ""
                            }
                            val colorArgb = annotColorToArgb(runCatching { annot.color }.getOrNull())
                            out += PdfAnnotationEntry(
                                pageIndex = pageIndex,
                                typeLabel = annotationTypeLabel(type),
                                previewText = preview,
                                colorArgb = colorArgb
                            )
                        }
                    } finally {
                        annots?.forEach { a -> try { a.destroy() } catch (_: Throwable) {} }
                        try { stext?.destroy() } catch (_: Throwable) {}
                        try { page.destroy() } catch (_: Throwable) {}
                    }
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    private fun isTextMarkupAnnotation(type: Int): Boolean =
        type == PDFAnnotation.TYPE_HIGHLIGHT ||
            type == PDFAnnotation.TYPE_UNDERLINE ||
            type == PDFAnnotation.TYPE_STRIKE_OUT ||
            type == PDFAnnotation.TYPE_SQUIGGLY

    private fun annotationTypeLabel(type: Int): String = when (type) {
        PDFAnnotation.TYPE_HIGHLIGHT -> "Highlight"
        PDFAnnotation.TYPE_UNDERLINE -> "Underline"
        PDFAnnotation.TYPE_STRIKE_OUT -> "Strikethrough"
        PDFAnnotation.TYPE_SQUIGGLY -> "Squiggly"
        PDFAnnotation.TYPE_INK -> "Ink Drawing"
        PDFAnnotation.TYPE_TEXT -> "Note"
        PDFAnnotation.TYPE_FREE_TEXT -> "Text Note"
        PDFAnnotation.TYPE_STAMP -> "Stamp"
        PDFAnnotation.TYPE_REDACT -> "Redaction"
        PDFAnnotation.TYPE_LINE -> "Line"
        PDFAnnotation.TYPE_SQUARE -> "Rectangle"
        PDFAnnotation.TYPE_CIRCLE -> "Circle"
        PDFAnnotation.TYPE_POLYGON, PDFAnnotation.TYPE_POLY_LINE -> "Shape"
        PDFAnnotation.TYPE_CARET -> "Caret"
        PDFAnnotation.TYPE_FILE_ATTACHMENT -> "Attachment"
        else -> "Annotation"
    }

    private fun extractAnnotationCoveredText(
        stext: StructuredText?,
        annot: PDFAnnotation
    ): String {
        if (stext == null) return ""
        val targetRects = if (runCatching { annot.hasQuadPoints() && annot.quadPointCount > 0 }.getOrDefault(false)) {
            List(annot.quadPointCount) { idx -> annot.getQuadPoint(idx).toRect() }
        } else {
            listOfNotNull(runCatching { annot.bounds }.getOrNull())
        }
        if (targetRects.isEmpty()) return ""
        val sb = StringBuilder()
        val blocks = stext.blocks ?: return ""
        for (block in blocks) {
            val bBox = block.bbox ?: continue
            if (targetRects.none { rectsOverlap(bBox.x0, bBox.y0, bBox.x1, bBox.y1, it.x0, it.y0, it.x1, it.y1) }) continue
            val lines = block.lines ?: continue
            for (line in lines) {
                val lBox = line.bbox ?: continue
                if (targetRects.none { rectsOverlap(lBox.x0, lBox.y0, lBox.x1, lBox.y1, it.x0, it.y0, it.x1, it.y1) }) continue
                var addedOnLine = false
                val chars = line.chars ?: continue
                for (ch in chars) {
                    val cRect = ch.quad?.toRect() ?: continue
                    val cx = (cRect.x0 + cRect.x1) * 0.5f
                    val cy = (cRect.y0 + cRect.y1) * 0.5f
                    if (targetRects.any { r ->
                            cx in (r.x0 - 1.5f)..(r.x1 + 1.5f) &&
                                cy in (r.y0 - 2f)..(r.y1 + 2f)
                        }
                    ) {
                        sb.append(Character.toChars(ch.c))
                        addedOnLine = true
                    }
                }
                if (addedOnLine && sb.isNotEmpty() && sb[sb.length - 1] != ' ') {
                    sb.append(' ')
                }
            }
        }
        return sb.toString().trim().replace(Regex("\\s+"), " ").take(140)
    }

    internal fun rectsOverlap(
        ax0: Float, ay0: Float, ax1: Float, ay1: Float,
        bx0: Float, by0: Float, bx1: Float, by1: Float
    ): Boolean = ax0 <= bx1 && ax1 >= bx0 && ay0 <= by1 && ay1 >= by0

    internal fun annotColorToArgb(color: FloatArray?): Int? {
        if (color == null || color.isEmpty()) return null
        val (r, g, b) = when (color.size) {
            1 -> {
                val v = (color[0].coerceIn(0f, 1f) * 255f).roundToInt()
                Triple(v, v, v)
            }
            3 -> Triple(
                (color[0].coerceIn(0f, 1f) * 255f).roundToInt(),
                (color[1].coerceIn(0f, 1f) * 255f).roundToInt(),
                (color[2].coerceIn(0f, 1f) * 255f).roundToInt()
            )
            4 -> {
                val c = color[0].coerceIn(0f, 1f)
                val m = color[1].coerceIn(0f, 1f)
                val y = color[2].coerceIn(0f, 1f)
                val k = color[3].coerceIn(0f, 1f)
                Triple(
                    ((1f - c) * (1f - k) * 255f).roundToInt(),
                    ((1f - m) * (1f - k) * 255f).roundToInt(),
                    ((1f - y) * (1f - k) * 255f).roundToInt()
                )
            }
            else -> return null
        }
        return (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    }

    private fun readPageBox(pageObj: PDFObject): PdfPageBounds {
        val boxObj = pageObj.getInheritable("CropBox").takeIf { !it.isNull && it.isArray && it.size() >= 4 }
            ?: pageObj.getInheritable("MediaBox").takeIf { !it.isNull && it.isArray && it.size() >= 4 }
            ?: return PdfPageBounds(0f, 0f, 595f, 842f)
        val x0 = boxObj.get(0).asFloat()
        val y0 = boxObj.get(1).asFloat()
        val x1 = boxObj.get(2).asFloat()
        val y1 = boxObj.get(3).asFloat()
        val minX = minOf(x0, x1)
        val minY = minOf(y0, y1)
        val w = kotlin.math.abs(x1 - x0).coerceAtLeast(1f)
        val h = kotlin.math.abs(y1 - y0).coerceAtLeast(1f)
        return PdfPageBounds(minX, minY, w, h)
    }

    private fun ensureOwnResources(doc: PDFDocument, pageObj: PDFObject): PDFObject {
        val direct = pageObj.get("Resources")
        if (!direct.isNull && direct.isDictionary) return direct
        val newRes = doc.newDictionary()
        val inherited = pageObj.getInheritable("Resources")
        if (!inherited.isNull && inherited.isDictionary) {
            for (k in inherited) {
                k.asName()?.let { name -> newRes.put(name, inherited.get(name)) }
            }
        }
        pageObj.put("Resources", newRes)
        return newRes
    }

    private fun ensureSubDict(doc: PDFDocument, parent: PDFObject, key: String): PDFObject {
        val existing = parent.get(key)
        if (!existing.isNull && existing.isDictionary) return existing
        val sub = doc.newDictionary()
        parent.put(key, sub)
        return sub
    }

    private fun appendPageContentStream(doc: PDFDocument, pageObj: PDFObject, contentStr: String) {
        // Wrap the page's own content in q/Q so a transform it leaves active can't move what we append.
        val existing = pageObj.get("Contents")
        val arr = doc.newArray()
        arr.push(doc.addStream("q\n"))
        when {
            existing.isNull -> {}
            existing.isArray -> for (i in 0 until existing.size()) arr.push(existing.get(i))
            else -> arr.push(existing)
        }
        arr.push(doc.addStream("Q\n$contentStr"))
        pageObj.put("Contents", arr)
    }

    private fun renderWatermarkText(text: String, colorArgb: Int): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb or 0xFF000000.toInt() // opacity comes from the page's ExtGState
            textSize = 96f
            typeface = Typeface.DEFAULT_BOLD
        }
        val fm = paint.fontMetrics
        val w = ceil(paint.measureText(text)).toInt().coerceAtLeast(1)
        val h = ceil(fm.descent - fm.ascent).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawText(text, 0f, -fm.ascent, paint)
        return bitmap
    }

    private fun escapePdfLiteralString(input: String): String = buildString(input.length) {
        for (ch in input) {
            when (ch) {
                '\\', '(', ')' -> append('\\').append(ch)
                '\r', '\n', '\t' -> append(' ')
                in ' '..'~' -> append(ch)
                // Latin-1 accents: same code in the font's WinAnsi encoding, written as an octal escape
                in ' '..'ÿ' -> append('\\').append(ch.code.toString(8))
                else -> append(' ')
            }
        }
    }

    private fun replaceAtomically(tempOut: File, targetFile: File): Boolean {
        return if (tempOut.exists() && tempOut.length() > 0L) {
            // rename overwrites the target; deleting it first would lose the file if the rename failed
            tempOut.renameTo(targetFile) || run { tempOut.delete(); false }
        } else {
            tempOut.delete()
            false
        }
    }
}
