package com.techflyers.compose.file.explorer.screen.viewer.pdf.operations

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.artifex.mupdf.fitz.Font
import com.artifex.mupdf.fitz.Image
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.Point
import com.artifex.mupdf.fitz.Quad
import com.artifex.mupdf.fitz.Rect
import com.artifex.mupdf.fitz.StructuredText
import com.artifex.mupdf.fitz.StructuredTextWalker
import com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai.OcrEngineProvider
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfSecurityService
import com.techflyers.compose.file.explorer.screen.viewer.pdf.core.MuPdfEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * PDF to Markdown. MuPDF StructuredText gives each line's font size and weight, which [MarkdownFormatter]
 * turns into headings, lists and paragraphs; pages without a text layer (scans) are OCR'd block by block.
 */
object PdfToMarkdown {

    /** @throws PdfSecurityService.PasswordRequiredException for a locked PDF */
    suspend fun convert(context: Context, uri: Uri, onProgress: (done: Int, total: Int) -> Unit): String =
        withContext(Dispatchers.IO) {
            val pages = ArrayList<List<PdfTextLine>>()
            MuPdfEngine.useDocument(context, uri) { doc ->
                if (doc.needsPassword()) {
                    throw PdfSecurityService.PasswordRequiredException()
                }
                val total = doc.countPages()
                var scans: ScanReader? = null
                try {
                    for (index in 0 until total) {
                        currentCoroutineContext().ensureActive()
                        var lines = extractStructuredLines(doc, index)
                        if (lines.sumOf { it.text.trim().length } < MIN_TEXT_LAYER) {
                            val reader = scans ?: ScanReader(context, uri).also { scans = it }
                            reader.blocks(index)?.let { blocks -> lines = blocks.map { PdfTextLine(it) } }
                        }
                        pages += lines
                        withContext(Dispatchers.Main) { onProgress(index + 1, total) }
                    }
                } finally {
                    scans?.close()
                }
            }
            MarkdownFormatter.format(pages)
        }

    private const val MIN_TEXT_LAYER = 20

    private fun extractStructuredLines(doc: com.artifex.mupdf.fitz.Document, pageIndex: Int): List<PdfTextLine> {
        val page = doc.loadPage(pageIndex)
        var stext: StructuredText? = null
        return try {
            stext = page.toStructuredText()
            val collector = MarkdownLineCollector()
            stext.walk(collector)
            collector.buildLines()
        } finally {
            try { stext?.destroy() } catch (_: Throwable) {}
            try { page.destroy() } catch (_: Throwable) {}
        }
    }

    /** OCR for pages that are images; opened only if the PDF has such pages. */
    private class ScanReader(context: Context, uri: Uri) {
        private val pfd: ParcelFileDescriptor? = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        private val renderer = pfd?.let { runCatching { PdfRenderer(it) }.getOrNull() }
        private val ocr = OcrEngineProvider.create(context)

