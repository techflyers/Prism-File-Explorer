package com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Abstract interface for Optical Character Recognition (OCR).
 *
 * Ported from fileai/lib/src/file_discovery.dart → OcrEngine.
 * Implement this interface or use [MlKitOcrEngine] to extract text
 * from image files and scanned PDFs.
 */
interface OcrEngine {
    /**
     * Extract text from an image file (e.g. PNG, JPG, WEBP).
     */
    suspend fun extractTextFromImage(imageFile: File): String

    /**
     * Extract text from a scanned (image-only) PDF file.
     * Returns empty string if the PDF cannot be OCR'd.
     */
    suspend fun extractTextFromPdf(pdfFile: File): String
}

/**
 * Implementation of [OcrEngine] powered by Google ML Kit Text Recognition.
 *
 * Runs fully on-device — no network permission required.
 * The Latin script model is bundled automatically with the ML Kit dependency.
 *
 * For PDFs, each page is rasterized via Android's [PdfRenderer] (requires API 21+,
 * within Prism's minSdk = 26), then OCR'd per page and the results are joined.
 *
 * Ported from fileai/lib/src/file_discovery.dart → MlKitOcrEngine.
 */
class MlKitOcrEngine : OcrEngine {

    @Volatile
    private var _recognizer: TextRecognizer? = null

    private fun getRecognizer(): TextRecognizer {
        return _recognizer ?: synchronized(this) {
            _recognizer ?: run {
                MlKitInitializer.initialize(com.techflyers.compose.file.explorer.App.globalClass)
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also {
                    _recognizer = it
                }
            }
        }
    }

    /**
     * OCR a single image file using ML Kit.
     */
    override suspend fun extractTextFromImage(imageFile: File): String =
        withContext(Dispatchers.IO) {
            try {
                val inputImage = InputImage.fromFilePath(
                    com.techflyers.compose.file.explorer.App.globalClass,
                    android.net.Uri.fromFile(imageFile)
                )
                recognizeText(inputImage)
            } catch (_: Exception) {
                ""
            }
        }

    /**
     * OCR a scanned PDF by rasterizing each page with [PdfRenderer] and
     * running ML Kit on each page bitmap. Pages are concatenated with newlines.
     *
     * Skips pages that fail to render; returns concatenated text.
     */
    override suspend fun extractTextFromPdf(pdfFile: File): String =
        withContext(Dispatchers.IO) {
            val sb = StringBuilder()
            try {
                val fd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                fd.use {
                    val renderer = PdfRenderer(fd)
                    renderer.use {
                        val pageCount = renderer.pageCount
                        for (i in 0 until pageCount) {
                            try {
                                val page = renderer.openPage(i)
                                page.use { sb.append(recognizePage(it)) }
                            } catch (_: Exception) {
                                // Skip pages that fail to render
                            }
                            sb.append('\u000C') // page break, as in PDF text extraction
                        }
                    }
                }
            } catch (_: Exception) {
                // If PDF can't be opened for rendering, return what was collected
            }
            sb.toString()
        }

    /** OCR one rendered PDF page (at 2× scale, ≈150 DPI, for good OCR quality). */
    suspend fun recognizePage(page: PdfRenderer.Page): String = recognizeRenderedPage(page).text

    /** Like [recognizePage], one string per text block (lines of a block joined with spaces), top to bottom. */
    suspend fun recognizePageBlocks(page: PdfRenderer.Page): List<String> =
        recognizeRenderedPage(page).textBlocks
            .sortedBy { it.boundingBox?.top ?: 0 }
            .map { block -> block.lines.joinToString(" ") { it.text } }

    private suspend fun recognizeRenderedPage(page: PdfRenderer.Page): Text {
        val bitmap = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
        try {
            // Fill white background so ML Kit sees text correctly
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return recognize(InputImage.fromBitmap(bitmap, 0))
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Suspend wrapper around ML Kit's callback-based [TextRecognizer.process].
     */
    private suspend fun recognizeText(inputImage: InputImage): String = recognize(inputImage).text

    private suspend fun recognize(inputImage: InputImage): Text =
        suspendCancellableCoroutine { cont ->
            getRecognizer().process(inputImage)
                .addOnSuccessListener { result -> cont.resume(result) }
                .addOnFailureListener { e -> cont.resumeWithException(e) }
        }

    /**
     * Release ML Kit resources. Call when the engine is no longer needed.
     */
    fun close() {
        try {
            _recognizer?.close()
            _recognizer = null
        } catch (_: Exception) {
        }
    }
}
