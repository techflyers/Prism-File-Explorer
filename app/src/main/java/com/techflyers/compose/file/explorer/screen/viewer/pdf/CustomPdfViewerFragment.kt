package com.techflyers.compose.file.explorer.screen.viewer.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Log
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.Highlight
import androidx.pdf.PdfDocument
import androidx.pdf.PdfPasswordException
import androidx.pdf.PdfPoint
import androidx.pdf.PdfRect
import androidx.pdf.RenderParams
import androidx.pdf.SandboxedPdfLoader
import androidx.pdf.content.ExternalLink
import androidx.pdf.view.PdfView
import androidx.pdf.view.search.PdfSearchView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfSecurityService
import com.techflyers.compose.file.explorer.screen.viewer.pdf.core.MuPdfDocumentAdapter
import com.techflyers.compose.file.explorer.screen.viewer.pdf.operations.PdfStrokeItem
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UnderlineItem(val rect: PdfRect, val colorArgb: Int)
data class StrikeItem(val rect: PdfRect, val colorArgb: Int)
data class StampedImageItem(val pageNum: Int, val bitmap: Bitmap, val x: Float, val y: Float, val width: Float, val height: Float)

/**
 * Fragment hosting [PdfView] backed by Android's sandboxed native PDF engine ([SandboxedPdfLoader]
 * with annotation [RenderParams] enabled) on modern Android versions, falling back to
 * [MuPdfDocumentAdapter] ([MuPdfEngine]) only on older APIs or when the platform engine cannot
 * open a document.
 */
@ExperimentalPdfApi
class CustomPdfViewerFragment : Fragment() {

