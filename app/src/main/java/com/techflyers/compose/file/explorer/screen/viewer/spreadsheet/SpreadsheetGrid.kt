package com.techflyers.compose.file.explorer.screen.viewer.spreadsheet

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.utils.xlsx.CellRange
import com.techflyers.compose.file.explorer.utils.xlsx.SheetLayout
import com.techflyers.compose.file.explorer.utils.xlsx.ValidationKind
import com.techflyers.compose.file.explorer.utils.xlsx.XlsxPainter
import com.techflyers.compose.file.explorer.utils.xlsx.XlsxRefs
import com.techflyers.compose.file.explorer.utils.xlsx.XlsxSheet
import kotlin.math.abs

/** The selected range plus the cell typing goes into. */
data class GridSelection(val anchorR: Int, val anchorC: Int, val range: CellRange) {
    val isWholeColumn get() = range.r1 == 0 && range.r2 == XlsxRefs.MaxRow
    val isWholeRow get() = range.c1 == 0 && range.c2 == XlsxRefs.MaxCol

    companion object {
        fun cell(r: Int, c: Int, sheet: XlsxSheet): GridSelection =
            GridSelection(r, c, sheet.mergeAt(r, c) ?: CellRange(r, c, r, c))
    }
}

/** Colours for the grid chrome (headers, selection), derived from the app theme. */
class GridColors(
    val surface: Color,
    val headerBand: Color,
    val headerText: Color,
    val headerDivider: Color,
    val accent: Color
)

/**
 * The spreadsheet grid.
 *
 * Every row is a single draw call into [XlsxPainter] inside a LazyColumn.
 * Horizontal scrolling is handled by draw-time offset.
 * Column letters and row numbers are sticky, with direct-manipulation resize handles
 * for both individual columns and individual rows (usable in both view & edit modes).
 */
