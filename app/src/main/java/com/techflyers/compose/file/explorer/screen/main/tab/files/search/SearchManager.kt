package com.techflyers.compose.file.explorer.screen.main.tab.files.search

import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder.Companion.SEARCH
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType
import com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai.AiSearchResult
import com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai.FileIndexer
import com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai.FileSearchIndex
import com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai.OcrEngineProvider
import com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai.ModelDownloadManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai.SemanticSearchEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.regex.Pattern

class SearchManager {
    var searchQuery by mutableStateOf(emptyString)
    var searchOptions by mutableStateOf(SearchOptions())
    var isSearching by mutableStateOf(false)
    var searchProgress by mutableFloatStateOf(0f)
    var currentSearchingFile by mutableStateOf(emptyString)

    val searchResults = mutableStateListOf<SearchResult>()

    // --- AI Search State ---
    var isAiMode by mutableStateOf(false)
    var isAiSearching by mutableStateOf(false)
    var isIndexing by mutableStateOf(false)
    var indexingPhase by mutableStateOf("")
    var indexingCurrent by mutableStateOf(0)
    var indexingTotal by mutableStateOf(0)
    val aiSearchResults = mutableStateListOf<AiSearchResult>()

    private var searchEngine: SemanticSearchEngine? = null
    private var fileIndex: FileSearchIndex? = null
    private var indexedFolderPath: String? = null
    private var aiSearchJob: Job? = null

    private var searchJob: Job? = null
    private var uiUpdateJob: Job? = null
    private val editableExtensions = FileMimeType.editableFileType.toSet()
    private val codeExtensions = FileMimeType.codeFileType.toSet()

    // Fast in-memory directory index cache for reliable, high-performance repeat searches
    private data class CachedDirEntries(
        val dirMtime: Long,
        val showHidden: Boolean,
        val entries: List<ContentHolder>
    )
    private val dirEntryIndexCache = ConcurrentHashMap<String, CachedDirEntries>()
    private val seenResultKeys = ConcurrentHashMap.newKeySet<String>()

    // Written by several search workers at once, read by the UI loop.
    @Volatile private var internalProgress = 0f
    @Volatile private var internalCurrentFile = emptyString
    private val resultCount = AtomicInteger(0)
    private val uiUpdateInterval = 150L

    private val pendingResults = ConcurrentLinkedQueue<SearchResult>()
    private val resultsBatchSize = 25

    fun trimMemory() {
        dirEntryIndexCache.clear()
        if (!isSearching) {
            seenResultKeys.clear()
        }
    }

    fun invalidateIndexCache(path: String? = null) {
        if (path == null) {
            dirEntryIndexCache.clear()
        } else {
            dirEntryIndexCache.remove(path)
        }
    }

    /**
     * Toggle AI search mode.
     */
    fun toggleAiMode(tab: FilesTab) {
        isAiMode = !isAiMode
        clearResults()
        aiSearchResults.clear()

        if (isAiMode) {
            if (!ModelDownloadManager.isModelDownloaded(globalClass)) {
                ModelDownloadManager.requestModelDownload {
                    tab.scope.launch {
                        val ready = withContext(Dispatchers.IO) { initializeAiEngine() }
                        if (ready && tab.activeFolder is LocalFileHolder) {
                            indexFolder(tab, (tab.activeFolder as LocalFileHolder).file.absolutePath)
                        }
                    }
                }
            } else {
                tab.scope.launch {
                    val ready = withContext(Dispatchers.IO) { initializeAiEngine() }
                    if (ready && tab.activeFolder is LocalFileHolder) {
                        indexFolder(tab, (tab.activeFolder as LocalFileHolder).file.absolutePath)
                    }
                }
            }
        }
    }

    private fun initializeAiEngine(): Boolean {
        if (searchEngine != null) return true
        return try {
            val modelPath = ModelDownloadManager.getModelPath(globalClass)
            val tokenizerPath = ModelDownloadManager.getTokenizerPath(globalClass)
            searchEngine = SemanticSearchEngine.fromPath(modelPath, tokenizerPath)
            true
        } catch (e: Exception) {
            logger.logError(e)
            globalClass.showMsg("Failed to load AI model: ${e.message}")
            isAiMode = false
            false
        }
    }

