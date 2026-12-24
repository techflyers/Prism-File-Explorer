package com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Implementation of [OcrEngine] powered by Google ML Kit Text Recognition.
 *
 * Used only in the `github` and `play` flavors (`src/mlkit/`). Runs fully on-device
 * with the Latin script model bundled in the ML Kit dependency.
 */
class MlKitOcrEngine(private val context: Context) : OcrEngine {

    @Volatile
    private var _recognizer: TextRecognizer? = null

    private fun getRecognizer(): TextRecognizer {
        return _recognizer ?: synchronized(this) {
            _recognizer ?: run {
                MlKitInitializer.initialize(context)
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also {
                    _recognizer = it
                }
            }
        }
    }

    override suspend fun extractTextFromImage(imageFile: File): String =
        withContext(Dispatchers.IO) {
            MlKitInitializer.initialize(context)
            val bitmap = decodeImageForOcr(context, imageFile) ?: return@withContext ""
            try {
                recognize(InputImage.fromBitmap(bitmap, 0)).text
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("MlKitOcrEngine", "extractTextFromImage failed for ${imageFile.name}", e)
                ""
            } finally {
                bitmap.recycle()
            }
        }

    override suspend fun extractTextFromPdf(pdfFile: File): String =
        withContext(Dispatchers.IO) {
            val sb = StringBuilder()
            try {
                ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        for (i in 0 until renderer.pageCount) {
                            try {
                                renderer.openPage(i).use { sb.append(recognizePage(it)) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.e("MlKitOcrEngine", "extractTextFromPdf page $i failed", e)
                            }
                            sb.append('\u000C')
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("MlKitOcrEngine", "extractTextFromPdf failed for ${pdfFile.name}", e)
            }
            sb.toString()
        }

    override suspend fun recognizePage(page: PdfRenderer.Page): String =
        recognizeRenderedPage(page).text

    override suspend fun recognizePageBlocks(page: PdfRenderer.Page): List<String> =
        recognizeRenderedPage(page).textBlocks
            .sortedBy { it.boundingBox?.top ?: 0 }
            .map { block -> block.lines.joinToString(" ") { it.text } }

    private suspend fun recognizeRenderedPage(page: PdfRenderer.Page): Text {
        // InputImage.fromBitmap() calls MlKitContext.getInstance() before getRecognizer() runs.
        MlKitInitializer.initialize(context)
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

    private suspend fun recognize(inputImage: InputImage): Text =
        suspendCancellableCoroutine { cont ->
            getRecognizer().process(inputImage)
                .addOnSuccessListener { result -> cont.resume(result) }
                .addOnFailureListener { e -> cont.resumeWithException(e) }
        }

    override fun close() {
        try {
            _recognizer?.close()
            _recognizer = null
        } catch (_: Exception) {
        }
    }
}
