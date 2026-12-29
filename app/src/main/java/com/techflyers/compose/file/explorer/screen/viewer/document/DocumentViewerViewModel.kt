package com.techflyers.compose.file.explorer.screen.viewer.document

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.techflyers.compose.file.explorer.common.toFormattedSize
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.techflyers.compose.file.explorer.office.OfficeEngine
import com.techflyers.compose.file.explorer.office.OfficeEngineMode
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfDocument
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfEditTool
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfMarkup
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfSearchMatch
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfSecurityService
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfTextBlock
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfTextServiceImpl
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfViewerImpl
import com.techflyers.compose.file.explorer.utils.UniversalDocumentConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.ArrayDeque

data class DocumentViewerUiState(
    val document: PdfDocument? = null,
    val originalUri: Uri? = null,
    val activePdfUri: Uri? = null,
    val fileName: String = "",
    val fileSizeString: String = "",
    val pageCount: Int = 0,
    val currentPage: Int = 0,
    val isLoading: Boolean = true,
    val progress: Float? = null,
    val loadingMessage: String = "Opening document…",
    val error: String? = null,
    val isEncrypted: Boolean = false,
    val passwordRequired: Boolean = false,
    val officePasswordRequired: Boolean = false,
    val renderedByLibreOffice: Boolean = false,
    val isOfficeDocument: Boolean = false,
    val showOfficeDownloadPrompt: Boolean = false,
    val showSearch: Boolean = false,
    val searchQuery: String = "",
    val searchMatches: List<PdfSearchMatch> = emptyList(),
    val currentMatchIndex: Int = 0,
    val bookmarkedPages: Set<Int> = emptySet(),
    val darkPageAppearance: Boolean = false,
    val autoScroll: Boolean = false,
    val autoScrollSpeed: Float = 1.0f,
    val activeTool: PdfEditTool = PdfEditTool.None,
    val currentColor: Color = Color(0xFF007AFF),
    val currentStrokeWidth: Float = 4.0f,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val fullText: String = "",
    val pagesText: List<Pair<Int, String>> = emptyList(),
    val selectedText: String? = null,
    val showAiSheet: Boolean = false,
    val showSignatureDialog: Boolean = false,
    val showInfoDialog: Boolean = false,
    val showJumpDialog: Boolean = false,
    val showPasswordDialog: Boolean = false
) {
    /**
     * Prevents mounting `EnhancedPdfViewerContent` / `androidx.pdf` while a PDF still requires
     * unlocking, which would otherwise trigger a duplicate system password dialog over ours.
     */
    internal val canDisplayPdf: Boolean
        get() = shouldDisplayPdf(
            hasActivePdf = activePdfUri != null,
            passwordRequired = passwordRequired,
            showPasswordDialog = showPasswordDialog
        )
}

internal fun shouldDisplayPdf(
    hasActivePdf: Boolean,
    passwordRequired: Boolean,
    showPasswordDialog: Boolean
): Boolean = hasActivePdf && !passwordRequired && !showPasswordDialog

class DocumentViewerViewModel(application: Application) : AndroidViewModel(application) {

    private val context: Context get() = getApplication<Application>().applicationContext
    private val pdfViewer = PdfViewerImpl()
    private val textService = PdfTextServiceImpl()

    private val _uiState = MutableStateFlow(DocumentViewerUiState())
    val uiState: StateFlow<DocumentViewerUiState> = _uiState.asStateFlow()

    val pageBitmaps = mutableStateMapOf<Int, Bitmap>()
    val pageAspectRatios = mutableStateMapOf<Int, Float>()
    val pageTextBlocks = mutableStateMapOf<Int, List<PdfTextBlock>>()
    val pageMarkups = mutableStateMapOf<Int, MutableList<PdfMarkup>>()

    private sealed class MarkupAction {
        data class Add(val page: Int, val markup: PdfMarkup) : MarkupAction()
        data class Remove(val page: Int, val markup: PdfMarkup, val index: Int) : MarkupAction()
    }
    private val undoStack = ArrayDeque<MarkupAction>()
    private val redoStack = ArrayDeque<MarkupAction>()

    private var searchJob: Job? = null
    private var textExtractionJob: Job? = null
    private var installerObserverJob: Job? = null
    private var downloadWatchdogJob: Job? = null
    private var conversionProgressJob: Job? = null
    private var loadDocumentJob: Job? = null
    private var renderWidth = 1080

