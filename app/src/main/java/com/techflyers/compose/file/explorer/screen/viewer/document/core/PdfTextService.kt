package com.techflyers.compose.file.explorer.screen.viewer.document.core

import android.content.Context
import android.net.Uri
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Font
import com.artifex.mupdf.fitz.Image
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.Point
import com.artifex.mupdf.fitz.Quad
import com.artifex.mupdf.fitz.Rect
import com.artifex.mupdf.fitz.StructuredText
import com.artifex.mupdf.fitz.StructuredTextWalker
import com.techflyers.compose.file.explorer.screen.viewer.pdf.core.MuPdfEngine
import kotlin.math.min

data class PdfTextBlock(
    val id: String,
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val charLefts: FloatArray = FloatArray(0),
    val charRights: FloatArray = FloatArray(0)
)

data class PdfSearchMatch(
    val pageIndex: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

interface PdfTextService {
    fun extractPage(context: Context, uri: Uri, pageIndex: Int): List<PdfTextBlock>
    fun searchAll(context: Context, uri: Uri, query: String, pageCount: Int): List<PdfSearchMatch>
}

class PdfTextServiceImpl : PdfTextService {

    private val lock = Any()
    private var currentUri: Uri? = null
    private var cachedDoc: Document? = null

    private fun getOrLoadDoc(context: Context, uri: Uri): Document? {
        synchronized(lock) {
            if (currentUri == uri && cachedDoc != null) {
                return cachedDoc
            }
            cachedDoc?.let { try { it.destroy() } catch (_: Throwable) {} }
            cachedDoc = null
            currentUri = null
            return runCatching {
                val doc = MuPdfEngine.openDocument(context, uri)
                currentUri = uri
                cachedDoc = doc
                doc
            }.getOrNull()
        }
    }

    override fun extractPage(context: Context, uri: Uri, pageIndex: Int): List<PdfTextBlock> {
        val doc = getOrLoadDoc(context, uri) ?: return emptyList()
        synchronized(lock) {
            return runCatching {
                if (pageIndex !in 0 until doc.countPages()) return@runCatching emptyList()
                extractPageBlocks(doc, pageIndex)
            }.getOrElse { emptyList() }
        }
    }

    override fun searchAll(
        context: Context,
        uri: Uri,
        query: String,
        pageCount: Int
    ): List<PdfSearchMatch> {
        if (query.isBlank()) return emptyList()
        PlatformPdf.search(context, uri, query.trim(), pageCount)?.let { return it }
        val doc = getOrLoadDoc(context, uri) ?: return emptyList()
        val lower = query.trim().lowercase()
        synchronized(lock) {
            return runCatching {
                buildList {
                    for (pageIdx in 0 until min(doc.countPages(), pageCount)) {
                        extractPageBlocks(doc, pageIdx).forEach { block ->
                            addAll(block.matchRects(lower, pageIdx))
                        }
                    }
                }
            }.getOrElse { emptyList() }
        }
    }

    fun close() {
        synchronized(lock) {
            cachedDoc?.let { try { it.destroy() } catch (_: Throwable) {} }
            cachedDoc = null
            currentUri = null
        }
    }

    private fun extractPageBlocks(doc: Document, pageIndex: Int): List<PdfTextBlock> {
        val page = doc.loadPage(pageIndex)
        var stext: StructuredText? = null
        return try {
            val bounds = page.bounds
            val pageW = (bounds.x1 - bounds.x0).takeIf { it > 0f } ?: return emptyList()
            val pageH = (bounds.y1 - bounds.y0).takeIf { it > 0f } ?: return emptyList()

            stext = page.toStructuredText()
            val collector = PageBlockCollector(bounds.x0, bounds.y0, pageW, pageH, pageIndex)
            stext.walk(collector)
            collector.blocks
        } finally {
            try { stext?.destroy() } catch (_: Throwable) {}
            try { page.destroy() } catch (_: Throwable) {}
        }
    }

    private class PageBlockCollector(
        private val originX: Float,
        private val originY: Float,
        private val pageWidth: Float,
        private val pageHeight: Float,
        private val pageIndex: Int
    ) : StructuredTextWalker {

        val blocks = ArrayList<PdfTextBlock>()
        private val glyphs = ArrayList<GlyphBox>()
        private var lineIdx = 0

        private data class GlyphBox(
            val text: String,
            val left: Float,
            val top: Float,
            val right: Float,
            val bottom: Float
        )

        override fun onImageBlock(bbox: Rect, transform: Matrix, image: Image) {}
        override fun beginTextBlock(bbox: Rect, flags: Int) {}
        override fun endTextBlock() {}
        override fun beginStruct(standard: String, raw: String, index: Int) {}
        override fun endStruct() {}
        override fun onVector(bbox: Rect, info: StructuredTextWalker.VectorInfo, argb: Int) {}

        override fun beginLine(bbox: Rect, wmode: Int, dir: Point) {
            glyphs.clear()
        }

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
            val l = minOf(q.ul_x, q.ll_x) - originX
            val r = maxOf(q.ur_x, q.lr_x) - originX
            val t = minOf(q.ul_y, q.ur_y) - originY
            val b = maxOf(q.ll_y, q.lr_y) - originY
            glyphs.add(GlyphBox(str, l, t, maxOf(r, l + 0.5f), maxOf(b, t + 0.5f)))
        }

        override fun endLine() {
            if (glyphs.isEmpty()) return
            val byX = glyphs.sortedBy { it.left }
            val avgGlyphW = byX.map { (it.right - it.left).coerceAtLeast(0.5f) }.average().toFloat()
            val avgGlyphH = byX.map { (it.bottom - it.top).coerceAtLeast(1f) }.average().toFloat()
            val splitGap = maxOf(avgGlyphW, avgGlyphH * 0.5f) * 3f

            val segments = ArrayList<ArrayList<GlyphBox>>()
            var lastRight = -Float.MAX_VALUE
            for (g in byX) {
                if (segments.isEmpty() || (lastRight > -Float.MAX_VALUE && g.left - lastRight > splitGap)) {
                    segments.add(ArrayList())
                }
                segments.last().add(g)
                lastRight = maxOf(lastRight, g.right)
            }

            for (seg in segments) {
                val segAvgW = seg.map { (it.right - it.left).coerceAtLeast(0.5f) }.average().toFloat()
                val naturalGaps = seg.zipWithNext { prev, next -> next.left - prev.right }
                    .filter { it.isFinite() && it > 0f && it < segAvgW * 0.55f }
                    .sorted()
                val typicalTracking = naturalGaps.getOrNull(naturalGaps.size / 2) ?: 0f
                val inferredWordGap = maxOf(
                    segAvgW * 0.42f,
                    (typicalTracking * 1.6f + segAvgW * 0.08f).coerceAtMost(segAvgW * 0.85f)
                )

                val sb = StringBuilder()
                val cl = ArrayList<Float>()
                val cr = ArrayList<Float>()
                var segLastRight = -Float.MAX_VALUE
                for (g in seg) {
                    val gap = g.left - segLastRight
                    if (segLastRight > -Float.MAX_VALUE && gap > inferredWordGap) {
                        sb.append(' ')
                        cl.add(segLastRight)
                        cr.add(g.left)
                    }
                    val n = g.text.length
                    for (i in 0 until n) {
                        sb.append(g.text[i])
                        cl.add(g.left + (g.right - g.left) * i / n)
                        cr.add(g.left + (g.right - g.left) * (i + 1) / n)
                    }
                    segLastRight = maxOf(segLastRight, g.right)
                }

                val raw = sb.toString()
                val startI = raw.indexOfFirst { !it.isWhitespace() }
                val endI = raw.indexOfLast { !it.isWhitespace() }
                if (startI < 0) continue

                val text = raw.substring(startI, endI + 1)
                val charLefts = FloatArray(endI - startI + 1) { (cl[startI + it] / pageWidth).coerceIn(0f, 1f) }
                val charRights = FloatArray(endI - startI + 1) { (cr[startI + it] / pageWidth).coerceIn(0f, 1f) }

                val minX = seg.minOf { it.left }
                val maxX = seg.maxOf { it.right }
                val minY = seg.minOf { it.top }.coerceAtLeast(0f)
                val maxY = seg.maxOf { it.bottom }

                blocks.add(
                    PdfTextBlock(
                        id = "$pageIndex-${lineIdx++}",
                        text = text,
                        left = (minX / pageWidth).coerceIn(0f, 1f),
                        top = (minY / pageHeight).coerceIn(0f, 1f),
                        right = (maxX / pageWidth).coerceIn(0f, 1f),
                        bottom = (maxY / pageHeight).coerceIn(0f, 1f),
                        charLefts = charLefts,
                        charRights = charRights
                    )
                )
            }
        }
    }
}

fun PdfTextBlock.matchRects(lower: String, pageIndex: Int): List<PdfSearchMatch> {
    if (lower.isEmpty() || charLefts.isEmpty()) return emptyList()
    val bt = text.lowercase()
    val out = ArrayList<PdfSearchMatch>()
    var from = 0
    while (true) {
        val idx = bt.indexOf(lower, from)
        if (idx < 0) break
        val endC = idx + lower.length - 1
        if (idx < charLefts.size && endC < charRights.size) {
            out.add(PdfSearchMatch(pageIndex, charLefts[idx], top, charRights[endC], bottom))
        } else {
            out.add(PdfSearchMatch(pageIndex, left, top, right, bottom))
        }
        from = idx + lower.length
    }
    return out
}