    companion object {
        private const val TAG = "CustomPdfViewer"
        private const val SEARCH_MATCH_COLOR = 0x55FFEB3B
        private const val SEARCH_ACTIVE_COLOR = 0x99FF9800.toInt()

        private fun supportsNativePlatformPdf(): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) return true
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 18
        }
    }

    var documentUri: Uri? = null
        set(value) {
            if (field == value && activeDocument != null) return
            field = value
            if (value != null && view != null && pdfViewRef != null) {
                loadDocument(value, password = null)
            }
        }

    var isTextSearchActive: Boolean = false
        set(value) {
            field = value
            updateSearchVisibility(value)
        }

    var onPageChanged: ((currentPage: Int, totalPages: Int) -> Unit)? = null
    var onScrollDirection: ((scrollingDown: Boolean) -> Unit)? = null
    var onGestureStateChanged: ((state: Int) -> Unit)? = null
    var onFirstContentLoad: (() -> Unit)? = null
    var onSingleTap: (() -> Unit)? = null
    var onTextSelected: ((text: String) -> Unit)? = null
    var onTextSelectedWithBounds: ((text: String, bounds: List<PdfRect>, anchorPoint: androidx.compose.ui.geometry.Offset) -> Unit)? = null
    var lastTouchPoint: androidx.compose.ui.geometry.Offset? = null
        private set
    var currentSelectionBounds: List<PdfRect> = emptyList()
        private set
    var onSelectionCleared: (() -> Unit)? = null
    var onDocumentLoadFailed: ((uri: Uri, error: Throwable) -> Unit)? = null

    var totalPages: Int = 0
        private set
    var currentPage: Int = 0
        private set
    var currentDocumentPassword: String? = null
        private set

    var isScrollLocked: Boolean = false
        set(value) {
            field = value
            pdfViewRef?.let { pv ->
                if (value) {
                    pv.fastScroller?.hide()
                    pv.parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
        }

    var isHorizontalScrollLocked: Boolean = false
        set(value) {
            field = value
            lockedHorizontalScrollX = if (value) pdfViewRef?.scrollX else null
        }

    var isVerticalScrollLocked: Boolean = false
        set(value) {
            field = value
            lockedVerticalScrollY = if (value) pdfViewRef?.scrollY else null
        }

    var isZoomLocked: Boolean = false
        set(value) {
            field = value
            lockedZoomValue = if (value) currentZoom else null
        }

    private var lockedHorizontalScrollX: Int? = null
    private var lockedVerticalScrollY: Int? = null
    private var lockedZoomValue: Float? = null
    private var touchDownX: Float = 0f
    private var touchDownY: Float = 0f
    private var lastSingleTapUpTimeMs: Long = 0L
    private var isBlockingDoubleTapZoom: Boolean = false

    private var rootContainer: FrameLayout? = null
    private var pdfViewRef: PdfView? = null
    private var searchViewRef: PdfSearchView? = null
    private var overlayView: View? = null
    private var activeDocument: PdfDocument? = null
    private var loadJob: Job? = null
    private var searchJob: Job? = null
    private var currentZoom: Float = 1f

    private val activeHighlights = mutableListOf<Highlight>()
    private val activeSearchHighlights = mutableListOf<Highlight>()
    private val searchResults = mutableListOf<Pair<Int, RectF>>()
    private var currentSearchIndex: Int = -1
    private val activeUnderlines = mutableListOf<UnderlineItem>()
    private val activeStrikes = mutableListOf<StrikeItem>()
    private val activeStrokes = mutableListOf<Pair<Int, PdfStrokeItem>>()
    private val activeStamps = mutableListOf<StampedImageItem>()

    private val scrollHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val hideScrollbarRunnable = Runnable {
        pdfViewRef?.let { pdfView ->
            pdfView.fastScroller?.hide()
            pdfView.postInvalidate()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val ctx = requireContext()
        val root = FrameLayout(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val pdfView = PdfView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val searchView = PdfSearchView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
            visibility = if (isTextSearchActive) View.VISIBLE else View.GONE
        }

        root.addView(pdfView)
        root.addView(searchView)
        rootContainer = root
        pdfViewRef = pdfView
        searchViewRef = searchView

        configurePdfView(pdfView, root)
        configureSearchView(searchView)
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        documentUri?.let { loadDocument(it, password = null) }
    }

    private fun configurePdfView(pdfView: PdfView, parentGroup: ViewGroup) {
        pdfView.fastScroller?.hide()
        pdfView.postInvalidate()

        pdfView.setLinkClickListener(object : PdfView.LinkClickListener {
            override fun onLinkClicked(externalLink: ExternalLink): Boolean {
                return runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, externalLink.uri))
                    true
                }.getOrDefault(false)
            }
        })

        val overlay = object : View(pdfView.context) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            private val strokePath = Path()
            private val dstRect = RectF()
            private val pdfPos = IntArray(2)
            private val overlayPos = IntArray(2)

            override fun onTouchEvent(event: MotionEvent?): Boolean = false

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val pv = pdfViewRef ?: return

                pv.getLocationInWindow(pdfPos)
                getLocationInWindow(overlayPos)
                val dx = (pdfPos[0] - overlayPos[0]).toFloat()
                val dy = (pdfPos[1] - overlayPos[1]).toFloat()

                canvas.save()
                if (dx != 0f || dy != 0f) {
                    canvas.translate(dx, dy)
                }

                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = 3.5f * currentZoom.coerceIn(1f, 3f)
                for (item in activeUnderlines) {
                    val r = item.rect
                    val p1 = pv.pdfToViewPoint(PdfPoint(r.pageNum, r.left, r.bottom))
                    val p2 = pv.pdfToViewPoint(PdfPoint(r.pageNum, r.right, r.bottom))
                    if (p1 != null && p2 != null) {
                        paint.color = item.colorArgb
                        canvas.drawLine(p1.x, p1.y, p2.x, p2.y, paint)
                    }
                }

                for (item in activeStrikes) {
                    val r = item.rect
                    val midY = (r.top + r.bottom) / 2f
                    val p1 = pv.pdfToViewPoint(PdfPoint(r.pageNum, r.left, midY))
                    val p2 = pv.pdfToViewPoint(PdfPoint(r.pageNum, r.right, midY))
                    if (p1 != null && p2 != null) {
                        paint.color = item.colorArgb
                        canvas.drawLine(p1.x, p1.y, p2.x, p2.y, paint)
                    }
                }

                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                for ((pageNum, stroke) in activeStrokes) {
                    if (stroke.points.size < 2) continue
                    paint.color = stroke.colorArgb
                    paint.strokeWidth = stroke.strokeWidth * currentZoom.coerceIn(0.8f, 3.5f)
                    val p0 = pv.pdfToViewPoint(PdfPoint(pageNum, stroke.points[0].x, stroke.points[0].y)) ?: continue
                    strokePath.reset()
                    strokePath.moveTo(p0.x, p0.y)
                    for (i in 1 until stroke.points.size) {
                        val pt = pv.pdfToViewPoint(PdfPoint(pageNum, stroke.points[i].x, stroke.points[i].y)) ?: continue
                        strokePath.lineTo(pt.x, pt.y)
                    }
                    canvas.drawPath(strokePath, paint)
                }

                paint.style = Paint.Style.FILL
                for (stamp in activeStamps) {
                    val p1 = pv.pdfToViewPoint(PdfPoint(stamp.pageNum, stamp.x, stamp.y)) ?: continue
                    val p2 = pv.pdfToViewPoint(PdfPoint(stamp.pageNum, stamp.x + stamp.width, stamp.y + stamp.height)) ?: continue
                    dstRect.set(p1.x, p1.y, p2.x, p2.y)
                    canvas.drawBitmap(stamp.bitmap, null, dstRect, null)
                }

                canvas.restore()
            }
        }.apply {
            isClickable = false
            isFocusable = false
        }
        overlayView = overlay
        parentGroup.addView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        searchViewRef?.bringToFront()

        pdfView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            overlayView?.postInvalidate()
        }

        var lastScrollTop = Float.MAX_VALUE
        var lastPage = -1

        pdfView.addOnViewportChangedListener(object : PdfView.OnViewportChangedListener {
            override fun onViewportChanged(
                verticalOffset: Int,
                horizontalOffset: Int,
                visiblePages: android.util.SparseArray<RectF>,
                zoom: Float
            ) {
                if (isZoomLocked) {
                    val targetZoom = lockedZoomValue ?: currentZoom
                    if (kotlin.math.abs(zoom - targetZoom) > 0.005f) {
                        runCatching { pdfView.zoom = targetZoom }
                    }
                } else {
                    currentZoom = zoom
                }

                if (isHorizontalScrollLocked) {
                    val targetX = lockedHorizontalScrollX ?: horizontalOffset
                    if (lockedHorizontalScrollX == null) lockedHorizontalScrollX = horizontalOffset
                    if (pdfView.scrollX != targetX) {
                        pdfView.scrollX = targetX
                    }
                }

                if (isVerticalScrollLocked) {
                    val targetY = lockedVerticalScrollY ?: verticalOffset
                    if (lockedVerticalScrollY == null) lockedVerticalScrollY = verticalOffset
                    if (pdfView.scrollY != targetY) {
                        pdfView.scrollY = targetY
                    }
                }

                overlayView?.postInvalidate()

                scrollHandler.removeCallbacks(hideScrollbarRunnable)
                if (!isVerticalScrollLocked && !isScrollLocked) {
                    pdfView.fastScroller?.show { pdfView.postInvalidate() }
                    scrollHandler.postDelayed(hideScrollbarRunnable, 1500L)
                } else {
                    pdfView.fastScroller?.hide()
                }

                if (visiblePages.size() > 0) {
                    val rectTop = visiblePages.valueAt(0)?.top ?: 0f
                    if (lastScrollTop != Float.MAX_VALUE) {
                        val delta = rectTop - lastScrollTop
                        if (delta < -8f) {
                            onScrollDirection?.invoke(true)
                        } else if (delta > 8f) {
                            onScrollDirection?.invoke(false)
                        }
                    }
                    lastScrollTop = rectTop

                    val vh = pdfView.height.toFloat().takeIf { it > 0 } ?: Float.MAX_VALUE
                    var bestPage = visiblePages.keyAt(0)
                    var maxVisibleH = -1f
                    for (i in 0 until visiblePages.size()) {
                        val p = visiblePages.keyAt(i)
                        val rect = visiblePages.valueAt(i) ?: continue
                        val visTop = maxOf(0f, rect.top)
                        val visBottom = minOf(vh, rect.bottom)
                        val visH = visBottom - visTop
                        if (visH > maxVisibleH) {
                            maxVisibleH = visH
                            bestPage = p
                        }
                    }

                    currentPage = bestPage
                    if (bestPage != lastPage) {
                        lastPage = bestPage
                        onPageChanged?.invoke(bestPage, totalPages)
                    }
                }
            }
        })

        pdfView.addOnGestureStateChangedListener(object : PdfView.OnGestureStateChangedListener {
            override fun onGestureStateChanged(state: Int) {
                onGestureStateChanged?.invoke(state)
                if (state == PdfView.GESTURE_STATE_INTERACTING || state == PdfView.GESTURE_STATE_SETTLING) {
                    scrollHandler.removeCallbacks(hideScrollbarRunnable)
                    if (!isVerticalScrollLocked && !isScrollLocked) {
                        pdfView.fastScroller?.show { pdfView.postInvalidate() }
                    }
                } else if (state == PdfView.GESTURE_STATE_IDLE) {
                    scrollHandler.removeCallbacks(hideScrollbarRunnable)
                    scrollHandler.postDelayed(hideScrollbarRunnable, 1200L)
                }
            }
        })

        pdfView.addOnFirstContentLoadListener(object : PdfView.OnFirstContentLoadListener {
            override fun onFirstContentLoad() {
                onFirstContentLoad?.invoke()
            }
        })

        pdfView.addOnSelectionChangedListener(object : PdfView.OnSelectionChangedListener {
            override fun onSelectionChanged(selection: androidx.pdf.selection.Selection?) {
                if (selection is androidx.pdf.selection.model.TextSelection) {
                    val text = selection.text?.toString()?.trim() ?: ""
                    val bounds = selection.bounds ?: emptyList()
                    if (text.isNotEmpty() && bounds.isNotEmpty()) {
                        currentSelectionBounds = bounds
                        onTextSelected?.invoke(text)
                        val anchor = lastTouchPoint ?: androidx.compose.ui.geometry.Offset.Zero
                        onTextSelectedWithBounds?.invoke(text, bounds, anchor)
                    } else {
                        currentSelectionBounds = emptyList()
                        onSelectionCleared?.invoke()
                    }
                } else {
                    currentSelectionBounds = emptyList()
                    onSelectionCleared?.invoke()
                }
            }
        })

        val gestureDetector = GestureDetector(pdfView.context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = false
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onSingleTap?.invoke()
                return false
            }
        }).apply {
            setIsLongpressEnabled(false)
        }

        val doubleTapTimeoutMs = android.view.ViewConfiguration.getDoubleTapTimeout().toLong()

        pdfView.setOnTouchListener { v, event ->
            if (isScrollLocked || (isHorizontalScrollLocked && isVerticalScrollLocked && isZoomLocked)) {
                v.parent?.requestDisallowInterceptTouchEvent(true)
                gestureDetector.onTouchEvent(event)
                return@setOnTouchListener true
            }

            if (isZoomLocked) {
                if (event.pointerCount > 1 ||
                    event.actionMasked == MotionEvent.ACTION_POINTER_DOWN ||
                    event.actionMasked == MotionEvent.ACTION_POINTER_UP
                ) {
                    return@setOnTouchListener true
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        val now = android.os.SystemClock.uptimeMillis()
                        if (now - lastSingleTapUpTimeMs <= doubleTapTimeoutMs) {
                            isBlockingDoubleTapZoom = true
                            return@setOnTouchListener true
                        }
                        isBlockingDoubleTapZoom = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (isBlockingDoubleTapZoom) return@setOnTouchListener true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (isBlockingDoubleTapZoom) {
                            isBlockingDoubleTapZoom = false
                            return@setOnTouchListener true
                        }
                        lastSingleTapUpTimeMs = android.os.SystemClock.uptimeMillis()
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        isBlockingDoubleTapZoom = false
                    }
                }
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touchDownX = event.x
                    touchDownY = event.y
                    if (isHorizontalScrollLocked && lockedHorizontalScrollX == null) {
                        lockedHorizontalScrollX = v.scrollX
                    }
                    if (isVerticalScrollLocked && lockedVerticalScrollY == null) {
                        lockedVerticalScrollY = v.scrollY
                    }
                    lastTouchPoint = androidx.compose.ui.geometry.Offset(event.x, event.y)
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    lastTouchPoint = androidx.compose.ui.geometry.Offset(event.x, event.y)
                    if (event.pointerCount == 1 && (isHorizontalScrollLocked || isVerticalScrollLocked)) {
                        val lockedX = if (isHorizontalScrollLocked) touchDownX else event.x
                        val lockedY = if (isVerticalScrollLocked) touchDownY else event.y
                        event.setLocation(lockedX, lockedY)
                    }
                }
            }

            gestureDetector.onTouchEvent(event)
            false
        }
    }

    private fun configureSearchView(searchView: PdfSearchView) {
        searchView.onSearchCloseRequested = {
            isTextSearchActive = false
        }
        searchView.closeButton.setOnClickListener {
            isTextSearchActive = false
        }
        searchView.findNextButton.setOnClickListener {
            if (searchResults.isNotEmpty()) {
                currentSearchIndex = (currentSearchIndex + 1) % searchResults.size
                focusCurrentSearchMatch()
            }
        }
        searchView.findPrevButton.setOnClickListener {
            if (searchResults.isNotEmpty()) {
                currentSearchIndex = if (currentSearchIndex <= 0) searchResults.lastIndex else currentSearchIndex - 1
                focusCurrentSearchMatch()
            }
        }
        searchView.searchQueryBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                runSearch(s?.toString().orEmpty())
            }
        })
    }

    private fun updateSearchVisibility(visible: Boolean) {
        val sv = searchViewRef ?: return
        sv.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible) {
            sv.bringToFront()
            sv.searchQueryBox.requestFocus()
        } else {
            if (!sv.searchQueryBox.text.isNullOrEmpty()) {
                sv.searchQueryBox.setText("")
            }
            clearSearchResults()
        }
    }

    private fun runSearch(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            clearSearchResults()
            return
        }
        if (!isAdded || view == null) return
        val doc = activeDocument ?: return
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            val found = try {
                doc.searchDocument(query, 0 until doc.pageCount)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "searchDocument failed for query", t)
                return@launch
            }
            if (!isAdded || view == null) return@launch
            searchResults.clear()
            for (i in 0 until found.size()) {
                val pageNum = found.keyAt(i)
                val matches = found.valueAt(i)
                for (match in matches) {
                    val union = RectF()
                    for (r in match.bounds) {
                        union.union(r)
                    }
                    if (!union.isEmpty) {
                        searchResults.add(pageNum to union)
                    }
                }
            }
            currentSearchIndex = if (searchResults.isNotEmpty()) 0 else -1
            focusCurrentSearchMatch()
        }
    }

    private fun focusCurrentSearchMatch() {
        val sv = searchViewRef
        activeSearchHighlights.clear()
        if (searchResults.isEmpty() || currentSearchIndex !in searchResults.indices) {
            sv?.matchStatusTextView?.text = "0 / 0"
            syncHighlights()
            return
        }
        sv?.matchStatusTextView?.text = "${currentSearchIndex + 1} / ${searchResults.size}"
        searchResults.forEachIndexed { idx, (pageNum, rect) ->
            val color = if (idx == currentSearchIndex) SEARCH_ACTIVE_COLOR else SEARCH_MATCH_COLOR
            activeSearchHighlights.add(Highlight(PdfRect(pageNum, rect), color))
        }
        syncHighlights()
        val (pageNum, rect) = searchResults[currentSearchIndex]
        if (pdfViewRef?.pdfDocument != null) {
            runCatching {
                pdfViewRef?.scrollToPosition(PdfPoint(pageNum, rect.centerX(), rect.centerY()))
            }
        }
    }

    private fun clearSearchResults() {
        searchJob?.cancel()
        searchResults.clear()
        currentSearchIndex = -1
        activeSearchHighlights.clear()
        searchViewRef?.matchStatusTextView?.text = ""
        syncHighlights()
    }

    private fun syncHighlights() {
        val pv = pdfViewRef ?: return
        if (pv.pdfDocument == null) return
        runCatching {
            pv.setHighlights(activeHighlights + activeSearchHighlights)
            pv.postInvalidate()
        }
    }

    private suspend fun openPlatformDocument(
        appContext: Context,
        uri: Uri,
        password: String?
    ): PdfDocument {
        val pfd = if (uri.scheme == "file" && uri.path != null) {
            ParcelFileDescriptor.open(File(uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
        } else {
            appContext.contentResolver.openFileDescriptor(uri, "r")
        } ?: throw IllegalStateException("Unable to open PDF descriptor for $uri")

        var renderFlags = RenderParams.FLAG_RENDER_TEXT_ANNOTATIONS or
            RenderParams.FLAG_RENDER_HIGHLIGHT_ANNOTATIONS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 18)
        ) {
            renderFlags = renderFlags or
                RenderParams.FLAG_RENDER_STAMP_ANNOTATIONS or
                RenderParams.FLAG_RENDER_FREETEXT
        }
        val formMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 19)
        ) {
            RenderParams.RENDER_FORM_CONTENT_ENABLED
        } else {
            RenderParams.RENDER_FORM_CONTENT_DISABLED
        }
        val params = RenderParams(
            renderMode = RenderParams.RENDER_MODE_FOR_DISPLAY,
            renderFlags = renderFlags,
            renderFormContentMode = formMode
        )
        return try {
            SandboxedPdfLoader(appContext).openDocument(uri, pfd, password, params)
        } catch (_: PdfPasswordException) {
            runCatching { pfd.close() }
            throw PdfSecurityService.PasswordRequiredException()
        } catch (t: Throwable) {
            runCatching { pfd.close() }
            throw t
        }
    }

    private fun loadDocument(uri: Uri, password: String?) {
        val ctx = context ?: return
        if (!isAdded || view == null) return
        val appContext = ctx.applicationContext
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (supportsNativePlatformPdf()) {
                        try {
                            openPlatformDocument(appContext, uri, password)
                        } catch (e: PdfSecurityService.PasswordRequiredException) {
                            throw e
                        } catch (t: Throwable) {
                            Log.w(TAG, "Platform PDF loader failed, falling back to MuPDF", t)
                            MuPdfDocumentAdapter.open(appContext, uri, password)
                        }
                    } else {
                        MuPdfDocumentAdapter.open(appContext, uri, password)
                    }
                }
            }
            result.onSuccess { doc ->
                if (!isAdded || view == null || pdfViewRef == null) {
                    runCatching { doc.close() }
                    return@onSuccess
                }
                val previous = activeDocument
                activeDocument = doc
                currentDocumentPassword = password
                pdfViewRef?.pdfDocument = doc
                if (activeHighlights.isNotEmpty() || activeSearchHighlights.isNotEmpty()) {
                    syncHighlights()
                }
                runCatching { previous?.close() }
                totalPages = doc.pageCount
                onPageChanged?.invoke(currentPage.coerceIn(0, maxOf(0, totalPages - 1)), totalPages)
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                if (err is PdfSecurityService.PasswordRequiredException) {
                    promptForPassword(uri, isRetry = password != null)
                } else {
                    Log.e(TAG, "loadDocument failed for $uri", err)
                    onDocumentLoadFailed?.invoke(uri, err)
                }
            }
        }
    }

    private fun promptForPassword(uri: Uri, isRetry: Boolean) {
        val ctx = context ?: return
        val input = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "Password"
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(if (isRetry) "Incorrect password" else "Password required")
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                loadDocument(uri, input.text?.toString().orEmpty())
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onDestroyView() {
        scrollHandler.removeCallbacks(hideScrollbarRunnable)
        loadJob?.cancel()
        searchJob?.cancel()
        pdfViewRef?.pdfDocument = null
        runCatching { activeDocument?.close() }
        activeDocument = null
        currentDocumentPassword = null
        (overlayView?.parent as? ViewGroup)?.removeView(overlayView)
        overlayView = null
        searchViewRef = null
        pdfViewRef = null
        rootContainer = null
        super.onDestroyView()
    }

    fun scrollToPage(pageIndex: Int) {
        if (totalPages <= 0) return
        runCatching { pdfViewRef?.scrollToPage(pageIndex.coerceIn(0, totalPages - 1)) }
    }

    fun clearSelection() {
        runCatching {
            if (pdfViewRef?.pdfDocument != null) {
                pdfViewRef?.clearCurrentSelection()
            }
        }
        currentSelectionBounds = emptyList()
    }

    fun addHighlight(rect: PdfRect, colorArgb: Int) {
        activeHighlights.add(Highlight(rect, colorArgb))
        syncHighlights()
    }

    fun addUnderline(rect: PdfRect, colorArgb: Int) {
        activeUnderlines.add(UnderlineItem(rect, colorArgb))
        overlayView?.postInvalidate()
    }

    fun addStrikethrough(rect: PdfRect, colorArgb: Int) {
        activeStrikes.add(StrikeItem(rect, colorArgb))
        overlayView?.postInvalidate()
    }

    fun addStrokeItem(pageNum: Int, stroke: PdfStrokeItem) {
        activeStrokes.add(pageNum to stroke)
        overlayView?.postInvalidate()
    }

    fun addStampItem(pageNum: Int, bitmap: Bitmap, x: Float, y: Float, width: Float, height: Float) {
        activeStamps.add(StampedImageItem(pageNum, bitmap, x, y, width, height))
        overlayView?.postInvalidate()
    }

    fun viewToPdfPoint(x: Float, y: Float): PdfPoint? = pdfViewRef?.viewToPdfPoint(x, y)

    fun clearAllMarkups() {
        activeHighlights.clear()
        activeUnderlines.clear()
        activeStrikes.clear()
        activeStrokes.clear()
        activeStamps.clear()
        syncHighlights()
        overlayView?.postInvalidate()
    }
}
