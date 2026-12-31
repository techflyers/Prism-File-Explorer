package com.techflyers.compose.file.explorer.screen.viewer.pdf

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.techflyers.compose.file.explorer.App
import com.techflyers.compose.file.explorer.common.resolveUriToPath
import com.techflyers.compose.file.explorer.screen.viewer.document.DocumentViewerActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class DocumentTabEntry(
    val sourceUri: String,
    val renderedPdfUri: String,
    val fileName: String,
    val isOfficeConverted: Boolean,
    val lastPage: Int = 0,
    val totalPages: Int = 0,
    val openedAt: Long = System.currentTimeMillis()
) {
    val extensionBadge: String
        get() = fileName.substringAfterLast('.', if (isOfficeConverted) "DOC" else "PDF")
            .uppercase()
            .take(5)
}

data class DocumentHistoryEntry(
    val sourceUri: String,
    val fileName: String,
    val isOfficeConverted: Boolean,
    val lastPage: Int = 0,
    val totalPages: Int = 0,
    val closedAt: Long = System.currentTimeMillis()
) {
    val extensionBadge: String
        get() = fileName.substringAfterLast('.', if (isOfficeConverted) "DOC" else "PDF")
            .uppercase()
            .take(5)
}

/**
 * Manages open document tabs and recently closed history across both [PdfViewerActivity]
 * and [DocumentViewerActivity] (PDFs and Office documents: DOCX, DOC, PPTX, ODT, RTF, etc.).
 * Open tabs are persisted to SharedPreferences; closed history is stored in `cacheDir` and
 * pruned according to `pdfClosedTabHistoryRetentionHours` and file availability.
 */
object PdfDocumentSessionManager {
    private const val PREFS_NAME = "prism_pdf_doc_sessions_v1"
    private const val KEY_OPEN_TABS = "open_tabs"
    private const val KEY_CLOSED_HISTORY = "closed_history"
    private const val CACHE_SUBDIR = "pdf_doc_sessions"
    private const val EXTERNAL_COPIES_SUBDIR = "external_copies"
    private const val CLOSED_HISTORY_FILE = "closed_history.json"
    private const val DEFAULT_RETENTION_HOURS = 168
    private const val MS_PER_HOUR = 3_600_000L
    private const val ORPHAN_GRACE_MS = 60_000L
    private const val MAX_OPEN_TABS = 12
    private const val MAX_HISTORY_ITEMS = 30

    private val officeExtensions = setOf(
        "doc", "docx", "docm", "dot", "dotx",
        "ppt", "pptx", "pptm", "pps", "ppsx",
        "odt", "odp", "rtf", "wpd", "wps"
    )

    private var loaded = false
    private var historyLoadedFromCache = false

    private val _openTabs = MutableStateFlow<List<DocumentTabEntry>>(emptyList())
    val openTabs: StateFlow<List<DocumentTabEntry>> = _openTabs.asStateFlow()

    private val _closedHistory = MutableStateFlow<List<DocumentHistoryEntry>>(emptyList())
    val closedHistory: StateFlow<List<DocumentHistoryEntry>> = _closedHistory.asStateFlow()

    private fun historyCacheFile(context: Context): File =
        File(File(context.applicationContext.cacheDir, CACHE_SUBDIR), CLOSED_HISTORY_FILE)

    private fun externalCopiesDir(context: Context): File =
        File(File(context.applicationContext.cacheDir, CACHE_SUBDIR), EXTERNAL_COPIES_SUBDIR)

    /**
     * Returns true when [uri] is a `content://` URI from another app without a persisted
     * read permission grant (meaning access is temporary and will vanish once closed).
     */
    fun isExternalContentUri(context: Context, uri: Uri): Boolean {
        if (!uri.scheme.equals("content", ignoreCase = true)) return false
        val authority = uri.authority ?: return false
        if (authority.startsWith(context.packageName)) return false
        val hasPersistedGrant = runCatching {
            context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        }.getOrDefault(false)
        return !hasPersistedGrant
    }