    /**
     * Index the current folder for AI search.
     */
    fun indexFolder(tab: FilesTab, folderPath: String) {
        if (folderPath == indexedFolderPath && fileIndex != null) return
        val engine = searchEngine ?: return

        aiSearchJob?.cancel()
        aiSearchJob = tab.scope.launch {
            isIndexing = true
            val ocrEngine = if (globalClass.preferencesManager.ocrInContentSearch) {
                OcrEngineProvider.create(globalClass)
            } else {
                null
            }
            try {
                fileIndex = FileIndexer.buildIndex(
                    rootPath = folderPath,
                    engine = engine,
                    ocrEngine = ocrEngine,
                    onProgress = { phase, current, total ->
                        indexingPhase = phase
                        indexingCurrent = current
                        indexingTotal = total
                    }
                )
                indexedFolderPath = folderPath
                if (searchQuery.isNotBlank()) {
                    aiSearch(tab)
                }
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    logger.logError(e)
                    globalClass.showMsg("Indexing failed: ${e.message}")
                }
            } finally {
                ocrEngine?.close()
                isIndexing = false
            }
        }
    }

    /**
     * Perform AI semantic search.
     */
    fun aiSearch(tab: FilesTab) {
        if (searchQuery.isBlank() || searchEngine == null || fileIndex == null) {
            aiSearchResults.clear()
            return
        }

        aiSearchJob?.cancel()
        aiSearchJob = tab.scope.launch {
            isAiSearching = true
            delay(250)

            try {
                val results = withContext(Dispatchers.IO) {
                    searchEngine!!.search(searchQuery, fileIndex!!, topK = 30)
                }
                aiSearchResults.clear()
                aiSearchResults.addAll(results)

                withContext(Dispatchers.Main) {
                    searchResults.clear()
                    results.forEach { aiRes ->
                        val file = File(aiRes.filePath)
                        if (file.exists()) {
                            val holder = LocalFileHolder(file)
                            if (searchOptions.matchesFilter(holder)) {
                                searchResults.add(
                                    SearchResult(
                                        file = holder,
                                        matchType = SearchResult.MatchType.CONTENT,
                                        matches = listOf(SearchResult.ContentMatch("Semantic match score: ${(aiRes.score * 100).toInt()}%"))
                                    )
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    logger.logError(e)
                }
            } finally {
                isAiSearching = false
            }
        }
    }

    fun startSearch(tab: FilesTab) {
        if (isAiMode) {
            aiSearch(tab)
            return
        }

        if (searchQuery.isEmpty() && !searchOptions.hasActiveFilters()) {
            clearResults()
            return
        }

        searchJob?.cancel()
        uiUpdateJob?.cancel()
        clearResults()
        isSearching = true
        searchProgress = 0f
        internalProgress = 0f
        internalCurrentFile = emptyString

        uiUpdateJob = tab.scope.launch(Dispatchers.Main) {
            while (isSearching) {
                delay(uiUpdateInterval)
                updateUiState()
                flushPendingResults()
            }
        }

        searchJob = tab.scope.launch(Dispatchers.IO) {
            try {
                val searchPattern = if (searchOptions.useRegex && searchQuery.isNotEmpty()) {
                    try {
                        Pattern.compile(
                            searchQuery,
                            if (searchOptions.ignoreCase) Pattern.CASE_INSENSITIVE else 0
                        )
                    } catch (_: Exception) {
                        null
                    }
                } else null

                val scope = searchOptions.searchScope
                if (tab.activeFolder is VirtualFileHolder) {
                    val snapshot = withContext(Dispatchers.Main) { tab.activeFolderContent.toList() }
                    searchInList(snapshot, searchPattern)
                } else if (scope == SearchScope.ALL_STORAGE) {
                    internalProgress = -1f
                    val primaryDir = LocalFileHolder(Environment.getExternalStorageDirectory())
                    if (canUseNameIndex(primaryDir)) addNameIndexHits(primaryDir.uniquePath, includeSubdirs = true)
                    searchInFolder(primaryDir, searchPattern, recursive = true)
                    val primaryPath = primaryDir.uniquePath
                    for ((_, extDir) in com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.getExternalStorageDirectories(globalClass)) {
                        if (!isSearching || getTotalResultsCount() >= searchOptions.maxResults) break
                        if (extDir.exists() && extDir.absolutePath != primaryPath) {
                            searchInFolder(LocalFileHolder(extDir), searchPattern, recursive = true)
                        }
                    }
                } else {
                    val includeSubdirs = scope == SearchScope.CURRENT_AND_SUBDIRS
                    internalProgress = -1f
                    if (canUseNameIndex(tab.activeFolder)) {
                        addNameIndexHits(tab.activeFolder.uniquePath, includeSubdirs = includeSubdirs)
                    }
                    searchInFolder(tab.activeFolder, searchPattern, recursive = includeSubdirs)
                }

                internalProgress = 1f
                withContext(Dispatchers.Main) {
                    updateUiState()
                    flushPendingResults()
                }
            } catch (_: CancellationException) {
                // Search was cancelled
            } catch (e: Exception) {
                logger.logError(e)
                globalClass.showMsg(globalClass.getString(R.string.something_went_wrong))
            } finally {
                isSearching = false
                uiUpdateJob?.cancel()
                FileNameIndex.refreshInBackground() // first call builds the index; later calls re-list changed folders
                withContext(Dispatchers.Main) {
                    updateUiState()
                    flushPendingResults()
                }
                internalCurrentFile = emptyString
            }
        }
    }

    /** The name index can only answer plain filename searches inside primary storage. */
    private fun canUseNameIndex(folder: ContentHolder): Boolean {
        val o = searchOptions
        return folder is LocalFileHolder && searchQuery.isNotEmpty() && !o.useRegex && !o.searchByExtension &&
            !o.searchInFileContent && !o.hasActiveFilters() &&
            isInsideTree(folder.uniquePath, Environment.getExternalStorageDirectory().absolutePath)
    }

    /** Shows index hits right away; the live walk that follows confirms them and adds anything new. */
    private fun addNameIndexHits(root: String, includeSubdirs: Boolean = true) {
        val hits = try {
            FileNameIndex.get(globalClass.preferencesManager.showHiddenFiles)
                .search(searchQuery, root, searchOptions.maxResults, includeSubdirs) { matchesQuery(it, null) }
        } catch (e: Exception) {
            logger.logError(e)
            return
        }
        for (file in hits) {
            if (!isSearching) return
            // The index can be stale: only files still on disk are shown.
            if (file.exists()) {
                addSearchResult(SearchResult(file = LocalFileHolder(file), matchType = SearchResult.MatchType.FILENAME))
            }
        }
    }

    private fun updateUiState() {
        val nextProgress = internalProgress
        if (kotlin.math.abs(nextProgress - searchProgress) >= 0.01f || nextProgress == 0f || nextProgress >= 1f) {
            searchProgress = nextProgress
        }
        val nextFile = internalCurrentFile
        if (nextFile != currentSearchingFile) {
            currentSearchingFile = nextFile
        }
    }

    private fun updateInternalProgress(progress: Float, currentFile: String) {
        internalProgress = progress
        internalCurrentFile = currentFile
    }

    private fun addSearchResult(result: SearchResult) {
        val key = "${result.file.uniquePath}|${result.matchType}"
        if (!seenResultKeys.add(key)) return
        // Atomic count so parallel workers never add more than maxResults.
        if (resultCount.incrementAndGet() > searchOptions.maxResults) return
        pendingResults.add(result)
    }

    private fun flushPendingResults() {
        val resultsToAdd = mutableListOf<SearchResult>()
        while (pendingResults.isNotEmpty()) {
            pendingResults.poll()?.let { resultsToAdd.add(it) }
        }
        if (resultsToAdd.isNotEmpty()) {
            searchResults.addAll(resultsToAdd)
        }
    }

    fun stopSearch() {
        searchJob?.cancel()
        uiUpdateJob?.cancel()
        aiSearchJob?.cancel()
        isSearching = false
        isAiSearching = false
        searchProgress = 0f
        currentSearchingFile = emptyString
        flushPendingResults()
    }

    fun clearResults() {
        searchResults.clear()
        pendingResults.clear()
        seenResultKeys.clear()
        resultCount.set(0)
        searchProgress = 0f
        currentSearchingFile = emptyString
        internalProgress = 0f
        internalCurrentFile = emptyString
    }

    fun onExpand() {
        globalClass.mainActivityManager.addTabAndSelect(
            FilesTab(VirtualFileHolder(SEARCH))
        )
    }

    private suspend fun searchInList(
        content: List<ContentHolder>,
        searchPattern: Pattern?
    ) {
        val totalItems = content.size.coerceAtLeast(1)
        content.forEachIndexed { index, item ->
            if (!isSearching) return

            updateInternalProgress((index + 1).toFloat() / totalItems, item.displayName)
            searchInItem(item, searchPattern)

            if (getTotalResultsCount() >= searchOptions.maxResults) return
        }
    }

    private suspend fun getIndexedFolderContent(folder: ContentHolder): List<ContentHolder> {
        val showHidden = globalClass.preferencesManager.showHiddenFiles
        if (folder is LocalFileHolder) {
            val path = folder.uniquePath
            val currentMtime = folder.file.lastModified()
            val cached = dirEntryIndexCache[path]
            if (cached != null && cached.dirMtime == currentMtime && cached.showHidden == showHidden) {
                return cached.entries
            }
            val binPath = globalClass.recycleBinDir.file.absolutePath
            val listed: List<LocalFileHolder> = if (path == binPath || path.startsWith("$binPath/")) {
                // listContent() reshapes and cleans up the recycle bin, so walk it raw as before.
                (folder.file.listFiles() ?: emptyArray()).map { LocalFileHolder(it) }
            } else {
                // listContent() lstat-s each entry once and caches type, size and mtime on the holder.
                // Its Shizuku fallback entries are dropped to keep results identical to listFiles().
                folder.listContent().filterIsInstance<LocalFileHolder>()
            }
            val entries = ArrayList<ContentHolder>(listed.size)
            for (f in listed) {
                if (showHidden || !f.file.name.startsWith(".")) {
                    entries.add(f)
                }
            }
            dirEntryIndexCache[path] = CachedDirEntries(
                dirMtime = currentMtime,
                showHidden = showHidden,
                entries = entries
            )
            return entries
        }
        return folder.listContent()
    }

    private suspend fun searchInFolder(
        folder: ContentHolder,
        searchPattern: Pattern?,
        recursive: Boolean = true
    ) {
        if (!isSearching || !folder.isFolder) return
        val visitedCanonicalDirs = ConcurrentHashMap.newKeySet<String>()
        val skipSystemPaths = setOf("/proc", "/sys", "/dev")
        val rootCanonical = (folder as? LocalFileHolder)
            ?.let { runCatching { it.file.canonicalPath }.getOrNull() ?: it.uniquePath }
        // Each folder is its own coroutine; at most this many list and match at the same time.
        val workers = Semaphore(SEARCH_PARALLELISM)

        coroutineScope {
            suspend fun processFolder(currentFolder: ContentHolder) {
                if (!isSearching || !isActive || getTotalResultsCount() >= searchOptions.maxResults) return
                if (currentFolder.uniquePath in skipSystemPaths) return

                // Only symlinks can loop or revisit in a tree walk, so only they pay for canonicalPath.
                // A link back into the searched tree is skipped: its target is walked via its real path.
                if (currentFolder !== folder && currentFolder is LocalFileHolder && currentFolder.isSymbolicLink) {
                    val canonical = runCatching { currentFolder.file.canonicalPath }.getOrNull()
                        ?: currentFolder.uniquePath
                    if (isInsideTree(canonical, rootCanonical) || !visitedCanonicalDirs.add(canonical)) return
                }
                if (!currentFolder.isFolder) return

                val subfolders = mutableListOf<ContentHolder>()
                try {
                    var processedItems = 0
                    for (item in getIndexedFolderContent(currentFolder)) {
                        if (!isSearching || !isActive) return
                        updateInternalProgress(-1f, item.displayName)
                        searchInItem(item, searchPattern)
                        if (item.isFolder && recursive) subfolders.add(item)
                        if (getTotalResultsCount() >= searchOptions.maxResults) return
                        if (++processedItems % 80 == 0) yield()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return // Skip folders that can't be accessed
                }
                for (sub in subfolders) {
                    launch { workers.withPermit { processFolder(sub) } }
                }
            }

            launch { workers.withPermit { processFolder(folder) } }
        }
    }

    private fun getTotalResultsCount(): Int = resultCount.get()

    private suspend fun searchInItem(
        item: ContentHolder,
        searchPattern: Pattern?
    ) {
        if (!isSearching) return

        val showHidden = globalClass.preferencesManager.showHiddenFiles
        if (!showHidden && item.isHidden()) return

        if (!searchOptions.matchesFilter(item)) return

        var nameResult: SearchResult? = null
        if (searchOptions.searchByExtension && searchQuery.isNotEmpty()) {
            val extension = item.extension
            if (extension.isNotEmpty() && matchesQuery(extension, searchPattern)) {
                nameResult = (
                    SearchResult(
                        file = item,
                        matchType = SearchResult.MatchType.EXTENSION
                    )
                )
            }
        } else {
            if (matchesQuery(item.displayName, searchPattern)) {
                nameResult = (
                    SearchResult(
                        file = item,
                        matchType = SearchResult.MatchType.FILENAME
                    )
                )
            } else if (item is LocalFileHolder && (item.isApk() || item.isApkBundle())) {
                val apkInfo = item.getApkPackageInfo()
                if (apkInfo != null && (matchesQuery(apkInfo.first, searchPattern) || matchesQuery(apkInfo.second, searchPattern))) {
                    nameResult = (
                        SearchResult(
                            file = item,
                            matchType = SearchResult.MatchType.FILENAME,
                            matches = listOf(SearchResult.ContentMatch("${apkInfo.first} (${apkInfo.second})"))
                        )
                    )
                }
            }
        }

        if (searchOptions.searchInFileContent && searchQuery.isNotEmpty() && item.isFile()) {
            val ext = item.extension.lowercase()
            if (isEditableFile(item)) {
                searchInFileContent(item, searchPattern)
            } else if (item is LocalFileHolder && (
                    ext in FileMimeType.documentFileType ||
                        (globalClass.preferencesManager.ocrInContentSearch && ext in FileMimeType.imageFileType)
                    )
            ) {
                searchInDocumentContent(item, searchPattern)
            }
        }
        // A file whose content matched is already listed, with its matching lines: don't list it twice.
        if (nameResult != null && contentResultKey(item) !in seenResultKeys) addSearchResult(nameResult)
    }

    private fun contentResultKey(file: ContentHolder) = "${file.uniquePath}|${SearchResult.MatchType.CONTENT}"

    private suspend fun searchInDocumentContent(
        file: LocalFileHolder,
        searchPattern: Pattern?
    ) {
        if (!isSearching || !file.isValid() || file.size > searchOptions.maxFileSize) return

        try {
            val isPdf = file.extension.equals(FileMimeType.pdfFileType, ignoreCase = true)
            if (isPdf && withContext(Dispatchers.IO) { searchPdfByPage(file, searchPattern) }) return
            val text = withContext(Dispatchers.IO) {
                val cached = contentTextCache.read(file.file)?.takeIf { it.complete }?.text
                if (cached != null) {
                    cached
                } else {
                    val extracted = DocumentTextExtractor.extract(file.file)
                    currentCoroutineContext().ensureActive()
                    val allowCache = !isPdf || globalClass.preferencesManager.ocrInContentSearch || extracted.trim().length >= 50
                    if (allowCache) {
                        contentTextCache.write(file.file, extracted, complete = true)
                    }
                    extracted
                }
            }
            if (!isSearching) return
            val (matches, count) = findContentMatches(text, byPage = isPdf) { matchesQuery(it, searchPattern) }
            addContentResult(file, matches, count)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}
    }

    /**
     * Searches the PDF's cached pages, then reads further pages only until one matches, caching what was
     * read so the next search continues from there. A fully read PDF reports every match.
     * @return false if the PDF can't be read page by page (the caller then extracts it whole)
     */
    private suspend fun searchPdfByPage(file: LocalFileHolder, searchPattern: Pattern?): Boolean {
        val cached = contentTextCache.read(file.file)
        val pages = cached?.text?.takeIf { it.isNotEmpty() }?.split('\u000C')?.toMutableList() ?: mutableListOf()
        val matches: (String) -> Boolean = { matchesQuery(it, searchPattern) }

        val (cachedMatches, cachedCount) = findContentMatches(pages.joinToString("\u000C"), byPage = true, matches = matches)
        if (cachedCount > 0 || cached?.complete == true) {
            addContentResult(file, cachedMatches, cachedCount)
            return true
        }

        val reader = runCatching { PdfPageReader(file.file) }.getOrNull() ?: return false
        reader.use {
            var complete = pages.size >= reader.pageCount
            try {
                for (index in pages.size until reader.pageCount) {
                    if (!isSearching) return true
                    val text = reader.pageText(index)
                    pages += text
                    complete = pages.size == reader.pageCount
                    val (found, count) = findContentMatches(text, byPage = true, firstPage = index + 1, matches = matches)
                    if (count > 0) {
                        addContentResult(file, found, count)
                        return true
                    }
                }
            } finally {
                // Only whole pages are in [pages], and skip caching when OCR was disabled so enabling it later re-reads scans.
                if (pages.isNotEmpty() && !reader.skippedOcr) {
                    contentTextCache.write(file.file, pages.joinToString("\u000C"), complete)
                }
            }
        }
        return true
    }

    private suspend fun searchInFileContent(
        file: ContentHolder,
        searchPattern: Pattern?
    ) {
        if (!isSearching || file !is LocalFileHolder) return

        try {
            if (!file.isValid() || file.size > searchOptions.maxFileSize) return

            val matches = ArrayList<SearchResult.ContentMatch>()
            var count = 0
            withContext(Dispatchers.IO) {
                file.file.bufferedReader().useLines { lines ->
                    for ((index, line) in lines.withIndex()) {
                        if (!isSearching) break
                        if (matchesQuery(line, searchPattern)) {
                            count++
                            if (matches.size < MAX_CONTENT_MATCHES) {
                                matches += SearchResult.ContentMatch(line.trim().take(100), index + 1)
                            }
                        }
                        if (index % 1000 == 999) yield()
                    }
                }
            }
            addContentResult(file, matches, count)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Skip files that can't be read
        }
    }

    private fun addContentResult(file: ContentHolder, matches: List<SearchResult.ContentMatch>, count: Int) {
        if (count == 0) return
        addSearchResult(
            SearchResult(
                file = file,
                matchType = SearchResult.MatchType.CONTENT,
                matches = matches,
                matchCount = count
            )
        )
    }

    private fun matchesQuery(text: String, searchPattern: Pattern?): Boolean {
        if (searchQuery.isEmpty()) return true
        return if (searchPattern != null) {
            searchPattern.matcher(text).find()
        } else {
            text.contains(searchQuery, ignoreCase = searchOptions.ignoreCase)
        }
    }

    private fun isEditableFile(file: ContentHolder): Boolean {
        val extension = file.extension.lowercase()
        return extension in editableExtensions || extension in codeExtensions
    }
}

private const val SEARCH_PARALLELISM = 4

private val contentTextCache by lazy {
    ContentTextCache(File(globalClass.cacheDir, "content_text"), maxBytes = 100L * 1024 * 1024)
}

/** True if [path] is [root] or below it. Both must be canonical. "/a" is not inside "/ab". */
internal fun isInsideTree(path: String, root: String?): Boolean {
    if (root == null) return false
    return path == root || path.startsWith(root.trimEnd('/') + "/")
}