@Composable
internal fun SpreadsheetGrid(
    sheet: XlsxSheet,
    layout: SheetLayout,
    painter: XlsxPainter,
    version: Int,
    zoom: Float,
    listState: LazyListState,
    scrollX: MutableFloatState,
    selection: GridSelection?,
    matches: List<Pair<Int, Int>>,
    currentMatch: Pair<Int, Int>?,
    colors: GridColors,
    editMode: Boolean,
    flingBehavior: androidx.compose.foundation.gestures.FlingBehavior,
    onSelect: (GridSelection) -> Unit,
    onTapSelected: (Int, Int) -> Unit,
    onDropdown: (r: Int, c: Int, anchorInRoot: Rect) -> Unit,
    onZoom: (Float) -> Unit,
    onColumnResize: (Int, Float?) -> Unit,
    onRowResize: (Int, Float?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    customScrollRows: IntArray? = null
) {
    val density = LocalDensity.current
    val scale = density.density * zoom
    val headerH = with(density) { 30.dp.toPx() }
    val gutterW = with(density) { ((layout.nRows.toString().length * 7 + 26).dp).toPx() }
    val frozenW = layout.frozenWidth * scale
    val frozenH = layout.frozenHeight * scale
    val fc = sheet.frozenCols.coerceAtMost(layout.nCols)
    val handleR = with(density) { 7.dp.toPx() }
    val chevronW = with(density) { 22.dp.toPx() }

    val currentSelection by rememberUpdatedState(selection)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnTapSelected by rememberUpdatedState(onTapSelected)
    val currentOnDropdown by rememberUpdatedState(onDropdown)
    val currentOnZoom by rememberUpdatedState(onZoom)
    val currentOnResize by rememberUpdatedState(onColumnResize)
    val currentOnRowResize by rememberUpdatedState(onRowResize)
    val currentEdit by rememberUpdatedState(editMode)
    val effectiveScrollRows = customScrollRows ?: layout.scrollRows
    val geo = rememberUpdatedState(Geo(layout, scale, frozenW, frozenH, fc, gutterW, headerH, effectiveScrollRows))

    var gridOrigin by remember { mutableStateOf(Offset.Zero) }
    var colResize by remember { mutableStateOf<Pair<Int, Float>?>(null) }
    var rowResize by remember { mutableStateOf<Pair<Int, Float>?>(null) }

    val headerPaint = remember(density.density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
            textSize = with(density) { 12.dp.toPx() }
        }
    }
    val badgeTextPaint = remember(density.density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = with(density) { 11.dp.toPx() }
            color = android.graphics.Color.WHITE
        }
    }
    val bandPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    var viewportW by remember { mutableStateOf(0f) }
    val maxScroll = ((layout.totalWidth - layout.frozenWidth) * scale - (viewportW - gutterW - frozenW)).coerceAtLeast(0f)

    LaunchedEffect(maxScroll) {
        val current = scrollX.floatValue
        if (current > maxScroll) scrollX.floatValue = maxScroll
    }
    val hState = rememberScrollableState { delta ->
        val old = scrollX.floatValue
        val next = (old - delta).coerceIn(0f, maxScroll)
        scrollX.floatValue = next
        old - next
    }

    fun rowRect(g: Geo, r: Int): Pair<Float, Float>? {
        if (r < sheet.frozenRows) return g.layout.rowY[r] * g.scale to g.layout.rowY[r + 1] * g.scale
        val visible = listState.layoutInfo.visibleItemsInfo.firstOrNull { g.scrollRows.getOrNull(it.index) == r }
        if (visible != null) {
            val top = g.frozenH + visible.offset
            val bottom = top + visible.size
            return top to bottom
        }
        if (customScrollRows == null) {
            val first = listState.layoutInfo.visibleItemsInfo.firstOrNull() ?: return null
            val firstRow = g.scrollRows.getOrNull(first.index) ?: return null
            val top = g.frozenH + first.offset + (g.layout.rowY[r.coerceAtMost(g.layout.nRows)] - g.layout.rowY[firstRow]) * g.scale
            val bottom = top + (g.layout.rowY[(r + 1).coerceAtMost(g.layout.nRows)] - g.layout.rowY[r.coerceAtMost(g.layout.nRows)]) * g.scale
            return top to bottom
        }
        return null
    }

    fun colLeft(g: Geo, c: Int): Float {
        val cc = c.coerceIn(0, g.layout.nCols)
        return if (cc < g.fc) g.layout.colX[cc] * g.scale
        else g.frozenW + (g.layout.colX[cc] - g.layout.colX[g.fc]) * g.scale - scrollX.floatValue
    }

    fun hit(g: Geo, p: Offset): Pair<Int, Int>? {
        val r = if (p.y < g.frozenH) g.layout.rowAt(p.y / g.scale) else {
            val y = p.y - g.frozenH
            val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size } ?: return null
            g.scrollRows.getOrNull(item.index) ?: return null
        }
        val cx = p.x - g.gutterW
        if (cx < 0f) return r to -1
        val c = if (cx < g.frozenW) g.layout.colAt(cx / g.scale)
        else g.layout.colAt(g.layout.colX[g.fc] + (cx - g.frozenW + scrollX.floatValue) / g.scale)
        return r to c
    }

    fun hitRowResizeEdge(g: Geo, y: Float, slop: Float): Int {
        // Check frozen rows first
        for (r in 0 until sheet.frozenRows.coerceAtMost(g.layout.nRows)) {
            val bottom = g.layout.rowY[r + 1] * g.scale
            if (abs(y - bottom) < slop && g.layout.rowH(r) > 0f) return r
        }
        // Check visible scrolling rows
        for (item in listState.layoutInfo.visibleItemsInfo) {
            val r = g.scrollRows.getOrNull(item.index) ?: continue
            val bottom = g.frozenH + item.offset + item.size
            if (abs(y - bottom) < slop && g.layout.rowH(r) > 0f) return r
        }
        return -1
    }

    fun hitColResizeEdge(g: Geo, x: Float, viewWidth: Float, slop: Float): Int {
        for (c in 0 until g.layout.nCols) {
            val edge = g.gutterW + colLeft(g, c + 1)
            if (edge > viewWidth + slop) break
            if (abs(x - edge) < slop && g.layout.colW(c) > 0f) return c
        }
        return -1
    }

    fun selectionRect(g: Geo, s: GridSelection): Rect? {
        val r2 = s.range.r2.coerceAtMost(g.layout.nRows - 1)
        val c2 = s.range.c2.coerceAtMost(g.layout.nCols - 1)
        val top = rowRect(g, s.range.r1)?.first ?: return null
        val bottom = rowRect(g, r2)?.second ?: return null
        val left = g.gutterW + colLeft(g, s.range.c1)
        val right = g.gutterW + colLeft(g, c2 + 1)
        return Rect(left, top, right, bottom)
    }

    fun chevronRect(g: Geo, s: GridSelection): Rect? {
        if (!currentEdit) return null
        if (!s.range.isSingle && sheet.mergeAt(s.anchorR, s.anchorC) != s.range) return null
        val v = sheet.validationAt(s.anchorR, s.anchorC) ?: return null
        if (v.kind != ValidationKind.LIST || v.showDropDown) return null
        val rect = selectionRect(g, s) ?: return null
        val h = minOf(rect.height, chevronW)
        return Rect(rect.right + 2f, rect.bottom - h, rect.right + 2f + chevronW, rect.bottom)
    }

    Column(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { viewportW = it.size.width.toFloat(); gridOrigin = it.positionInRoot() }
            .scrollable(hState, Orientation.Horizontal)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val e = awaitPointerEvent()
                        if (e.changes.count { it.pressed } >= 2) {
                            val z = e.calculateZoom()
                            if (z != 1f) { currentOnZoom(z); e.changes.forEach { it.consume() } }
                        }
                    } while (e.changes.any { it.pressed })
                }
            }
    ) {
        // ── Column Header with Direct-Manipulation Resize Handles ──────────────
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val g = geo.value
                        val slop = 14.dp.toPx()
                        val col = hitColResizeEdge(g, down.position.x, size.width.toFloat(), slop)
                        if (col < 0) return@awaitEachGesture
                        var w = g.layout.colW(col)
                        var dragged = false
                        val touchSlop = viewConfiguration.touchSlop * 0.5f
                        var accumDx = 0f
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            val dx = ch.positionChange().x
                            accumDx += dx
                            if (!dragged && abs(accumDx) > touchSlop) {
                                dragged = true
                                colResize = col to w
                            }
                            if (dragged) {
                                w = (w + dx / g.scale).coerceIn(20f, 1200f)
                                colResize = col to w
                                ch.consume()
                            }
                        }
                        if (dragged) {
                            colResize = null
                            currentOnResize(col, SheetLayout.charsFromPx(w))
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { p ->
                            val g = geo.value
                            val col = hitColResizeEdge(g, p.x, size.width.toFloat(), 16.dp.toPx())
                            if (col >= 0) {
                                currentOnResize(col, null)
                            }
                        },
                        onTap = { p ->
                            val g = geo.value
                            val cx = p.x - g.gutterW
                            if (cx < 0f) return@detectTapGestures
                            val c = if (cx < g.frozenW) g.layout.colAt(cx / g.scale)
                            else g.layout.colAt(g.layout.colX[g.fc] + (cx - g.frozenW + scrollX.floatValue) / g.scale)
                            currentOnSelect(GridSelection(0, c, CellRange(0, c, XlsxRefs.MaxRow, c)))
                        }
                    )
                }
                .drawBehind {
                    val g = geo.value
                    val sel = currentSelection
                    drawRect(colors.headerBand)
                    drawIntoCanvas { cv ->
                        val nc = cv.nativeCanvas
                        nc.save()
                        nc.clipRect(g.gutterW, 0f, size.width, size.height)
                        fun drawCol(c: Int) {
                            val w = g.layout.colW(c) * g.scale
                            if (w <= 0f) return
                            val x = g.gutterW + colLeft(g, c)
                            if (x > size.width || x + w < g.gutterW) return
                            val inSel = sel != null && c in sel.range.c1..sel.range.c2
                            val isResizing = colResize?.first == c
                            if (inSel || isResizing) {
                                bandPaint.color = colors.accent.copy(alpha = if (isResizing || sel?.isWholeColumn == true) 0.28f else 0.14f).toArgb()
                                nc.drawRect(x, 0f, x + w, size.height, bandPaint)
                            }
                            headerPaint.color = (if (inSel || isResizing) colors.accent else colors.headerText).toArgb()
                            headerPaint.isFakeBoldText = inSel || isResizing
                            val fm = headerPaint.fontMetrics
                            nc.drawText(XlsxRefs.colLetter(c), x + w / 2f, size.height / 2f - (fm.ascent + fm.descent) / 2f, headerPaint)

                            // Visible resize handle pill on right edge of each column header
                            val pillW = if (inSel || isResizing) 3.dp.toPx() else 2.dp.toPx()
                            val pillH = if (inSel || isResizing) size.height * 0.56f else size.height * 0.40f
                            val pillTop = (size.height - pillH) / 2f
                            bandPaint.color = if (inSel || isResizing) {
                                colors.accent.copy(alpha = 0.85f).toArgb()
                            } else {
                                colors.headerDivider.toArgb()
                            }
                            val rRect = RectF(x + w - pillW - 1.dp.toPx(), pillTop, x + w - 1.dp.toPx(), pillTop + pillH)
                            nc.drawRoundRect(rRect, pillW / 2f, pillW / 2f, bandPaint)
                        }
                        val startC = g.layout.colAt(g.layout.colX[g.fc] + scrollX.floatValue / g.scale)
                        var c = maxOf(g.fc, startC)
                        nc.save()
                        nc.clipRect(g.gutterW + g.frozenW, 0f, size.width, size.height)
                        while (c < g.layout.nCols && g.gutterW + colLeft(g, c) < size.width) { drawCol(c); c++ }
                        nc.restore()
                        for (fcI in 0 until g.fc) drawCol(fcI)
                        nc.restore()
                    }
                    drawLine(colors.headerDivider, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1f)
                    drawLine(colors.headerDivider, Offset(g.gutterW - 0.5f, 0f), Offset(g.gutterW - 0.5f, size.height), 1f)
                    if (g.frozenW > 0f) drawLine(colors.headerDivider, Offset(g.gutterW + g.frozenW, 0f), Offset(g.gutterW + g.frozenW, size.height), 2f)
                    colResize?.let { (rc, w) ->
                        val x = g.gutterW + colLeft(g, rc) + w * g.scale
                        drawLine(colors.accent, Offset(x, 0f), Offset(x, size.height), 2.5.dp.toPx())
                    }
                }
        )

        // ── Body with Row Gutter Resize Handles ────────────────────────────────
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
                // Row resize drag gesture in left gutter
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val g = geo.value
                        if (down.position.x > g.gutterW + 6.dp.toPx()) return@awaitEachGesture
                        val row = hitRowResizeEdge(g, down.position.y, 12.dp.toPx())
                        if (row < 0) return@awaitEachGesture
                        var hPx = g.layout.rowH(row)
                        var dragged = false
                        val touchSlop = viewConfiguration.touchSlop * 0.5f
                        var accumDy = 0f
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            val dy = ch.positionChange().y
                            accumDy += dy
                            if (!dragged && abs(accumDy) > touchSlop) {
                                dragged = true
                                rowResize = row to hPx
                            }
                            if (dragged) {
                                hPx = (hPx + dy / g.scale).coerceIn(14f, 600f)
                                rowResize = row to hPx
                                ch.consume()
                            }
                        }
                        if (dragged) {
                            rowResize = null
                            // Excel row height is in points (96dpi px * 3 / 4 = pt)
                            val pt = (hPx * 3f / 4f).coerceIn(10f, 450f)
                            currentOnRowResize(row, pt)
                        }
                    }
                }
                // Selection corner handle drag
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val sel = currentSelection ?: return@awaitEachGesture
                        val g = geo.value
                        val rect = selectionRect(g, sel) ?: return@awaitEachGesture
                        val grab = handleR * 3.2f
                        val tl = (down.position - rect.topLeft).getDistance() < grab
                        val br = (down.position - rect.bottomRight).getDistance() < grab
                        if (!tl && !br) return@awaitEachGesture
                        down.consume()
                        val fixedR = if (br) sel.range.r1 else sel.range.r2
                        val fixedC = if (br) sel.range.c1 else sel.range.c2
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            ch.consume()
                            val h = hit(g, ch.position) ?: continue
                            val c = h.second.coerceAtLeast(0)
                            var range = CellRange.of(fixedR, fixedC, h.first, c)
                            for (m in sheet.merges) if (m.r1 <= range.r2 && m.r2 >= range.r1 && m.c1 <= range.c2 && m.c2 >= range.c1) {
                                range = CellRange(minOf(range.r1, m.r1), minOf(range.c1, m.c1), maxOf(range.r2, m.r2), maxOf(range.c2, m.c2))
                            }
                            currentOnSelect(sel.copy(range = range))
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { p ->
                            val g = geo.value
                            if (p.x <= g.gutterW + 6.dp.toPx()) {
                                val row = hitRowResizeEdge(g, p.y, 14.dp.toPx())
                                if (row >= 0) {
                                    currentOnRowResize(row, null)
                                    return@detectTapGestures
                                }
                            }
                        },
                        onTap = { p ->
                            val g = geo.value
                            val sel = currentSelection
                            if (sel != null) {
                                chevronRect(g, sel)?.let { cr ->
                                    if (cr.inflate(8.dp.toPx()).contains(p)) {
                                        val rect = selectionRect(g, sel) ?: cr
                                        currentOnDropdown(sel.anchorR, sel.anchorC, rect.translate(gridOrigin + Offset(0f, g.headerH)))
                                        return@detectTapGestures
                                    }
                                }
                            }
                            val (r, c) = hit(g, p) ?: return@detectTapGestures
                            if (c < 0) {
                                currentOnSelect(GridSelection(r, 0, CellRange(r, 0, r, XlsxRefs.MaxCol)))
                                return@detectTapGestures
                            }
                            val next = GridSelection.cell(r, c, sheet)
                            if (sel != null && sel.range == next.range && sel.anchorR == next.anchorR && sel.anchorC == next.anchorC) {
                                currentOnTapSelected(next.anchorR, next.anchorC)
                            } else currentOnSelect(next)
                        }
                    )
                }
        ) {
            Column(Modifier.fillMaxSize()) {
                for (r in 0 until sheet.frozenRows.coerceAtMost(layout.nRows)) {
                    val h = layout.rowH(r) * scale
                    if (h <= 0f) continue
                    Spacer(
                        Modifier.fillMaxWidth().height(with(density) { h.toDp() })
                            .drawBehind {
                                drawGridRow(
                                    r, painter, layout, geo.value, scrollX.floatValue, colors,
                                    headerPaint, bandPaint, currentSelection, rowResize?.first == r
                                ) { m -> m.r1 == r }
                            }
                    )
                }
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    state = listState,
                    flingBehavior = flingBehavior
                ) {
                    items(count = effectiveScrollRows.size, key = { effectiveScrollRows[it] }) { i ->
                        val r = effectiveScrollRows[i]
                        val h = layout.rowH(r) * scale
                        Spacer(
                            Modifier.fillMaxWidth().height(with(density) { h.toDp() })
                                .drawBehind {
                                    @Suppress("UNUSED_EXPRESSION") version
                                    drawGridRow(
                                        r, painter, layout, geo.value, scrollX.floatValue, colors,
                                        headerPaint, bandPaint, currentSelection, rowResize?.first == r
                                    ) { m ->
                                        val firstRow = effectiveScrollRows.getOrElse(listState.firstVisibleItemIndex) { 0 }
                                        r == maxOf(m.r1, firstRow, sheet.frozenRows)
                                    }
                                }
                        )
                    }
                }
            }
            if (frozenH > 0f) {
                Spacer(Modifier.fillMaxSize().drawBehind {
                    drawLine(colors.headerDivider, Offset(0f, frozenH), Offset(size.width, frozenH), 2f)
                })
            }
            if (frozenW > 0f) {
                Spacer(Modifier.fillMaxSize().drawBehind {
                    drawLine(colors.headerDivider, Offset(gutterW + frozenW, 0f), Offset(gutterW + frozenW, size.height), 2f)
                })
            }

            // ── Overlay: search hits, selection, handles, resize guides & live badges ──
            Spacer(
                Modifier.fillMaxSize().drawBehind {
                    val g = geo.value
                    @Suppress("UNUSED_EXPRESSION") version
                    clipRect(g.gutterW) {
                        if (matches.isNotEmpty()) {
                            val visibleRowSet = listState.layoutInfo.visibleItemsInfo.mapNotNull { effectiveScrollRows.getOrNull(it.index) }.toSet()
                            for (m in matches) {
                                if (m.first !in visibleRowSet && m.first >= sheet.frozenRows) continue
                                val rect = selectionRect(g, GridSelection.cell(m.first, m.second, sheet)) ?: continue
                                val cur = m == currentMatch
                                drawRect(colors.accent.copy(alpha = if (cur) 0.45f else 0.18f), rect.topLeft, rect.size)
                            }
                        }
                        val sel = currentSelection
                        if (sel != null) {
                            val rect = selectionRect(g, sel)
                            if (rect != null) {
                                if (!sel.range.isSingle && sheet.mergeAt(sel.anchorR, sel.anchorC) != sel.range) {
                                    drawRect(colors.accent.copy(alpha = 0.10f), rect.topLeft, rect.size)
                                }
                                drawRect(colors.accent, rect.topLeft, rect.size, style = Stroke(2.dp.toPx()))
                                if (currentEdit || !sel.range.isSingle) {
                                    for (pt in listOf(rect.topLeft, rect.bottomRight)) {
                                        drawCircle(Color.White, handleR + 1.5.dp.toPx(), pt)
                                        drawCircle(colors.accent, handleR, pt)
                                    }
                                }
                                chevronRect(g, sel)?.let { cr ->
                                    drawRoundRect(
                                        colors.surface, cr.topLeft, cr.size,
                                        androidx.compose.ui.geometry.CornerRadius(5.dp.toPx())
                                    )
                                    drawRoundRect(
                                        colors.headerDivider, cr.topLeft, cr.size,
                                        androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()), style = Stroke(1f)
                                    )
                                    val cx = cr.center.x
                                    val cy = cr.center.y
                                    val s = 4.dp.toPx()
                                    val path = androidx.compose.ui.graphics.Path().apply {
                                        moveTo(cx - s, cy - s / 2); lineTo(cx, cy + s / 2); lineTo(cx + s, cy - s / 2)
                                    }
                                    drawPath(path, colors.accent, style = Stroke(1.8.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                                }
                            }
                        }
                    }

                    // Active Column Resize Guide + Live Dimension Pill
                    colResize?.let { (rc, w) ->
                        val x = (g.gutterW + colLeft(g, rc) + w * g.scale).coerceIn(g.gutterW, size.width - 2f)
                        drawLine(colors.accent, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                        val label = "${XlsxRefs.colLetter(rc)} · ${w.toInt()} px"
                        drawIntoCanvas { cv ->
                            val nc = cv.nativeCanvas
                            val tw = badgeTextPaint.measureText(label)
                            val padH = 10.dp.toPx()
                            val badgeW = tw + padH * 2
                            val badgeH = 24.dp.toPx()
                            val bx = (x - badgeW / 2f).coerceIn(g.gutterW + 4.dp.toPx(), (size.width - badgeW - 4.dp.toPx()).coerceAtLeast(g.gutterW))
                            val by = 10.dp.toPx()
                            bandPaint.color = colors.accent.toArgb()
                            nc.drawRoundRect(RectF(bx, by, bx + badgeW, by + badgeH), badgeH / 2f, badgeH / 2f, bandPaint)
                            val fm = badgeTextPaint.fontMetrics
                            nc.drawText(label, bx + badgeW / 2f, by + badgeH / 2f - (fm.ascent + fm.descent) / 2f, badgeTextPaint)
                        }
                    }

                    // Active Row Resize Guide + Live Dimension Pill
                    rowResize?.let { (rr, hPx) ->
                        val top = rowRect(g, rr)?.first ?: return@let
                        val y = (top + hPx * g.scale).coerceIn(2f, size.height - 2f)
                        drawLine(colors.accent, Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
                        val pt = (hPx * 3f / 4f).toInt()
                        val label = "Row ${rr + 1} · $pt pt"
                        drawIntoCanvas { cv ->
                            val nc = cv.nativeCanvas
                            val tw = badgeTextPaint.measureText(label)
                            val padH = 10.dp.toPx()
                            val badgeW = tw + padH * 2
                            val badgeH = 24.dp.toPx()
                            val bx = g.gutterW + 10.dp.toPx()
                            val by = (y - badgeH - 6.dp.toPx()).coerceIn(6.dp.toPx(), (size.height - badgeH - 6.dp.toPx()).coerceAtLeast(6.dp.toPx()))
                            bandPaint.color = colors.accent.toArgb()
                            nc.drawRoundRect(RectF(bx, by, bx + badgeW, by + badgeH), badgeH / 2f, badgeH / 2f, bandPaint)
                            val fm = badgeTextPaint.fontMetrics
                            nc.drawText(label, bx + badgeW / 2f, by + badgeH / 2f - (fm.ascent + fm.descent) / 2f, badgeTextPaint)
                        }
                    }
                }
            )
        }
    }
}