    /**
     * Resolves [uri] to a durable URI for viewing, open-tab tracking, and closed-tab history.
     * - Local files / readable [extraFilePath] / MediaStore paths resolve directly to `file://`.
     * - Temporary `content://` URIs opened from other apps are copied atomically into
     *   `cacheDir/pdf_doc_sessions/external_copies/<hash>/<originalName>` so reopening a
     *   closed tab still works after the calling app revokes permission.
     */
    fun ensureExternalDocumentCached(
        context: Context,
        uri: Uri,
        extraFilePath: String? = null,
        fallbackName: String = "Document.pdf"
    ): Pair<Uri, String> {
        val appContext = context.applicationContext
        if (!extraFilePath.isNullOrBlank()) {
            val f = File(extraFilePath)
            if (f.isFile && f.canRead()) return Uri.fromFile(f) to f.name
        }
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val f = uri.path?.let(::File)
            val name = f?.name?.takeIf { it.isNotBlank() } ?: fallbackName
            return uri to name
        }
        val resolvedPath = runCatching { resolveUriToPath(appContext, uri, extraFilePath) }.getOrNull().orEmpty()
        if (resolvedPath.isNotBlank()) {
            val f = File(resolvedPath)
            if (f.isFile && f.canRead()) return Uri.fromFile(f) to f.name
        }

