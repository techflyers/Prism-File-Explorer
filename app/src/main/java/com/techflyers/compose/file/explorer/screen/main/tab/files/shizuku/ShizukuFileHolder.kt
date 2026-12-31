package com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku

import android.content.Context
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.toFormattedDate
import com.techflyers.compose.file.explorer.common.toFormattedSize
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ContentCount
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.codeFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.editableFileType
import java.io.File

/**
 * ContentHolder backed by privileged shell access (Shizuku or root).
 * Wraps a ShizukuFileEntry and provides ContentHolder-compatible listing
 * via ShizukuManager.listFiles() shell command.
 */
class ShizukuFileHolder(
    private val entry: ShizukuFileEntry,
    private val parentHolder: ShizukuFileHolder? = null
) : ContentHolder() {

    companion object {
        private val contentCountCache = android.util.LruCache<String, ContentCount>(1000)
        private val detailsCache = android.util.LruCache<String, String>(2000)

        init {
            if (com.techflyers.compose.file.explorer.App.isInitialized) {
                com.techflyers.compose.file.explorer.App.globalClass.registerTrimCallback(::trimMemory)
            }
        }

        fun trimMemory(level: Int) {
            if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
                contentCountCache.evictAll()
                detailsCache.evictAll()
            } else {
                contentCountCache.trimToSize((contentCountCache.size() / 2).coerceAtLeast(0))
                detailsCache.trimToSize((detailsCache.size() / 2).coerceAtLeast(0))
            }
        }

        fun getCachedDetails(path: String, lastModified: Long, sizeBytes: Long): String? {
            val prefs = globalClass.preferencesManager
            val cacheKey = "$path:$lastModified:$sizeBytes:${prefs.dateTimeFormat}:${prefs.use12HourFormat}:${prefs.showFolderContentCount}:${prefs.useDecimalFileSizes}:${prefs.hideFileExtensions}"
            return detailsCache.get(cacheKey)
        }

        fun invalidateFolderCaches(parentPath: String) {
            contentCountCache.remove(parentPath)
            val prefix = "$parentPath:"
            detailsCache.snapshot().keys.forEach { key ->
                if (key.startsWith(prefix)) {
                    detailsCache.remove(key)
                }
            }
        }

        /**
         * Creates a root ShizukuFileHolder for a given path.
         */
        fun fromPath(path: String): ShizukuFileHolder {
            return ShizukuFileHolder(
                ShizukuFileEntry(
                    name = if (path == "/") "/" else path.substringAfterLast("/"),
                    path = path,
                    isDirectory = true,
                    size = 0L,
                    lastModified = 0L
                )
            )
        }
    }

    private var resolvedIsDir: Boolean? = null
    private var resolvedIsBroken: Boolean? = null

    override val uniquePath: String = entry.path
    override val displayName: String = entry.name
    override val isFolder: Boolean
        get() {
            if (entry.isSymbolicLink) {
                resolvedIsDir?.let { return it }
            }
            return entry.isDirectory
        }
    override val lastModified: Long = entry.lastModified
    override val size: Long = entry.size
    override val extension: String
        get() = if (isFolder) emptyString else entry.name.substringAfterLast(".", "").lowercase()
    override val canRead: Boolean = true
    override val canWrite: Boolean
        get() = ShizukuManager.isPrivileged
    override val canAddNewContent: Boolean
        get() = isFolder && ShizukuManager.isPrivileged

    override val isSymbolicLink: Boolean get() = entry.isSymbolicLink
    override val isSymbolicLinkBroken: Boolean
        get() {
            if (entry.isSymbolicLink) {
                resolvedIsBroken?.let { return it }
            }
            return entry.isSymbolicLinkBroken
        }
    override val symbolicLinkTarget: String? get() = entry.symbolicLinkTarget

    private var details = emptyString
    private var filesCount = 0
    private var foldersCount = 0

    override suspend fun getDetails(): String {
        val prefs = globalClass.preferencesManager
        if (entry.isSymbolicLink && resolvedIsDir == null) {
            val exists = ShizukuManager.exists(uniquePath)
            resolvedIsBroken = !exists
            resolvedIsDir = if (exists) ShizukuManager.isDirectory(uniquePath) else false
        }

        val cacheKey = "$uniquePath:$lastModified:$size:${prefs.dateTimeFormat}:${prefs.use12HourFormat}:${prefs.showFolderContentCount}:${prefs.useDecimalFileSizes}:${prefs.hideFileExtensions}"
        detailsCache.get(cacheKey)?.let {
            details = it
            return it
        }

        // Match LocalFileHolder's dual-aligned "leftSide\trightSide" format so FilesList renders
        // Shizuku entries identically to normal files.
        val rightSide = if (lastModified > 0L) lastModified.toFormattedDate() else emptyString
        val leftSide = if (isFolder) {
            if (prefs.showFolderContentCount && ShizukuManager.isPrivileged) {
                val count = getContentCount()
                buildString {
                    if (count.folders == 0 && count.files == 0) {
                        append("Ø")
                    } else {
                        if (count.folders > 0) {
                            append("${count.folders} folders")
                            if (count.files > 0) append(" • ")
                        }
                        if (count.files > 0) {
                            append("${count.files} files")
                        }
                    }
                }
            } else emptyString
        } else {
            val sizeStr = size.toFormattedSize()
            if (prefs.hideFileExtensions && extension.isNotEmpty()) {
                "$sizeStr • ${extension.uppercase()}"
            } else {
                sizeStr
            }
        }

        return "$leftSide\t$rightSide".also {
            details = it
            if (!isFolder || ShizukuManager.isPrivileged) {
                detailsCache.put(cacheKey, it)
            }
        }
    }

    private suspend fun getFormattedFileCount(): String {
        if (filesCount == 0 && foldersCount == 0) {
            val count = getContentCount()
            foldersCount = count.folders
            filesCount = count.files
        }
        return getFormattedFileCount(filesCount, foldersCount)
    }

    override suspend fun isValid(): Boolean {
        if (entry.isSymbolicLink && resolvedIsDir == null) {
            val exists = ShizukuManager.exists(uniquePath)
            resolvedIsBroken = !exists
            resolvedIsDir = if (exists) ShizukuManager.isDirectory(uniquePath) else false
            return exists
        }
        return ShizukuManager.exists(uniquePath)
    }

    override suspend fun getParent(): ContentHolder? {
        if (parentHolder != null) return parentHolder
        val normalized = if (uniquePath.length > 1) uniquePath.trimEnd('/') else uniquePath
        if (normalized.isEmpty() || normalized == "/") return null
        val parentPath = normalized.substringBeforeLast("/", "")
        return fromPath(parentPath.ifEmpty { "/" })
    }

    override suspend fun listContent(): ArrayList<out ContentHolder> {
        if (!ShizukuManager.isPrivileged) return ArrayList()
        val entries = ShizukuManager.listFiles(uniquePath)
        var dirs = 0
        var files = 0
        val holders = ArrayList<ContentHolder>(entries.size)
        for (fileEntry in entries) {
            if (fileEntry.isDirectory) dirs++ else files++
            holders.add(ShizukuFileHolder(fileEntry, parentHolder = this))
        }
        if (ShizukuManager.isPrivileged) {
            contentCountCache.put(uniquePath, ContentCount(folders = dirs, files = files))
        }
        return holders
    }

    override suspend fun getContentCount(): ContentCount {
        contentCountCache.get(uniquePath)?.let { return it }
        if (!ShizukuManager.isPrivileged) return ContentCount(folders = 0, files = 0)
        val entries = ShizukuManager.listFiles(uniquePath)
        val dirs = entries.count { it.isDirectory }
        val files = entries.count { !it.isDirectory }
        val count = ContentCount(folders = dirs, files = files)
        if (ShizukuManager.isPrivileged) {
            contentCountCache.put(uniquePath, count)
        }
        return count
    }

    override suspend fun findFile(name: String): ContentHolder? {
        return ShizukuManager.listFiles(uniquePath)
            .find { it.name == name }
            ?.let { ShizukuFileHolder(it, parentHolder = this) }
    }

    override suspend fun createSubFile(name: String, onCreated: (ContentHolder?) -> Unit) {
        lastCreationError = null
        val targetPath = if (uniquePath == "/") "/$name" else "$uniquePath/$name"
        val success = ShizukuManager.createFile(targetPath)
        if (success) {
            invalidateFolderCaches(uniquePath)
            val newHolder = ShizukuFileHolder(
                ShizukuFileEntry(
                    name = name,
                    path = targetPath,
                    isDirectory = false,
                    size = 0L,
                    lastModified = System.currentTimeMillis()
                ),
                parentHolder = this
            )
            onCreated(newHolder)
        } else {
            lastCreationError = com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                targetFile = File(targetPath),
                isFolder = false
            )
            onCreated(null)
        }
    }

    override suspend fun createSubFolder(name: String, onCreated: (ContentHolder?) -> Unit) {
        lastCreationError = null
        val targetPath = if (uniquePath == "/") "/$name" else "$uniquePath/$name"
        val success = ShizukuManager.createDirectory(targetPath)
        if (success) {
            invalidateFolderCaches(uniquePath)
            val newHolder = ShizukuFileHolder(
                ShizukuFileEntry(
                    name = name,
                    path = targetPath,
                    isDirectory = true,
                    size = 0L,
                    lastModified = System.currentTimeMillis()
                ),
                parentHolder = this
            )
            onCreated(newHolder)
        } else {
            lastCreationError = com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                targetFile = File(targetPath),
                isFolder = true
            )
            onCreated(null)
        }
    }

    fun readText(): String {
        return ShizukuManager.readText(uniquePath) ?: ""
    }

    fun writeText(text: String) {
        if (!ShizukuManager.writeText(uniquePath, text)) {
            throw java.io.IOException("Failed to write to $uniquePath via privileged shell")
        }
    }

    override fun open(
        context: Context,
        anonymous: Boolean,
        skipSupportedExtensions: Boolean,
        customMimeType: String?
    ) {
        val directFile = File(uniquePath)
        if (directFile.exists() && directFile.canRead()) {
            LocalFileHolder(directFile).open(context, anonymous, skipSupportedExtensions, customMimeType)
            return
        }

        // Handle text editing directly
        val ext = extension.lowercase()
        if (codeFileType.contains(ext) || editableFileType.contains(ext) || ext == "txt" || ext == "log" || ext == "json" || ext == "xml") {
            globalClass.textEditorManager.openTextEditor(LocalFileHolder(directFile), context)
            return
        }

        // For files that need local access (images, media, APKs, archives), copy to cleanOnExitDir
        try {
            val tempFile = File(globalClass.cleanOnExitDir.file, "${System.currentTimeMillis()}_$displayName")
            if (ShizukuManager.copyToLocal(uniquePath, tempFile)) {
                val localHolder = LocalFileHolder(tempFile)
                if (isApk() || isApkBundle()) {
                    val activeTab = globalClass.mainActivityManager.getActiveTab()
                    if (activeTab is FilesTab && !activeTab.isHomeSearchTab) {
                        activeTab.toggleApkDialog(localHolder)
                    } else {
                        globalClass.mainActivityManager.toggleApkDialog(localHolder)
                    }
                    return
                }
                localHolder.open(context, anonymous, skipSupportedExtensions, customMimeType)
            } else {
                LocalFileHolder(directFile).open(context, anonymous, skipSupportedExtensions, customMimeType)
            }
        } catch (e: Exception) {
            logger.logError(e)
            LocalFileHolder(directFile).open(context, anonymous, skipSupportedExtensions, customMimeType)
        }
    }
}