        suspend fun blocks(index: Int): List<String>? {
            val renderer = renderer ?: return null
            return try {
                renderer.openPage(index).use { ocr.recognizePageBlocks(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("PdfToMarkdown", "OCR failed on page $index", e)
                null
            }
        }

        fun close() {
            ocr.close()
            renderer?.close()
            pfd?.close()
        }
    }

    /**
     * Collects one page's glyphs via MuPDF [StructuredTextWalker], merging lines that share the
     * same visual baseline so multi-column tables are preserved for [MarkdownFormatter].
     */
    private class MarkdownLineCollector : StructuredTextWalker {

        private data class Glyph(
            val text: String,
            val size: Float,
            val bold: Boolean,
            val mono: Boolean,
            val left: Float,
            val right: Float,
            val top: Float,
            val bottom: Float,
            val baselineY: Float
        )

        private val allGlyphs = ArrayList<Glyph>()
        private val fontInfoCache = java.util.IdentityHashMap<Font, Pair<Boolean, Boolean>>()

        override fun onImageBlock(bbox: Rect, transform: Matrix, image: Image) {}
        override fun beginTextBlock(bbox: Rect, flags: Int) {}
        override fun endTextBlock() {}
        override fun beginLine(bbox: Rect, wmode: Int, dir: Point) {}
        override fun endLine() {}
        override fun beginStruct(standard: String, raw: String, index: Int) {}
        override fun endStruct() {}
        override fun onVector(bbox: Rect, info: StructuredTextWalker.VectorInfo, argb: Int) {}

        override fun onChar(
            c: Int,
            origin: Point,
            font: Font?,
            size: Float,
            q: Quad,
            argb: Int,
            flags: Int,
            bidi: Int
        ) {
            if (c <= 0) return
            val str = String(Character.toChars(c))
            if (str.isBlank()) return

            val (fontBold, fontMono) = fontStyle(font)
            val isBold = fontBold || (flags and StructuredText.CHAR_FLAGS_BOLD) != 0
            val left = minOf(q.ul_x, q.ll_x)
            val right = maxOf(q.ur_x, q.lr_x).coerceAtLeast(left + 0.5f)
            val top = minOf(q.ul_y, q.ur_y)
            val bottom = maxOf(q.ll_y, q.lr_y).coerceAtLeast(top + 0.5f)
            val effectiveSize = if (size.isFinite() && size > 0.5f) size else (bottom - top).coerceAtLeast(1f)

            allGlyphs += Glyph(
                text = str,
                size = effectiveSize,
                bold = isBold,
                mono = fontMono,
                left = left,
                right = right,
                top = top,
                bottom = bottom,
                baselineY = origin.y
            )
        }

        fun buildLines(): List<PdfTextLine> {
            if (allGlyphs.isEmpty()) return emptyList()

            // Group glyphs sharing a visual baseline (within ~0.45 em) so multi-column rows stay together.
            val byY = allGlyphs.sortedWith(compareBy<Glyph> { it.baselineY }.thenBy { it.left })
            val rows = ArrayList<ArrayList<Glyph>>()
            for (g in byY) {
                val lastRow = rows.lastOrNull()
                if (lastRow == null) {
                    rows += arrayListOf(g)
                } else {
                    val ref = lastRow.first()
                    val tolerance = minOf(ref.size, g.size).coerceAtLeast(4f) * 0.45f
                    if (abs(g.baselineY - ref.baselineY) <= tolerance) {
                        lastRow += g
                    } else {
                        rows += arrayListOf(g)
                    }
                }
            }

            val out = ArrayList<PdfTextLine>(rows.size)
            for (row in rows) {
                val ordered = row.sortedBy { it.left }
                val sb = StringBuilder()
                val cellEdges = ArrayList<Float>()
                var prev: Glyph? = null
                for (g in ordered) {
                    val p = prev
                    if (p != null) {
                        val gap = g.left - p.right
                        val refSize = minOf(p.size, g.size).coerceAtLeast(4f)
                        if (gap > refSize * 0.8f) {
                            cellEdges += p.right
                            cellEdges += g.left
                            sb.append('\t')
                        } else if (gap > refSize * 0.16f) {
                            sb.append(' ')
                        }
                    }
                    sb.append(g.text)
                    prev = g
                }

                val line = sb.toString().trim()
                if (line.isEmpty()) continue
                val sizes = ordered.map { it.size }.sorted()
                out += PdfTextLine(
                    text = line,
                    fontSize = sizes[sizes.size / 2],
                    bold = ordered.count { it.bold } >= ordered.size * 0.8,
                    mono = ordered.count { it.mono } >= ordered.size * 0.8,
                    top = ordered.minOf { it.top },
                    bottom = ordered.maxOf { it.bottom },
                    left = ordered.minOf { it.left },
                    cellCenters = if (cellEdges.isEmpty()) emptyList() else
                        (listOf(ordered.first().left) + cellEdges + ordered.last().right)
                            .chunked(2) { (start, end) -> (start + end) / 2 }
                )
            }
            return out
        }

        private fun fontStyle(font: Font?): Pair<Boolean, Boolean> {
            if (font == null) return false to false
            return fontInfoCache.getOrPut(font) {
                val name = runCatching { font.name }.getOrNull().orEmpty().lowercase()
                val isBold = runCatching { font.isBold }.getOrDefault(false) ||
                    "bold" in name || "black" in name || "heavy" in name || "semibold" in name
                val isMono = runCatching { font.isMono }.getOrDefault(false) ||
                    listOf("mono", "courier", "consol", "menlo", "code").any { it in name }
                isBold to isMono
            }
        }
    }
}
