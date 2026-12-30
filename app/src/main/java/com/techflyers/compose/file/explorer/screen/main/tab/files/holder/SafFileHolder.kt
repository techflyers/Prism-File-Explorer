package com.techflyers.compose.file.explorer.screen.main.tab.files.holder

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.common.IntentUriHelper
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.showMsg
import com.techflyers.compose.file.explorer.common.toFormattedDate
import com.techflyers.compose.file.explorer.common.toFormattedSize
import com.techflyers.compose.file.explorer.saf.SafRootEntry
import com.techflyers.compose.file.explorer.saf.SafRootStore
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ContentCount
import java.io.InputStream
import java.io.OutputStream

/**
 * [ContentHolder] backed by an arbitrary persisted SAF tree URI
 * (OTG volumes, Termux home via `com.termux.documents`, or third-party app providers).
 */
class SafFileHolder(
    val treeUri: Uri,
    val documentId: String,
    override val displayName: String,
    override val isFolder: Boolean,
    override val size: Long = 0L,
    override val lastModified: Long = 0L,
    val mimeType: String = if (isFolder) DocumentsContract.Document.MIME_TYPE_DIR else "application/octet-stream",
    val documentFlags: Int = 0,
    val rootId: String = treeUri.toString(),
    private val parentHolder: SafFileHolder? = null
) : ContentHolder() {

    val documentUri: Uri
        get() = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    override val uniquePath: String = "saf://$rootId/$documentId"

    override val extension: String =
        if (isFolder) emptyString else displayName.substringAfterLast('.', emptyString).lowercase()

    override val canRead: Boolean
        get() = SafRootStore.hasActiveGrant(globalClass, treeUri.toString())

    val isRoot: Boolean
        get() = parentHolder == null

    override val canWrite: Boolean
        get() {
            if (!SafRootStore.hasWriteGrant(globalClass, treeUri.toString())) return false
            return if (isFolder) {
                (documentFlags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) != 0 ||
                    (documentFlags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0
            } else {
                (documentFlags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0
            }
        }

    override val canAddNewContent: Boolean
        get() = isFolder && canWrite

    companion object {
        private val CHILD_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS
        )

        fun rootHolder(entry: SafRootEntry): SafFileHolder {
            val uri = Uri.parse(entry.treeUri)
            val rootDocId = DocumentsContract.getTreeDocumentId(uri)
            return SafFileHolder(
                treeUri = uri,
                documentId = rootDocId,
                displayName = entry.displayName,
                isFolder = true,
                mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
                documentFlags = DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE or
                    DocumentsContract.Document.FLAG_SUPPORTS_WRITE,
                rootId = entry.id
            )
        }
    }

    override suspend fun isValid(): Boolean {
        if (!canRead) return false
        return runCatching {
            globalClass.contentResolver.query(
                documentUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null, null, null
            )?.use { it.moveToFirst() } == true
        }.getOrDefault(false)
    }

    override suspend fun getParent(): ContentHolder? = parentHolder

    override suspend fun listContent(): ArrayList<out ContentHolder> {
        val result = ArrayList<ContentHolder>()
        if (!isFolder || !canRead) return result
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        try {
            globalClass.contentResolver.query(childrenUri, CHILD_PROJECTION, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                if (idIdx < 0 || nameIdx < 0) return result

                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "application/octet-stream" else "application/octet-stream"
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val sz = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val flags = if (flagsIdx >= 0 && !cursor.isNull(flagsIdx)) cursor.getInt(flagsIdx) else 0
                    result.add(
                        SafFileHolder(
                            treeUri = treeUri,
                            documentId = docId,
                            displayName = name,
                            isFolder = isDir,
                            size = sz,
                            lastModified = mod,
                            mimeType = mime,
                            documentFlags = flags,
                            rootId = rootId,
                            parentHolder = this
                        )
                    )
                }
            }
        } catch (e: Exception) {
            logger.logError(e)
        }
        return result
    }

    override suspend fun getContentCount(): ContentCount {
        val items = listContent()
        var dirs = 0
        var files = 0
        items.forEach { if (it.isFolder) dirs++ else files++ }
        return ContentCount(files = files, folders = dirs)
    }

    override suspend fun findFile(name: String): ContentHolder? =
        listContent().firstOrNull { it.displayName == name }

    override suspend fun getDetails(): String {
        val prefs = globalClass.preferencesManager
        val right = if (lastModified > 0L) lastModified.toFormattedDate() else emptyString
        val left = if (isFolder) {
            if (prefs.showFolderContentCount && canRead) {
                val count = getContentCount()
                buildString {
                    if (count.folders == 0 && count.files == 0) append("Ø")
                    else {
                        if (count.folders > 0) {
                            append("${count.folders} folders")
                            if (count.files > 0) append(" • ")
                        }
                        if (count.files > 0) append("${count.files} files")
                    }
                }
            } else emptyString
        } else {
            val sizeStr = size.toFormattedSize()
            if (prefs.hideFileExtensions && extension.isNotEmpty()) {
                "$sizeStr • ${extension.uppercase()}"
            } else sizeStr
        }
        return "$left\t$right"
    }

    override suspend fun createSubFile(name: String, onCreated: (ContentHolder?) -> Unit) {
        lastCreationError = null
        try {
            val resolvedMime = IntentUriHelper.resolveMimeTypeForFileName(name, "application/octet-stream")
            val createdUri = DocumentsContract.createDocument(
                globalClass.contentResolver,
                documentUri,
                resolvedMime,
                name
            )
            if (createdUri != null) {
                val docId = DocumentsContract.getDocumentId(createdUri)
                onCreated(
                    SafFileHolder(
                        treeUri = treeUri,
                        documentId = docId,
                        displayName = name,
                        isFolder = false,
                        mimeType = resolvedMime,
                        documentFlags = DocumentsContract.Document.FLAG_SUPPORTS_WRITE or
                            DocumentsContract.Document.FLAG_SUPPORTS_DELETE,
                        rootId = rootId,
                        parentHolder = this
                    )
                )
            } else {
                lastCreationError = "Storage provider did not create '$name'"
                onCreated(null)
            }
        } catch (e: Exception) {
            lastCreationError = e.message ?: "Failed to create '$name'"
            logger.logError(e)
            onCreated(null)
        }
    }

    override suspend fun createSubFolder(name: String, onCreated: (ContentHolder?) -> Unit) {
        lastCreationError = null
        try {
            val createdUri = DocumentsContract.createDocument(
                globalClass.contentResolver,
                documentUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                name
            )
            if (createdUri != null) {
                val docId = DocumentsContract.getDocumentId(createdUri)
                onCreated(
                    SafFileHolder(
                        treeUri = treeUri,
                        documentId = docId,
                        displayName = name,
                        isFolder = true,
                        mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
                        documentFlags = DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE or
                            DocumentsContract.Document.FLAG_SUPPORTS_WRITE or
                            DocumentsContract.Document.FLAG_SUPPORTS_DELETE,
                        rootId = rootId,
                        parentHolder = this
                    )
                )
            } else {
                lastCreationError = "Storage provider did not create folder '$name'"
                onCreated(null)
            }
        } catch (e: Exception) {
            lastCreationError = e.message ?: "Failed to create folder '$name'"
            logger.logError(e)
            onCreated(null)
        }
    }

    fun openInputStream(): InputStream? =
        runCatching { globalClass.contentResolver.openInputStream(documentUri) }.getOrNull()

    fun openOutputStream(mode: String = "wt"): OutputStream? =
        runCatching { globalClass.contentResolver.openOutputStream(documentUri, mode) }.getOrNull()

    fun delete(): Boolean =
        runCatching { DocumentsContract.deleteDocument(globalClass.contentResolver, documentUri) }.getOrDefault(false)

    fun rename(newName: String): Boolean =
        runCatching { DocumentsContract.renameDocument(globalClass.contentResolver, documentUri, newName) != null }.getOrDefault(false)

    override fun open(
        context: Context,
        anonymous: Boolean,
        skipSupportedExtensions: Boolean,
        customMimeType: String?
    ) {
        val resolvedMime = customMimeType
            ?: if (anonymous) "*/*" else IntentUriHelper.resolveMimeType(context, documentUri, mimeType)
        val viewIntent = IntentUriHelper.buildViewIntent(
            uri = documentUri,
            mimeType = resolvedMime,
            extraFlags = Intent.FLAG_ACTIVITY_NEW_TASK or
                if (canWrite) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
        )
        runCatching {
            context.startActivity(viewIntent)
        }.onFailure {
            runCatching {
                context.startActivity(
                    IntentUriHelper.createGrantingChooser(
                        viewIntent,
                        displayName,
                        extraFlags = Intent.FLAG_ACTIVITY_NEW_TASK
                    )
                )
            }.onFailure {
                globalClass.showMsg("No app can open this file")
            }
        }
    }
}