internal class Geo(
    val layout: SheetLayout,
    val scale: Float,
    val frozenW: Float,
    val frozenH: Float,
    val fc: Int,
    val gutterW: Float,
    val headerH: Float,
    val scrollRows: IntArray
)

private inline fun DrawScope.clipRect(left: Float, block: DrawScope.() -> Unit) {
    drawContext.canvas.save()
    drawContext.canvas.clipRect(left, 0f, size.width, size.height)
    block()
    drawContext.canvas.restore()
}

private fun DrawScope.drawGridRow(
    r: Int,
    painter: XlsxPainter,
    layout: SheetLayout,
    g: Geo,
    scrollX: Float,
    colors: GridColors,
    headerPaint: Paint,
    bandPaint: Paint,
    sel: GridSelection?,
    isResizing: Boolean,
    drawsMerge: (CellRange) -> Boolean
) {
    val h = size.height
    drawIntoCanvas { cv ->
        val nc = cv.nativeCanvas
        nc.save()
        nc.translate(g.gutterW, 0f)
        nc.clipRect(0f, -100_000f, size.width - g.gutterW, h + 100_000f)
        painter.drawRow(nc, layout, r, g.scale, scrollX, size.width - g.gutterW, drawsMerge = drawsMerge)
        nc.restore()

        val inSel = sel != null && r in sel.range.r1..sel.range.r2
        bandPaint.color = colors.headerBand.toArgb()
        nc.drawRect(0f, 0f, g.gutterW, h, bandPaint)
        if (inSel || isResizing) {
            bandPaint.color = colors.accent.copy(alpha = if (isResizing || sel?.isWholeRow == true) 0.28f else 0.14f).toArgb()
            nc.drawRect(0f, 0f, g.gutterW, h, bandPaint)
        }
        headerPaint.color = (if (inSel || isResizing) colors.accent else colors.headerText).toArgb()
        headerPaint.isFakeBoldText = inSel || isResizing
        val fm = headerPaint.fontMetrics
        if (h > headerPaint.textSize * 0.8f) nc.drawText((r + 1).toString(), g.gutterW / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, headerPaint)
        bandPaint.color = colors.headerDivider.toArgb()
        nc.drawRect(g.gutterW - 1f, 0f, g.gutterW, h, bandPaint)

        // Visible row resize handle pill along the bottom edge of the row gutter
        val pillH = if (inSel || isResizing) 2.5.dp.toPx() else 1.5.dp.toPx()
        val pillW = if (inSel || isResizing) g.gutterW * 0.56f else g.gutterW * 0.42f
        val pillLeft = (g.gutterW - pillW) / 2f
        bandPaint.color = if (inSel || isResizing) {
            colors.accent.copy(alpha = 0.85f).toArgb()
        } else {
            colors.headerDivider.toArgb()
        }
        val hRect = RectF(pillLeft, (h - pillH - 1f).coerceAtLeast(0f), pillLeft + pillW, (h - 1f).coerceAtLeast(pillH))
        nc.drawRoundRect(hRect, pillH / 2f, pillH / 2f, bandPaint)
    }
}
