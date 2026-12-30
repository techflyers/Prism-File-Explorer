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
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.SafFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.zip.ArchiveManager
import com.reandroid.archive.ZipAlign
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class DeleteTask(
    val sourceContent: List<ContentHolder>
) : Task() {
    private var parameters: DeleteTaskParameters? = null
    private var pendingContent = arrayListOf<DeleteContentItem>()

    override val metadata = System.currentTimeMillis().toFormattedDate().let { time ->
        val maxPreview = 10
        val previewItems = sourceContent.take(maxPreview)
        val remainingCount = sourceContent.size - previewItems.size
        val display = if (remainingCount > 0) {
            "${previewItems.joinToString(", ") { it.displayName }} ... and $remainingCount more"
        } else {
            previewItems.joinToString(", ") { it.displayName }
        }
        val full = buildString {
            previewItems.forEach { source ->
                appendLine(source.displayName)
            }
            if (remainingCount > 0) {
                appendLine("... and $remainingCount more files")
            }
            appendLine()
            append(time)
        }
        TaskMetadata(
            id = id,
            creationTime = time,
            title = globalClass.resources.getString(R.string.delete),
            subtitle = globalClass.resources.getString(R.string.task_subtitle, sourceContent.size),
            displayDetails = display,
            fullDetails = full,
            isCancellable = true,
            canMoveToBackground = true
        )
    }

    override val progressMonitor = TaskProgressMonitor(
        status = TaskStatus.PENDING,
        taskTitle = metadata.title,
    )

    override fun getCurrentStatus() = progressMonitor.status

    override suspend fun validate() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (sourceContent.size > 50) {
            sourceContent.take(20).all { it.isValid() }
        } else {
            sourceContent.all { it.isValid() }
        }
    }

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
        parameters = params as DeleteTaskParameters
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

        progressMonitor.apply {
            processName = globalClass.resources.getString(R.string.preparing)
            progress = 0f
        }

        if (pendingContent.isEmpty()) {
            sourceContent.forEach { content ->
                pendingContent.add(
                    DeleteContentItem(source = content, status = TaskContentStatus.PENDING)
                )
                if (content is LocalFileHolder) {
                    content.file.parent?.let { DeleteTimestampJournal.record(it) }
                }
            }
        }

        progressMonitor.apply {
            totalContent = pendingContent.size
            processName = "${globalClass.getString(R.string.deleting)} (0%)"
            progress = 0f
        }

        // Check source type only once using the first item
        val sampleContent = sourceContent.first()
        when (sampleContent) {
            is LocalFileHolder -> handleLocalFileDeletion()
            is ShizukuFileHolder -> handleShizukuFileDeletion()
            is SafFileHolder -> handleSafFileDeletion()
            is ZipFileHolder -> handleZipFileDeletion()
            is RemoteFileHolder -> handleRemoteFileDeletion()
            is UsbFileHolder -> handleUsbFileDeletion()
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
                    // Don't fail the entire task for alignment issues
                    logger.logError(e)
                }
            }
        }

        if (progressMonitor.status == TaskStatus.RUNNING) {
            progressMonitor.apply {
                status = TaskStatus.SUCCESS
                progress = 1.0f
                processName = globalClass.getString(R.string.completed)
                summary = globalClass.getString(
                    R.string.task_completed
                )
            }
        }
    }

    private suspend fun handleLocalFileDeletion() {
        var lastUpdateMs = 0L
        var failedCount = 0
        val total = pendingContent.size

        pendingContent.forEachIndexed { index, itemToDelete ->
            if (aborted) {
                markAsAborted()
                return
            }

            if (itemToDelete.status == TaskContentStatus.PENDING) {
                val now = System.currentTimeMillis()
                val isFirst = index == 0
                val isLast = index == total - 1
                if (isFirst || isLast || now - lastUpdateMs >= 150L) {
                    lastUpdateMs = now
                    val progressPercent = (index.toFloat() / total).coerceIn(0f, 0.99f)
                    val pct = (progressPercent * 100).toInt()
                    progressMonitor.apply {
                        contentName = itemToDelete.source.displayName
                        remainingContent = total - (index + 1)
                        progress = progressPercent
                        processName = "${globalClass.getString(R.string.deleting)} ($pct%)"
                    }
                }

                try {
                    val localFile = itemToDelete.source as LocalFileHolder
                    var deleted = false
                    if (!com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(localFile.file)) {
                        deleted = localFile.file.deleteRecursively()
                    }
                    if (!deleted && com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(localFile.file)) {
                        deleted = com.techflyers.compose.file.explorer.saf.SafStorageManager.delete(
                            file = localFile.file,
                            promptIfNeeded = true
                        )
                    }
                    if (!deleted && ShizukuManager.isPrivileged) {
                        deleted = ShizukuManager.delete(localFile.uniquePath)
                    }
                    if (deleted) {
                        globalClass.zipManager.evictArchive(localFile.uniquePath)
                        itemToDelete.status = TaskContentStatus.SUCCESS
                    } else {
                        itemToDelete.status = TaskContentStatus.FAILED
                        failedCount++
                    }
                } catch (e: Exception) {
                    logger.logError(e)
                    itemToDelete.status = TaskContentStatus.FAILED
                    failedCount++
                }
            }
        }

        if (failedCount > 0 && failedCount == total) {
            val firstFailed = (pendingContent.firstOrNull { it.status == TaskContentStatus.FAILED }?.source as? LocalFileHolder)?.file
            val reason = com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                targetFile = firstFailed,
                isFolder = firstFailed?.isDirectory == true
            )
            markAsFailed(
                com.techflyers.compose.file.explorer.common.FileOperationError.formatMessage(
                    "Failed to delete files",
                    reason
                )
            )
        }
    }

    private suspend fun handleSafFileDeletion() {
        var failedCount = 0
        val total = pendingContent.size
        pendingContent.forEachIndexed { index, itemToDelete ->
            if (aborted) {
                markAsAborted()
                return
            }
            if (itemToDelete.status == TaskContentStatus.PENDING) {
                val progressPercent = (index.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 0.99f)
                val pct = (progressPercent * 100).toInt()
                progressMonitor.apply {
                    contentName = itemToDelete.source.displayName
                    remainingContent = total - (index + 1)
                    progress = progressPercent
                    processName = "${globalClass.getString(R.string.deleting)} ($pct%)"
                }
                try {
                    val safFile = itemToDelete.source as SafFileHolder
                    if (safFile.delete()) {
                        itemToDelete.status = TaskContentStatus.SUCCESS
                    } else {
                        itemToDelete.status = TaskContentStatus.FAILED
                        failedCount++
                    }
                } catch (e: Exception) {
                    logger.logError(e)
                    itemToDelete.status = TaskContentStatus.FAILED
                    failedCount++
                }
            }
        }
        if (failedCount > 0 && failedCount == total) {
            markAsFailed(globalClass.resources.getString(R.string.task_summary_failed, "Failed to delete SAF files"))
        }
    }

    private suspend fun handleShizukuFileDeletion() {
        var lastUpdateMs = 0L
        var failedCount = 0
        val total = pendingContent.size

        pendingContent.forEachIndexed { index, itemToDelete ->
            if (aborted) {
                markAsAborted()
                return
            }

            if (itemToDelete.status == TaskContentStatus.PENDING) {
                val now = System.currentTimeMillis()
                val isFirst = index == 0
                val isLast = index == total - 1
                if (isFirst || isLast || now - lastUpdateMs >= 150L) {
                    lastUpdateMs = now
                    val progressPercent = (index.toFloat() / total).coerceIn(0f, 0.99f)
                    val pct = (progressPercent * 100).toInt()
                    progressMonitor.apply {
                        contentName = itemToDelete.source.displayName
                        remainingContent = total - (index + 1)
                        progress = progressPercent
                        processName = "${globalClass.getString(R.string.deleting)} ($pct%)"
                    }
                }

                try {
                    val shizukuFile = itemToDelete.source as ShizukuFileHolder
                    if (ShizukuManager.delete(shizukuFile.uniquePath)) {
                        globalClass.zipManager.evictArchive(shizukuFile.uniquePath)
                        itemToDelete.status = TaskContentStatus.SUCCESS
                    } else {
                        itemToDelete.status = TaskContentStatus.FAILED
                        failedCount++
                    }
                } catch (e: Exception) {
                    logger.logError(e)
                    itemToDelete.status = TaskContentStatus.FAILED
                    failedCount++
                }
            }
        }

        if (failedCount > 0 && failedCount == total) {
            markAsFailed(globalClass.resources.getString(R.string.task_summary_failed, "Failed to delete files"))
        }
    }

    private suspend fun handleZipFileDeletion() {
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

                val pathsToDelete = pendingContent
                    .filter { it.status == TaskContentStatus.PENDING }
                    .map { (it.source as ZipFileHolder).uniquePath }
                    .toList()

                if (pathsToDelete.isNotEmpty()) {
                    ArchiveManager.deleteMembers(
                        archivePath = zipFileHolder.zipTree.archivePathForNative,
                        internalPaths = pathsToDelete,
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
                processName = globalClass.getString(R.string.updating)
                progress = 0.15f
            }

            // Create temp file for safe operations
            val useSafForZip = com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(sourceZipFile)
            tempFile = if (useSafForZip) {
                File(globalClass.cleanOnExitDir.file, "${sourceZipFile.nameWithoutExtension}_temp_${System.currentTimeMillis()}.zip")
            } else {
                File(sourceZipFile.parent, "${sourceZipFile.nameWithoutExtension}_temp.zip")
            }

            // Create a set of paths to delete
            val pathsToDelete = mutableSetOf<String>()
            val foldersToDelete = mutableSetOf<String>()

            pendingContent.filter { it.status == TaskContentStatus.PENDING }.forEach { item ->
                val zipHolder = item.source as ZipFileHolder
                val pathToDelete = zipHolder.uniquePath
                pathsToDelete.add(pathToDelete)

                if (zipHolder.isFolder) {
                    foldersToDelete.add(pathToDelete)
                }
            }

            progressMonitor.apply {
                progress = 0.2f
            }

            // Process the zip file
            ZipFile(sourceZipFile).use { sourceZip ->
                ZipOutputStream(FileOutputStream(tempFile)).use { zipOut ->
                    val entries = sourceZip.entries().toList()
                    var processedCount = 0

                    entries.forEach { entry ->
                        if (aborted) {
                            markAsAborted()
                            return
                        }

                        val entryPath = entry.name.removeSuffix("/")
                        var shouldDelete = false

                        // Check if this entry should be deleted
                        if (pathsToDelete.contains(entryPath)) {
                            shouldDelete = true
                        } else {
                            // Check if this entry is inside a folder being deleted
                            for (folderPath in foldersToDelete) {
                                if (entryPath.startsWith("$folderPath/")) {
                                    shouldDelete = true
                                    break
                                }
                            }
                        }

                        if (!shouldDelete) {
                            // Copy the entry to the new zip
                            val newEntry = ZipEntry(entry.name).apply {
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

                            if (!entry.isDirectory) {
                                sourceZip.getInputStream(entry).use { inputStream ->
                                    inputStream.copyTo(zipOut)
                                }
                            }

                            zipOut.closeEntry()
                        } else {
                            // Mark corresponding pending items as successful
                            pendingContent.find {
                                (it.source as ZipFileHolder).uniquePath == entryPath
                            }?.status = TaskContentStatus.SUCCESS
                        }

                        processedCount++
                        val progressPercent =
                            0.2f + (0.7f * (processedCount.toFloat() / entries.size))

                        progressMonitor.apply {
                            contentName = entry.name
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

            // Replace the original file with the modified one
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

            // Mark any remaining pending items as successful (for virtual folders)
            pendingContent.filter { it.status == TaskContentStatus.PENDING }.forEach { item ->
                val zipHolder = item.source as ZipFileHolder
                if (zipHolder.isFolder) {
                    item.status = TaskContentStatus.SUCCESS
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

    private suspend fun handleRemoteFileDeletion() {
        pendingContent.forEachIndexed { index, itemToDelete ->
            if (aborted) {
                markAsAborted()
                return
            }

            if (itemToDelete.status == TaskContentStatus.PENDING) {
                val progressPercent = (index.toFloat() / pendingContent.size).coerceIn(0f, 0.99f)
                val pct = (progressPercent * 100).toInt()

                progressMonitor.apply {
                    contentName = itemToDelete.source.displayName
                    remainingContent = pendingContent.size - (index + 1)
                    progress = progressPercent
                    processName = "${globalClass.getString(R.string.deleting)} ($pct%)"
                }

                try {
                    val remote = itemToDelete.source as RemoteFileHolder
                    remote.client.deleteRecursive(remote.remotePath, remote.isFolder)
                    itemToDelete.status = TaskContentStatus.SUCCESS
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

    private fun handleUsbFileDeletion() {
        pendingContent.forEachIndexed { index, itemToDelete ->
            if (aborted) {
                markAsAborted()
                return
            }

            if (itemToDelete.status == TaskContentStatus.PENDING) {
                val progressPercent = (index.toFloat() / pendingContent.size).coerceIn(0f, 0.99f)
                val pct = (progressPercent * 100).toInt()

                progressMonitor.apply {
                    contentName = itemToDelete.source.displayName
                    remainingContent = pendingContent.size - (index + 1)
                    progress = progressPercent
                    processName = "${globalClass.getString(R.string.deleting)} ($pct%)"
                }

                try {
                    val usb = itemToDelete.source as UsbFileHolder
                    if (!usb.volume.deleteRecursive(usb.usbPath)) {
                        throw Exception(
                            if (usb.volume.isReadOnly) "USB volume is mounted read-only"
                            else "Failed to delete '${usb.displayName}' from USB drive"
                        )
                    }
                    usb.volume.sync()
                    itemToDelete.status = TaskContentStatus.SUCCESS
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
        parameters = params as DeleteTaskParameters
    }

    internal data class DeleteContentItem(
        val source: ContentHolder,
        var status: TaskContentStatus
    )
}