    fun initDocument(uri: Uri, deviceScreenWidth: Int = 1080) {
        renderWidth = deviceScreenWidth.coerceAtLeast(480)
        val name = UniversalDocumentConverter.getFileName(context, uri)
        val isOffice = OfficeEngine.isOfficeFile(name)
        val engineMode = OfficeEngine.getEngineMode(context)

        _uiState.update {
            it.copy(
                originalUri = uri,
                fileName = name,
                isOfficeDocument = isOffice,
                isLoading = true,
                loadingMessage = "Preparing document…"
            )
        }

        if (isOffice && engineMode == OfficeEngineMode.BUILTIN) {
            loadDocument(uri, preferLibreOffice = false)
        } else if (isOffice && !OfficeEngine.isInstalled(context)) {
            // Always show the download/fallback prompt dialog so the user is never stuck without
            // the option to select the built-in viewer even if a previous download got stuck.
            _uiState.update {
                it.copy(
                    isLoading = false,
                    showOfficeDownloadPrompt = true
                )
            }
        } else {
            loadDocument(uri, preferLibreOffice = true)
        }
    }

    fun onDownloadEngineConfirmed() {
        val installer = OfficeEngine.installer(context)
        installer.install()
        observeInstallerDownload()
    }

    fun switchToBuiltInViewer() {
        installerObserverJob?.cancel()
        downloadWatchdogJob?.cancel()
        conversionProgressJob?.cancel()
        loadDocumentJob?.cancel()
        OfficeEngine.installer(context).cancel()
        _uiState.update {
            it.copy(
                activePdfUri = null,
                isEncrypted = false,
                passwordRequired = false,
                officePasswordRequired = false,
                showPasswordDialog = false,
                showOfficeDownloadPrompt = false,
                error = null
            )
        }
        val uri = _uiState.value.originalUri ?: return
        loadDocument(uri, preferLibreOffice = false)
    }

    fun resetEngineAndPrompt() {
        installerObserverJob?.cancel()
        downloadWatchdogJob?.cancel()
        conversionProgressJob?.cancel()
        loadDocumentJob?.cancel()
        OfficeEngine.resetEngine(context)
        _uiState.update {
            it.copy(
                activePdfUri = null,
                isEncrypted = false,
                passwordRequired = false,
                officePasswordRequired = false,
                showPasswordDialog = false,
                isLoading = false,
                progress = null,
                error = null,
                showOfficeDownloadPrompt = true
            )
        }
    }

