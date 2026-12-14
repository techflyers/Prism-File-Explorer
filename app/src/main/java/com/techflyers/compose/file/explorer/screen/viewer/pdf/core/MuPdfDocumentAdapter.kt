package com.techflyers.compose.file.explorer.screen.viewer.pdf.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.util.Size
import android.util.SparseArray
import androidx.core.graphics.createBitmap
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.PdfDocument
import androidx.pdf.PdfFeature
import androidx.pdf.RenderParams
import androidx.pdf.annotation.content.KeyedPdfAnnotation
import androidx.pdf.annotation.content.KeyedPdfObject
import androidx.pdf.annotation.content.PdfObject
import androidx.pdf.content.PageMatchBounds
import androidx.pdf.content.PageSelection
import androidx.pdf.content.PdfPageGotoLinkContent
import androidx.pdf.content.PdfPageLinkContent
import androidx.pdf.content.PdfPageTextContent
import androidx.pdf.content.SelectionBoundary
import androidx.pdf.models.FormWidgetInfo
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.Page
import com.artifex.mupdf.fitz.Point as FitzPoint
import com.artifex.mupdf.fitz.Quad
import com.artifex.mupdf.fitz.Rect as FitzRect
import com.artifex.mupdf.fitz.StructuredText
import com.artifex.mupdf.fitz.android.AndroidDrawDevice
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfSecurityService
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * [PdfDocument] backed by [MuPdfEngine] for [androidx.pdf.view.PdfView].
 *
 * Uses [AndroidDrawDevice] to render only the requested viewport/tile regions directly into
 * [PdfView]-sized bitmaps, keeping peak memory flat while rendering native PDF annotations
 * (`Highlight`, `FreeText`, `Ink`, `Stamp`, sticky notes, form widgets) on all Android versions.
 */
