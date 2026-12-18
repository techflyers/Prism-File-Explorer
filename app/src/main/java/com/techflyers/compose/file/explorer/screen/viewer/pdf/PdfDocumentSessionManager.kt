package com.techflyers.compose.file.explorer.screen.viewer.pdf

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.techflyers.compose.file.explorer.screen.viewer.document.DocumentViewerActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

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
 * Persisted to SharedPreferences so closed files can be restored across sessions.
 */
object PdfDocumentSessionManager {
    private const val PREFS_NAME = "prism_pdf_doc_sessions_v1"
    private const val KEY_OPEN_TABS = "open_tabs"
    private const val KEY_CLOSED_HISTORY = "closed_history"
    private const val MAX_OPEN_TABS = 12
    private const val MAX_HISTORY_ITEMS = 30

    private val officeExtensions = setOf(
        "doc", "docx", "docm", "dot", "dotx",
        "ppt", "pptx", "pptm", "pps", "ppsx",
        "odt", "odp", "rtf", "wpd", "wps"
    )

    private var loaded = false

    private val _openTabs = MutableStateFlow<List<DocumentTabEntry>>(emptyList())
    val openTabs: StateFlow<List<DocumentTabEntry>> = _openTabs.asStateFlow()

    private val _closedHistory = MutableStateFlow<List<DocumentHistoryEntry>>(emptyList())
    val closedHistory: StateFlow<List<DocumentHistoryEntry>> = _closedHistory.asStateFlow()

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _openTabs.value = parseTabs(prefs.getString(KEY_OPEN_TABS, null))
        _closedHistory.value = parseHistory(prefs.getString(KEY_CLOSED_HISTORY, null))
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
    fun removeHistoryEntry(context: Context, sourceUri: String) {
        ensureLoaded(context)
        _closedHistory.value = _closedHistory.value.filterNot { it.sourceUri == sourceUri }
        persist(context)
    }

    @Synchronized
    fun clearHistory(context: Context) {
        ensureLoaded(context)
        _closedHistory.value = emptyList()
        persist(context)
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
        val list = _closedHistory.value.filterNot { it.sourceUri == tab.sourceUri }.toMutableList()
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
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_OPEN_TABS, serializeTabs(_openTabs.value))
            .putString(KEY_CLOSED_HISTORY, serializeHistory(_closedHistory.value))
            .apply()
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