    fun observeInstallerDownload() {
        installerObserverJob?.cancel()
        downloadWatchdogJob?.cancel()
        _uiState.update {
            it.copy(
                showOfficeDownloadPrompt = false,
                isLoading = true,
                progress = 0f,
                loadingMessage = "Connecting to download LibreOffice engine…"
            )
        }
        var lastProgressBytes = -1L
        var lastProgressTimestamp = System.currentTimeMillis()

        downloadWatchdogJob = viewModelScope.launch {
            while (true) {
                delay(5000)
                val elapsed = System.currentTimeMillis() - lastProgressTimestamp
                if (elapsed > 25_000L && !OfficeEngine.isInstalled(context)) {
                    OfficeEngine.installer(context).cancel()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            showOfficeDownloadPrompt = true,
                            error = "LibreOffice download timed out or stalled. You can retry or use the built-in viewer."
                        )
                    }
                    break
                }
            }
        }

        installerObserverJob = viewModelScope.launch {
            OfficeEngine.installer(context).state.collect { state ->
                when (state) {
                    is com.techflyers.compose.file.explorer.office.OfficeEngineState.Downloading -> {
                        val done = state.downloaded
                        val total = state.total
                        if (done != lastProgressBytes) {
                            lastProgressBytes = done
                            lastProgressTimestamp = System.currentTimeMillis()
                        }
                        val pct = if (total > 0) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                        val mbDone = done.toFormattedSize()
                        val mbTotal = total.toFormattedSize()
                        _uiState.update {
                            it.copy(
                                showOfficeDownloadPrompt = false,
                                isLoading = true,
                                progress = pct,
                                loadingMessage = if (state.waitingForNetwork) {
                                    "Waiting for network connection…"
                                } else {
                                    "Downloading LibreOffice: $mbDone / $mbTotal (${(pct * 100).toInt()}%)"
                                }
                            )
                        }
                    }
                    is com.techflyers.compose.file.explorer.office.OfficeEngineState.Installing -> {
                        lastProgressTimestamp = System.currentTimeMillis()
                        _uiState.update {
                            it.copy(
                                showOfficeDownloadPrompt = false,
                                isLoading = true,
                                progress = null,
                                loadingMessage = "Installing LibreOffice engine files…"
                            )
                        }
                    }
                    is com.techflyers.compose.file.explorer.office.OfficeEngineState.Installed -> {
                        downloadWatchdogJob?.cancel()
                        val uri = _uiState.value.originalUri
                        if (uri != null && _uiState.value.activePdfUri == null) {
                            _uiState.update {
                                it.copy(
                                    showOfficeDownloadPrompt = false,
                                    isLoading = true,
                                    progress = 0.05f,
                                    loadingMessage = "LibreOffice ready. Converting document…"
                                )
                            }
                            loadDocument(uri, preferLibreOffice = true)
                        }
                    }
                    is com.techflyers.compose.file.explorer.office.OfficeEngineState.Failed -> {
                        downloadWatchdogJob?.cancel()
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                showOfficeDownloadPrompt = true,
                                error = "Download failed: ${state.message}"
                            )
                        }
                    }
                    else -> {}
                }
            }
        }
    }

    fun onDismissDownloadPromptAndUseFallback() {
        installerObserverJob?.cancel()
        downloadWatchdogJob?.cancel()
        _uiState.update { it.copy(showOfficeDownloadPrompt = false) }
        val uri = _uiState.value.originalUri ?: return
        loadDocument(uri, preferLibreOffice = false)
    }

    fun loadDocument(sourceUri: Uri, preferLibreOffice: Boolean) {
        conversionProgressJob?.cancel()
        loadDocumentJob?.cancel()
        loadDocumentJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.update {
                it.copy(
                    activePdfUri = null,
                    isEncrypted = false,
                    passwordRequired = false,
                    officePasswordRequired = false,
                    showPasswordDialog = false,
                    renderedByLibreOffice = false,
                    isLoading = true,
                    progress = 0.10f,
                    loadingMessage = "Preparing document…",
                    error = null
                )
            }

            conversionProgressJob = viewModelScope.launch {
                val stages = listOf(
                    0.25f to "Analyzing document formatting…",
                    0.45f to "Extracting text and tables…",
                    0.65f to "Processing layout and fonts…",
                    0.82f to "Rendering vector PDF pages…",
                    0.92f to "Finalizing high-fidelity PDF…"
                )
                for ((prog, msg) in stages) {
                    delay(380)
                    _uiState.update { current ->
                        if (current.isLoading && current.activePdfUri == null) {
                            current.copy(progress = prog, loadingMessage = msg)
                        } else current
                    }
                }
            }

            try {
                var activePdfUri: Uri = sourceUri
                var renderedByLibre = false

                if (!UniversalDocumentConverter.isPdf(context, sourceUri)) {
                    val name = UniversalDocumentConverter.getFileName(context, sourceUri)
                    if (preferLibreOffice && OfficeEngine.isInstalled(context)) {
                        when (val outcome = OfficeEngine.classifyConversionResult(
                            OfficeEngine.tryConvertResult(context, sourceUri, name)
                        )) {
                            is OfficeEngine.ConversionOutcome.Success -> {
                                activePdfUri = Uri.fromFile(outcome.file)
                                renderedByLibre = true
                            }
                            is OfficeEngine.ConversionOutcome.PasswordRequired -> {
                                conversionProgressJob?.cancel()
                                _uiState.update {
                                    it.copy(
                                        activePdfUri = null,
                                        isEncrypted = true,
                                        passwordRequired = true,
                                        officePasswordRequired = true,
                                        showPasswordDialog = true,
                                        renderedByLibreOffice = true,
                                        isLoading = false,
                                        error = null
                                    )
                                }
                                return@launch
                            }
                            is OfficeEngine.ConversionOutcome.Failed -> {
                                conversionProgressJob?.cancel()
                                _uiState.update {
                                    it.copy(
                                        isLoading = false,
                                        error = outcome.error
                                    )
                                }
                                return@launch
                            }
                            OfficeEngine.ConversionOutcome.Unavailable -> {
                                activePdfUri = UniversalDocumentConverter.convertToPdf(
                                    context,
                                    sourceUri,
                                    tryLibreOffice = false
                                )
                            }
                        }
                    } else {
                        activePdfUri = UniversalDocumentConverter.convertToPdf(
                            context,
                            sourceUri,
                            tryLibreOffice = false
                        )
                    }
                }

                conversionProgressJob?.cancel()
                _uiState.update { it.copy(progress = 0.96f, loadingMessage = "Opening PDF…") }

                val isEncrypted = PdfSecurityService.isPasswordProtected(context, activePdfUri)
                if (isEncrypted) {
                    _uiState.update {
                        it.copy(
                            activePdfUri = activePdfUri,
                            isEncrypted = true,
                            passwordRequired = true,
                            officePasswordRequired = false,
                            showPasswordDialog = true,
                            renderedByLibreOffice = renderedByLibre,
                            isLoading = false,
                            error = null
                        )
                    }
                    return@launch
                }

                openPdfInternal(activePdfUri, renderedByLibre)

            } catch (e: Exception) {
                conversionProgressJob?.cancel()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = e.message ?: "Failed to open document"
                    )
                }
            }
        }
    }

    fun unlockPasswordProtected(password: String) {
        val state = _uiState.value
        val isOfficeUnlock = state.officePasswordRequired ||
            (state.isOfficeDocument && state.activePdfUri == null && state.passwordRequired)
        if (isOfficeUnlock) {
            val origUri = state.originalUri ?: return
            val name = state.fileName.ifBlank { UniversalDocumentConverter.getFileName(context, origUri) }
            conversionProgressJob?.cancel()
            loadDocumentJob?.cancel()
            loadDocumentJob = viewModelScope.launch(Dispatchers.IO) {
                _uiState.update {
                    it.copy(
                        isLoading = true,
                        progress = null,
                        loadingMessage = "Unlocking document…",
                        showPasswordDialog = false,
                        error = null
                    )
                }
                when (val outcome = OfficeEngine.classifyConversionResult(
                    OfficeEngine.tryConvertResult(context, origUri, name, password = password)
                )) {
                    is OfficeEngine.ConversionOutcome.Success -> {
                        val unlockedUri = Uri.fromFile(outcome.file)
                        val pdfEncrypted = runCatching {
                            PdfSecurityService.isPasswordProtected(context, unlockedUri)
                        }.getOrDefault(false)
                        if (pdfEncrypted) {
                            _uiState.update {
                                it.copy(
                                    activePdfUri = unlockedUri,
                                    isEncrypted = true,
                                    passwordRequired = true,
                                    officePasswordRequired = false,
                                    showPasswordDialog = true,
                                    renderedByLibreOffice = true,
                                    isLoading = false,
                                    error = null
                                )
                            }
                        } else {
                            openPdfInternal(unlockedUri, renderedByLibreOffice = true)
                        }
                    }
                    is OfficeEngine.ConversionOutcome.PasswordRequired -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                isEncrypted = true,
                                passwordRequired = true,
                                officePasswordRequired = true,
                                showPasswordDialog = true,
                                error = outcome.error ?: "Incorrect password. Please try again."
                            )
                        }
                    }
                    is OfficeEngine.ConversionOutcome.Failed -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                showPasswordDialog = false,
                                error = outcome.error
                            )
                        }
                    }
                    OfficeEngine.ConversionOutcome.Unavailable -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                showPasswordDialog = false,
                                error = "Office engine is unavailable"
                            )
                        }
                    }
                }
            }
            return
        }

        val uri = state.activePdfUri ?: return
        conversionProgressJob?.cancel()
        loadDocumentJob?.cancel()
        loadDocumentJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    progress = null,
                    loadingMessage = "Unlocking document…",
                    showPasswordDialog = false,
                    error = null
                )
            }
            try {
                val decryptedFile = PdfSecurityService.decryptToCache(context, uri, password)
                val unlockedUri = Uri.fromFile(decryptedFile)
                openPdfInternal(unlockedUri, state.renderedByLibreOffice)
            } catch (_: PdfSecurityService.PasswordRequiredException) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        passwordRequired = true,
                        showPasswordDialog = true,
                        error = "Incorrect password. Please try again."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        showPasswordDialog = false,
                        error = e.message ?: "Failed to unlock PDF document"
                    )
                }
            }
        }
    }

    private suspend fun openPdfInternal(pdfUri: Uri, renderedByLibreOffice: Boolean) {
        try {
            val doc = pdfViewer.open(context, pdfUri)
            val sizeStr = doc.sizeBytes.toFormattedSize()

            _uiState.update {
                it.copy(
                    document = doc,
                    activePdfUri = pdfUri,
                    pageCount = doc.pageCount,
                    fileSizeString = sizeStr,
                    renderedByLibreOffice = renderedByLibreOffice,
                    showPasswordDialog = false,
                    passwordRequired = false,
                    officePasswordRequired = false,
                    error = null,
                    isLoading = false
                )
            }

            for (p in 0 until minOf(doc.pageCount, 15)) {
                val size = pdfViewer.pageSize(doc, p)
                if (size != null && size.width > 0 && size.height > 0) {
                    pageAspectRatios[p] = size.width.toFloat() / size.height.toFloat()
                } else {
                    pageAspectRatios[p] = 1f / 1.414f
                }
            }

            renderPagesAround(0)

        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    error = e.message ?: "Could not render PDF document"
                )
            }
        }
    }

    fun renderPagesAround(centerPage: Int, customWidth: Int? = null) {
        val doc = _uiState.value.document ?: return
        val targetWidth = customWidth ?: renderWidth
        viewModelScope.launch(Dispatchers.IO) {
            val start = (centerPage - 1).coerceAtLeast(0)
            val end = (centerPage + 2).coerceAtMost(doc.pageCount - 1)

            withContext(Dispatchers.Main) {
                val keysToRemove = pageBitmaps.keys.filter { kotlin.math.abs(it - centerPage) > 7 }
                keysToRemove.forEach { pageBitmaps.remove(it) }
            }

            for (p in start..end) {
                val currentBmp = pageBitmaps[p]
                if (currentBmp == null || (customWidth != null && currentBmp.width < targetWidth * 0.85f)) {
                    val bitmap = pdfViewer.renderPage(doc, p, targetWidth)
                    if (bitmap != null) {
                        withContext(Dispatchers.Main) {
                            pageBitmaps[p] = bitmap
                            pageAspectRatios[p] = bitmap.width.toFloat() / bitmap.height.toFloat()
                        }
                    }
                }
            }
        }
    }

    fun getPageTextBlocks(page: Int): List<PdfTextBlock> {
        val cached = pageTextBlocks[page]
        if (cached != null) return cached
        extractPageText(page)
        return emptyList()
    }

    fun extractPageText(page: Int) {
        if (pageTextBlocks.containsKey(page)) return
        val uri = _uiState.value.activePdfUri ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val blocks = textService.extractPage(context, uri, page)
            if (blocks.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    pageTextBlocks[page] = blocks
                }
            }
        }
    }

    private fun extractDocumentTextAsync(uri: Uri, pageCount: Int) {
        textExtractionJob?.cancel()
        textExtractionJob = viewModelScope.launch(Dispatchers.IO) {
            val pageTexts = mutableListOf<Pair<Int, String>>()
            val fullTextBuilder = StringBuilder()

            for (p in 0 until minOf(pageCount, 100)) {
                val blocks = textService.extractPage(context, uri, p)
                if (blocks.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        pageTextBlocks[p] = blocks
                    }
                }
                val pText = blocks.joinToString(" ") { it.text }
                if (pText.isNotBlank()) {
                    pageTexts.add(p to pText)
                    fullTextBuilder.append(pText).append("\n\n")
                }
            }

            _uiState.update {
                it.copy(
                    fullText = fullTextBuilder.toString(),
                    pagesText = pageTexts
                )
            }
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        if (query.isBlank()) {
            _uiState.update { it.copy(searchMatches = emptyList(), currentMatchIndex = 0) }
            return
        }

        searchJob = viewModelScope.launch(Dispatchers.IO) {
            delay(250)
            val uri = _uiState.value.activePdfUri ?: return@launch
            val count = _uiState.value.pageCount
            val matches = textService.searchAll(context, uri, query, count)
            _uiState.update {
                it.copy(
                    searchMatches = matches,
                    currentMatchIndex = 0
                )
            }
        }
    }

    fun nextMatch() {
        val total = _uiState.value.searchMatches.size
        if (total > 0) {
            val nextIdx = (_uiState.value.currentMatchIndex + 1) % total
            _uiState.update { it.copy(currentMatchIndex = nextIdx) }
        }
    }

    fun prevMatch() {
        val total = _uiState.value.searchMatches.size
        if (total > 0) {
            val prevIdx = (_uiState.value.currentMatchIndex - 1 + total) % total
            _uiState.update { it.copy(currentMatchIndex = prevIdx) }
        }
    }

    fun toggleSearch() {
        _uiState.update {
            val show = !it.showSearch
            it.copy(
                showSearch = show,
                searchQuery = if (!show) "" else it.searchQuery,
                searchMatches = if (!show) emptyList() else it.searchMatches
            )
        }
    }

    fun addMarkup(page: Int, markup: PdfMarkup) {
        val list = pageMarkups.getOrPut(page) { mutableListOf() }
        list.add(markup)
        undoStack.push(MarkupAction.Add(page, markup))
        redoStack.clear()
        updateUndoRedoState()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val action = undoStack.pop()
        when (action) {
            is MarkupAction.Add -> {
                val list = pageMarkups[action.page]
                if (list != null && list.remove(action.markup)) {
                    redoStack.push(action)
                }
            }
            is MarkupAction.Remove -> {
                val list = pageMarkups.getOrPut(action.page) { mutableListOf() }
                list.add(action.index.coerceAtMost(list.size), action.markup)
                redoStack.push(action)
            }
        }
        updateUndoRedoState()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val action = redoStack.pop()
        when (action) {
            is MarkupAction.Add -> {
                val list = pageMarkups.getOrPut(action.page) { mutableListOf() }
                list.add(action.markup)
                undoStack.push(action)
            }
            is MarkupAction.Remove -> {
                val list = pageMarkups[action.page]
                list?.remove(action.markup)
                undoStack.push(action)
            }
        }
        updateUndoRedoState()
    }

    private fun updateUndoRedoState() {
        _uiState.update {
            it.copy(
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
    }

    fun setActiveTool(tool: PdfEditTool) {
        _uiState.update { it.copy(activeTool = tool) }
    }

    fun setColor(color: Color) {
        _uiState.update { it.copy(currentColor = color) }
    }

    fun setStrokeWidth(width: Float) {
        _uiState.update { it.copy(currentStrokeWidth = width) }
    }

    fun toggleDarkPage() {
        _uiState.update { it.copy(darkPageAppearance = !it.darkPageAppearance) }
    }

    fun toggleAutoScroll() {
        _uiState.update { it.copy(autoScroll = !it.autoScroll) }
    }

    fun setAutoScrollSpeed(speed: Float) {
        _uiState.update { it.copy(autoScrollSpeed = speed) }
    }

    fun toggleBookmark(page: Int) {
        _uiState.update {
            val bookmarks = it.bookmarkedPages.toMutableSet()
            if (page in bookmarks) bookmarks.remove(page) else bookmarks.add(page)
            it.copy(bookmarkedPages = bookmarks)
        }
    }

    fun setCurrentPage(page: Int) {
        if (_uiState.value.currentPage == page) return
        _uiState.update { it.copy(currentPage = page) }
        renderPagesAround(page)
    }

    fun setShowAiSheet(show: Boolean, selectedText: String? = null) {
        _uiState.update { it.copy(showAiSheet = show, selectedText = selectedText) }
        if (show && _uiState.value.fullText.isNullOrBlank()) {
            val uri = _uiState.value.activePdfUri ?: return
            val count = _uiState.value.pageCount
            extractDocumentTextAsync(uri, count)
        }
    }

    fun setShowSignatureDialog(show: Boolean) {
        _uiState.update { it.copy(showSignatureDialog = show) }
    }

    fun setShowInfoDialog(show: Boolean) {
        _uiState.update { it.copy(showInfoDialog = show) }
    }

    fun setShowJumpDialog(show: Boolean) {
        _uiState.update { it.copy(showJumpDialog = show) }
    }

    fun setShowPasswordDialog(show: Boolean) {
        _uiState.update { it.copy(showPasswordDialog = show) }
    }

    fun setShowOfficeDownloadPrompt(show: Boolean) {
        _uiState.update { it.copy(showOfficeDownloadPrompt = show) }
    }

    override fun onCleared() {
        super.onCleared()
        installerObserverJob?.cancel()
        downloadWatchdogJob?.cancel()
        conversionProgressJob?.cancel()
        loadDocumentJob?.cancel()
        textExtractionJob?.cancel()
        textService.close()
        val doc = _uiState.value.document
        if (doc != null) {
            pdfViewer.close(doc)
        }
        pageBitmaps.values.forEach { it.recycle() }
        pageBitmaps.clear()
    }
}