@ExperimentalPdfApi
class MuPdfDocumentAdapter private constructor(
    override val uri: Uri,
    private val document: Document
) : PdfDocument {

    private val nativeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "MuPdfRenderThread").apply { isDaemon = true }
    }
    private val nativeDispatcher = nativeExecutor.asCoroutineDispatcher()
    private val mutex = Mutex()
    private val pageBoundsCache = HashMap<Int, FitzRect>()
    private val invalidatedListeners =
        CopyOnWriteArrayList<Pair<Executor, PdfDocument.OnPdfContentInvalidatedListener>>()

    private val closed = AtomicBoolean(false)

    override val pageCount: Int = document.countPages()

    override val linearizationStatus: Int = PdfDocument.LINEARIZATION_STATUS_UNKNOWN

    override val renderParams: RenderParams = RenderParams(
        RenderParams.RENDER_MODE_FOR_DISPLAY,
        RenderParams.FLAG_RENDER_TEXT_ANNOTATIONS or
            RenderParams.FLAG_RENDER_HIGHLIGHT_ANNOTATIONS or
            RenderParams.FLAG_RENDER_STAMP_ANNOTATIONS or
            RenderParams.FLAG_RENDER_FREETEXT,
        RenderParams.RENDER_FORM_CONTENT_ENABLED
    )

    override val formType: Int = PdfDocument.PDF_FORM_TYPE_NONE

    private suspend fun <T> withDocument(block: (Document) -> T): T = withContext(nativeDispatcher) {
        mutex.withLock {
            if (closed.get()) {
                throw kotlinx.coroutines.CancellationException("MuPdfDocumentAdapter is already closed")
            }
            block(document)
        }
    }

    private fun getOrLoadPageBounds(doc: Document, pageNumber: Int): FitzRect {
        pageBoundsCache[pageNumber]?.let { return it }
        val page = doc.loadPage(pageNumber)
        return try {
            val bounds = page.bounds
            pageBoundsCache[pageNumber] = bounds
            bounds
        } finally {
            page.destroy()
        }
    }

    private fun toPageInfo(pageNumber: Int, bounds: FitzRect): PdfDocument.PageInfo {
        val w = max(1, (bounds.x1 - bounds.x0).roundToInt())
        val h = max(1, (bounds.y1 - bounds.y0).roundToInt())
        return PdfDocument.PageInfo(pageNumber, h, w, emptyList())
    }

    override suspend fun getPageInfo(pageNumber: Int): PdfDocument.PageInfo =
        getPageInfo(pageNumber, PdfDocument.PAGE_INFO_EXCLUDE_FORM_WIDGETS)

    override suspend fun getPageInfo(pageNumber: Int, pageInfoFlags: Long): PdfDocument.PageInfo =
        withDocument { doc ->
            if (pageNumber !in 0 until pageCount) {
                return@withDocument PdfDocument.PageInfo(pageNumber, 1, 1, emptyList())
            }
            toPageInfo(pageNumber, getOrLoadPageBounds(doc, pageNumber))
        }

    override suspend fun getPageInfos(pageRange: IntRange): List<PdfDocument.PageInfo> =
        getPageInfos(pageRange, PdfDocument.PAGE_INFO_EXCLUDE_FORM_WIDGETS)

    override suspend fun getPageInfos(
        pageRange: IntRange,
        pageInfoFlags: Long
    ): List<PdfDocument.PageInfo> = withDocument { doc ->
        val clampedEnd = min(pageRange.last, pageCount - 1)
        if (pageRange.first > clampedEnd || pageRange.first < 0) return@withDocument emptyList()
        (pageRange.first..clampedEnd).map { pageNum ->
            toPageInfo(pageNum, getOrLoadPageBounds(doc, pageNum))
        }
    }

    override suspend fun searchDocument(
        query: String,
        pageRange: IntRange
    ): SparseArray<List<PageMatchBounds>> = withDocument { doc ->
        val result = SparseArray<List<PageMatchBounds>>()
        if (query.isBlank()) return@withDocument result
        val start = max(0, pageRange.first)
        val end = min(pageCount - 1, pageRange.last)
        for (pageNum in start..end) {
            val page = doc.loadPage(pageNum)
            try {
                val bounds = getOrLoadPageBounds(doc, pageNum)
                val hits = page.search(query) ?: continue
                if (hits.isNotEmpty()) {
                    val matches = hits.mapNotNull { quads ->
                        val rects = quads.map { q -> quadToNormalizedRectF(q, bounds) }
                            .filter { !it.isEmpty }
                        if (rects.isNotEmpty()) PageMatchBounds(rects, 0) else null
                    }
                    if (matches.isNotEmpty()) {
                        result.put(pageNum, matches)
                    }
                }
            } finally {
                page.destroy()
            }
        }
        result
    }

    override suspend fun getSelectionBounds(
        pageNumber: Int,
        start: PointF,
        stop: PointF
    ): PageSelection? = withDocument { doc ->
        if (pageNumber !in 0 until pageCount) return@withDocument null
        val page = doc.loadPage(pageNumber)
        try {
            val bounds = getOrLoadPageBounds(doc, pageNumber)
            val stext = page.toStructuredText()
            try {
                val p1 = FitzPoint(start.x + bounds.x0, start.y + bounds.y0)
                val p2 = FitzPoint(stop.x + bounds.x0, stop.y + bounds.y0)
                val quads = stext.highlight(p1, p2)
                val text = stext.copy(p1, p2).orEmpty()
                if (quads.isNullOrEmpty() && text.isBlank()) return@withDocument null

                val rects = mergeLineRects(quads.map { quadToNormalizedRectF(it, bounds) })
                if (rects.isEmpty()) return@withDocument null

                val chars = flattenChars(stext)
                val startIdx = findNearestCharIndex(chars, p1).coerceAtLeast(0)
                val stopIdx = findNearestCharIndex(chars, p2).coerceAtLeast(startIdx)
                PageSelection(
                    pageNumber,
                    SelectionBoundary(startIdx, Point(start.x.roundToInt(), start.y.roundToInt()), false),
                    SelectionBoundary(stopIdx, Point(stop.x.roundToInt(), stop.y.roundToInt()), false),
                    listOf(PdfPageTextContent(rects, text))
                )
            } finally {
                stext.destroy()
            }
        } finally {
            page.destroy()
        }
    }

    override suspend fun getSelectionBounds(
        pageNumber: Int,
        start: SelectionBoundary,
        stop: SelectionBoundary
    ): PageSelection? = withDocument { doc ->
        if (pageNumber !in 0 until pageCount) return@withDocument null
        val page = doc.loadPage(pageNumber)
        try {
            val bounds = getOrLoadPageBounds(doc, pageNumber)
            val stext = page.toStructuredText()
            try {
                val chars = flattenChars(stext)
                if (chars.isEmpty()) return@withDocument null

                val p1 = boundaryToFitzPoint(start, chars, bounds)
                val p2 = boundaryToFitzPoint(stop, chars, bounds)
                val quads = stext.highlight(p1, p2)
                val text = stext.copy(p1, p2).orEmpty()
                if (quads.isNullOrEmpty() && text.isBlank()) return@withDocument null

                val rects = mergeLineRects(quads.map { quadToNormalizedRectF(it, bounds) })
                if (rects.isEmpty()) return@withDocument null

                val idx1 = findNearestCharIndex(chars, p1).coerceAtLeast(0)
                val idx2 = findNearestCharIndex(chars, p2).coerceAtLeast(0)
                val pt1 = Point((p1.x - bounds.x0).roundToInt(), (p1.y - bounds.y0).roundToInt())
                val pt2 = Point((p2.x - bounds.x0).roundToInt(), (p2.y - bounds.y0).roundToInt())

                PageSelection(
                    pageNumber,
                    SelectionBoundary(min(idx1, idx2), pt1, false),
                    SelectionBoundary(max(idx1, idx2), pt2, false),
                    listOf(PdfPageTextContent(rects, text))
                )
            } finally {
                stext.destroy()
            }
        } finally {
            page.destroy()
        }
    }

    override suspend fun getSelectAllSelectionBounds(pageNumber: Int): PageSelection? =
        withDocument { doc ->
            if (pageNumber !in 0 until pageCount) return@withDocument null
            val page = doc.loadPage(pageNumber)
            try {
                val bounds = getOrLoadPageBounds(doc, pageNumber)
                val stext = page.toStructuredText()
                try {
                    val chars = flattenChars(stext)
                    if (chars.isEmpty()) return@withDocument null
                    val first = chars.first()
                    val last = chars.last()
                    val p1 = FitzPoint((first.quad.ul_x + first.quad.ll_x) / 2f, (first.quad.ul_y + first.quad.ll_y) / 2f)
                    val p2 = FitzPoint((last.quad.ur_x + last.quad.lr_x) / 2f, (last.quad.ur_y + last.quad.lr_y) / 2f)
                    val quads = stext.highlight(p1, p2)
                    val text = stext.asText().orEmpty()
                    val rects = mergeLineRects(quads.map { quadToNormalizedRectF(it, bounds) })
                    if (rects.isEmpty()) return@withDocument null
                    PageSelection(
                        pageNumber,
                        SelectionBoundary(0, Point((p1.x - bounds.x0).roundToInt(), (p1.y - bounds.y0).roundToInt()), false),
                        SelectionBoundary(chars.lastIndex, Point((p2.x - bounds.x0).roundToInt(), (p2.y - bounds.y0).roundToInt()), false),
                        listOf(PdfPageTextContent(rects, text))
                    )
                } finally {
                    stext.destroy()
                }
            } finally {
                page.destroy()
            }
        }

    override suspend fun getPageContent(pageNumber: Int): PdfDocument.PdfPageContent? =
        withDocument { doc ->
            if (pageNumber !in 0 until pageCount) return@withDocument null
            val page = doc.loadPage(pageNumber)
            try {
                val bounds = getOrLoadPageBounds(doc, pageNumber)
                val stext = page.toStructuredText()
                try {
                    val textContents = stext.blocks.orEmpty().mapNotNull { block ->
                        val lines = block.lines.orEmpty()
                        val str = lines.joinToString("\n") { line ->
                            line.chars.orEmpty().joinToString("") { ch ->
                                String(Character.toChars(ch.c))
                            }
                        }.trim()
                        if (str.isEmpty()) null
                        else PdfPageTextContent(listOf(fitzRectToNormalizedRectF(block.bbox, bounds)), str)
                    }
                    PdfDocument.PdfPageContent(textContents, emptyList())
                } finally {
                    stext.destroy()
                }
            } finally {
                page.destroy()
            }
        }

    override suspend fun getPageLinks(pageNumber: Int): PdfDocument.PdfPageLinks =
        withDocument { doc ->
            if (pageNumber !in 0 until pageCount) {
                return@withDocument PdfDocument.PdfPageLinks(emptyList(), emptyList())
            }
            val page = doc.loadPage(pageNumber)
            try {
                val bounds = getOrLoadPageBounds(doc, pageNumber)
                val gotoLinks = mutableListOf<PdfPageGotoLinkContent>()
                val externalLinks = mutableListOf<PdfPageLinkContent>()
                for (link in page.links.orEmpty()) {
                    try {
                        val rect = fitzRectToNormalizedRectF(link.bounds, bounds)
                        if (link.isExternal) {
                            val targetUri = link.uri?.let { runCatching { Uri.parse(it) }.getOrNull() }
                            if (targetUri != null) {
                                externalLinks.add(PdfPageLinkContent(listOf(rect), targetUri))
                            }
                        } else {
                            val dest = runCatching { doc.resolveLinkDestination(link) }.getOrNull()
                            if (dest != null) {
                                val targetPage = doc.pageNumberFromLocation(dest)
                                if (targetPage in 0 until pageCount) {
                                    gotoLinks.add(
                                        PdfPageGotoLinkContent(
                                            listOf(rect),
                                            PdfPageGotoLinkContent.Destination(
                                                targetPage,
                                                if (dest.hasX()) dest.x else 0f,
                                                if (dest.hasY()) dest.y else 0f,
                                                if (dest.hasZoom()) dest.zoom else 0f
                                            )
                                        )
                                    )
                                }
                            }
                        }
                    } finally {
                        link.destroy()
                    }
                }
                PdfDocument.PdfPageLinks(gotoLinks, externalLinks)
            } finally {
                page.destroy()
            }
        }

    override suspend fun getAnnotationsForPage(pageNumber: Int): List<KeyedPdfAnnotation> = emptyList()

    override suspend fun getPageObjects(pageNumber: Int, pageObjectFlags: Long): List<KeyedPdfObject> =
        emptyList()

    override suspend fun getFormWidgetInfos(pageNumber: Int, types: Long): List<FormWidgetInfo> =
        emptyList()

    override suspend fun getTopPageObjectAtPosition(pageNumber: Int, point: PointF): PdfObject? = null

    override fun getPageBitmapSource(pageNumber: Int): PdfDocument.BitmapSource =
        MuPdfBitmapSource(pageNumber)

    override fun addOnPdfContentInvalidatedListener(
        executor: Executor,
        listener: PdfDocument.OnPdfContentInvalidatedListener
    ) {
        invalidatedListeners.add(executor to listener)
    }

    override fun removeOnPdfContentInvalidatedListener(
        listener: PdfDocument.OnPdfContentInvalidatedListener
    ) {
        invalidatedListeners.removeAll { it.second == listener }
    }

    override fun isFeatureSupported(feature: PdfFeature): Boolean = when (feature) {
        PdfFeature.TEXT_SELECTION,
        PdfFeature.SEARCH,
        PdfFeature.ANNOTATIONS,
        PdfFeature.LINKS,
        PdfFeature.TEXT_EXTRACTION -> true
        else -> false
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching {
            runBlocking(nativeDispatcher) {
                mutex.withLock {
                    runCatching { document.destroy() }
                }
            }
        }
        nativeDispatcher.close()
        nativeExecutor.shutdown()
    }

    private inner class MuPdfBitmapSource(
        override val pageNumber: Int
    ) : PdfDocument.BitmapSource {

        override suspend fun getBitmap(
            scaledPageSizePx: Size,
            tileRegion: Rect?
        ): Bitmap = withDocument { doc ->
            if (pageNumber !in 0 until pageCount) {
                throw kotlinx.coroutines.CancellationException("Invalid page index $pageNumber")
            }
            val targetW = (tileRegion?.width() ?: scaledPageSizePx.width).coerceAtLeast(1)
            val targetH = (tileRegion?.height() ?: scaledPageSizePx.height).coerceAtLeast(1)
            val tileLeft = (tileRegion?.left ?: 0).toFloat()
            val tileTop = (tileRegion?.top ?: 0).toFloat()

            val bitmap = createBitmap(targetW, targetH)
            bitmap.eraseColor(Color.WHITE)

            val page: Page = doc.loadPage(pageNumber)
            try {
                val bounds = getOrLoadPageBounds(doc, pageNumber)
                val pageWidthPt = (bounds.x1 - bounds.x0).coerceAtLeast(1f)
                val pageHeightPt = (bounds.y1 - bounds.y0).coerceAtLeast(1f)
                val sx = scaledPageSizePx.width.toFloat() / pageWidthPt
                val sy = scaledPageSizePx.height.toFloat() / pageHeightPt

                val matrix = Matrix(
                    sx, 0f,
                    0f, sy,
                    -bounds.x0 * sx - tileLeft,
                    -bounds.y0 * sy - tileTop
                )

                val device = AndroidDrawDevice(bitmap)
                try {
                    page.run(device, matrix, null)
                } finally {
                    device.destroy()
                }
            } finally {
                page.destroy()
            }
            bitmap
        }

        override fun close() = Unit
    }

    private fun quadToNormalizedRectF(q: Quad, bounds: FitzRect): RectF {
        val left = min(min(q.ul_x, q.ur_x), min(q.ll_x, q.lr_x)) - bounds.x0
        val top = min(min(q.ul_y, q.ur_y), min(q.ll_y, q.lr_y)) - bounds.y0
        val right = max(max(q.ul_x, q.ur_x), max(q.ll_x, q.lr_x)) - bounds.x0
        val bottom = max(max(q.ul_y, q.ur_y), max(q.ll_y, q.lr_y)) - bounds.y0
        return RectF(left, top, right, bottom)
    }

    private fun fitzRectToNormalizedRectF(r: FitzRect, bounds: FitzRect): RectF =
        RectF(r.x0 - bounds.x0, r.y0 - bounds.y0, r.x1 - bounds.x0, r.y1 - bounds.y0)

    private fun mergeLineRects(rects: List<RectF>): List<RectF> {
        if (rects.size <= 1) return rects
        val merged = mutableListOf<RectF>()
        var current = RectF(rects[0])
        for (i in 1 until rects.size) {
            val next = rects[i]
            val sameLine = kotlin.math.abs(current.centerY() - next.centerY()) <
                max(current.height(), next.height()) * 0.55f
            if (sameLine) {
                current.union(next)
            } else {
                merged.add(current)
                current = RectF(next)
            }
        }
        merged.add(current)
        return merged
    }

    private fun flattenChars(stext: StructuredText): List<StructuredText.TextChar> {
        val out = mutableListOf<StructuredText.TextChar>()
        for (block in stext.blocks.orEmpty()) {
            for (line in block.lines.orEmpty()) {
                for (ch in line.chars.orEmpty()) {
                    out.add(ch)
                }
            }
        }
        return out
    }

    private fun boundaryToFitzPoint(
        boundary: SelectionBoundary,
        chars: List<StructuredText.TextChar>,
        bounds: FitzRect
    ): FitzPoint {
        val pt = boundary.point
        if (pt != null) {
            return FitzPoint(pt.x.toFloat() + bounds.x0, pt.y.toFloat() + bounds.y0)
        }
        val idx = boundary.index.coerceIn(0, chars.lastIndex)
        val q = chars[idx].quad
        return FitzPoint((q.ul_x + q.lr_x) / 2f, (q.ul_y + q.lr_y) / 2f)
    }

    private fun findNearestCharIndex(
        chars: List<StructuredText.TextChar>,
        target: FitzPoint
    ): Int {
        if (chars.isEmpty()) return -1
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        for (i in chars.indices) {
            val q = chars[i].quad
            val cx = (q.ul_x + q.lr_x) / 2f
            val cy = (q.ul_y + q.lr_y) / 2f
            val dx = cx - target.x
            val dy = cy - target.y
            val dist = dx * dx + dy * dy
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = i
            }
        }
        return bestIdx
    }

    companion object {
        fun open(context: Context, uri: Uri, password: String? = null): MuPdfDocumentAdapter {
            val doc = MuPdfEngine.openDocument(context, uri)
            try {
                if (doc.needsPassword()) {
                    if (password == null || !doc.authenticatePassword(password)) {
                        throw PdfSecurityService.PasswordRequiredException()
                    }
                }
                return MuPdfDocumentAdapter(uri, doc)
            } catch (t: Throwable) {
                runCatching { doc.destroy() }
                throw t
            }
        }
    }
}
