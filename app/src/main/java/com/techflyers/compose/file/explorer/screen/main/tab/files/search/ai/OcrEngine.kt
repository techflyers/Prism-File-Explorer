package com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai

import android.graphics.pdf.PdfRenderer
import java.io.Closeable
import java.io.File

/**
 * Abstract interface for on-device Optical Character Recognition (OCR).
 *
 * Implementations are selected at compile time by distribution flavor:
 * - `github` / `play`: Google ML Kit (`src/mlkit/`)
 * - `fdroid`: Tesseract4Android (`src/fdroid/`)
 */
interface OcrEngine : Closeable {
    /** Extract text from an image file (e.g. PNG, JPG, WEBP). */
    suspend fun extractTextFromImage(imageFile: File): String

    /** Extract text from a scanned (image-only) PDF file. */
    suspend fun extractTextFromPdf(pdfFile: File): String

    /** OCR one rendered PDF page (at 2x scale, ~150 DPI, for good OCR quality). */
    suspend fun recognizePage(page: PdfRenderer.Page): String

    /** Like [recognizePage], one string per text block/paragraph, ordered top to bottom. */
    suspend fun recognizePageBlocks(page: PdfRenderer.Page): List<String>

    /** Release native OCR resources. */
    override fun close()
}