        val (queriedName, queriedSize) = runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    val n = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx) else null
                    val s = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                    n to s
                } else null
            }
        }.getOrNull() ?: (null to -1L)

        val displayName = queriedName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: fallbackName

        if (!isExternalContentUri(appContext, uri)) {
            return uri to displayName
        }

        val safeName = displayName
            .replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), "_")
            .trim()
            .ifBlank { "document.pdf" }
        val hash = sha256Short("${uri}|${displayName}|${queriedSize}")
        val bucketDir = File(externalCopiesDir(appContext), hash)
        val destFile = File(bucketDir, safeName)

        if (destFile.isFile && destFile.length() > 0L) {
            runCatching { destFile.setLastModified(System.currentTimeMillis()) }
            return Uri.fromFile(destFile) to displayName
        }

        return runCatching {
            if (!bucketDir.exists()) bucketDir.mkdirs()
            val tmpFile = File(bucketDir, "$safeName.tmp")
            val input = appContext.contentResolver.openInputStream(uri)
                ?: return@runCatching uri to displayName
            input.use { src ->
                FileOutputStream(tmpFile).use { dst ->
                    src.copyTo(dst)
                }
            }
            if (tmpFile.length() <= 0L) {
                tmpFile.delete()
                return@runCatching uri to displayName
            }
            if (!tmpFile.renameTo(destFile)) {
                tmpFile.copyTo(destFile, overwrite = true)
                tmpFile.delete()
            }
            Uri.fromFile(destFile) to displayName
        }.getOrElse {
            uri to displayName
        }
    }

    private fun sha256Short(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun cleanupUnreferencedExternalCopies(context: Context) {
        runCatching {
            val root = externalCopiesDir(context)
            if (!root.exists() || !root.isDirectory) return
            val referencedPaths = buildSet {
                _openTabs.value.forEach { t ->
                    runCatching { Uri.parse(t.sourceUri).path }.getOrNull()?.let(::add)
                    runCatching { Uri.parse(t.renderedPdfUri).path }.getOrNull()?.let(::add)
                }
                _closedHistory.value.forEach { h ->
                    runCatching { Uri.parse(h.sourceUri).path }.getOrNull()?.let(::add)
                }
            }
            val now = System.currentTimeMillis()
            val rootPrefix = root.absolutePath.trimEnd('/') + "/"
            root.listFiles()?.forEach { bucket ->
                if (bucket.isDirectory) {
                    val bucketPrefix = bucket.absolutePath.trimEnd('/') + "/"
                    val isReferenced = referencedPaths.any { it.startsWith(bucketPrefix) }
                    if (!isReferenced && (now - bucket.lastModified()) > ORPHAN_GRACE_MS) {
                        bucket.deleteRecursively()
                    }
                } else {
                    val isReferenced = bucket.absolutePath in referencedPaths ||
                        referencedPaths.any { it.startsWith(rootPrefix) && it == bucket.absolutePath }
                    if (!isReferenced && (now - bucket.lastModified()) > ORPHAN_GRACE_MS) {
                        bucket.delete()
                    }
                }
            }
        }
    }

    private fun getRetentionHours(): Int =
        if (App.isInitialized) App.globalClass.preferencesManager.pdfClosedTabHistoryRetentionHours
        else DEFAULT_RETENTION_HOURS

    private fun filterExpired(items: List<DocumentHistoryEntry>, now: Long = System.currentTimeMillis()): List<DocumentHistoryEntry> {
        val retentionHours = getRetentionHours()
        if (retentionHours == 0) return emptyList()
        if (retentionHours < 0) return items
        val cutoff = now - (retentionHours.toLong() * MS_PER_HOUR)
        return items.filter { it.closedAt >= cutoff }
    }

    @Synchronized
    fun onCacheCleared() {
        historyLoadedFromCache = false
        _closedHistory.value = emptyList()
    }

    @Synchronized
    fun ensureLoaded(context: Context) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!loaded) {
            loaded = true
            _openTabs.value = parseTabs(prefs.getString(KEY_OPEN_TABS, null))
        }
        val cacheFile = historyCacheFile(appContext)
        if (!historyLoadedFromCache) {
            historyLoadedFromCache = true
            val loadedHistory = if (cacheFile.exists()) {
                parseHistory(runCatching { cacheFile.readText() }.getOrNull())
            } else {
                // One-time migration from legacy SharedPreferences storage
                val legacyRaw = prefs.getString(KEY_CLOSED_HISTORY, null)
                if (!legacyRaw.isNullOrBlank()) {
                    prefs.edit().remove(KEY_CLOSED_HISTORY).apply()
                    parseHistory(legacyRaw)
                } else {
                    emptyList()
                }
            }
            val pruned = filterExpired(loadedHistory)
            _closedHistory.value = pruned
            if (pruned.isNotEmpty() || (!cacheFile.exists() && loadedHistory.isNotEmpty())) {
                persistHistoryCache(appContext, pruned)
            } else if (pruned.size != loadedHistory.size && cacheFile.exists()) {
                persistHistoryCache(appContext, pruned)
            }
        } else {
            // If OS purged cache file externally while app stayed alive, reflect cleared cache
            if (!cacheFile.exists() && _closedHistory.value.isNotEmpty()) {
                _closedHistory.value = emptyList()
            } else {
                val pruned = filterExpired(_closedHistory.value)
                if (pruned.size != _closedHistory.value.size) {
                    _closedHistory.value = pruned
                    persistHistoryCache(appContext, pruned)
                }
            }
        }
    }

    @Synchronized
    fun pruneExpiredHistory(context: Context) {
        ensureLoaded(context)
        val pruned = filterExpired(_closedHistory.value)
        if (pruned.size != _closedHistory.value.size) {
            _closedHistory.value = pruned
            persistHistoryCache(context, pruned)
        }
        cleanupUnreferencedExternalCopies(context)
    }

    /**
     * Checks whether [uriString] still points to an accessible, readable document.
     * Should be called off the main thread.
     */
    fun isUriAvailable(context: Context, uriString: String): Boolean {
        if (uriString.isBlank()) return false
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        return try {
            when (uri.scheme?.lowercase()) {
                null, "", "file" -> {
                    val path = uri.path ?: uriString
                    val file = File(path)
                    file.exists() && file.isFile && file.canRead()
                }
                else -> {
                    val cr = context.applicationContext.contentResolver
                    val afdOk = runCatching {
                        cr.openAssetFileDescriptor(uri, "r")?.use { true } == true
                    }.getOrDefault(false)
                    if (afdOk) true
                    else runCatching {
                        cr.openInputStream(uri)?.use { true } == true
                    }.getOrDefault(false)
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Prunes expired closed-history items and removes any open tab or history entry
     * whose underlying file/URI is no longer available.
     */
    suspend fun pruneUnavailableAndExpired(context: Context) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val (tabsSnapshot, historySnapshot) = synchronized(this@PdfDocumentSessionManager) {
            ensureLoaded(appContext)
            _openTabs.value to _closedHistory.value
        }
        val validTabUris = tabsSnapshot.mapNotNull { tab ->
            if (isUriAvailable(appContext, tab.sourceUri)) tab.sourceUri else null
        }.toSet()
        val expiredFiltered = filterExpired(historySnapshot)
        val validHistoryUris = expiredFiltered.mapNotNull { entry ->
            if (isUriAvailable(appContext, entry.sourceUri)) entry.sourceUri else null
        }.toSet()

        synchronized(this@PdfDocumentSessionManager) {
            val newTabs = _openTabs.value.filter { it.sourceUri in validTabUris }
            val tabsChanged = newTabs.size != _openTabs.value.size
            if (tabsChanged) {
                _openTabs.value = newTabs
                persistTabs(appContext, newTabs)
            }
            val newHist = filterExpired(_closedHistory.value).filter { it.sourceUri in validHistoryUris }
            val histChanged = newHist.size != _closedHistory.value.size
            if (histChanged) {
                _closedHistory.value = newHist
                persistHistoryCache(appContext, newHist)
            }
            cleanupUnreferencedExternalCopies(appContext)
        }
    }

    @Synchronized
    fun registerOrFocusTab(
        context: Context,
        sourceUri: Uri,
        renderedPdfUri: Uri,
        fileName: String,
        isOfficeConverted: Boolean
    ) {
        ensureLoaded(context)
        val key = sourceUri.toString()
        val current = _openTabs.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.sourceUri == key }
        val existing = if (existingIdx >= 0) current.removeAt(existingIdx) else null
        val entry = DocumentTabEntry(
            sourceUri = key,
            renderedPdfUri = renderedPdfUri.toString(),
            fileName = fileName.ifBlank { existing?.fileName ?: "Document.pdf" },
            isOfficeConverted = isOfficeConverted || isOfficeFileName(fileName),
            lastPage = existing?.lastPage ?: 0,
            totalPages = existing?.totalPages ?: 0,
            openedAt = System.currentTimeMillis()
        )
        // Keep existing position if already open, or append at end
        if (existingIdx >= 0) {
            current.add(existingIdx.coerceAtMost(current.size), entry)
        } else {
            current.add(entry)
            while (current.size > MAX_OPEN_TABS) {
                val evicted = current.removeAt(0)
                addHistoryInternal(evicted)
            }
        }
        _openTabs.value = current
        // Remove from closed history if it was restored
        val hist = _closedHistory.value.filterNot { it.sourceUri == key }
        if (hist.size != _closedHistory.value.size) {
            _closedHistory.value = hist
        }
        persist(context)
    }

    @Synchronized
    fun updatePageProgress(context: Context, sourceUri: Uri, page: Int, totalPages: Int) {
        ensureLoaded(context)
        val key = sourceUri.toString()
        val current = _openTabs.value
        val idx = current.indexOfFirst { it.sourceUri == key }
        if (idx < 0) return
        val existing = current[idx]
        if (existing.lastPage == page && existing.totalPages == totalPages) return
        val updated = current.toMutableList()
        updated[idx] = existing.copy(lastPage = page, totalPages = totalPages)
        _openTabs.value = updated
        persist(context)
    }

    /**
     * Closes the tab with [sourceUri], recording it in [closedHistory].
     * Returns the adjacent tab to switch to, or null if no tabs remain.
     */
    @Synchronized
    fun closeTab(context: Context, sourceUri: String): DocumentTabEntry? {
        ensureLoaded(context)
        val current = _openTabs.value.toMutableList()
        val idx = current.indexOfFirst { it.sourceUri == sourceUri }
        if (idx < 0) return current.lastOrNull()
        val removed = current.removeAt(idx)
        _openTabs.value = current
        addHistoryInternal(removed)
        persist(context)
        if (current.isEmpty()) return null
        return current[idx.coerceAtMost(current.lastIndex)]
    }

    @Synchronized
    fun recordClosedStandalone(
        context: Context,
        sourceUri: Uri,
        fileName: String,
        isOfficeConverted: Boolean,
        lastPage: Int,
        totalPages: Int
    ) {
        ensureLoaded(context)
        addHistoryInternal(
            DocumentTabEntry(
                sourceUri = sourceUri.toString(),
                renderedPdfUri = sourceUri.toString(),
                fileName = fileName,
                isOfficeConverted = isOfficeConverted || isOfficeFileName(fileName),
                lastPage = lastPage,
                totalPages = totalPages
            )
        )
        persist(context)
    }

    @Synchronized
    fun removeTabWithoutHistory(context: Context, sourceUri: String): DocumentTabEntry? {
        ensureLoaded(context)
        val current = _openTabs.value.toMutableList()
        val idx = current.indexOfFirst { it.sourceUri == sourceUri }
        if (idx < 0) return current.lastOrNull()
        current.removeAt(idx)
        _openTabs.value = current
        persistTabs(context, current)
        if (current.isEmpty()) return null
        return current[idx.coerceAtMost(current.lastIndex)]
    }

    @Synchronized
    fun removeOpenTabAndHistory(context: Context, sourceUri: String) {
        ensureLoaded(context)
        val newTabs = _openTabs.value.filterNot { it.sourceUri == sourceUri }
        if (newTabs.size != _openTabs.value.size) {
            _openTabs.value = newTabs
            persistTabs(context, newTabs)
        }
        val newHist = _closedHistory.value.filterNot { it.sourceUri == sourceUri }
        if (newHist.size != _closedHistory.value.size) {
            _closedHistory.value = newHist
            persistHistoryCache(context, newHist)
        }
        cleanupUnreferencedExternalCopies(context)
    }

    @Synchronized
    fun onFileDeleted(context: Context, path: String) {
        if (path.isBlank()) return
        ensureLoaded(context)
        val targetFileUri = Uri.fromFile(File(path)).toString()
        fun matches(uriStr: String): Boolean {
            if (uriStr == path || uriStr == targetFileUri) return true
            val parsed = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return false
            return (parsed.scheme == null || parsed.scheme == "file") && parsed.path == path
        }
        val newTabs = _openTabs.value.filterNot { matches(it.sourceUri) }
        if (newTabs.size != _openTabs.value.size) {
            _openTabs.value = newTabs
            persistTabs(context, newTabs)
        }
        val newHist = _closedHistory.value.filterNot { matches(it.sourceUri) }
        if (newHist.size != _closedHistory.value.size) {
            _closedHistory.value = newHist
            persistHistoryCache(context, newHist)
        }
    }

    @Synchronized
    fun removeHistoryEntry(context: Context, sourceUri: String) {
        ensureLoaded(context)
        _closedHistory.value = _closedHistory.value.filterNot { it.sourceUri == sourceUri }
        persistHistoryCache(context, _closedHistory.value)
        cleanupUnreferencedExternalCopies(context)
    }

    @Synchronized
    fun clearHistory(context: Context) {
        ensureLoaded(context)
        _closedHistory.value = emptyList()
        persistHistoryCache(context, emptyList())
        cleanupUnreferencedExternalCopies(context)
    }

    fun isOfficeFileName(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in officeExtensions
    }

    fun launchDocument(context: Context, sourceUriString: String, fileName: String, isOfficeConverted: Boolean) {
        val uri = runCatching { Uri.parse(sourceUriString) }.getOrNull() ?: return
        val useOfficeViewer = isOfficeConverted || isOfficeFileName(fileName)
        val targetClass = if (useOfficeViewer) DocumentViewerActivity::class.java else PdfViewerActivity::class.java
        val intent = Intent(context, targetClass).apply {
            action = Intent.ACTION_VIEW
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        runCatching { context.startActivity(intent) }
    }

    private fun addHistoryInternal(tab: DocumentTabEntry) {
        val retentionHours = getRetentionHours()
        if (retentionHours == 0) {
            _closedHistory.value = emptyList()
            return
        }
        val list = filterExpired(_closedHistory.value.filterNot { it.sourceUri == tab.sourceUri }).toMutableList()
        list.add(
            0,
            DocumentHistoryEntry(
                sourceUri = tab.sourceUri,
                fileName = tab.fileName,
                isOfficeConverted = tab.isOfficeConverted,
                lastPage = tab.lastPage,
                totalPages = tab.totalPages,
                closedAt = System.currentTimeMillis()
            )
        )
        while (list.size > MAX_HISTORY_ITEMS) {
            list.removeAt(list.lastIndex)
        }
        _closedHistory.value = list
    }

    private fun persist(context: Context) {
        persistTabs(context, _openTabs.value)
        persistHistoryCache(context, _closedHistory.value)
    }

    private fun persistTabs(context: Context, tabs: List<DocumentTabEntry>) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_OPEN_TABS, serializeTabs(tabs))
            .remove(KEY_CLOSED_HISTORY)
            .apply()
    }

    private fun persistHistoryCache(context: Context, items: List<DocumentHistoryEntry>) {
        runCatching {
            val file = historyCacheFile(context)
            if (items.isEmpty()) {
                if (file.exists()) file.delete()
                return
            }
            val dir = file.parentFile ?: return
            if (!dir.exists()) dir.mkdirs()
            val tmp = File(dir, "${CLOSED_HISTORY_FILE}.tmp")
            tmp.writeText(serializeHistory(items))
            if (!tmp.renameTo(file)) {
                file.writeText(serializeHistory(items))
                tmp.delete()
            }
        }
    }

    private fun serializeTabs(tabs: List<DocumentTabEntry>): String {
        val arr = JSONArray()
        for (t in tabs) {
            arr.put(JSONObject().apply {
                put("sourceUri", t.sourceUri)
                put("renderedPdfUri", t.renderedPdfUri)
                put("fileName", t.fileName)
                put("isOfficeConverted", t.isOfficeConverted)
                put("lastPage", t.lastPage)
                put("totalPages", t.totalPages)
                put("openedAt", t.openedAt)
            })
        }
        return arr.toString()
    }

    private fun parseTabs(raw: String?): List<DocumentTabEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val src = o.optString("sourceUri").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                DocumentTabEntry(
                    sourceUri = src,
                    renderedPdfUri = o.optString("renderedPdfUri", src),
                    fileName = o.optString("fileName", "Document.pdf"),
                    isOfficeConverted = o.optBoolean("isOfficeConverted", false),
                    lastPage = o.optInt("lastPage", 0),
                    totalPages = o.optInt("totalPages", 0),
                    openedAt = o.optLong("openedAt", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeHistory(items: List<DocumentHistoryEntry>): String {
        val arr = JSONArray()
        for (h in items) {
            arr.put(JSONObject().apply {
                put("sourceUri", h.sourceUri)
                put("fileName", h.fileName)
                put("isOfficeConverted", h.isOfficeConverted)
                put("lastPage", h.lastPage)
                put("totalPages", h.totalPages)
                put("closedAt", h.closedAt)
            })
        }
        return arr.toString()
    }

    private fun parseHistory(raw: String?): List<DocumentHistoryEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val src = o.optString("sourceUri").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                DocumentHistoryEntry(
                    sourceUri = src,
                    fileName = o.optString("fileName", "Document"),
                    isOfficeConverted = o.optBoolean("isOfficeConverted", false),
                    lastPage = o.optInt("lastPage", 0),
                    totalPages = o.optInt("totalPages", 0),
                    closedAt = o.optLong("closedAt", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }
}
