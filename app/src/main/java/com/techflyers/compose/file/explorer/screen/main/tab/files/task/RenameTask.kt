package com.techflyers.compose.file.explorer.screen.main.tab.files.task

import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.toFormattedDate
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.RemoteFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.UsbFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ZipFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.apkFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.RemotePaths
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.SafFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.zip.ArchiveManager
import com.reandroid.archive.ZipAlign
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class RenameTask(val sourceContent: List<ContentHolder>) : Task() {
    private var parameters: RenameTaskParameters? = null
    private var pendingContent = arrayListOf<RenameContentItem>()

    override val metadata = System.currentTimeMillis().toFormattedDate().let { time ->
        TaskMetadata(
            id = id,
            creationTime = time,
            title = globalClass.resources.getString(R.string.rename),
            subtitle = globalClass.resources.getString(R.string.task_subtitle, sourceContent.size),
            displayDetails = sourceContent.joinToString(", ") { it.displayName },
            fullDetails = buildString {
                sourceContent.forEachIndexed { index, source ->
                    append(source.displayName)
                    append("\n")
                }
                append("\n")
                append(time)
            },
            isCancellable = true,
            canMoveToBackground = false
        )
    }

    override val progressMonitor = TaskProgressMonitor(
        status = TaskStatus.PENDING,
        taskTitle = metadata.title,
    )

    override fun getCurrentStatus() = progressMonitor.status

    override suspend fun validate() = sourceContent.find { !it.isValid() } == null

    private fun markAsFailed(info: String) {
        progressMonitor.apply {
            status = TaskStatus.FAILED
            summary = info
            progress = 0f
        }
    }

    private fun markAsAborted() {
        progressMonitor.apply {
            status = TaskStatus.PAUSED
            summary = globalClass.getString(R.string.task_aborted)
        }
    }

    override suspend fun run() {
        if (parameters == null) {
            markAsFailed(globalClass.getString(R.string.unable_to_continue_task))
            return
        }
        run(parameters!!)
    }

    override suspend fun run(params: TaskParameters) {
        parameters = params as RenameTaskParameters
        progressMonitor.status = TaskStatus.RUNNING
        protect = false

        // Check abortion early
        if (aborted) {
            markAsAborted()
            return
        }

        if (sourceContent.isEmpty()) {
            markAsFailed(globalClass.resources.getString(R.string.task_summary_no_src))
            return
        }

        // Validate the regular expression
        try {
            if (parameters!!.toFind.isNotEmpty() && parameters!!.useRegex) {
                parameters!!.toFind.toRegex()
            }
        } catch (e: Exception) {
            logger.logError(e)
            markAsFailed(
                globalClass.resources.getString(
                    R.string.task_summary_failed,
                    e.message ?: emptyString
                )
            )
            return
        }

        progressMonitor.apply {
            processName = globalClass.resources.getString(R.string.preparing)
            progress = 0f
        }

        if (pendingContent.isEmpty()) {
            sourceContent.forEachIndexed { index, content ->
                pendingContent.add(
                    RenameContentItem(
                        source = content,
                        newPath = getNewPath(
                            content = content,
                            newName = parameters!!.newName,
                            index = index,
                        ),
                        status = TaskContentStatus.PENDING
                    )
                )
            }
        }

        progressMonitor.apply {
            totalContent = pendingContent.size
            processName = "${globalClass.getString(R.string.renaming)} (0%)"
            progress = 0f
        }

        // Check source type only once using the first item
        val sampleContent = sourceContent.first()
        when (sampleContent) {
            is ZipFileHolder -> handleZipFileRenaming()
            is LocalFileHolder -> handleLocalFileRenaming()
            is ShizukuFileHolder -> handleShizukuFileRenaming()
            is SafFileHolder -> handleSafFileRenaming()
            is RemoteFileHolder -> handleRemoteFileRenaming()
            is UsbFileHolder -> handleUsbFileRenaming()
            else -> {
                markAsFailed(globalClass.getString(R.string.unsupported_source_type))
                return
            }
        }

        // Handle APK alignment if needed
        if (progressMonitor.status == TaskStatus.RUNNING && sampleContent is ZipFileHolder) {
            if (sampleContent.zipTree.source.extension == apkFileType) {
                // Check abortion before alignment
                if (aborted) {
                    markAsAborted()
                    return
                }

                progressMonitor.apply {
                    processName = globalClass.resources.getString(R.string.aligning_apk)
                    progress = 0.95f
                    contentName = emptyString
                }

                try {
                    ZipAlign.alignApk(sampleContent.zipTree.source.file)
                } catch (e: Exception) {
                    logger.logError(e)
                    // Don't fail the entire task for alignment issues
                    logger.logWarning("APK alignment failed: ${e.message}")
                }
            }
        }

        if (progressMonitor.status == TaskStatus.RUNNING) {
            progressMonitor.apply {
                status = TaskStatus.SUCCESS
                progress = 1.0f
                processName = globalClass.getString(R.string.completed)
                summary = globalClass.getString(R.string.task_completed)
            }
        }
    }

    private suspend fun handleLocalFileRenaming() {
        pendingContent.forEachIndexed { index, itemToRename ->
            if (aborted) {
                markAsAborted()
                return
            }

            if (itemToRename.status == TaskContentStatus.PENDING) {
                val progressPercent = (index.toFloat() / pendingContent.size).coerceIn(0f, 0.99f)
                val pct = (progressPercent * 100).toInt()

                progressMonitor.apply {
                    contentName = itemToRename.source.displayName
                    remainingContent = pendingContent.size - (index + 1)
                    progress = progressPercent
                    processName = "${globalClass.getString(R.string.renaming)} ($pct%)"
                }

                try {
                    val localFile = itemToRename.source as LocalFileHolder
                    val newFile = File(itemToRename.newPath)

                    var renamed = false
                    if (!com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(localFile.file)) {
                        renamed = localFile.file.renameTo(newFile)
                        if (!renamed && localFile.file.name.equals(newFile.name, ignoreCase = true)) {
                            val tempFile = File(localFile.file.parentFile, "${localFile.file.name}_tmp_${System.currentTimeMillis()}")
                            if (localFile.file.renameTo(tempFile)) {
                                renamed = tempFile.renameTo(newFile)
                                if (!renamed) {
                                    tempFile.renameTo(localFile.file)
                                }
                            }
                        }
                    }
                    if (!renamed && com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(localFile.file)) {
                        renamed = com.techflyers.compose.file.explorer.saf.SafStorageManager.rename(
                            source = localFile.file,
                            destination = newFile,
                            promptIfNeeded = true
                        )
                    }
                    if (!renamed && ShizukuManager.isPrivileged) {
                        renamed = ShizukuManager.rename(localFile.uniquePath, itemToRename.newPath)
                    }

                    if (renamed) {
                        com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(newFile)
                        if (globalClass.preferencesManager.bookmarks.contains(localFile.uniquePath)) {
                            globalClass.preferencesManager.replaceBookmarkPath(localFile.uniquePath, newFile.path)
                        }
                        itemToRename.status = TaskContentStatus.SUCCESS
                    } else {
                        val reason = com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                            targetFile = newFile,
                            isFolder = localFile.isFolder
                        )
                        throw Exception(
                            com.techflyers.compose.file.explorer.common.FileOperationError.formatMessage(
                                globalClass.getString(R.string.failed_to_rename_file),
                                reason
                            )
                        )
                    }
                } catch (e: Exception) {
                    logger.logError(e)
                    markAsFailed(
                        globalClass.resources.getString(
                            R.string.task_summary_failed,
                            e.message ?: emptyString
                        )
                    )
                    return
                }
            }
        }
    }

    private suspend fun handleSafFileRenaming() {
        pendingContent.forEachIndexed { index, itemToRename ->
            if (aborted) {
                markAsAborted()
                return
            }
            if (itemToRename.status == TaskContentStatus.PENDING) {
                val progressPercent = (index.toFloat() / pendingContent.size.coerceAtLeast(1)).coerceIn(0f, 0.99f)
                val pct = (progressPercent * 100).toInt()
                progressMonitor.apply {
                    contentName = itemToRename.source.displayName
                    remainingContent = pendingContent.size - (index + 1)
                    progress = progressPercent
                    processName = "${globalClass.getString(R.string.renaming)} ($pct%)"
                }
                try {
                    val safFile = itemToRename.source as SafFileHolder
                    val newName = itemToRename.newPath.substringAfterLast('/')
                    if (safFile.rename(newName)) {
                        itemToRename.status = TaskContentStatus.SUCCESS
                    } else {
                        throw Exception(globalClass.getString(R.string.failed_to_rename_file))
                    }
                } catch (e: Exception) {
                    logger.logError(e)
                    markAsFailed(
                        globalClass.resources.getString(
                            R.string.task_summary_failed,
                            e.message ?: emptyString
                        )
                    )
                    return
                }
            }
        }
    }

    private suspend fun handleShizukuFileRenaming() {
        pendingContent.forEachIndexed { index, itemToRename ->
            if (aborted) {
                markAsAborted()
                return
            }

            if (itemToRename.status == TaskContentStatus.PENDING) {
                val progressPercent = (index.toFloat() / pendingContent.size).coerceIn(0f, 0.99f)
                val pct = (progressPercent * 100).toInt()

                progressMonitor.apply {
                    contentName = itemToRename.source.displayName
                    remainingContent = pendingContent.size - (index + 1)
                    progress = progressPercent
                    processName = "${globalClass.getString(R.string.renaming)} ($pct%)"
                }

                try {
                    val shizukuFile = itemToRename.source as ShizukuFileHolder
                    if (ShizukuManager.rename(shizukuFile.uniquePath, itemToRename.newPath)) {
                        itemToRename.status = TaskContentStatus.SUCCESS
                    } else {
                        throw Exception(globalClass.getString(R.string.failed_to_rename_file))
                    }
                } catch (e: Exception) {
                    logger.logError(e)
                    markAsFailed(
                        globalClass.resources.getString(
                            R.string.task_summary_failed,
                            e.message ?: emptyString
                        )
                    )
                    return
                }
            }
        }
    }

    private suspend fun handleZipFileRenaming() {
        val zipFileHolder = sourceContent.first() as ZipFileHolder
        val sourceZipFile = zipFileHolder.zipTree.source.file
        var tempFile: File? = null

        val isNative = ArchiveManager.isNativeArchivePath(sourceZipFile.name) ||
                ArchiveManager.isNativeArchive(sourceZipFile.extension)

        try {
            // Check abortion before processing
            if (aborted) {
                markAsAborted()
                return
            }

            if (isNative) {
                if (!ArchiveManager.isModifiableArchive(sourceZipFile.name)) {
                    throw Exception(globalClass.getString(R.string.unsupported_source_type))
                }

                progressMonitor.apply {
                    processName = globalClass.getString(R.string.updating)
                    progress = 0.3f
                }

                val renameMap = mutableMapOf<String, String>()
                pendingContent.filter { it.status == TaskContentStatus.PENDING }.forEach { item ->
                    val zipHolder = item.source as ZipFileHolder
                    renameMap[zipHolder.uniquePath] = item.newPath
                }

                if (renameMap.isNotEmpty()) {
                    ArchiveManager.renameMembers(
                        archivePath = zipFileHolder.zipTree.archivePathForNative,
                        renameMap = renameMap,
                        password = zipFileHolder.zipTree.password
                    )
                }

                pendingContent.filter { it.status == TaskContentStatus.PENDING }.forEach { item ->
                    item.status = TaskContentStatus.SUCCESS
                }
                zipFileHolder.zipTree.invalidate()
                return
            }

            progressMonitor.apply {
                progress = 0.15f
            }

            // Create temp file for safe operations
            val useSafForZip = com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(sourceZipFile)
            tempFile = if (useSafForZip) {
                File(globalClass.cleanOnExitDir.file, "${sourceZipFile.nameWithoutExtension}_temp_${System.currentTimeMillis()}.zip")
            } else {
                File(sourceZipFile.parent, "${sourceZipFile.nameWithoutExtension}_temp.zip")
            }

            // Create a map of old paths to new paths for all items to rename
            val renameMap = mutableMapOf<String, String>()
            val foldersToRename = mutableSetOf<String>()

            pendingContent.filter { it.status == TaskContentStatus.PENDING }.forEach { item ->
                val zipHolder = item.source as ZipFileHolder
                val oldPath = zipHolder.uniquePath
                val newPath = item.newPath

                if (zipHolder.isFolder) {
                    foldersToRename.add(oldPath)
                }

                renameMap[oldPath] = newPath
            }

            progressMonitor.apply {
                progress = 0.2f
            }

            // Open the source zip file for reading
            ZipFile(sourceZipFile).use { sourceZip ->
                // Create a new zip file
                ZipOutputStream(FileOutputStream(tempFile)).use { zipOut ->
                    val entries = sourceZip.entries().toList()
                    var processedCount = 0

                    entries.forEach { entry ->
                        if (aborted) {
                            markAsAborted()
                            return
                        }

                        val entryName = entry.name.removeSuffix("/")
                        var newEntryName = entryName
                        var wasRenamed = false

                        // Check direct rename
                        if (renameMap.containsKey(entryName)) {
                            newEntryName = renameMap[entryName]!!
                            wasRenamed = true
                        } else {
                            // Check if this entry is inside a folder being renamed
                            for (folderPath in foldersToRename) {
                                if (entryName.startsWith("$folderPath/")) {
                                    val relativePath = entryName.substring(folderPath.length + 1)
                                    newEntryName = "${renameMap[folderPath]}/$relativePath"
                                    wasRenamed = true
                                    break
                                }
                            }
                        }

                        // Restore trailing slash for directories
                        if (entry.isDirectory) {
                            newEntryName += "/"
                        }

                        // Create new entry with the new name
                        val newEntry = ZipEntry(newEntryName).apply {
                            time = entry.time
                            if (!entry.isDirectory) {
                                method = entry.method
                                if (entry.method == ZipEntry.STORED) {
                                    size = entry.size
                                    crc = entry.crc
                                }
                            }
                        }

                        zipOut.putNextEntry(newEntry)

                        // Copy entry data if it's not a directory
                        if (!entry.isDirectory) {
                            sourceZip.getInputStream(entry).use { inputStream ->
                                inputStream.copyTo(zipOut)
                            }
                        }

                        zipOut.closeEntry()

                        // Mark corresponding pending items as successful
                        if (wasRenamed) {
                            pendingContent.find {
                                (it.source as ZipFileHolder).uniquePath == entryName
                            }?.status = TaskContentStatus.SUCCESS
                        }

                        processedCount++
                        val progressPercent =
                            0.2f + (0.7f * (processedCount.toFloat() / entries.size))

                        progressMonitor.apply {
                            contentName = if (wasRenamed) newEntryName else entry.name
                            progress = progressPercent
                        }
                    }
                }
            }

            // Check abortion before finalizing
            if (aborted) {
                markAsAborted()
                return
            }

            progressMonitor.apply {
                progress = 0.9f
                processName = globalClass.getString(R.string.finalizing)
            }

            // Replace the original file with the new one
            if (useSafForZip) {
                if (!com.techflyers.compose.file.explorer.saf.SafStorageManager.copyFromLocal(
                        source = tempFile,
                        destination = sourceZipFile,
                        overwrite = true,
                        promptIfNeeded = true
                    )
                ) {
                    throw Exception(globalClass.getString(R.string.failed_to_replace_original_zip_file))
                }
                tempFile.delete()
                tempFile = null
            } else {
                if (!sourceZipFile.delete()) {
                    throw Exception(globalClass.getString(R.string.failed_to_delete_original_zip_file))
                }

                if (!tempFile.renameTo(sourceZipFile)) {
                    throw Exception(globalClass.getString(R.string.failed_to_replace_original_zip_file))
                }

                tempFile = null // Successfully renamed, don't delete in finally
            }

            // Mark any remaining pending items as successful (for folders without zip entries)
            pendingContent.filter { it.status == TaskContentStatus.PENDING }.forEach { item ->
                val zipHolder = item.source as ZipFileHolder
                if (zipHolder.isFolder) {
                    // Check if this folder has any children that were successfully renamed
                    val hasRenamedChildren = pendingContent.any { other ->
                        other.status == TaskContentStatus.SUCCESS &&
                                (other.source as ZipFileHolder).uniquePath.startsWith("${zipHolder.uniquePath}/")
                    }

                    if (hasRenamedChildren) {
                        item.status = TaskContentStatus.SUCCESS
                    }
                }
            }

        } catch (e: Exception) {
            logger.logError(e)
            markAsFailed(
                globalClass.resources.getString(
                    R.string.task_summary_failed,
                    e.message ?: emptyString
                )
            )
        } finally {
            // Clean up temp file if it still exists
            tempFile?.delete()
        }
    }

    private suspend fun handleRemoteFileRenaming() {
        pendingContent.forEachIndexed { index, itemToRename ->
            if (aborted) {
                markAsAborted()
                return
            }

            if (itemToRename.status == TaskContentStatus.PENDING) {
                val progressPercent = (index.toFloat() / pendingContent.size).coerceIn(0f, 0.99f)
                val pct = (progressPercent * 100).toInt()

                progressMonitor.apply {
                    contentName = itemToRename.source.displayName
                    remainingContent = pendingContent.size - (index + 1)
                    progress = progressPercent
                    processName = "${globalClass.getString(R.string.renaming)} ($pct%)"
                }

                try {
                    val remote = itemToRename.source as RemoteFileHolder
                    remote.client.rename(remote.remotePath, itemToRename.newPath)
                    itemToRename.status = TaskContentStatus.SUCCESS
                } catch (e: Exception) {
                    logger.logError(e)
                    markAsFailed(
                        globalClass.resources.getString(
                            R.string.task_summary_failed,
                            e.message ?: emptyString
                        )
                    )
                    return
                }
            }
        }
    }

    private fun handleUsbFileRenaming() {
        pendingContent.forEachIndexed { index, itemToRename ->
            if (aborted) {
                markAsAborted()
                return
            }

            if (itemToRename.status == TaskContentStatus.PENDING) {
                val progressPercent = (index.toFloat() / pendingContent.size).coerceIn(0f, 0.99f)
                val pct = (progressPercent * 100).toInt()

                progressMonitor.apply {
                    contentName = itemToRename.source.displayName
                    remainingContent = pendingContent.size - (index + 1)
                    progress = progressPercent
                    processName = "${globalClass.getString(R.string.renaming)} ($pct%)"
                }

                try {
                    val usb = itemToRename.source as UsbFileHolder
                    val renamed = if (usb.usbPath.equals(itemToRename.newPath, ignoreCase = true) &&
                        usb.usbPath != itemToRename.newPath
                    ) {
                        val parentDir = usb.usbPath.substringBeforeLast('/', "").ifEmpty { "/" }
                        val tmpName = ".prism_ren_${System.currentTimeMillis()}_${index}"
                        val tmpPath = if (parentDir == "/") "/$tmpName" else "$parentDir/$tmpName"
                        if (usb.volume.rename(usb.usbPath, tmpPath)) {
                            val secondOk = usb.volume.rename(tmpPath, itemToRename.newPath)
                            if (!secondOk) {
                                usb.volume.rename(tmpPath, usb.usbPath)
                            }
                            secondOk
                        } else {
                            false
                        }
                    } else {
                        usb.volume.rename(usb.usbPath, itemToRename.newPath)
                    }
                    if (!renamed) {
                        throw Exception(
                            if (usb.volume.isReadOnly) "USB volume is mounted read-only"
                            else "Failed to rename '${usb.displayName}'"
                        )
                    }
                    usb.volume.sync()
                    itemToRename.status = TaskContentStatus.SUCCESS
                } catch (e: Exception) {
                    logger.logError(e)
                    markAsFailed(
                        globalClass.resources.getString(
                            R.string.task_summary_failed,
                            e.message ?: emptyString
                        )
                    )
                    return
                }
            }
        }
    }

    override suspend fun continueTask() {
        if (parameters == null) {
            markAsFailed(globalClass.getString(R.string.unable_to_continue_task))
            return
        }
        run(parameters!!)
    }

    override fun setParameters(params: TaskParameters) {
        parameters = params as RenameTaskParameters
    }

    private fun getNewPath(
        content: ContentHolder,
        newName: String,
        index: Int,
    ): String {
        if (content is UsbFileHolder) {
            val parentPath = content.usbPath.substringBeforeLast('/', "").ifEmpty { "/" }
            val resolvedName = if (sourceContent.size == 1) {
                newName
            } else {
                content.displayName.transformFileName(
                    newName = newName,
                    index = index,
                    textToFind = parameters!!.toFind,
                    replaceText = parameters!!.toReplace,
                    useRegex = parameters!!.useRegex,
                    onLastModified = { content.lastModified }
                )
            }
            return if (parentPath == "/") "/$resolvedName" else "$parentPath/$resolvedName"
        }

        if (content is RemoteFileHolder) {
            val parentPath = RemotePaths.parent(content.remotePath) ?: "/"
            if (sourceContent.size == 1) {
                return RemotePaths.join(parentPath, newName)
            }
            val newFileName = content.displayName.transformFileName(
                newName = newName,
                index = index,
                textToFind = parameters!!.toFind,
                replaceText = parameters!!.toReplace,
                useRegex = parameters!!.useRegex,
                onLastModified = { content.lastModified }
            )
            return RemotePaths.join(parentPath, newFileName)
        }

        val file = File(content.uniquePath)

        // 1. Deconstruct the original path and file name
        val parentPath = file.parent?.let { "$it/" } ?: emptyString
        val originalFileName = file.name

        if (sourceContent.size == 1) return parentPath + newName + if (content.uniquePath.endsWith(
                File.separator
            )
        ) File.separator else emptyString

        val newFileName = originalFileName.transformFileName(
            newName = newName,
            index = index,
            textToFind = parameters!!.toFind,
            replaceText = parameters!!.toReplace,
            useRegex = parameters!!.useRegex,
            onLastModified = { content.lastModified }
        )

        // 2. Reconstruct the full path
        // Also, preserve the trailing slash if the original path was a directory
        return parentPath + newFileName + if (content.uniquePath.endsWith(File.separatorChar) && !newFileName.endsWith(
                File.separator
            )
        ) File.separator else emptyString
    }

    companion object {
        /**
         * Pattern Syntax:
         * - {p} -> file name without extension (e.g., "document" from "document.txt")
         * - {s} -> file extension (e.g., "txt" from "document.txt")
         * - {e} -> file extension with a dot (e.g., ".txt" from "document.txt")
         * - {t} -> file's last modified time (formatted as "yyyyMMdd_HHmmss")
         * - {n} -> number increment (e.g., {0} -> 0, 1, 2...; {1} -> 1, 2, 3...)
         * - {zn} -> zero-padded number increment (e.g., {z0} -> 0, 1...; {zz0} -> 00, 01...; {zzz1} -> 001, 002...)
         */
        fun String.transformFileName(
            newName: String,
            index: Int,
            textToFind: String,
            replaceText: String,
            useRegex: Boolean,
            onLastModified: () -> Long
        ): String {
            val nameWithoutExtension = substringBeforeLast('.', missingDelimiterValue = this)
            val extension = substringAfterLast('.', missingDelimiterValue = emptyString)
            val lastModifiedTime by lazy {
                val sdf = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                sdf.format(Date(onLastModified()))
            }
            val placeholderRegex = Regex("""\{([^{}]+)\}""")
            val zeroPaddedRegex = Regex("""^(z+)(\d+)$""")
            var newFileName = newName.replace(placeholderRegex) { matchResult ->
                val token = matchResult.groupValues[1]
                val zMatch = zeroPaddedRegex.matchEntire(token)
                when {
                    token == "p" -> nameWithoutExtension
                    token == "s" -> extension
                    token == "e" -> if (extension.isEmpty()) emptyString else ".${extension}"
                    token == "t" -> lastModifiedTime
                    zMatch != null -> {
                        val zPart = zMatch.groupValues[1]
                        val numberPart = zMatch.groupValues[2]
                        val paddingWidth = zPart.length
                        val startNumber = numberPart.toInt()
                        (startNumber + index).toString().padStart(paddingWidth, '0')
                    }

                    token.toIntOrNull() != null -> {
                        val startNumber = token.toInt()
                        (startNumber + index).toString()
                    }

                    else -> matchResult.value
                }
            }

            if (textToFind.isNotEmpty()) {
                newFileName = when (useRegex) {
                    true -> newFileName.replace(textToFind.toRegex(), replaceText)
                    false -> newFileName.replace(textToFind, replaceText)
                }
            }

            return newFileName
        }
    }

    internal data class RenameContentItem(
        val source: ContentHolder,
        val newPath: String,
        var status: TaskContentStatus
    )
}