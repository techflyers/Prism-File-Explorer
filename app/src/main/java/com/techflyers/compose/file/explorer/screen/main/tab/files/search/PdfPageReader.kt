package com.techflyers.compose.file.explorer.screen.main.tab.files.search

import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import com.artifex.mupdf.fitz.StructuredText
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai.OcrEngineProvider
import com.techflyers.compose.file.explorer.screen.viewer.pdf.core.MuPdfEngine
import kotlinx.coroutines.CancellationException
import java.io.Closeable
import java.io.File

/**
 * Reads a PDF one page at a time, so In Content search can stop at the first matching page.
 * Text comes from Android's PDF engine on API 35+ (MuPDF below); a page with no text layer (a scan) is OCR'd.
 * Throws from the constructor if the PDF can't be opened (e.g. password protected).
 */
class PdfPageReader(private val file: File) : Closeable {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = try { PdfRenderer(pfd) } catch (e: Exception) { pfd.close(); throw e }
    private val muPdfDoc by lazy { MuPdfEngine.openDocument(file) }
    private var muPdfLoaded = false
    private val ocr by lazy { OcrEngineProvider.create(globalClass) }
    private var ocrUsed = false
    var skippedOcr: Boolean = false
        private set

    val pageCount: Int = renderer.pageCount

    suspend fun pageText(index: Int): String {
        val native = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                renderer.openPage(index).use { page -> page.textContents.joinToString("\n") { it.text } }
            } else {
                muPdfLoaded = true
                val page = muPdfDoc.loadPage(index)
                var stext: StructuredText? = null
                try {
                    stext = page.toStructuredText()
                    stext.asText().orEmpty()
                } finally {
                    try { stext?.destroy() } catch (_: Throwable) {}
                    try { page.destroy() } catch (_: Throwable) {}
                }
            }
        }.getOrDefault("")
        // Same idea as the whole-file "< 50 characters means scanned" rule, per page.
        if (native.trim().length >= MIN_TEXT_LAYER) return native
        if (!globalClass.preferencesManager.ocrInContentSearch) {
            skippedOcr = true
            return native
        }
        ocrUsed = true
        return try {
            renderer.openPage(index).use { ocr.recognizePage(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            native
        }
    }

    override fun close() {
        if (ocrUsed) ocr.close()
        if (muPdfLoaded) try { muPdfDoc.destroy() } catch (_: Throwable) {}
        renderer.close()
        pfd.close()
    }

    private companion object {
        const val MIN_TEXT_LAYER = 20
    }
}
