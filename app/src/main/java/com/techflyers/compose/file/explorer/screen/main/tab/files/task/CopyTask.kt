package com.techflyers.compose.file.explorer.screen.main.tab.files.task

import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.isNot
import com.techflyers.compose.file.explorer.common.listFilesAndEmptyDirs
import com.techflyers.compose.file.explorer.common.orIf
import com.techflyers.compose.file.explorer.common.toFormattedDate
import com.techflyers.compose.file.explorer.common.toRelativeString
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.RemoteFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.UsbFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ZipFileHolder
import com.techflyers.compose.file.explorer.usb.UsbPartitionVolume
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.SafFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileEntry
import com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.zip.ArchiveManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.apkFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.RemotePaths
import com.reandroid.archive.ZipAlign
import kotlinx.coroutines.runBlocking
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.progress.ProgressMonitor
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

class CopyTask(
    val sourceFiles: List<ContentHolder>,
    val deleteSourceFiles: Boolean
) : Task() {
    private var parameters: CopyTaskParameters? = null
    private val pendingFiles: ArrayList<TaskContentItem> = arrayListOf()
    private var canPerformAtomicFileMove = true
    private var skippedSourceDeletion = false
    val customTargetNames: MutableMap<String, String> = mutableMapOf()
    private val duplicatedFolderMappings: MutableMap<String, String> = mutableMapOf()

    fun setCustomTargetName(sourceUniquePath: String, targetName: String) {
        if (targetName.isNotBlank()) {
            customTargetNames[sourceUniquePath] = targetName.trim()
        } else {
            customTargetNames.remove(sourceUniquePath)
        }
    }

    override val metadata = createTaskMetadata()
    override val progressMonitor = TaskProgressMonitor(
        status = TaskStatus.PENDING,
        taskTitle = metadata.title,
    )

    override fun getCurrentStatus() = progressMonitor.status
    override suspend fun validate() = sourceFiles.all { it.isValid() && it.canRead }

    override suspend fun run() {
        if (parameters == null) {
            markAsFailed(globalClass.getString(R.string.unable_to_continue_task))
            return
        }
        run(parameters!!)
    }

    override suspend fun run(params: TaskParameters) {
        parameters = params as? CopyTaskParameters

        if (!initializeTask()) return

        try {
            executeTaskBasedOnSourceType()
            if (deleteSourceFiles && !skippedSourceDeletion) {
                performSourceDeletion()
            }
            alignApkIfNecessary()
            finalizeTask()
        } catch (e: Exception) {
            handleTaskError(e)
        }
    }

    override suspend fun continueTask() {
        parameters?.let { run(it) } ?: run {
            markAsFailed(globalClass.resources.getString(R.string.task_summary_missing_destination))
        }
    }

    override fun setParameters(params: TaskParameters) {
        parameters = params as? CopyTaskParameters
    }

    // Private helper methods

    private fun alignApkIfNecessary() {
        val destinationHolder = parameters!!.destHolder

        if (destinationHolder !is ZipFileHolder) return

        if (progressMonitor.status == TaskStatus.RUNNING) {
            if (destinationHolder.zipTree.source.extension == apkFileType) {
                progressMonitor.apply {
                    processName = globalClass.resources.getString(R.string.aligning_apk)
                    progress = -1f
                    contentName = emptyString
                }
                ZipAlign.alignApk(destinationHolder.zipTree.source.file)
            }
        }
    }

    private fun createTaskMetadata(): TaskMetadata {
        val time = System.currentTimeMillis().toFormattedDate()
        val maxPreview = 10
        val previewItems = sourceFiles.take(maxPreview)
        val remainingCount = sourceFiles.size - previewItems.size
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
        return TaskMetadata(
            id = id,
            creationTime = time,
            title = globalClass.resources.getString(
                if (deleteSourceFiles) R.string.move else R.string.copy
            ),
            subtitle = globalClass.resources.getString(R.string.task_subtitle, sourceFiles.size),
            displayDetails = display,
            fullDetails = full,
            isCancellable = true,
            canMoveToBackground = true
        )
    }

    private fun initializeTask(): Boolean {
        progressMonitor.status = TaskStatus.RUNNING
        aborted = false
        protect = false

        if (sourceFiles.isEmpty()) {
            markAsFailed(globalClass.resources.getString(R.string.task_summary_no_src))
            return false
        }

        parameters?.let { params ->
            if (!validateDestination(params.destHolder)) {
                return false
            }
        } ?: run {
            markAsFailed(globalClass.resources.getString(R.string.task_summary_missing_destination))
            return false
        }

        return true
    }

    private fun validateDestination(destHolder: ContentHolder): Boolean {
        if (destHolder is com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder) {
            return false
        }
        return destHolder.isFolder && destHolder.canAddNewContent && destHolder.canWrite
    }

    private fun executeTaskBasedOnSourceType() {
        val sample = sourceFiles.first()
        val destHolder = parameters!!.destHolder
        val sourcePath = runBlocking { sample.getParent()?.uniquePath ?: emptyString }

        when {
            sample is ShizukuFileHolder && destHolder is ShizukuFileHolder ->
                copyShizukuFiles(sourcePath, destHolder)

            sample is ShizukuFileHolder && destHolder is LocalFileHolder ->
                copyShizukuToLocalFiles(sourcePath, destHolder)

            sample is ShizukuFileHolder && destHolder is ZipFileHolder ->
                copyShizukuFilesToZip(sourcePath, destHolder)

            sample is LocalFileHolder && destHolder is ShizukuFileHolder ->
                copyLocalToShizukuFiles(sourcePath, destHolder)

            sample is LocalFileHolder && destHolder is LocalFileHolder ->
                copyLocalFiles(sourcePath, destHolder)

            sample is LocalFileHolder && destHolder is ZipFileHolder ->
                copyLocalFilesToZip(sourcePath, destHolder)

            sample is ZipFileHolder && destHolder is LocalFileHolder ->
                copyZipFilesToLocal(sourcePath, destHolder)

            sample is ZipFileHolder && destHolder is ZipFileHolder ->
                copyZipFilesToZip(sourcePath, destHolder)

            sample is LocalFileHolder && destHolder is RemoteFileHolder ->
                copyLocalFilesToRemote(sourcePath, destHolder)

            sample is RemoteFileHolder && destHolder is LocalFileHolder ->
                copyRemoteFilesToLocal(sourcePath, destHolder)

            sample is RemoteFileHolder && destHolder is RemoteFileHolder ->
                copyRemoteFilesToRemote(sourcePath, destHolder)

            sample is ZipFileHolder && destHolder is RemoteFileHolder ->
                copyZipFilesToRemote(sourcePath, destHolder)

            sample is RemoteFileHolder && destHolder is ZipFileHolder ->
                copyRemoteFilesToZip(sourcePath, destHolder)

            sample is LocalFileHolder && destHolder is UsbFileHolder ->
                copyToUsbFiles(sourcePath, destHolder)

            sample is UsbFileHolder && destHolder is LocalFileHolder ->
                copyUsbFilesToLocal(sourcePath, destHolder)

            sample is UsbFileHolder && destHolder is UsbFileHolder ->
                copyUsbFilesToUsb(sourcePath, destHolder)

            sample is ZipFileHolder && destHolder is UsbFileHolder ->
                copyZipFilesToUsb(sourcePath, destHolder)

            sample is UsbFileHolder && destHolder is ZipFileHolder ->
                copyUsbFilesToZip(sourcePath, destHolder)

            sample is RemoteFileHolder && destHolder is UsbFileHolder ->
                copyToUsbFiles(sourcePath, destHolder)

            sample is UsbFileHolder && destHolder is RemoteFileHolder ->
                copyUsbFilesToRemote(sourcePath, destHolder)

            sample is ShizukuFileHolder && destHolder is UsbFileHolder ->
                copyToUsbFiles(sourcePath, destHolder)

            sample is UsbFileHolder && destHolder is ShizukuFileHolder ->
                copyUsbFilesToShizuku(sourcePath, destHolder)

            sample is SafFileHolder && destHolder is LocalFileHolder ->
                copySafToLocalFiles(sourcePath, destHolder)

            sample is LocalFileHolder && destHolder is SafFileHolder ->
                copyLocalToSafFiles(sourcePath, destHolder)

            sample is SafFileHolder && destHolder is SafFileHolder ->
                copySafToSafFiles(sourcePath, destHolder)

            sample is SafFileHolder && destHolder is UsbFileHolder ->
                copySafToUsbFiles(sourcePath, destHolder)

            sample is SafFileHolder && destHolder is RemoteFileHolder ->
                copySafToRemoteFiles(sourcePath, destHolder)

            sample is SafFileHolder && destHolder is ZipFileHolder ->
                copySafToZipFiles(sourcePath, destHolder)

            sample is SafFileHolder && destHolder is ShizukuFileHolder ->
                copySafToShizukuFiles(sourcePath, destHolder)

            sample is UsbFileHolder && destHolder is SafFileHolder ->
                copyOtherToSafFiles(sourcePath, destHolder)

            sample is RemoteFileHolder && destHolder is SafFileHolder ->
                copyOtherToSafFiles(sourcePath, destHolder)

            sample is ZipFileHolder && destHolder is SafFileHolder ->
                copyOtherToSafFiles(sourcePath, destHolder)

            sample is ShizukuFileHolder && destHolder is SafFileHolder ->
                copyOtherToSafFiles(sourcePath, destHolder)

            else ->
                throw IllegalStateException(globalClass.getString(R.string.unsupported_source_destination_combination))
        }
    }

    private fun markAsFailed(info: String) {
        progressMonitor.apply {
            status = TaskStatus.FAILED
            summary = info
        }
    }

    @Volatile
    private var lastOperationException: Throwable? = null

    private fun handleTaskError(e: Exception) {
        logger.logError(e)
        val destFile = (parameters?.destHolder as? LocalFileHolder)?.file
            ?: (parameters?.destHolder as? ZipFileHolder)?.zipTree?.source?.file
        val diagnostic = com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
            targetFile = destFile,
            throwable = e
        )
        markAsFailed(
            globalClass.resources.getString(
                R.string.task_summary_failed,
                diagnostic
            )
        )
    }

    private fun finalizeTask() {
        if (progressMonitor.status == TaskStatus.RUNNING) {
            val failedItems = pendingFiles.filter { it.status == TaskContentStatus.FAILED }
            if (failedItems.isNotEmpty()) {
                val destFile = (parameters?.destHolder as? LocalFileHolder)?.file
                    ?: (parameters?.destHolder as? ZipFileHolder)?.zipTree?.source?.file
                val reason = com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                    targetFile = destFile,
                    throwable = lastOperationException
                )
                markAsFailed(reason)
                return
            }

            (parameters?.destHolder as? ZipFileHolder)?.let { destZip ->
                destZip.zipTree.invalidate()
                destZip.zipTree.prepare()
            }
            if (deleteSourceFiles) {
                (sourceFiles.firstOrNull() as? ZipFileHolder)?.let { srcZip ->
                    srcZip.zipTree.invalidate()
                    srcZip.zipTree.prepare()
                }
            }
            progressMonitor.apply {
                status = TaskStatus.SUCCESS
                progress = 1.0f
                processName = globalClass.getString(R.string.completed)
                summary = buildString {
                    pendingFiles.forEach { content ->
                        append(content.content.displayName)
                        append(" -> ")
                        append(content.status.name)
                        append("\n")
                    }
                }
            }
        }
    }

    private fun preparePendingFiles(sourcePath: String) {
        val destHolder = parameters!!.destHolder
        val renameInSameFolder = false
        var hasInvalidNesting = false
        val isSameZipFiles = (sourceFiles.first() is ZipFileHolder && destHolder is ZipFileHolder)
                && (sourceFiles.first() as ZipFileHolder).zipTree.source.uniquePath == destHolder.zipTree.source.uniquePath

        if (pendingFiles.isEmpty()) {
            sourceFiles.forEach { source ->
                // Prevent moving into source subdirectories
                if (deleteSourceFiles
                    && source.isFolder
                    && (((source is ZipFileHolder && destHolder is ZipFileHolder) && (isSameZipFiles))
                            || (source is LocalFileHolder && destHolder is LocalFileHolder)
                            || (source is UsbFileHolder && destHolder is UsbFileHolder
                            && source.volume.volumeId == destHolder.volume.volumeId)
                            || (source is RemoteFileHolder && destHolder is RemoteFileHolder
                            && source.connection.id == destHolder.connection.id)
                            || (source is SafFileHolder && destHolder is SafFileHolder
                            && source.treeUri == destHolder.treeUri))
                ) {
                    val destPath = when {
                        source is RemoteFileHolder && destHolder is RemoteFileHolder -> destHolder.remotePath
                        source is UsbFileHolder && destHolder is UsbFileHolder -> destHolder.usbPath
                        else -> destHolder.uniquePath
                    }
                    val sourcePathForNesting = when (source) {
                        is RemoteFileHolder -> source.remotePath
                        is UsbFileHolder -> source.usbPath
                        else -> source.uniquePath
                    }
                    val isNested = destPath == sourcePathForNesting ||
                        destPath.startsWith(sourcePathForNesting.trimEnd('/') + "/")
                    if (!hasInvalidNesting && isNested) {
                        hasInvalidNesting = true
                    } else {
                        pendingFiles.addAll(listFilesWithRelativePath(sourcePath, source, renameInSameFolder))
                    }
                } else {
                    pendingFiles.addAll(listFilesWithRelativePath(sourcePath, source, renameInSameFolder))
                }
            }

            if (hasInvalidNesting) {
                markAsFailed(globalClass.getString(R.string.some_files_are_moved_into_their_subdirectories_those_will_be_excluded))
            }
        }
    }

    private fun updateProgress(index: Int, itemName: String) {
        progressMonitor.apply {
            contentName = itemName
            remainingContent = pendingFiles.size - (index + 1)
            progress = (index.toFloat() / pendingFiles.size).coerceIn(0f, 1f)
            val pct = (progress * 100).toInt()
            processName = if (deleteSourceFiles)
                "${globalClass.resources.getString(R.string.moving)} ($pct%)"
            else
                "${globalClass.resources.getString(R.string.copying)} ($pct%)"
        }
    }

    private fun handleConflict(item: TaskContentItem): Boolean {
        val resolution = if (globalClass.preferencesManager.autoRenameOnConflict) {
            TaskContentStatus.AUTO_RENAME
        } else {
            commonConflictResolution
        }
        return when (resolution) {
            TaskContentStatus.AUTO_RENAME -> {
                item.status = TaskContentStatus.AUTO_RENAME
                true
            }

            TaskContentStatus.DUPLICATE_FOLDER -> {
                if (item.rootFolderName != null || item.content.isFolder) {
                    applyDuplicateFolderResolution(item)
                } else {
                    item.status = TaskContentStatus.AUTO_RENAME
                }
                true
            }

            TaskContentStatus.SKIP -> {
                item.status = TaskContentStatus.SKIP
                true
            }

            TaskContentStatus.ASK -> {
                item.status = TaskContentStatus.CONFLICT
                progressMonitor.status = TaskStatus.CONFLICT
                globalClass.taskManager.taskInterceptor.interceptTask(item, this)
                false // Pause execution
            }

            TaskContentStatus.REPLACE -> {
                item.status = TaskContentStatus.REPLACE
                true
            }

            else -> {
                item.status = TaskContentStatus.AUTO_RENAME
                true
            }
        }
    }

    private fun computeUniqueFolderCopyName(folderName: String): String {
        val destHolder = parameters?.destHolder
        var candidate = "$folderName (copy)"
        var counter = 2
        when (destHolder) {
            is LocalFileHolder -> {
                while (File(destHolder.file, candidate).exists()) {
                    candidate = "$folderName (copy $counter)"
                    counter++
                }
            }
            is ShizukuFileHolder -> {
                fun buildPath(name: String) = if (destHolder.uniquePath == "/") "/$name" else "${destHolder.uniquePath}/$name"
                while (ShizukuManager.exists(buildPath(candidate))) {
                    candidate = "$folderName (copy $counter)"
                    counter++
                }
            }
            is RemoteFileHolder -> {
                while (destHolder.client.exists(RemotePaths.join(destHolder.remotePath, candidate))) {
                    candidate = "$folderName (copy $counter)"
                    counter++
                }
            }
            is UsbFileHolder -> {
                while (destHolder.volume.exists(joinUsbPath(destHolder.usbPath, candidate))) {
                    candidate = "$folderName (copy $counter)"
                    counter++
                }
            }
            is SafFileHolder -> {
                val existing = kotlinx.coroutines.runBlocking {
                    destHolder.listContent().map { it.displayName }.toSet()
                }
                while (candidate in existing) {
                    candidate = "$folderName (copy $counter)"
                    counter++
                }
            }
        }
        return candidate
    }

    private fun applyDuplicateFolderResolution(item: TaskContentItem) {
        val rootFolder = item.rootFolderName ?: if (item.content.isFolder) item.content.displayName else item.relativePath.substringBefore("/", "")
        if (rootFolder.isEmpty()) {
            item.status = TaskContentStatus.AUTO_RENAME
            return
        }
        val newFolderName = duplicatedFolderMappings.getOrPut(rootFolder) {
            computeUniqueFolderCopyName(rootFolder)
        }
        pendingFiles.forEach { pending ->
            if (pending.rootFolderName == rootFolder || pending.relativePath == rootFolder || pending.relativePath.startsWith("$rootFolder/") || pending.relativePath.startsWith("$rootFolder\\")) {
                pending.relativePath = when {
                    pending.relativePath == rootFolder -> newFolderName
                    pending.relativePath.startsWith("$rootFolder/") -> newFolderName + pending.relativePath.substring(rootFolder.length)
                    pending.relativePath.startsWith("$rootFolder\\") -> newFolderName + pending.relativePath.substring(rootFolder.length)
                    else -> pending.relativePath
                }
                if (pending.status == TaskContentStatus.CONFLICT || pending.status == TaskContentStatus.DUPLICATE_FOLDER) {
                    pending.status = TaskContentStatus.PENDING
                }
            }
        }
    }

    private fun getUniqueLocalFile(file: File): File {
        if (!file.exists()) return file
        val parent = file.parentFile ?: return file
        val nameWithoutExt = file.nameWithoutExtension
        val ext = if (file.extension.isNotEmpty()) ".${file.extension}" else ""
        var candidate = File(parent, "$nameWithoutExt (copy)$ext")
        var counter = 2
        while (candidate.exists()) {
            candidate = File(parent, "$nameWithoutExt (copy $counter)$ext")
            counter++
        }
        return candidate
    }

    private fun getUniqueRemotePath(client: com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.RemoteClient, remotePath: String): String {
        if (!client.exists(remotePath)) return remotePath
        val parent = RemotePaths.parent(remotePath) ?: "/"
        val name = RemotePaths.name(remotePath)
        val nameWithoutExt = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) ".${name.substringAfterLast('.')}" else ""
        var counter = 1
        var candidate = RemotePaths.join(parent, "$nameWithoutExt ($counter)$ext")
        while (client.exists(candidate)) {
            counter++
            candidate = RemotePaths.join(parent, "$nameWithoutExt ($counter)$ext")
        }
        return candidate
    }

    private fun performSourceDeletion() {
        if (!deleteSourceFiles) return
        if (progressMonitor.status != TaskStatus.RUNNING) return

        progressMonitor.processName =
            globalClass.resources.getString(R.string.deleting_source_files)

        when (val sample = sourceFiles.first()) {
            is ShizukuFileHolder -> deleteShizukuSources()
            is LocalFileHolder -> deleteLocalSources()
            is ZipFileHolder -> deleteZipSources(sample)
            is RemoteFileHolder -> deleteRemoteSources()
            is UsbFileHolder -> deleteUsbSources()
            is SafFileHolder -> deleteSafSources()
        }
    }

    private fun deleteSafSources() {
        sourceFiles.forEach { content ->
            val saf = content as SafFileHolder
            if (hasUnfinishedItems(saf)) return@forEach
            try {
                saf.delete()
            } catch (e: Exception) {
                logger.logError(e)
            }
        }
    }

    private fun ensureSafSubFolder(root: SafFileHolder, relativeDir: String): SafFileHolder? {
        val parts = relativeDir.split('/').filter { it.isNotBlank() && it != "." }
        var current: SafFileHolder = root
        for (part in parts) {
            val found = kotlinx.coroutines.runBlocking { current.findFile(part) as? SafFileHolder }
            current = if (found != null && found.isFolder) {
                found
            } else {
                var created: SafFileHolder? = null
                kotlinx.coroutines.runBlocking {
                    current.createSubFolder(part) { created = it as? SafFileHolder }
                }
                created ?: return null
            }
        }
        return current
    }

    private fun collectSafItems(
        start: SafFileHolder,
        renamedName: String
    ): List<TaskContentItem> {
        val collected = ArrayList<TaskContentItem>()
        fun walk(holder: SafFileHolder, relative: String) {
            collected.add(
                TaskContentItem(
                    content = holder,
                    relativePath = relative,
                    status = TaskContentStatus.PENDING,
                    rootFolderName = renamedName
                )
            )
            if (holder.isFolder) {
                val children = kotlinx.coroutines.runBlocking {
                    runCatching { holder.listContent().filterIsInstance<SafFileHolder>() }.getOrDefault(emptyList())
                }
                for (child in children) {
                    walk(child, "$relative/${child.displayName}")
                }
            }
        }
        walk(start, renamedName)
        return collected
    }

    private fun getUniqueSafName(parent: SafFileHolder, fileName: String): String {
        val existing = kotlinx.coroutines.runBlocking {
            parent.listContent().map { it.displayName }.toSet()
        }
        if (fileName !in existing) return fileName
        val dot = fileName.lastIndexOf('.')
        val base = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var candidate = "$base (copy)$ext"
        var counter = 2
        while (candidate in existing) {
            candidate = "$base (copy $counter)$ext"
            counter++
        }
        return candidate
    }

    private fun writeLocalFileToSaf(localFile: File, item: TaskContentItem, destinationHolder: SafFileHolder): Boolean {
        var parentRel = item.relativePath.substringBeforeLast('/', "")
        var leafName = item.relativePath.substringAfterLast('/')
        var parentSaf = ensureSafSubFolder(destinationHolder, parentRel) ?: return false
        var existing = kotlinx.coroutines.runBlocking { parentSaf.findFile(leafName) as? SafFileHolder }
        if (existing != null && existing.isFolder) return false
        if (item.status == TaskContentStatus.CONFLICT) {
            if (!handleConflict(item)) return false
            parentRel = item.relativePath.substringBeforeLast('/', "")
            leafName = item.relativePath.substringAfterLast('/')
            parentSaf = ensureSafSubFolder(destinationHolder, parentRel) ?: return false
            existing = kotlinx.coroutines.runBlocking { parentSaf.findFile(leafName) as? SafFileHolder }
            if (existing != null && existing.isFolder) return false
        }
        if (item.status == TaskContentStatus.PENDING && existing != null) {
            if (!handleConflict(item)) return false
            parentRel = item.relativePath.substringBeforeLast('/', "")
            leafName = item.relativePath.substringAfterLast('/')
            parentSaf = ensureSafSubFolder(destinationHolder, parentRel) ?: return false
            existing = kotlinx.coroutines.runBlocking { parentSaf.findFile(leafName) as? SafFileHolder }
            if (existing != null && existing.isFolder) return false
        }
        val target = when (item.status) {
            TaskContentStatus.SKIP -> return true
            TaskContentStatus.REPLACE -> existing ?: createSafChildFile(parentSaf, leafName)
            TaskContentStatus.AUTO_RENAME -> createSafChildFile(parentSaf, getUniqueSafName(parentSaf, leafName))
            TaskContentStatus.PENDING -> existing ?: createSafChildFile(parentSaf, leafName)
            else -> return false
        }
        val out = target?.openOutputStream("wt") ?: return false
        out.use { outs ->
            localFile.inputStream().use { ins -> ins.copyTo(outs, bufferSize = 64 * 1024) }
        }
        return true
    }

    private fun createSafChildFile(parentSaf: SafFileHolder, name: String): SafFileHolder? {
        var created: SafFileHolder? = null
        kotlinx.coroutines.runBlocking { parentSaf.createSubFile(name) { created = it as? SafFileHolder } }
        return created
    }

    companion object {
        /**
         * Splits only the leaf filename (after the last `/`) when inserting ` (copy)` / ` (copy N)`,
         * so dots in parent directories (e.g. `/dir.v1/README`) are never treated as extensions.
         */
        internal fun buildCopyCandidatePath(path: String, attempt: Int): String {
            val slash = path.lastIndexOf('/')
            val parent = if (slash >= 0) path.substring(0, slash + 1) else ""
            val leaf = if (slash >= 0) path.substring(slash + 1) else path
            val dot = leaf.lastIndexOf('.')
            val base = if (dot > 0) leaf.substring(0, dot) else leaf
            val ext = if (dot > 0) leaf.substring(dot) else ""
            val suffix = if (attempt <= 1) " (copy)" else " (copy $attempt)"
            return "$parent$base$suffix$ext"
        }

        internal fun sanitizeTempFileName(displayName: String): String =
            displayName.substringAfterLast('/').substringAfterLast('\\').ifBlank { "file" }
    }

    private fun uniquePathWithCopySuffix(path: String, exists: (String) -> Boolean): String {
        if (!exists(path)) return path
        var attempt = 1
        var candidate = buildCopyCandidatePath(path, attempt)
        while (exists(candidate)) {
            attempt++
            candidate = buildCopyCandidatePath(path, attempt)
        }
        return candidate
    }

    private fun copySafToLocalFiles(sourcePath: String, destinationHolder: LocalFileHolder) {
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        val total = pendingFiles.size.coerceAtLeast(1)
        pendingFiles.forEachIndexed { index, item ->
            if (aborted) {
                progressMonitor.status = TaskStatus.PAUSED
                return
            }
            if (item.status != TaskContentStatus.PENDING &&
                item.status != TaskContentStatus.REPLACE &&
                item.status != TaskContentStatus.AUTO_RENAME &&
                item.status != TaskContentStatus.CONFLICT
            ) return@forEachIndexed
            val source = item.content as SafFileHolder
            var destFile = File(destinationHolder.file, item.relativePath)
            if (item.status == TaskContentStatus.CONFLICT) {
                if (!handleConflict(item)) return
                destFile = File(destinationHolder.file, item.relativePath)
            }
            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = !source.isFolder && destFile.exists() && destFile.isFile
                if (conflictExists) {
                    if (!handleConflict(item)) return
                    destFile = File(destinationHolder.file, item.relativePath)
                }
            }
            if (item.status == TaskContentStatus.SKIP) return@forEachIndexed
            if (item.status == TaskContentStatus.AUTO_RENAME) {
                destFile = getUniqueLocalFile(destFile)
            } else if (item.status != TaskContentStatus.PENDING && item.status != TaskContentStatus.REPLACE) {
                return@forEachIndexed
            }
            progressMonitor.apply {
                contentName = source.displayName
                remainingContent = pendingFiles.size - index
                progress = (index.toFloat() / total).coerceIn(0f, 0.99f)
                processName = "${globalClass.getString(R.string.copying)} (${((index.toFloat() / total) * 100).toInt()}%)"
            }
            try {
                if (source.isFolder) {
                    if (destFile.mkdirs() || destFile.isDirectory) {
                        item.status = TaskContentStatus.SUCCESS
                    } else {
                        item.status = TaskContentStatus.FAILED
                    }
                } else {
                    destFile.parentFile?.mkdirs()
                    val input = source.openInputStream()
                    if (input == null) {
                        item.status = TaskContentStatus.FAILED
                    } else {
                        input.use { ins ->
                            destFile.outputStream().use { outs ->
                                ins.copyTo(outs, bufferSize = 64 * 1024)
                            }
                        }
                        item.status = TaskContentStatus.SUCCESS
                    }
                }
            } catch (e: Exception) {
                logger.logError(e)
                lastOperationException = e
                item.status = TaskContentStatus.FAILED
            }
        }
        if (pendingFiles.any { it.status == TaskContentStatus.FAILED }) {
            markAsFailed(
                globalClass.resources.getString(
                    R.string.task_summary_failed,
                    globalClass.getString(R.string.saf_copy_some_failed)
                )
            )
        }
    }

    private fun copyLocalToSafFiles(sourcePath: String, destinationHolder: SafFileHolder) {
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        val total = pendingFiles.size.coerceAtLeast(1)
        pendingFiles.forEachIndexed { index, item ->
            if (aborted) {
                progressMonitor.status = TaskStatus.PAUSED
                return
            }
            if (item.status != TaskContentStatus.PENDING &&
                item.status != TaskContentStatus.REPLACE &&
                item.status != TaskContentStatus.AUTO_RENAME &&
                item.status != TaskContentStatus.CONFLICT
            ) return@forEachIndexed
            val source = item.content as LocalFileHolder
            progressMonitor.apply {
                contentName = source.displayName
                remainingContent = pendingFiles.size - index
                progress = (index.toFloat() / total).coerceIn(0f, 0.99f)
                processName = "${globalClass.getString(R.string.copying)} (${((index.toFloat() / total) * 100).toInt()}%)"
            }
            try {
                if (source.isFolder) {
                    val parentRel = item.relativePath.substringBeforeLast('/', "")
                    val leafName = item.relativePath.substringAfterLast('/')
                    val parentSaf = ensureSafSubFolder(destinationHolder, parentRel)
                    val created = parentSaf?.let { ensureSafSubFolder(it, leafName) }
                    item.status = if (created != null) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                } else {
                    val ok = writeLocalFileToSaf(source.file, item, destinationHolder)
                    if (progressMonitor.status == TaskStatus.CONFLICT) return
                    if (item.status != TaskContentStatus.SKIP) {
                        item.status = if (ok) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                    }
                }
            } catch (e: Exception) {
                logger.logError(e)
                lastOperationException = e
                item.status = TaskContentStatus.FAILED
            }
        }
        if (pendingFiles.any { it.status == TaskContentStatus.FAILED }) {
            markAsFailed(
                globalClass.resources.getString(
                    R.string.task_summary_failed,
                    globalClass.getString(R.string.saf_copy_to_some_failed)
                )
            )
        }
    }

    private fun copySafToSafFiles(sourcePath: String, destinationHolder: SafFileHolder) {
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        val total = pendingFiles.size.coerceAtLeast(1)
        pendingFiles.forEachIndexed { index, item ->
            if (aborted) {
                progressMonitor.status = TaskStatus.PAUSED
                return
            }
            if (item.status != TaskContentStatus.PENDING &&
                item.status != TaskContentStatus.REPLACE &&
                item.status != TaskContentStatus.AUTO_RENAME &&
                item.status != TaskContentStatus.CONFLICT
            ) return@forEachIndexed
            val source = item.content as SafFileHolder
            var parentRel = item.relativePath.substringBeforeLast('/', "")
            var leafName = item.relativePath.substringAfterLast('/')
            progressMonitor.apply {
                contentName = source.displayName
                remainingContent = pendingFiles.size - index
                progress = (index.toFloat() / total).coerceIn(0f, 0.99f)
                processName = "${globalClass.getString(R.string.copying)} (${((index.toFloat() / total) * 100).toInt()}%)"
            }
            try {
                var parentSaf = ensureSafSubFolder(destinationHolder, parentRel) ?: run {
                    item.status = TaskContentStatus.FAILED
                    return@forEachIndexed
                }
                if (source.isFolder) {
                    val created = ensureSafSubFolder(parentSaf, leafName)
                    item.status = if (created != null) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                } else {
                    var existing = kotlinx.coroutines.runBlocking { parentSaf.findFile(leafName) as? SafFileHolder }
                    if (existing != null && existing.isFolder) {
                        item.status = TaskContentStatus.FAILED
                        return@forEachIndexed
                    }
                    if (item.status == TaskContentStatus.CONFLICT) {
                        if (!handleConflict(item)) return
                        parentRel = item.relativePath.substringBeforeLast('/', "")
                        leafName = item.relativePath.substringAfterLast('/')
                        parentSaf = ensureSafSubFolder(destinationHolder, parentRel) ?: run {
                            item.status = TaskContentStatus.FAILED
                            return@forEachIndexed
                        }
                        existing = kotlinx.coroutines.runBlocking { parentSaf.findFile(leafName) as? SafFileHolder }
                    }
                    if (item.status == TaskContentStatus.PENDING && existing != null) {
                        if (!handleConflict(item)) return
                        parentRel = item.relativePath.substringBeforeLast('/', "")
                        leafName = item.relativePath.substringAfterLast('/')
                        parentSaf = ensureSafSubFolder(destinationHolder, parentRel) ?: run {
                            item.status = TaskContentStatus.FAILED
                            return@forEachIndexed
                        }
                        existing = kotlinx.coroutines.runBlocking { parentSaf.findFile(leafName) as? SafFileHolder }
                    }
                    if (existing != null && existing.isFolder && item.status != TaskContentStatus.SKIP && item.status != TaskContentStatus.AUTO_RENAME) {
                        item.status = TaskContentStatus.FAILED
                        return@forEachIndexed
                    }
                    val target = when (item.status) {
                        TaskContentStatus.SKIP -> return@forEachIndexed
                        TaskContentStatus.REPLACE -> existing ?: createSafChildFile(parentSaf, leafName)
                        TaskContentStatus.AUTO_RENAME -> createSafChildFile(parentSaf, getUniqueSafName(parentSaf, leafName))
                        TaskContentStatus.PENDING -> existing ?: createSafChildFile(parentSaf, leafName)
                        else -> return@forEachIndexed
                    }
                    val input = source.openInputStream()
                    val out = target?.openOutputStream("wt")
                    if (input == null || out == null) {
                        input?.close()
                        out?.close()
                        item.status = TaskContentStatus.FAILED
                    } else {
                        input.use { ins -> out.use { outs -> ins.copyTo(outs, bufferSize = 64 * 1024) } }
                        item.status = TaskContentStatus.SUCCESS
                    }
                }
            } catch (e: Exception) {
                logger.logError(e)
                lastOperationException = e
                item.status = TaskContentStatus.FAILED
            }
        }
        if (pendingFiles.any { it.status == TaskContentStatus.FAILED }) {
            markAsFailed(
                globalClass.resources.getString(
                    R.string.task_summary_failed,
                    globalClass.getString(R.string.saf_copy_some_failed)
                )
            )
        }
    }

    private fun copySafToUsbFiles(sourcePath: String, destinationHolder: UsbFileHolder) {
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        val volume = destinationHolder.volume
        if (!volume.isMounted || volume.isReadOnly) {
            markAsFailed(
                globalClass.resources.getString(
                    R.string.task_summary_failed,
                    globalClass.getString(R.string.usb_volume_unavailable_or_readonly)
                )
            )
            return
        }
        val total = pendingFiles.size.coerceAtLeast(1)
        pendingFiles.forEachIndexed { index, item ->
            if (aborted) {
                progressMonitor.status = TaskStatus.PAUSED
                return
            }
            if (item.status != TaskContentStatus.PENDING &&
                item.status != TaskContentStatus.REPLACE &&
                item.status != TaskContentStatus.AUTO_RENAME &&
                item.status != TaskContentStatus.CONFLICT
            ) return@forEachIndexed
            val source = item.content as SafFileHolder
            var targetUsb = joinUsbPath(destinationHolder.usbPath, item.relativePath)
            if (item.status == TaskContentStatus.CONFLICT) {
                if (!handleConflict(item)) return
                targetUsb = joinUsbPath(destinationHolder.usbPath, item.relativePath)
            }
            if (item.status == TaskContentStatus.PENDING && !source.isFolder && volume.exists(targetUsb)) {
                if (!handleConflict(item)) return
                targetUsb = joinUsbPath(destinationHolder.usbPath, item.relativePath)
            }
            if (item.status == TaskContentStatus.SKIP) return@forEachIndexed
            if (item.status == TaskContentStatus.AUTO_RENAME) {
                targetUsb = uniquePathWithCopySuffix(targetUsb) { volume.exists(it) }
            }
            updateProgress(index, source.displayName)
            try {
                if (source.isFolder) {
                    item.status = if (volume.mkdirs(targetUsb)) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                } else {
                    targetUsb.substringBeforeLast('/', "").takeIf { it.isNotEmpty() }?.let { volume.mkdirs(it) }
                    val ins = source.openInputStream()
                    if (ins == null) {
                        item.status = TaskContentStatus.FAILED
                    } else {
                        val written = ins.use { input ->
                            volume.writeFromStream(targetUsb, input, overwrite = true, isAborted = { aborted })
                        }
                        if (aborted) {
                            progressMonitor.status = TaskStatus.PAUSED
                            return
                        }
                        item.status = if (written) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                    }
                }
            } catch (e: Exception) {
                logger.logError(e)
                lastOperationException = e
                item.status = TaskContentStatus.FAILED
            }
        }
        runCatching { volume.sync() }
    }

    private fun copySafToRemoteFiles(sourcePath: String, destinationHolder: RemoteFileHolder) {
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        val client = destinationHolder.client
        val tempDir = File(globalClass.cleanOnExitDir.file, "saf_remote_${UUID.randomUUID()}").apply { mkdirs() }
        try {
            pendingFiles.forEachIndexed { index, item ->
                if (aborted) {
                    progressMonitor.status = TaskStatus.PAUSED
                    return
                }
                if (item.status != TaskContentStatus.PENDING &&
                    item.status != TaskContentStatus.REPLACE &&
                    item.status != TaskContentStatus.AUTO_RENAME &&
                    item.status != TaskContentStatus.CONFLICT
                ) return@forEachIndexed
                val source = item.content as SafFileHolder
                var targetRemote = RemotePaths.join(destinationHolder.remotePath, item.relativePath)
                if (item.status == TaskContentStatus.CONFLICT) {
                    if (!handleConflict(item)) return
                    targetRemote = RemotePaths.join(destinationHolder.remotePath, item.relativePath)
                }
                if (item.status == TaskContentStatus.PENDING && !source.isFolder && client.exists(targetRemote)) {
                    if (!handleConflict(item)) return
                    targetRemote = RemotePaths.join(destinationHolder.remotePath, item.relativePath)
                }
                if (item.status == TaskContentStatus.SKIP) return@forEachIndexed
                if (item.status == TaskContentStatus.AUTO_RENAME) {
                    targetRemote = getUniqueRemotePath(client, targetRemote)
                }
                updateProgress(index, source.displayName)
                val tempFile = File(tempDir, "${index}_${sanitizeTempFileName(source.displayName)}")
                try {
                    if (source.isFolder) {
                        client.ensureDirectory(targetRemote)
                        item.status = TaskContentStatus.SUCCESS
                    } else {
                        RemotePaths.parent(targetRemote)?.let { client.ensureDirectory(it) }
                        val ins = source.openInputStream() ?: run {
                            item.status = TaskContentStatus.FAILED
                            return@forEachIndexed
                        }
                        ins.use { input -> tempFile.outputStream().use { outs -> input.copyTo(outs, 64 * 1024) } }
                        client.uploadFile(tempFile.absolutePath, targetRemote) {}
                        item.status = TaskContentStatus.SUCCESS
                    }
                } catch (e: Exception) {
                    logger.logError(e)
                    lastOperationException = e
                    item.status = TaskContentStatus.FAILED
                } finally {
                    tempFile.delete()
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun copySafToShizukuFiles(sourcePath: String, destinationHolder: ShizukuFileHolder) {
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        val tempDir = File(globalClass.cleanOnExitDir.file, "saf_shizuku_${UUID.randomUUID()}").apply { mkdirs() }
        try {
            pendingFiles.forEachIndexed { index, item ->
                if (aborted) {
                    progressMonitor.status = TaskStatus.PAUSED
                    return
                }
                if (item.status != TaskContentStatus.PENDING &&
                    item.status != TaskContentStatus.REPLACE &&
                    item.status != TaskContentStatus.AUTO_RENAME &&
                    item.status != TaskContentStatus.CONFLICT
                ) return@forEachIndexed
                val source = item.content as SafFileHolder
                val destRoot = destinationHolder.uniquePath.trimEnd('/')
                fun buildTargetPath(rel: String) = if (destRoot.isEmpty()) "/$rel" else "$destRoot/$rel"
                var targetPath = buildTargetPath(item.relativePath)
                if (item.status == TaskContentStatus.CONFLICT) {
                    if (!handleConflict(item)) return
                    targetPath = buildTargetPath(item.relativePath)
                }
                if (item.status == TaskContentStatus.PENDING && !source.isFolder && ShizukuManager.exists(targetPath)) {
                    if (!handleConflict(item)) return
                    targetPath = buildTargetPath(item.relativePath)
                }
                if (item.status == TaskContentStatus.SKIP) return@forEachIndexed
                if (item.status == TaskContentStatus.AUTO_RENAME) {
                    targetPath = uniquePathWithCopySuffix(targetPath) { ShizukuManager.exists(it) }
                }
                updateProgress(index, source.displayName)
                val tempFile = File(tempDir, "${index}_${sanitizeTempFileName(source.displayName)}")
                try {
                    if (source.isFolder) {
                        item.status = if (ShizukuManager.createDirectory(targetPath)) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                    } else {
                        targetPath.substringBeforeLast('/', "").takeIf { it.isNotEmpty() }?.let { ShizukuManager.createDirectory(it) }
                        val ins = source.openInputStream() ?: run {
                            item.status = TaskContentStatus.FAILED
                            return@forEachIndexed
                        }
                        ins.use { input -> tempFile.outputStream().use { outs -> input.copyTo(outs, 64 * 1024) } }
                        item.status = if (ShizukuManager.copyFromLocal(tempFile, targetPath)) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                    }
                } catch (e: Exception) {
                    logger.logError(e)
                    lastOperationException = e
                    item.status = TaskContentStatus.FAILED
                } finally {
                    tempFile.delete()
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun copySafToZipFiles(sourcePath: String, destinationHolder: ZipFileHolder) {
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        val zipTree = destinationHolder.zipTree
        val archiveFile = zipTree.source.file
        val isNative = ArchiveManager.isNativeArchivePath(archiveFile.name) ||
            ArchiveManager.isNativeArchive(archiveFile.extension)
        if (isNative && !ArchiveManager.isModifiableArchive(archiveFile.name)) {
            markAsFailed(globalClass.getString(R.string.unsupported_source_type))
            return
        }
        val tempDir = File(globalClass.cleanOnExitDir.file, "saf_zip_${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val zipOut = if (!isNative) {
                val pwd = zipTree.password
                if (pwd.isNullOrEmpty()) ZipFile(archiveFile) else ZipFile(archiveFile, pwd.toCharArray())
            } else null
            try {
                pendingFiles.forEachIndexed { index, item ->
                    if (aborted) {
                        progressMonitor.status = TaskStatus.PAUSED
                        return
                    }
                    if (item.status != TaskContentStatus.PENDING &&
                        item.status != TaskContentStatus.REPLACE &&
                        item.status != TaskContentStatus.AUTO_RENAME &&
                        item.status != TaskContentStatus.CONFLICT
                    ) return@forEachIndexed
                    val source = item.content as SafFileHolder
                    var targetPath = createZipEntryPath(destinationHolder.node.path, item.relativePath).replace('\\', '/')
                    if (item.status == TaskContentStatus.CONFLICT) {
                        if (!handleConflict(item)) return
                        targetPath = createZipEntryPath(destinationHolder.node.path, item.relativePath).replace('\\', '/')
                    }
                    if (item.status == TaskContentStatus.PENDING) {
                        val existingNode = zipTree.findNodeByPath(targetPath)
                        if (existingNode != null && !existingNode.isDirectory) {
                            if (!handleConflict(item)) return
                            targetPath = createZipEntryPath(destinationHolder.node.path, item.relativePath).replace('\\', '/')
                        }
                    }
                    if (item.status == TaskContentStatus.SKIP) return@forEachIndexed
                    if (item.status == TaskContentStatus.AUTO_RENAME) {
                        targetPath = uniquePathWithCopySuffix(targetPath) { zipTree.findNodeByPath(it) != null }
                    }
                    updateProgress(index, source.displayName)
                    if (source.isFolder) {
                        item.status = TaskContentStatus.SUCCESS
                        return@forEachIndexed
                    }
                    val tempFile = File(tempDir, "${index}_${sanitizeTempFileName(source.displayName)}")
                    try {
                        val ins = source.openInputStream() ?: run {
                            item.status = TaskContentStatus.FAILED
                            return@forEachIndexed
                        }
                        ins.use { input -> tempFile.outputStream().use { outs -> input.copyTo(outs, 64 * 1024) } }
                        if (isNative) {
                            runBlocking {
                                ArchiveManager.addOrUpdateMember(
                                    archivePath = zipTree.archivePathForNative,
                                    localFile = tempFile,
                                    internalPath = targetPath,
                                    password = zipTree.password,
                                    isAborted = { aborted },
                                    onProgress = { _, _ -> }
                                )
                            }
                        } else {
                            val params = ZipParameters().apply { fileNameInZip = targetPath }
                            zipOut!!.addFile(tempFile, params)
                        }
                        item.status = TaskContentStatus.SUCCESS
                    } catch (e: Exception) {
                        logger.logError(e)
                        lastOperationException = e
                        item.status = TaskContentStatus.FAILED
                    } finally {
                        tempFile.delete()
                    }
                }
            } finally {
                zipOut?.close()
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun copyOtherToSafFiles(sourcePath: String, destinationHolder: SafFileHolder) {
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        val tempDir = File(globalClass.cleanOnExitDir.file, "other_saf_${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val firstZip = sourceFiles.firstOrNull() as? ZipFileHolder
            var zipExtractRoot: File? = null
            if (firstZip != null) {
                val activePaths = pendingFiles
                    .filter {
                        !it.content.isFolder && (
                            it.status == TaskContentStatus.PENDING ||
                                it.status == TaskContentStatus.REPLACE ||
                                it.status == TaskContentStatus.AUTO_RENAME
                            )
                    }
                    .map { (it.content as ZipFileHolder).node.path }
                    .distinct()
                if (activePaths.isNotEmpty()) {
                    zipExtractRoot = File(tempDir, "zip_out").apply { mkdirs() }
                    val srcFile = firstZip.zipTree.source.file
                    val isNative = ArchiveManager.isNativeArchivePath(srcFile.name) ||
                        ArchiveManager.isNativeArchive(srcFile.extension)
                    if (isNative) {
                        runBlocking {
                            ArchiveManager.extractMembers(
                                archivePath = firstZip.zipTree.archivePathForNative,
                                internalPaths = activePaths,
                                destinationDir = zipExtractRoot.absolutePath,
                                password = firstZip.zipTree.password
                            )
                        }
                    } else {
                        val pwd = firstZip.zipTree.password
                        val zf = if (pwd.isNullOrEmpty()) ZipFile(srcFile) else ZipFile(srcFile, pwd.toCharArray())
                        zf.use { zip ->
                            activePaths.forEach { p -> zip.extractFile(p, zipExtractRoot.absolutePath) }
                        }
                    }
                }
            }
            pendingFiles.forEachIndexed { index, item ->
                if (aborted) {
                    progressMonitor.status = TaskStatus.PAUSED
                    return
                }
                if (item.status != TaskContentStatus.PENDING &&
                    item.status != TaskContentStatus.REPLACE &&
                    item.status != TaskContentStatus.AUTO_RENAME &&
                    item.status != TaskContentStatus.CONFLICT
                ) return@forEachIndexed
                val source = item.content
                updateProgress(index, source.displayName)
                val tempFile = File(tempDir, "${index}_${sanitizeTempFileName(source.displayName)}")
                try {
                    if (source.isFolder) {
                        val parentRel = item.relativePath.substringBeforeLast('/', "")
                        val leafName = item.relativePath.substringAfterLast('/')
                        val parentSaf = ensureSafSubFolder(destinationHolder, parentRel)
                        val created = parentSaf?.let { ensureSafSubFolder(it, leafName) }
                        item.status = if (created != null) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                    } else {
                        val localSource: File? = when (source) {
                            is UsbFileHolder -> {
                                if (source.volume.copyToLocalFile(source.usbPath, tempFile, isAborted = { aborted })) tempFile else null
                            }
                            is RemoteFileHolder -> {
                                source.client.downloadFile(source.remotePath, tempFile.absolutePath) {}
                                tempFile.takeIf { it.exists() }
                            }
                            is ShizukuFileHolder -> {
                                val direct = File(source.uniquePath)
                                if (direct.exists() && direct.canRead()) direct
                                else if (ShizukuManager.copyToLocal(source.uniquePath, tempFile)) tempFile else null
                            }
                            is ZipFileHolder -> {
                                zipExtractRoot?.let { File(it, source.node.path) }?.takeIf { it.exists() }
                            }
                            else -> null
                        }
                        if (aborted) {
                            progressMonitor.status = TaskStatus.PAUSED
                            return
                        }
                        if (localSource == null) {
                            item.status = TaskContentStatus.FAILED
                        } else {
                            val ok = writeLocalFileToSaf(localSource, item, destinationHolder)
                            if (progressMonitor.status == TaskStatus.CONFLICT) return
                            if (item.status != TaskContentStatus.SKIP) {
                                item.status = if (ok) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                            }
                        }
                    }
                } catch (e: Exception) {
                    logger.logError(e)
                    lastOperationException = e
                    item.status = TaskContentStatus.FAILED
                } finally {
                    tempFile.delete()
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
        if (pendingFiles.any { it.status == TaskContentStatus.FAILED }) {
            markAsFailed(
                globalClass.resources.getString(
                    R.string.task_summary_failed,
                    globalClass.getString(R.string.saf_copy_to_some_failed)
                )
            )
        }
    }

    private fun deleteUsbSources() {
        sourceFiles.forEach { content ->
            val usb = content as UsbFileHolder
            if (hasUnfinishedItems(usb)) return@forEach
            try {
                usb.volume.deleteRecursive(usb.usbPath)
            } catch (e: Exception) {
                logger.logError(e)
            }
        }
    }

    private fun deleteLocalSources() {
        val successfulItems = pendingFiles.filter { it.status == TaskContentStatus.SUCCESS }

        successfulItems.forEachIndexed { index, item ->
            if (aborted) {
                progressMonitor.status = TaskStatus.PAUSED
                return
            }

            val deleteProgress = (index.toFloat() / successfulItems.size).coerceIn(0f, 1f)
            val pct = (deleteProgress * 100).toInt()
            progressMonitor.apply {
                remainingContent = successfulItems.size - (index + 1)
                contentName = item.content.displayName
                progress = deleteProgress
                processName = "${globalClass.resources.getString(R.string.deleting_source_files)} ($pct%)"
            }

            val local = item.content as LocalFileHolder
            val destHolder = parameters?.destHolder
            val isMovedOntoSelf = destHolder is LocalFileHolder && item.status != TaskContentStatus.AUTO_RENAME && run {
                val targetFile = File(destHolder.file, item.relativePath)
                runCatching { targetFile.canonicalPath == local.file.canonicalPath }
                    .getOrDefault(targetFile.absolutePath == local.file.absolutePath)
            }
            if (!isMovedOntoSelf && local.file.exists()) {
                var deleted = false
                if (!com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(local.file)) {
                    deleted = local.file.deleteRecursively()
                }
                if (!deleted && com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(local.file)) {
                    deleted = com.techflyers.compose.file.explorer.saf.SafStorageManager.delete(local.file, promptIfNeeded = true)
                }
                if (!deleted && ShizukuManager.isPrivileged) {
                    ShizukuManager.delete(local.uniquePath)
                }
            }
        }

        // Clean up empty directories
        sourceFiles.forEach { content ->
            val file = (content as LocalFileHolder).file
            if (file.exists() && file.walkTopDown().none { it.isFile }) {
                var deleted = false
                if (!com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(file)) {
                    deleted = file.deleteRecursively()
                }
                if (!deleted && com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(file)) {
                    deleted = com.techflyers.compose.file.explorer.saf.SafStorageManager.delete(file, promptIfNeeded = true)
                }
                if (!deleted && ShizukuManager.isPrivileged) {
                    ShizukuManager.delete(file.absolutePath)
                }
            }
        }
    }

    /** True when any item copied from [source] (itself or anything under it) did not succeed, so it must not be deleted. */
    private fun hasUnfinishedItems(source: ContentHolder): Boolean {
        val root = source.uniquePath.trimEnd('/')
        return pendingFiles.any { item ->
            val path = item.content.uniquePath
            item.status != TaskContentStatus.SUCCESS && (path == root || path.startsWith("$root/"))
        }
    }

    private fun deleteShizukuSources() {
        sourceFiles.forEach { content ->
            val shizuku = content as ShizukuFileHolder
            if (hasUnfinishedItems(shizuku)) return@forEach
            try {
                ShizukuManager.delete(shizuku.uniquePath)
            } catch (e: Exception) {
                logger.logError(e)
            }
        }
    }

    private fun deleteZipSources(sample: ZipFileHolder) {
        try {
            val sourceFile = sample.zipTree.source.file
            val isNative = ArchiveManager.isNativeArchivePath(sourceFile.name) ||
                    ArchiveManager.isNativeArchive(sourceFile.extension)

            val successfulPaths = pendingFiles
                .filter { it.status == TaskContentStatus.SUCCESS }
                .map { (it.content as ZipFileHolder).node.path }

            progressMonitor.apply {
                totalContent = successfulPaths.size
                remainingContent = 0
                contentName = emptyString
                progress = -1f
            }

            if (isNative) {
                if (successfulPaths.isNotEmpty()) {
                    runBlocking {
                        ArchiveManager.deleteMembers(
                            archivePath = sample.zipTree.archivePathForNative,
                            internalPaths = successfulPaths,
                            password = sample.zipTree.password
                        )
                    }
                }
                sample.zipTree.invalidate()
            } else {
                val pwd = sample.zipTree.password
                val useSafForZip = com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(sourceFile)
                val targetZipTarget = if (useSafForZip) {
                    File(globalClass.cleanOnExitDir.file, "del_zip_${UUID.randomUUID()}_${sourceFile.name}").also {
                        sourceFile.copyTo(it, overwrite = true)
                    }
                } else {
                    sourceFile
                }
                try {
                    val zipFile = if (pwd.isNullOrEmpty()) {
                        ZipFile(targetZipTarget)
                    } else {
                        ZipFile(targetZipTarget, pwd.toCharArray())
                    }
                    zipFile.use { zip ->
                        if (successfulPaths.isNotEmpty()) {
                            zip.removeFiles(successfulPaths)
                        }

                        // Remove empty directories
                        sourceFiles.forEach { src ->
                            val zipSrc = src as ZipFileHolder
                            val hasFiles = zipSrc.node.listFilesAndEmptyDirs().any { !it.isDirectory }
                            if (!hasFiles) {
                                try {
                                    zip.removeFile(zipSrc.node.path)
                                } catch (_: Exception) {}
                            }
                        }
                    }
                    if (useSafForZip) {
                        com.techflyers.compose.file.explorer.saf.SafStorageManager.copyFromLocal(
                            source = targetZipTarget,
                            destination = sourceFile,
                            overwrite = true,
                            promptIfNeeded = true
                        )
                    }
                } finally {
                    if (useSafForZip) {
                        targetZipTarget.delete()
                    }
                }
                sample.zipTree.invalidate()
            }
        } catch (e: Exception) {
            logger.logError(e)
            // Don't fail the entire task if deletion fails
        }
    }

    private fun deleteRemoteSources() {
        sourceFiles.forEach { content ->
            val remote = content as RemoteFileHolder
            if (hasUnfinishedItems(remote)) return@forEach
            try {
                remote.client.deleteRecursive(remote.remotePath, remote.isFolder)
            } catch (e: Exception) {
                logger.logError(e)
            }
        }
    }

    // Specialized copy methods

    private fun copyLocalFiles(sourcePath: String, destinationHolder: LocalFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)

        if (progressMonitor.status == TaskStatus.FAILED) return

        if (com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destinationHolder.file)) {
            if (!com.techflyers.compose.file.explorer.saf.SafStorageManager.ensureSafGrantBlocking(destinationHolder.file)) {
                markAsFailed(
                    com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                        targetFile = destinationHolder.file
                    )
                )
                return
            }
        }
        if (deleteSourceFiles) {
            val firstLocalSource = (sourceFiles.firstOrNull() as? LocalFileHolder)?.file
            if (firstLocalSource != null && com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(firstLocalSource)) {
                if (!com.techflyers.compose.file.explorer.saf.SafStorageManager.ensureSafGrantBlocking(firstLocalSource)) {
                    markAsFailed(
                        com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                            targetFile = firstLocalSource
                        )
                    )
                    return
                }
            }
        }

        val totalBytes = pendingFiles.sumOf { item ->
            if (item.content is LocalFileHolder && (item.content as LocalFileHolder).file.isFile) {
                (item.content as LocalFileHolder).file.length()
            } else 0L
        }
        if (!deleteSourceFiles && totalBytes > 0L) {
            try {
                val statFs = android.os.StatFs(destinationHolder.file.absolutePath)
                if (statFs.availableBytes < totalBytes) {
                    markAsFailed(
                        com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                            targetFile = destinationHolder.file,
                            requiredBytes = totalBytes
                        )
                    )
                    return
                }
            } catch (_: Exception) {}
        }
        var bytesCopiedSoFar = 0L

        progressMonitor.apply {
            totalContent = pendingFiles.size
            progress = 0f
            processName = if (deleteSourceFiles)
                "${globalClass.resources.getString(R.string.moving)} (0%)"
            else
                "${globalClass.resources.getString(R.string.copying)} (0%)"
        }

        var lastItemProgressMs = 0L
        pendingFiles.forEachIndexed { index, item ->
            if (aborted) {
                progressMonitor.status = TaskStatus.PAUSED
                return
            }

            if (item.status isNot TaskContentStatus.PENDING
                && item.status isNot TaskContentStatus.REPLACE
                && item.status isNot TaskContentStatus.CONFLICT
                && item.status isNot TaskContentStatus.AUTO_RENAME
                && item.status isNot TaskContentStatus.DUPLICATE_FOLDER
            ) {
                return@forEachIndexed
            }

            if (item.status == TaskContentStatus.DUPLICATE_FOLDER) {
                applyDuplicateFolderResolution(item)
            }

            val sourceFile = (item.content as LocalFileHolder).file
            var destinationFile = File(destinationHolder.file, item.relativePath)

            val nowMs = android.os.SystemClock.elapsedRealtime()
            val isEdge = index == 0 || index == pendingFiles.lastIndex
            if (isEdge || nowMs - lastItemProgressMs >= 150L) {
                lastItemProgressMs = nowMs
                val baseProgress = if (totalBytes > 0) {
                    (bytesCopiedSoFar.toFloat() / totalBytes).coerceIn(0f, 0.99f)
                } else {
                    (index.toFloat() / pendingFiles.size).coerceIn(0f, 0.99f)
                }
                val basePct = (baseProgress * 100).toInt()
                progressMonitor.apply {
                    contentName = sourceFile.name
                    remainingContent = pendingFiles.size - (index + 1)
                    progress = baseProgress
                    processName = if (deleteSourceFiles)
                        "${globalClass.resources.getString(R.string.moving)} ($basePct%)"
                    else
                        "${globalClass.resources.getString(R.string.copying)} ($basePct%)"
                }
            }

            if (item.status == TaskContentStatus.CONFLICT && !handleConflict(item)) {
                return
            }

            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = destinationFile.exists() && (destinationFile.isFile || (item.content.isFolder && item.relativePath == item.rootFolderName))
                if (conflictExists && !handleConflict(item)) {
                    return
                }
            }

            destinationFile = File(destinationHolder.file, item.relativePath)
            if (item.status == TaskContentStatus.AUTO_RENAME && destinationFile.exists()) {
                destinationFile = getUniqueLocalFile(destinationFile)
            }

            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE, TaskContentStatus.AUTO_RENAME -> {
                    item.status = if (copyLocalFile(
                            sourceFile,
                            destinationFile,
                            item.status == TaskContentStatus.REPLACE
                        ) { delta ->
                            bytesCopiedSoFar += delta
                            val curProgress = if (totalBytes > 0) {
                                (bytesCopiedSoFar.toFloat() / totalBytes).coerceIn(0.01f, 0.99f)
                            } else {
                                (index.toFloat() / pendingFiles.size).coerceIn(0.01f, 0.99f)
                            }
                            val pct = (curProgress * 100).toInt()
                            progressMonitor.apply {
                                progress = curProgress
                                processName = if (deleteSourceFiles)
                                    "${globalClass.resources.getString(R.string.moving)} ($pct%)"
                                else
                                    "${globalClass.resources.getString(R.string.copying)} ($pct%)"
                            }
                        }
                    ) {
                        com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(destinationFile)
                        TaskContentStatus.SUCCESS
                    } else {
                        TaskContentStatus.FAILED
                    }
                }

                else -> { /* Already handled */
                }
            }
        }
    }

    private fun streamCopy(
        source: File,
        destination: File,
        overwrite: Boolean,
        onBytesCopied: (bytes: Long) -> Unit
    ): Boolean {
        val isSameFile = runCatching { source.canonicalPath == destination.canonicalPath }
            .getOrDefault(source.absolutePath == destination.absolutePath)
        if (isSameFile) {
            if (overwrite) {
                onBytesCopied(source.length())
                return true
            }
            return false
        }

        if (com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destination)) {
            return com.techflyers.compose.file.explorer.saf.SafStorageManager.copyFromLocal(
                source = source,
                destination = destination,
                overwrite = overwrite,
                promptIfNeeded = true,
                isAborted = { aborted },
                onBytesCopied = onBytesCopied
            )
        }

        if (destination.exists()) {
            if (!overwrite) return false
            if (!destination.delete() && com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(destination)) {
                com.techflyers.compose.file.explorer.saf.SafStorageManager.delete(destination, promptIfNeeded = true)
            }
        }
        destination.parentFile?.mkdirs()

        val fileSize = source.length()
        var streamBytes = 0L
        var lastReported = 0L
        var lastReportTimeMs = android.os.SystemClock.elapsedRealtime()

        return try {
            var copiedViaChannel = false
            if (fileSize > 0L) {
                try {
                    java.io.FileInputStream(source).channel.use { srcCh ->
                        java.io.FileOutputStream(destination).channel.use { dstCh ->
                            val chunkSize = 4L * 1024L * 1024L
                            while (streamBytes < fileSize) {
                                if (aborted) {
                                    try { destination.delete() } catch (_: Exception) {}
                                    return false
                                }
                                val toTransfer = minOf(chunkSize, fileSize - streamBytes)
                                val transferred = srcCh.transferTo(streamBytes, toTransfer, dstCh)
                                if (transferred <= 0L) break
                                streamBytes += transferred
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (now - lastReportTimeMs >= 100L || streamBytes >= fileSize) {
                                    onBytesCopied(streamBytes - lastReported)
                                    lastReported = streamBytes
                                    lastReportTimeMs = now
                                }
                            }
                            copiedViaChannel = streamBytes >= fileSize
                        }
                    }
                } catch (_: Exception) {
                    copiedViaChannel = false
                }
            }
            if (!copiedViaChannel) {
                if (lastReported > 0L) {
                    onBytesCopied(-lastReported)
                }
                streamBytes = 0L
                lastReported = 0L
                val buffer = ByteArray(512 * 1024)
                source.inputStream().use { input ->
                    destination.outputStream().use { output ->
                        while (true) {
                            if (aborted) {
                                try { destination.delete() } catch (_: Exception) {}
                                return false
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            streamBytes += read

                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastReportTimeMs >= 100L || (fileSize > 0L && streamBytes >= fileSize)) {
                                onBytesCopied(streamBytes - lastReported)
                                lastReported = streamBytes
                                lastReportTimeMs = now
                            }
                        }
                        output.flush()
                    }
                }
            }
            if (streamBytes > lastReported) {
                onBytesCopied(streamBytes - lastReported)
            }
            true
        } catch (e: Exception) {
            lastOperationException = e
            try { destination.delete() } catch (_: Exception) {}
            if (com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(destination)) {
                return com.techflyers.compose.file.explorer.saf.SafStorageManager.copyFromLocal(
                    source = source,
                    destination = destination,
                    overwrite = overwrite,
                    promptIfNeeded = true,
                    isAborted = { aborted },
                    onBytesCopied = onBytesCopied
                )
            }
            logger.logError(e)
            false
        }
    }

    private fun copyLocalFile(
        source: File,
        destination: File,
        overwrite: Boolean,
        onBytesCopied: (bytes: Long) -> Unit
    ): Boolean {
        return try {
            // Preserve symbolic links (including broken/container-absolute userland symlinks) (#203).
            val isSymlink = runCatching {
                android.system.OsConstants.S_ISLNK(android.system.Os.lstat(source.absolutePath).st_mode)
            }.getOrDefault(false)
            if (isSymlink && !deleteSourceFiles &&
                !com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destination)
            ) {
                if (source.absolutePath == destination.absolutePath) {
                    return true
                }
                val target = runCatching { android.system.Os.readlink(source.absolutePath) }.getOrNull()
                if (target != null) {
                    destination.parentFile?.mkdirs()
                    if (overwrite && runCatching { android.system.Os.lstat(destination.absolutePath); true }.getOrDefault(false)) {
                        runCatching { android.system.Os.remove(destination.absolutePath) }
                    }
                    android.system.Os.symlink(target, destination.absolutePath)
                    onBytesCopied(target.toByteArray(Charsets.UTF_8).size.toLong())
                    return true
                }
            }
            if (source.isFile) {
                val isSameFile = runCatching { source.canonicalPath == destination.canonicalPath }
                    .getOrDefault(source.absolutePath == destination.absolutePath)
                if (isSameFile) {
                    if (overwrite) {
                        onBytesCopied(source.length())
                        return true
                    }
                    return false
                }
                val destRequiresSaf = com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destination)
                if (destRequiresSaf) {
                    destination.parentFile?.let {
                        com.techflyers.compose.file.explorer.saf.SafStorageManager.mkdirs(it, promptIfNeeded = true)
                    }
                } else {
                    destination.parentFile?.mkdirs()
                }
                if (destination.parentFile?.exists() != true && ShizukuManager.isPrivileged) {
                    ShizukuManager.createDirectory(destination.parentFile?.absolutePath ?: "")
                }
                if (deleteSourceFiles) {
                    val srcRequiresSaf = com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(source)
                    if ((srcRequiresSaf || destRequiresSaf) &&
                        com.techflyers.compose.file.explorer.saf.SafStorageManager.isSameVolume(source, destination)
                    ) {
                        if (com.techflyers.compose.file.explorer.saf.SafStorageManager.move(
                                source = source,
                                destination = destination,
                                overwrite = overwrite,
                                promptIfNeeded = true
                            )
                        ) {
                            onBytesCopied(source.length())
                            return true
                        }
                        return streamCopy(source, destination, overwrite, onBytesCopied)
                    }
                    if (srcRequiresSaf || destRequiresSaf || !canPerformAtomicFileMove) {
                        // Fallback to copy only - deletion will be handled by performSourceDeletion()
                        streamCopy(source, destination, overwrite, onBytesCopied)
                    } else {
                        try {
                            // Try atomic move first (faster when supported)
                            Files.move(
                                source.toPath(),
                                destination.toPath(),
                                *buildList {
                                    add(StandardCopyOption.ATOMIC_MOVE)
                                    if (overwrite) add(StandardCopyOption.REPLACE_EXISTING)
                                }.toTypedArray()
                            )
                            onBytesCopied(source.length())
                            true
                        } catch (_: Exception) {
                            val moved = runCatching {
                                if (overwrite) {
                                    Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
                                } else {
                                    Files.move(source.toPath(), destination.toPath())
                                }
                                true
                            }.getOrDefault(false) || (!overwrite && source.renameTo(destination))
                            if (moved) {
                                onBytesCopied(source.length())
                                true
                            } else {
                                canPerformAtomicFileMove = false
                                streamCopy(source, destination, overwrite, onBytesCopied)
                            }
                        }
                    }
                } else {
                    streamCopy(source, destination, overwrite, onBytesCopied)
                }
            } else {
                var dirCreated = destination.exists() && destination.isDirectory
                if (!dirCreated && !com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destination)) {
                    try {
                        Files.createDirectories(destination.toPath())
                        dirCreated = true
                    } catch (e: Exception) {
                        lastOperationException = e
                        dirCreated = destination.mkdirs() || destination.exists()
                    }
                }
                if (!dirCreated && com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(destination)) {
                    dirCreated = com.techflyers.compose.file.explorer.saf.SafStorageManager.mkdirs(
                        directory = destination,
                        promptIfNeeded = true
                    )
                }
                if (!dirCreated && ShizukuManager.isPrivileged) {
                    dirCreated = ShizukuManager.createDirectory(destination.absolutePath)
                }
                dirCreated
            }
        } catch (e: Exception) {
            lastOperationException = e
            if (ShizukuManager.isPrivileged) {
                if (deleteSourceFiles) {
                    val res = ShizukuManager.rename(source.absolutePath, destination.absolutePath)
                    if (res) onBytesCopied(source.length())
                    res
                } else {
                    val res = ShizukuManager.copy(source.absolutePath, destination.absolutePath)
                    if (res) onBytesCopied(source.length())
                    res
                }
            } else {
                logger.logError(e)
                false
            }
        }
    }

    private fun copyLocalFilesToZip(sourcePath: String, destinationHolder: ZipFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)

        if (progressMonitor.status == TaskStatus.FAILED) return

        progressMonitor.apply {
            totalContent = pendingFiles.size
            processName = if (deleteSourceFiles)
                globalClass.resources.getString(R.string.moving)
            else globalClass.resources.getString(R.string.copying)
        }

        val zipTree = destinationHolder.zipTree
        val sourceFile = zipTree.source.file
        val isNative = ArchiveManager.isNativeArchivePath(sourceFile.name) ||
                ArchiveManager.isNativeArchive(sourceFile.extension)

        if (isNative) {
            if (!ArchiveManager.isModifiableArchive(sourceFile.name)) {
                markAsFailed(globalClass.getString(R.string.unsupported_source_type))
                return
            }

            // ── Phase 1: resolve conflicts & build the items list (progress 0 → 50%) ──
            val totalItems = pendingFiles.size.coerceAtLeast(1)
            val actionLabel = if (deleteSourceFiles)
                globalClass.resources.getString(R.string.moving)
            else
                globalClass.resources.getString(R.string.copying)

            val itemsToAdd = mutableListOf<Pair<File, String>>()
            pendingFiles.forEachIndexed { index, item ->
                if (aborted) {
                    progressMonitor.status = TaskStatus.PAUSED
                    return
                }

                if (item.status isNot TaskContentStatus.PENDING
                    && item.status isNot TaskContentStatus.REPLACE
                    && item.status isNot TaskContentStatus.CONFLICT
                ) {
                    return@forEachIndexed
                }

                // Phase-1 progress: 0 → 50%
                val phase1Progress = (index.toFloat() / totalItems * 0.5f).coerceIn(0f, 0.5f)
                val pct1 = (phase1Progress * 100).toInt()
                progressMonitor.apply {
                    contentName = item.content.displayName
                    remainingContent = totalItems - (index + 1)
                    progress = phase1Progress
                    processName = "$actionLabel ($pct1%)"
                }

                if (item.status == TaskContentStatus.CONFLICT && !handleConflict(item)) {
                    return
                }

                val local = (item.content as? LocalFileHolder)?.file ?: return@forEachIndexed
                val targetPath = createZipEntryPath(destinationHolder.node.path, item.relativePath).replace('\\', '/')

                if (item.status == TaskContentStatus.PENDING) {
                    val existingNode = destinationHolder.zipTree.findNodeByPath(targetPath)
                    val conflictExists = existingNode != null && !existingNode.isDirectory
                    if (conflictExists && !handleConflict(item)) return
                }

                if (item.status == TaskContentStatus.PENDING || item.status == TaskContentStatus.REPLACE) {
                    itemsToAdd.add(Pair(local, targetPath))
                }
            }

            // ── Phase 2: write items into archive one-by-one (progress 50 → 100%) ──
            val archiveLabel = globalClass.resources.getString(R.string.adding_to_archive)
            val totalToAdd = itemsToAdd.size.coerceAtLeast(1)
            itemsToAdd.forEachIndexed { idx, (local, targetPath) ->
                if (aborted) {
                    progressMonitor.status = TaskStatus.PAUSED
                    return
                }

                // Base progress for this file slot (each file owns an equal slice of 50→99%)
                val sliceStart = 0.5f + idx.toFloat() / totalToAdd * 0.5f
                val sliceEnd   = 0.5f + (idx + 1).toFloat() / totalToAdd * 0.5f

                progressMonitor.apply {
                    contentName = local.name
                    remainingContent = totalToAdd - (idx + 1)
                    progress = sliceStart
                    processName = "$archiveLabel (${(sliceStart * 100).toInt()}%)"
                }

                val pendingItem = pendingFiles.firstOrNull { (it.content as? LocalFileHolder)?.file == local }
                try {
                    runBlocking {
                        ArchiveManager.addOrUpdateMember(
                            archivePath = zipTree.archivePathForNative,
                            localFile = local,
                            internalPath = targetPath,
                            password = zipTree.password,
                            isAborted = { aborted },
                            onProgress = { filePct, fileName ->
                                // filePct is 0..1 from 7za's own streaming output.
                                // Map into this file's slice of the overall 50→100% window.
                                val mapped = (sliceStart + filePct * (sliceEnd - sliceStart)).coerceIn(sliceStart, sliceEnd)
                                progressMonitor.apply {
                                    if (fileName.isNotEmpty()) contentName = fileName
                                    progress = mapped
                                    processName = "$archiveLabel (${(mapped * 100).toInt()}%)"
                                }
                            }
                        )
                    }
                    pendingItem?.status = TaskContentStatus.SUCCESS
                } catch (e: Exception) {
                    logger.logError(e)
                    pendingItem?.status = TaskContentStatus.FAILED
                    throw RuntimeException(globalClass.getString(R.string.failed_to_copy_files_to_zip), e)
                }
            }
        } else {
            // ── Zip4j path — use ProgressMonitor polling for byte-level realtime feedback ──
            val pwd = zipTree.password
            val zipFile = if (pwd.isNullOrEmpty()) {
                ZipFile(sourceFile)
            } else {
                ZipFile(sourceFile, pwd.toCharArray())
            }
            // Enable async mode so Zip4j's ProgressMonitor is updated while we poll.
            zipFile.isRunInThread = true
            val zip4jMonitor = zipFile.progressMonitor

            try {
                val totalItems = pendingFiles.size.coerceAtLeast(1)
                val archiveLabel = globalClass.resources.getString(R.string.adding_to_archive)

                pendingFiles.forEachIndexed { index, item ->
                    if (aborted) {
                        progressMonitor.status = TaskStatus.PAUSED
                        return
                    }

                    if (item.status isNot TaskContentStatus.PENDING
                        && item.status isNot TaskContentStatus.REPLACE
                        && item.status isNot TaskContentStatus.CONFLICT
                    ) {
                        return@forEachIndexed
                    }

                    updateProgress(index, item.content.displayName)

                    if (item.status == TaskContentStatus.CONFLICT && !handleConflict(item)) {
                        return
                    }

                    val targetPath =
                        createZipEntryPath(destinationHolder.node.path, item.relativePath).replace('\\', '/')

                    if (item.status == TaskContentStatus.PENDING) {
                        val existingHeader = zipFile.getFileHeader(targetPath)
                        val conflictExists = existingHeader != null && !existingHeader.isDirectory
                        if (conflictExists && !handleConflict(item)) {
                            return
                        }
                    }

                    if (item.status == TaskContentStatus.REPLACE) {
                        try {
                            zipFile.removeFile(targetPath)
                            // removeFile is sync even in runInThread mode
                        } catch (e: Exception) {
                            logger.logError(e)
                        }
                    }

                    when (item.status) {
                        TaskContentStatus.PENDING, TaskContentStatus.REPLACE -> {
                            // Slice of the overall progress this file occupies
                            val sliceStart = index.toFloat() / totalItems
                            val sliceEnd   = (index + 1).toFloat() / totalItems

                            item.status = if (addLocalFileToZipAsync(
                                    zipFile = zipFile,
                                    zip4jMonitor = zip4jMonitor,
                                    item = item,
                                    targetPath = targetPath,
                                    overwrite = item.status == TaskContentStatus.REPLACE,
                                    archiveLabel = archiveLabel,
                                    sliceStart = sliceStart,
                                    sliceEnd = sliceEnd,
                                    isAborted = { aborted }
                                )
                            ) {
                                TaskContentStatus.SUCCESS
                            } else {
                                TaskContentStatus.FAILED
                            }
                        }

                        else -> { /* Already handled */ }
                    }
                }
            } catch (e: Exception) {
                throw RuntimeException(globalClass.getString(R.string.failed_to_copy_files_to_zip), e)
            } finally {
                zipFile.close()
            }
        }

        destinationHolder.zipTree.invalidate()
        destinationHolder.zipTree.prepare()
    }

    private fun addLocalFileToZip(
        zipFile: ZipFile,
        item: TaskContentItem,
        targetPath: String,
        overwrite: Boolean
    ): Boolean {
        return try {
            val sourceFile = (item.content as LocalFileHolder).file
            val params = ZipParameters().apply {
                isOverrideExistingFilesInZip = overwrite
            }

            if (sourceFile.isFile) {
                params.fileNameInZip = targetPath
                zipFile.addFile(sourceFile, params)
            } else {
                val dirPath = if (targetPath.endsWith("/")) targetPath else "$targetPath/"
                params.fileNameInZip = dirPath
                zipFile.addStream(ByteArrayInputStream(ByteArray(0)), params)
            }
            true
        } catch (e: Exception) {
            logger.logError(e)
            false
        }
    }

    /**
     * Adds a local file or directory entry to a Zip4j [ZipFile] that is running in async
     * (run-in-thread) mode, polling [zip4jMonitor] every 50 ms so that [progressMonitor] is
     * updated with byte-granular progress in real time.
     *
     * @param sliceStart Overall progress fraction at which this file's write begins (0..1).
     * @param sliceEnd   Overall progress fraction at which this file's write ends (0..1).
     */
    private fun addLocalFileToZipAsync(
        zipFile: ZipFile,
        zip4jMonitor: ProgressMonitor,
        item: TaskContentItem,
        targetPath: String,
        overwrite: Boolean,
        archiveLabel: String,
        sliceStart: Float,
        sliceEnd: Float,
        isAborted: () -> Boolean
    ): Boolean {
        return try {
            val sourceFile = (item.content as LocalFileHolder).file
            val params = ZipParameters().apply {
                isOverrideExistingFilesInZip = overwrite
            }

            if (sourceFile.isFile) {
                params.fileNameInZip = targetPath
                zipFile.addFile(sourceFile, params)  // launches async write
            } else {
                // Directories are tiny — add synchronously (Zip4j finishes instantly).
                val dirPath = if (targetPath.endsWith("/")) targetPath else "$targetPath/"
                params.fileNameInZip = dirPath
                // Must run sync: runInThread doesn't help for addStream.
                zipFile.isRunInThread = false
                zipFile.addStream(ByteArrayInputStream(ByteArray(0)), params)
                zipFile.isRunInThread = true
                progressMonitor.apply {
                    progress = sliceEnd
                    processName = "$archiveLabel (${(sliceEnd * 100).toInt()}%)"
                }
                return true
            }

            // Poll Zip4j's ProgressMonitor until the async write finishes.
            while (zip4jMonitor.state != ProgressMonitor.State.READY) {
                if (isAborted()) {
                    zip4jMonitor.isCancelAllTasks = true
                    return false
                }
                // zip4jMonitor.percentDone is 0..100
                val filePct = zip4jMonitor.percentDone / 100f
                val mapped = (sliceStart + filePct * (sliceEnd - sliceStart)).coerceIn(sliceStart, sliceEnd)
                progressMonitor.apply {
                    contentName = sourceFile.name
                    progress = mapped
                    processName = "$archiveLabel (${(mapped * 100).toInt()}%)"
                }
                Thread.sleep(50)
            }

            if (zip4jMonitor.result == ProgressMonitor.Result.ERROR) {
                throw Exception(zip4jMonitor.exception?.message ?: "Zip4j async write failed")
            }

            progressMonitor.apply {
                progress = sliceEnd
                processName = "$archiveLabel (${(sliceEnd * 100).toInt()}%)"
            }
            true
        } catch (e: Exception) {
            logger.logError(e)
            false
        }
    }

    private fun copyShizukuFilesToZip(sourcePath: String, destinationHolder: ZipFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)

        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        val zipTree = destinationHolder.zipTree
        val sourceFile = zipTree.source.file
        val isNative = ArchiveManager.isNativeArchivePath(sourceFile.name) ||
                ArchiveManager.isNativeArchive(sourceFile.extension)

        if (isNative) {
            if (!ArchiveManager.isModifiableArchive(sourceFile.name)) {
                markAsFailed(globalClass.getString(R.string.unsupported_source_type))
                return
            }

            val tempDir = File(globalClass.cleanOnExitDir.file, "shizuku-zip-${UUID.randomUUID()}").apply { mkdirs() }
            try {
                // ── Phase 1: copy Shizuku files to temp dir (progress 0 → 50%) ──
                val totalItems = pendingFiles.size.coerceAtLeast(1)
                val actionLabel = if (deleteSourceFiles)
                    globalClass.resources.getString(R.string.moving)
                else
                    globalClass.resources.getString(R.string.copying)

                val itemsToAdd = mutableListOf<Pair<File, String>>()
                pendingFiles.forEachIndexed { index, item ->
                    if (!prepareItem(index, item)) return
                    val source = item.content as ShizukuFileHolder
                    val targetPath = createZipEntryPath(destinationHolder.node.path, item.relativePath).replace('\\', '/')

                    if (item.status == TaskContentStatus.PENDING) {
                        val existingNode = destinationHolder.zipTree.findNodeByPath(targetPath)
                        val conflictExists = existingNode != null && !existingNode.isDirectory
                        if (conflictExists && !handleConflict(item)) return
                    }

                    if (item.status == TaskContentStatus.PENDING || item.status == TaskContentStatus.REPLACE) {
                        // Phase-1 progress: 0 → 50%
                        val phase1Progress = (index.toFloat() / totalItems * 0.5f).coerceIn(0f, 0.5f)
                        val pct1 = (phase1Progress * 100).toInt()
                        progressMonitor.apply {
                            contentName = source.displayName
                            remainingContent = totalItems - (index + 1)
                            progress = phase1Progress
                            processName = "$actionLabel ($pct1%)"
                        }

                        val localFile = File(tempDir, item.relativePath)
                        try {
                            if (source.isFolder) {
                                localFile.mkdirs()
                            } else {
                                localFile.parentFile?.mkdirs()
                                ShizukuManager.copyToLocal(source.uniquePath, localFile)
                            }
                            itemsToAdd.add(Pair(localFile, targetPath))
                            // Status is set in phase 2 after archive write succeeds
                        } catch (e: Exception) {
                            logger.logError(e)
                            item.status = TaskContentStatus.FAILED
                        }
                    }
                }

                // ── Phase 2: write items into archive one-by-one (progress 50 → 100%) ──
                val archiveLabel = globalClass.resources.getString(R.string.adding_to_archive)
                val totalToAdd = itemsToAdd.size.coerceAtLeast(1)
                itemsToAdd.forEachIndexed { idx, (localFile, targetPath) ->
                    if (aborted) {
                        progressMonitor.status = TaskStatus.PAUSED
                        return
                    }

                    // Each file owns an equal slice of the 50→100% window.
                    val sliceStart = 0.5f + idx.toFloat() / totalToAdd * 0.5f
                    val sliceEnd   = 0.5f + (idx + 1).toFloat() / totalToAdd * 0.5f

                    progressMonitor.apply {
                        contentName = localFile.name
                        remainingContent = totalToAdd - (idx + 1)
                        progress = sliceStart
                        processName = "$archiveLabel (${(sliceStart * 100).toInt()}%)"
                    }

                    val pendingItem = pendingFiles.firstOrNull {
                        (it.content as? ShizukuFileHolder)?.displayName == localFile.name
                    }
                    try {
                        runBlocking {
                            ArchiveManager.addOrUpdateMember(
                                archivePath = zipTree.archivePathForNative,
                                localFile = localFile,
                                internalPath = targetPath,
                                password = zipTree.password,
                                isAborted = { aborted },
                                onProgress = { filePct, fileName ->
                                    // Map 7za's per-file 0..1 into this file's progress slice.
                                    val mapped = (sliceStart + filePct * (sliceEnd - sliceStart)).coerceIn(sliceStart, sliceEnd)
                                    progressMonitor.apply {
                                        if (fileName.isNotEmpty()) contentName = fileName
                                        progress = mapped
                                        processName = "$archiveLabel (${(mapped * 100).toInt()}%)"
                                    }
                                }
                            )
                        }
                        pendingItem?.status = TaskContentStatus.SUCCESS
                    } catch (e: Exception) {
                        logger.logError(e)
                        pendingItem?.status = TaskContentStatus.FAILED
                        throw RuntimeException(globalClass.getString(R.string.failed_to_copy_files_to_zip), e)
                    }
                }
            } catch (e: Exception) {
                throw RuntimeException(globalClass.getString(R.string.failed_to_copy_files_to_zip), e)
            } finally {
                tempDir.deleteRecursively()
            }
        } else {
            val pwd = zipTree.password
            val zipFile = if (pwd.isNullOrEmpty()) {
                ZipFile(sourceFile)
            } else {
                ZipFile(sourceFile, pwd.toCharArray())
            }

            try {
                zipFile.use { targetZipFile ->
                    pendingFiles.forEachIndexed { index, item ->
                        if (!prepareItem(index, item)) return
                        val source = item.content as ShizukuFileHolder
                        val targetPath = createZipEntryPath(destinationHolder.node.path, item.relativePath).replace('\\', '/')

                        if (item.status == TaskContentStatus.PENDING) {
                            val existingHeader = targetZipFile.getFileHeader(targetPath)
                            val conflictExists = existingHeader != null && !existingHeader.isDirectory
                            if (conflictExists && !handleConflict(item)) return
                        }

                        if (item.status == TaskContentStatus.REPLACE) {
                            try {
                                targetZipFile.removeFile(targetPath)
                            } catch (e: Exception) {
                                logger.logError(e)
                            }
                        }

                        when (item.status) {
                            TaskContentStatus.PENDING, TaskContentStatus.REPLACE -> {
                                item.status = try {
                                    val params = ZipParameters().apply {
                                        isOverrideExistingFilesInZip = item.status == TaskContentStatus.REPLACE
                                        fileNameInZip = if (source.isFolder) {
                                            if (targetPath.endsWith("/")) targetPath else "$targetPath/"
                                        } else {
                                            targetPath
                                        }
                                    }
                                    if (source.isFolder) {
                                        targetZipFile.addStream(ByteArrayInputStream(ByteArray(0)), params)
                                    } else {
                                        val temp = File(globalClass.cleanOnExitDir.file, "shizuku-zip-${UUID.randomUUID()}")
                                        try {
                                            ShizukuManager.copyToLocal(source.uniquePath, temp)
                                            targetZipFile.addFile(temp, params)
                                        } finally {
                                            temp.delete()
                                        }
                                    }
                                    TaskContentStatus.SUCCESS
                                } catch (e: Exception) {
                                    logger.logError(e)
                                    TaskContentStatus.FAILED
                                }
                            }
                            else -> {}
                        }
                    }
                }
            } catch (e: Exception) {
                throw RuntimeException(globalClass.getString(R.string.failed_to_copy_files_to_zip), e)
            }
        }

        destinationHolder.zipTree.invalidate()
        destinationHolder.zipTree.prepare()
    }

    private fun copyZipFilesToLocal(sourcePath: String, destinationHolder: LocalFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)

        if (progressMonitor.status == TaskStatus.FAILED) return

        progressMonitor.apply {
            totalContent = pendingFiles.size
            processName = globalClass.resources.getString(R.string.extracting)
        }

        val firstHolder = sourceFiles.first() as ZipFileHolder
        val zipTree = firstHolder.zipTree
        val sourceFile = zipTree.source.file
        val archivePath = zipTree.archivePathForNative
        val isNative = ArchiveManager.isNativeArchivePath(sourceFile.name) ||
                ArchiveManager.isNativeArchive(sourceFile.extension)

        try {
            if (isNative) {
                // Check conflicts first
                pendingFiles.forEachIndexed { index, item ->
                    if (aborted) {
                        progressMonitor.status = TaskStatus.PAUSED
                        return
                    }
                    if (item.status isNot TaskContentStatus.PENDING
                        && item.status isNot TaskContentStatus.REPLACE
                        && item.status isNot TaskContentStatus.CONFLICT
                    ) {
                        return@forEachIndexed
                    }
                    val sourceHolder = item.content as ZipFileHolder
                    val destinationFile = File(destinationHolder.uniquePath, item.relativePath)
                    updateProgress(index, sourceHolder.displayName)
                    if (item.status == TaskContentStatus.CONFLICT && !handleConflict(item)) {
                        return
                    }
                    if (item.status == TaskContentStatus.PENDING) {
                        val conflictExists = destinationFile.exists() && destinationFile.isFile
                        if (conflictExists && !handleConflict(item)) {
                            return
                        }
                    }
                }

                val activeItems = pendingFiles.filter {
                    it.status == TaskContentStatus.PENDING || it.status == TaskContentStatus.REPLACE
                }

                if (activeItems.isNotEmpty()) {
                    val pathsToExtract = activeItems
                        .map { (it.content as ZipFileHolder).node.path }
                        .distinct()

                    // Staging in destination directory enables atomic same-filesystem renameTo()
                    val destNeedsSaf = com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destinationHolder.file)
                    if (destNeedsSaf) {
                        com.techflyers.compose.file.explorer.saf.SafStorageManager.ensureSafGrantBlocking(destinationHolder.file)
                    }
                    val tempExtractDir = if (destNeedsSaf) {
                        File(globalClass.cleanOnExitDir.file, "extract_${UUID.randomUUID()}").apply { mkdirs() }
                    } else {
                        File(
                            destinationHolder.file,
                            ".prism_tmp_${UUID.randomUUID()}"
                        ).let {
                            if (it.mkdirs()) it
                            else File(globalClass.cleanOnExitDir.file, "extract_${UUID.randomUUID()}").apply { mkdirs() }
                        }
                    }

                    try {
                        runBlocking {
                            ArchiveManager.extractMembers(
                                archivePath = archivePath,
                                internalPaths = pathsToExtract,
                                destinationDir = tempExtractDir.absolutePath,
                                password = zipTree.password
                            )
                        }

                        activeItems.forEachIndexed { index, item ->
                            if (aborted) {
                                progressMonitor.status = TaskStatus.PAUSED
                                return
                            }
                            val sourceHolder = item.content as ZipFileHolder
                            val destinationFile = File(destinationHolder.uniquePath, item.relativePath)
                            updateProgress(index, sourceHolder.displayName)

                            if (sourceHolder.isFolder) {
                                var dirCreated = false
                                if (!com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destinationFile)) {
                                    dirCreated = destinationFile.mkdirs() || destinationFile.exists()
                                }
                                if (!dirCreated && com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(destinationFile)) {
                                    dirCreated = com.techflyers.compose.file.explorer.saf.SafStorageManager.mkdirs(destinationFile, promptIfNeeded = true)
                                }
                                if (!dirCreated && !destinationFile.exists() && ShizukuManager.isPrivileged) {
                                    dirCreated = ShizukuManager.createDirectory(destinationFile.absolutePath)
                                }
                                item.status = if (dirCreated || destinationFile.exists()) TaskContentStatus.SUCCESS
                                else TaskContentStatus.FAILED
                            } else {
                                if (com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destinationFile)) {
                                    destinationFile.parentFile?.let {
                                        com.techflyers.compose.file.explorer.saf.SafStorageManager.mkdirs(it, promptIfNeeded = true)
                                    }
                                } else {
                                    destinationFile.parentFile?.mkdirs()
                                }
                                if (destinationFile.parentFile?.exists() != true && ShizukuManager.isPrivileged) {
                                    ShizukuManager.createDirectory(destinationFile.parentFile?.absolutePath ?: "")
                                }
                                val extractedFile = File(tempExtractDir, sourceHolder.node.path)
                                if (extractedFile.exists()) {
                                    if (destinationFile.exists() && item.status == TaskContentStatus.REPLACE) {
                                        if (!destinationFile.delete() && com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(destinationFile)) {
                                            com.techflyers.compose.file.explorer.saf.SafStorageManager.delete(destinationFile, promptIfNeeded = true)
                                        }
                                    }
                                    val moved = (!destNeedsSaf && extractedFile.renameTo(destinationFile)) ||
                                            copyAndMoveFile(extractedFile, destinationFile)
                                    item.status = if (moved && destinationFile.exists()) TaskContentStatus.SUCCESS
                                    else TaskContentStatus.FAILED
                                } else {
                                    item.status = TaskContentStatus.FAILED
                                }
                            }
                        }
                    } finally {
                        tempExtractDir.deleteRecursively()
                    }
                }
            } else {
                ZipFile(sourceFile).use { sourceZip ->
                    pendingFiles.forEachIndexed { index, item ->
                        if (aborted) {
                            progressMonitor.status = TaskStatus.PAUSED
                            return
                        }

                        if (item.status isNot TaskContentStatus.PENDING
                            && item.status isNot TaskContentStatus.REPLACE
                            && item.status isNot TaskContentStatus.CONFLICT
                        ) {
                            return@forEachIndexed
                        }

                        val sourceHolder = item.content as ZipFileHolder
                        val destinationFile = File(destinationHolder.uniquePath, item.relativePath)

                        updateProgress(index, sourceHolder.displayName)

                        if (item.status == TaskContentStatus.CONFLICT && !handleConflict(item)) {
                            return
                        }

                        if (item.status == TaskContentStatus.PENDING) {
                            val conflictExists = destinationFile.exists() && destinationFile.isFile
                            if (conflictExists && !handleConflict(item)) {
                                return
                            }
                        }

                        when (item.status) {
                            TaskContentStatus.PENDING, TaskContentStatus.REPLACE -> {
                                item.status =
                                    if (extractZipEntry(sourceZip, sourceHolder, destinationFile)) {
                                        TaskContentStatus.SUCCESS
                                    } else {
                                        TaskContentStatus.FAILED
                                    }
                            }

                            else -> { /* Already handled */
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            throw RuntimeException(
                globalClass.getString(R.string.failed_to_extract_files_from_zip),
                e
            )
        }
    }

    private fun copyAndMoveFile(source: File, destination: File): Boolean {
        if (com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destination)) {
            if (com.techflyers.compose.file.explorer.saf.SafStorageManager.copyFromLocal(
                    source = source,
                    destination = destination,
                    overwrite = true,
                    promptIfNeeded = true
                )
            ) {
                source.delete()
                return true
            }
        }
        return try {
            source.copyTo(destination, overwrite = true)
            source.delete()
            true
        } catch (e: Exception) {
            if (com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(destination)) {
                val copied = com.techflyers.compose.file.explorer.saf.SafStorageManager.copyFromLocal(
                    source = source,
                    destination = destination,
                    overwrite = true,
                    promptIfNeeded = true
                )
                if (copied) {
                    source.delete()
                    return true
                }
            }
            if (ShizukuManager.isPrivileged) {
                val copied = ShizukuManager.copy(source.absolutePath, destination.absolutePath)
                if (copied) {
                    source.delete()
                    true
                } else false
            } else {
                logger.logError(e)
                false
            }
        }
    }

    private fun extractZipEntry(
        sourceZip: ZipFile,
        sourceHolder: ZipFileHolder,
        destinationFile: File
    ): Boolean {
        return try {
            if (sourceHolder.isFile()) {
                val useSaf = com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destinationFile)
                if (useSaf) {
                    destinationFile.parentFile?.let {
                        com.techflyers.compose.file.explorer.saf.SafStorageManager.mkdirs(it, promptIfNeeded = true)
                    }
                    sourceZip.getInputStream(sourceZip.getFileHeader(sourceHolder.node.path))
                        .use { input ->
                            val out = com.techflyers.compose.file.explorer.saf.SafStorageManager.openFileOutputStream(
                                file = destinationFile,
                                overwrite = true,
                                promptIfNeeded = true
                            ) ?: return false
                            out.use { output ->
                                input.copyTo(output)
                            }
                        }
                } else {
                    destinationFile.parentFile?.mkdirs()
                    sourceZip.getInputStream(sourceZip.getFileHeader(sourceHolder.node.path))
                        .use { input ->
                            destinationFile.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                }
            } else {
                if (com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destinationFile)) {
                    com.techflyers.compose.file.explorer.saf.SafStorageManager.mkdirs(destinationFile, promptIfNeeded = true)
                } else {
                    destinationFile.mkdirs() || destinationFile.exists()
                }
            }
            true
        } catch (e: Exception) {
            logger.logError(e)
            false
        }
    }

    private fun copyZipFilesToZip(sourcePath: String, destinationHolder: ZipFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)

        if (progressMonitor.status == TaskStatus.FAILED) return

        progressMonitor.apply {
            totalContent = pendingFiles.size
            processName = if (deleteSourceFiles)
                globalClass.resources.getString(R.string.moving)
            else globalClass.resources.getString(R.string.copying)
        }

        val sourceFile = (sourceFiles.first() as ZipFileHolder).zipTree.source.file
        val destFile = destinationHolder.zipTree.source.file

        try {
            ZipFile(sourceFile).use { sourceZip ->
                ZipFile(destFile).use { destZip ->
                    pendingFiles.forEachIndexed { index, item ->
                        if (aborted) {
                            progressMonitor.status = TaskStatus.PAUSED
                            return
                        }

                        if (item.status isNot TaskContentStatus.PENDING
                            && item.status isNot TaskContentStatus.REPLACE
                            && item.status isNot TaskContentStatus.CONFLICT
                        ) {
                            return@forEachIndexed
                        }

                        updateProgress(index, item.content.displayName)

                        if (item.status == TaskContentStatus.CONFLICT && !handleConflict(item)
                        ) {
                            return
                        }

                        val targetPath =
                            createZipEntryPath(destinationHolder.node.path, item.relativePath)

                        if (item.status == TaskContentStatus.PENDING) {
                            val existingHeader = destZip.getFileHeader(targetPath)
                            val conflictExists =
                                existingHeader != null && !existingHeader.isDirectory
                            if (conflictExists && !handleConflict(item)) {
                                return
                            }
                        }

                        // Remove existing file if replacing
                        if (item.status == TaskContentStatus.REPLACE) {
                            try {
                                destZip.removeFile(targetPath)
                            } catch (e: Exception) {
                                logger.logError(e) // Log but continue
                            }
                        }

                        when (item.status) {
                            TaskContentStatus.PENDING, TaskContentStatus.REPLACE -> {
                                item.status =
                                    if (copyZipEntry(sourceZip, destZip, item, targetPath)) {
                                        TaskContentStatus.SUCCESS
                                    } else {
                                        TaskContentStatus.FAILED
                                    }
                            }

                            else -> { /* Already handled */
                            }
                        }
                    }
                }
            }
            destinationHolder.zipTree.invalidate()
            destinationHolder.zipTree.prepare()
        } catch (e: Exception) {
            throw RuntimeException(globalClass.getString(R.string.failed_to_copy_zip_entries), e)
        }
    }

    private fun copyZipEntry(
        sourceZip: ZipFile,
        destZip: ZipFile,
        item: TaskContentItem,
        targetPath: String
    ): Boolean {
        return try {
            val sourceHolder = item.content as ZipFileHolder
            val params = ZipParameters().apply {
                fileNameInZip = if (sourceHolder.isFile()) targetPath else "$targetPath/"
                isOverrideExistingFilesInZip = true
            }

            if (sourceHolder.isFile()) {
                sourceZip.getInputStream(sourceZip.getFileHeader(sourceHolder.node.path))
                    .use { input ->
                        destZip.addStream(input, params)
                    }
            } else {
                destZip.addStream(ByteArrayInputStream(ByteArray(0)), params)
            }
            true
        } catch (e: Exception) {
            logger.logError(e)
            false
        }
    }

    private fun createZipEntryPath(basePath: String, relativePath: String): String {
        return if (basePath.isEmpty()) {
            relativePath
        } else {
            "$basePath${File.separator}$relativePath"
        }
    }

    private fun getRenamedCopyName(name: String, isFile: Boolean): String {
        if (isFile) {
            val dotIndex = name.lastIndexOf('.')
            return if (dotIndex == -1 || dotIndex == 0) {
                "$name (copy)"
            } else {
                val base = name.substring(0, dotIndex)
                val ext = name.substring(dotIndex) // includes the dot, e.g. ".jpg"
                "$base (copy)$ext"
            }
        } else {
            return "$name (copy)"
        }
    }

    private fun listFilesWithRelativePath(
        basePath: String,
        startFile: ContentHolder,
        renameInSameFolder: Boolean
    ): List<TaskContentItem> {
        val isFile = startFile.isFile()
        val startName = startFile.displayName
        val customName = customTargetNames[startFile.uniquePath]
        val effectiveName = customName ?: startName
        val renamedName = if (renameInSameFolder && customName == null) getRenamedCopyName(effectiveName, isFile) else effectiveName

        if (isFile) {
            return listOf(
                TaskContentItem(
                    content = startFile,
                    relativePath = renamedName,
                    status = TaskContentStatus.PENDING
                )
            )
        }

        return when (startFile) {
            is ShizukuFileHolder -> collectShizukuItems(startFile, renamedName)
            is SafFileHolder -> collectSafItems(startFile, renamedName)

            is LocalFileHolder -> {
                val localItems = if (!deleteSourceFiles) {
                    listLocalFilesPreservingSymlinks(startFile.file)
                } else {
                    startFile.file.listFilesAndEmptyDirs()
                }
                if (localItems.isEmpty() && startFile.isFolder && ShizukuManager.isPrivileged) {
                    collectShizukuItems(ShizukuFileHolder.fromPath(startFile.uniquePath), renamedName)
                } else {
                    localItems.map { file ->
                        val relPath = file.toRelativeString(File(basePath))
                            .orIf(startName) { it.isEmpty() }
                        val adjustedPath = if (renameInSameFolder && customName == null) {
                            if (relPath == startName) {
                                renamedName
                            } else if (relPath.startsWith("$startName/")) {
                                renamedName + relPath.substring(startName.length)
                            } else {
                                relPath
                            }
                        } else if (customName != null) {
                            if (relPath == startName) {
                                customName
                            } else if (relPath.startsWith("$startName/")) {
                                customName + relPath.substring(startName.length)
                            } else {
                                relPath
                            }
                        } else {
                            relPath
                        }
                        TaskContentItem(
                            content = LocalFileHolder(file),
                            relativePath = adjustedPath,
                            status = TaskContentStatus.PENDING,
                            rootFolderName = renamedName
                        )
                    }
                }
            }

            is ZipFileHolder -> {
                startFile.node.listFilesAndEmptyDirs().map { node ->
                    val relPath = node.path.toRelativeString(basePath)
                        .orIf(startName) { it.isEmpty() }
                    val adjustedPath = if (renameInSameFolder && customName == null) {
                        if (relPath == startName) {
                            renamedName
                        } else if (relPath.startsWith("$startName/")) {
                            renamedName + relPath.substring(startName.length)
                        } else {
                            relPath
                        }
                    } else if (customName != null) {
                        if (relPath == startName) {
                            customName
                        } else if (relPath.startsWith("$startName/")) {
                            customName + relPath.substring(startName.length)
                        } else {
                            relPath
                        }
                    } else {
                        relPath
                    }
                    TaskContentItem(
                        content = ZipFileHolder(startFile.zipTree, node),
                        relativePath = adjustedPath,
                        status = TaskContentStatus.PENDING,
                        rootFolderName = renamedName
                    )
                }
            }

            is RemoteFileHolder -> collectRemoteItems(startFile, renamedName)

            is UsbFileHolder -> collectUsbItems(startFile, renamedName)

            else -> emptyList()
        }
    }

    private fun listLocalFilesPreservingSymlinks(root: File): List<File> {
        fun isSymlink(file: File): Boolean = runCatching {
            android.system.OsConstants.S_ISLNK(android.system.Os.lstat(file.absolutePath).st_mode)
        }.getOrDefault(false)

        if (isSymlink(root)) return listOf(root)
        if (!root.isDirectory) return root.listFilesAndEmptyDirs()

        val result = mutableListOf<File>()
        val queue = ArrayDeque<File>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val dir = queue.removeFirst()
            val children = dir.listFiles() ?: continue
            if (children.isEmpty()) {
                result.add(dir)
                continue
            }
            for (child in children) {
                when {
                    isSymlink(child) -> result.add(child)
                    child.isFile -> result.add(child)
                    child.isDirectory -> queue.add(child)
                }
            }
        }
        return result
    }

    private fun collectShizukuItems(
        start: ShizukuFileHolder,
        relativeRoot: String
    ): List<TaskContentItem> {
        val result = mutableListOf<TaskContentItem>()
        fun walk(holder: ShizukuFileHolder, relative: String) {
            result.add(
                TaskContentItem(
                    content = holder,
                    relativePath = relative,
                    status = TaskContentStatus.PENDING,
                    rootFolderName = relativeRoot
                )
            )
            if (holder.isFolder) {
                val children = ShizukuManager.listFiles(holder.uniquePath)
                children.forEach { child ->
                    val childHolder = ShizukuFileHolder(child, parentHolder = holder)
                    val childRel = if (relative.isEmpty()) child.name else "$relative/${child.name}"
                    walk(childHolder, childRel)
                }
            }
        }
        walk(start, relativeRoot)
        return result
    }

    private fun copyShizukuFiles(sourcePath: String, destinationHolder: ShizukuFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            val source = item.content as ShizukuFileHolder
            val destPath = if (destinationHolder.uniquePath == "/") "/${item.relativePath}" else "${destinationHolder.uniquePath}/${item.relativePath}"

            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = !source.isFolder && ShizukuManager.exists(destPath)
                if (conflictExists && !handleConflict(item)) return
            }

            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE -> {
                    item.status = try {
                        if (source.isFolder) {
                            ShizukuManager.createDirectory(destPath)
                        } else {
                            val parentDir = destPath.substringBeforeLast("/")
                            if (parentDir.isNotEmpty()) ShizukuManager.createDirectory(parentDir)
                            if (deleteSourceFiles) {
                                ShizukuManager.rename(source.uniquePath, destPath)
                            } else {
                                ShizukuManager.copy(source.uniquePath, destPath)
                            }
                        }
                        TaskContentStatus.SUCCESS
                    } catch (e: Exception) {
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun copyShizukuToLocalFiles(sourcePath: String, destinationHolder: LocalFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        val destRequiresSaf = com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destinationHolder.file)
        if (destRequiresSaf && !com.techflyers.compose.file.explorer.saf.SafStorageManager.ensureSafGrantBlocking(destinationHolder.file)) {
            markAsFailed(
                com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                    targetFile = destinationHolder.file
                )
            )
            return
        }

        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            val source = item.content as ShizukuFileHolder
            val destinationFile = File(destinationHolder.file, item.relativePath)

            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = destinationFile.exists() && destinationFile.isFile
                if (conflictExists && !handleConflict(item)) return
            }

            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE -> {
                    item.status = try {
                        if (source.isFolder) {
                            val created = if (destRequiresSaf) {
                                com.techflyers.compose.file.explorer.saf.SafStorageManager.mkdirs(destinationFile, promptIfNeeded = true)
                            } else {
                                destinationFile.mkdirs() || destinationFile.exists()
                            }
                            if (created) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                        } else {
                            if (destRequiresSaf) {
                                val temp = File(globalClass.cleanOnExitDir.file, "shizuku_local_${UUID.randomUUID()}")
                                try {
                                    ShizukuManager.copyToLocal(source.uniquePath, temp)
                                    val copied = com.techflyers.compose.file.explorer.saf.SafStorageManager.copyFromLocal(
                                        source = temp,
                                        destination = destinationFile,
                                        overwrite = true,
                                        promptIfNeeded = true
                                    )
                                    if (copied) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                                } finally {
                                    temp.delete()
                                }
                            } else {
                                destinationFile.parentFile?.mkdirs()
                                ShizukuManager.copyToLocal(source.uniquePath, destinationFile)
                                TaskContentStatus.SUCCESS
                            }
                        }
                    } catch (e: Exception) {
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun copyLocalToShizukuFiles(sourcePath: String, destinationHolder: ShizukuFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            val source = item.content as LocalFileHolder
            val destPath = if (destinationHolder.uniquePath == "/") "/${item.relativePath}" else "${destinationHolder.uniquePath}/${item.relativePath}"

            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = !source.isFolder && ShizukuManager.exists(destPath)
                if (conflictExists && !handleConflict(item)) return
            }

            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE -> {
                    item.status = try {
                        if (source.isFolder) {
                            ShizukuManager.createDirectory(destPath)
                        } else {
                            val parentDir = destPath.substringBeforeLast("/")
                            if (parentDir.isNotEmpty()) ShizukuManager.createDirectory(parentDir)
                            ShizukuManager.copyFromLocal(source.file, destPath)
                        }
                        TaskContentStatus.SUCCESS
                    } catch (e: Exception) {
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun collectRemoteItems(
        start: RemoteFileHolder,
        relativeRoot: String
    ): List<TaskContentItem> {
        val result = mutableListOf<TaskContentItem>()
        fun walk(holder: RemoteFileHolder, relative: String) {
            result.add(
                TaskContentItem(
                    content = holder,
                    relativePath = relative,
                    status = TaskContentStatus.PENDING,
                    rootFolderName = relativeRoot
                )
            )
            if (holder.isFolder) {
                val children = try {
                    holder.client.listDirectory(holder.remotePath)
                } catch (e: Exception) {
                    logger.logError(e)
                    emptyList()
                }
                children.forEach { child ->
                    val childHolder = RemoteFileHolder(
                        connection = holder.connection,
                        remotePath = child.path,
                        item = child
                    )
                    val childRel = if (relative.isEmpty()) child.name else "$relative/${child.name}"
                    walk(childHolder, childRel)
                }
            }
        }
        walk(start, relativeRoot)
        return result
    }

    private fun copyLocalFilesToRemote(sourcePath: String, destinationHolder: RemoteFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        val client = destinationHolder.client
        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            var destPath = RemotePaths.join(destinationHolder.remotePath, item.relativePath)
            val sourceFile = (item.content as LocalFileHolder).file
            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = !sourceFile.isDirectory && client.exists(destPath)
                if (conflictExists && !handleConflict(item)) return
            }
            if (item.status == TaskContentStatus.AUTO_RENAME && client.exists(destPath)) {
                destPath = getUniqueRemotePath(client, destPath)
            }
            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE, TaskContentStatus.AUTO_RENAME -> {
                    item.status = try {
                        if (sourceFile.isDirectory) {
                            client.ensureDirectory(destPath)
                        } else {
                            if (item.status == TaskContentStatus.REPLACE && client.exists(destPath)) {
                                client.delete(destPath, false)
                            }
                            client.ensureDirectory(RemotePaths.parent(destPath) ?: destinationHolder.remotePath)
                            client.uploadFile(sourceFile.absolutePath, destPath) { byteProgress ->
                                val base = (index.toFloat() / pendingFiles.size)
                                val span = 1f / pendingFiles.size
                                progressMonitor.progress = (base + (span * byteProgress.toFloat())).coerceIn(0f, 1f)
                            }
                        }
                        TaskContentStatus.SUCCESS
                    } catch (e: Exception) {
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun copyRemoteFilesToLocal(sourcePath: String, destinationHolder: LocalFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        val destRequiresSaf = com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destinationHolder.file)
        if (destRequiresSaf && !com.techflyers.compose.file.explorer.saf.SafStorageManager.ensureSafGrantBlocking(destinationHolder.file)) {
            markAsFailed(
                com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                    targetFile = destinationHolder.file
                )
            )
            return
        }

        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            val source = item.content as RemoteFileHolder
            var destinationFile = File(destinationHolder.file, item.relativePath)
            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = destinationFile.exists() && destinationFile.isFile
                if (conflictExists && !handleConflict(item)) return
            }
            if (item.status == TaskContentStatus.AUTO_RENAME && destinationFile.exists()) {
                destinationFile = getUniqueLocalFile(destinationFile)
            }
            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE, TaskContentStatus.AUTO_RENAME -> {
                    item.status = try {
                        if (source.isFolder) {
                            val created = if (destRequiresSaf) {
                                com.techflyers.compose.file.explorer.saf.SafStorageManager.mkdirs(destinationFile, promptIfNeeded = true)
                            } else {
                                destinationFile.mkdirs() || destinationFile.exists()
                            }
                            if (created) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                        } else {
                            if (destRequiresSaf) {
                                val temp = File(globalClass.cleanOnExitDir.file, "remote_local_${UUID.randomUUID()}")
                                try {
                                    source.client.downloadFile(
                                        source.remotePath,
                                        temp.absolutePath
                                    ) { byteProgress ->
                                        val base = (index.toFloat() / pendingFiles.size)
                                        val span = 1f / pendingFiles.size
                                        progressMonitor.progress = (base + (span * byteProgress.toFloat())).coerceIn(0f, 1f)
                                    }
                                    val copied = com.techflyers.compose.file.explorer.saf.SafStorageManager.copyFromLocal(
                                        source = temp,
                                        destination = destinationFile,
                                        overwrite = true,
                                        promptIfNeeded = true
                                    )
                                    if (copied) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                                } finally {
                                    temp.delete()
                                }
                            } else {
                                destinationFile.parentFile?.mkdirs()
                                source.client.downloadFile(
                                    source.remotePath,
                                    destinationFile.absolutePath
                                ) { byteProgress ->
                                    val base = (index.toFloat() / pendingFiles.size)
                                    val span = 1f / pendingFiles.size
                                    progressMonitor.progress = (base + (span * byteProgress.toFloat())).coerceIn(0f, 1f)
                                }
                                TaskContentStatus.SUCCESS
                            }
                        }
                    } catch (e: Exception) {
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun copyRemoteFilesToRemote(sourcePath: String, destinationHolder: RemoteFileHolder) {
        val sample = sourceFiles.first() as RemoteFileHolder
        val sameServer = sample.connection.id == destinationHolder.connection.id

        if (sameServer && deleteSourceFiles) {
            moveRemoteServerSide(destinationHolder)
            return
        }

        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        val destClient = destinationHolder.client
        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            val source = item.content as RemoteFileHolder
            var destPath = RemotePaths.join(destinationHolder.remotePath, item.relativePath)
            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = !source.isFolder && destClient.exists(destPath)
                if (conflictExists && !handleConflict(item)) return
            }
            if (item.status == TaskContentStatus.AUTO_RENAME && destClient.exists(destPath)) {
                destPath = getUniqueRemotePath(destClient, destPath)
            }
            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE, TaskContentStatus.AUTO_RENAME -> {
                    item.status = try {
                        if (source.isFolder) {
                            destClient.ensureDirectory(destPath)
                        } else {
                            if (item.status == TaskContentStatus.REPLACE && destClient.exists(destPath)) {
                                destClient.delete(destPath, false)
                            }
                            destClient.ensureDirectory(
                                RemotePaths.parent(destPath) ?: destinationHolder.remotePath
                            )
                            val temp = File(
                                globalClass.cleanOnExitDir.file,
                                "remote-copy-${UUID.randomUUID()}"
                            )
                            try {
                                source.client.downloadFile(source.remotePath, temp.absolutePath) { byteProgress ->
                                    val base = (index.toFloat() / pendingFiles.size)
                                    val span = 0.5f / pendingFiles.size
                                    progressMonitor.progress = (base + (span * byteProgress.toFloat())).coerceIn(0f, 1f)
                                }
                                destClient.uploadFile(temp.absolutePath, destPath) { byteProgress ->
                                    val base = (index.toFloat() / pendingFiles.size) + (0.5f / pendingFiles.size)
                                    val span = 0.5f / pendingFiles.size
                                    progressMonitor.progress = (base + (span * byteProgress.toFloat())).coerceIn(0f, 1f)
                                }
                            } finally {
                                temp.delete()
                            }
                        }
                        TaskContentStatus.SUCCESS
                    } catch (e: Exception) {
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun moveRemoteServerSide(destinationHolder: RemoteFileHolder) {
        skippedSourceDeletion = true
        val destClient = destinationHolder.client
        if (pendingFiles.isEmpty()) {
            sourceFiles.forEach { source ->
                pendingFiles.add(
                    TaskContentItem(
                        content = source,
                        relativePath = customTargetNames[source.uniquePath] ?: source.displayName,
                        status = TaskContentStatus.PENDING
                    )
                )
            }
        }

        progressMonitor.apply {
            totalContent = pendingFiles.size
            processName = globalClass.resources.getString(R.string.moving)
        }

        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            val source = item.content as RemoteFileHolder
            val destPath = RemotePaths.join(destinationHolder.remotePath, item.relativePath)
            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = destClient.exists(destPath) && !source.isFolder
                if (conflictExists && !handleConflict(item)) return
            }
            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE -> {
                    item.status = try {
                        if (item.status == TaskContentStatus.REPLACE && destClient.exists(destPath)) {
                            destClient.deleteRecursive(destPath, source.isFolder)
                        }
                        destClient.rename(source.remotePath, destPath)
                        TaskContentStatus.SUCCESS
                    } catch (e: Exception) {
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun copyZipFilesToRemote(sourcePath: String, destinationHolder: RemoteFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        val firstHolder = sourceFiles.first() as ZipFileHolder
        val zipTree = firstHolder.zipTree
        val sourceFile = zipTree.source.file
        val archivePath = zipTree.archivePathForNative
        val isNative = ArchiveManager.isNativeArchivePath(sourceFile.name) ||
                ArchiveManager.isNativeArchive(sourceFile.extension)
        val destClient = destinationHolder.client

        try {
            if (isNative) {
                // Check conflicts first
                pendingFiles.forEachIndexed { index, item ->
                    if (!prepareItem(index, item)) return
                    val sourceHolder = item.content as ZipFileHolder
                    val destPath = RemotePaths.join(destinationHolder.remotePath, item.relativePath)
                    if (item.status == TaskContentStatus.PENDING) {
                        val conflictExists = sourceHolder.isFile() && destClient.exists(destPath)
                        if (conflictExists && !handleConflict(item)) return
                    }
                }

                val activeItems = pendingFiles.filter {
                    it.status == TaskContentStatus.PENDING || it.status == TaskContentStatus.REPLACE
                }

                if (activeItems.isNotEmpty()) {
                    val pathsToExtract = activeItems
                        .map { (it.content as ZipFileHolder).node.path }
                        .distinct()

                    val tempExtractDir = File(
                        globalClass.cleanOnExitDir.file,
                        "zip-remote-${UUID.randomUUID()}"
                    ).apply { mkdirs() }

                    try {
                        runBlocking {
                            ArchiveManager.extractMembers(
                                archivePath = archivePath,
                                internalPaths = pathsToExtract,
                                destinationDir = tempExtractDir.absolutePath,
                                password = zipTree.password
                            )
                        }

                        activeItems.forEachIndexed { index, item ->
                            if (aborted) {
                                progressMonitor.status = TaskStatus.PAUSED
                                return
                            }
                            val sourceHolder = item.content as ZipFileHolder
                            val destPath = RemotePaths.join(destinationHolder.remotePath, item.relativePath)
                            updateProgress(index, sourceHolder.displayName)

                            item.status = try {
                                if (sourceHolder.isFolder) {
                                    destClient.ensureDirectory(destPath)
                                    TaskContentStatus.SUCCESS
                                } else {
                                    destClient.ensureDirectory(
                                        RemotePaths.parent(destPath) ?: destinationHolder.remotePath
                                    )
                                    val extractedFile = File(tempExtractDir, sourceHolder.node.path)
                                    if (extractedFile.exists()) {
                                        destClient.uploadFile(extractedFile.absolutePath, destPath) {}
                                        TaskContentStatus.SUCCESS
                                    } else {
                                        TaskContentStatus.FAILED
                                    }
                                }
                            } catch (e: Exception) {
                                logger.logError(e)
                                TaskContentStatus.FAILED
                            }
                        }
                    } finally {
                        tempExtractDir.deleteRecursively()
                    }
                }
            } else {
                ZipFile(sourceFile).use { sourceZip ->
                    pendingFiles.forEachIndexed { index, item ->
                        if (!prepareItem(index, item)) return
                        val sourceHolder = item.content as ZipFileHolder
                        val destPath = RemotePaths.join(destinationHolder.remotePath, item.relativePath)
                        if (item.status == TaskContentStatus.PENDING) {
                            val conflictExists = sourceHolder.isFile() && destClient.exists(destPath)
                            if (conflictExists && !handleConflict(item)) return
                        }
                        when (item.status) {
                            TaskContentStatus.PENDING, TaskContentStatus.REPLACE -> {
                                item.status = try {
                                    if (sourceHolder.isFolder) {
                                        destClient.ensureDirectory(destPath)
                                    } else {
                                        destClient.ensureDirectory(
                                            RemotePaths.parent(destPath) ?: destinationHolder.remotePath
                                        )
                                        val temp = File(
                                            globalClass.cleanOnExitDir.file,
                                            "zip-remote-${UUID.randomUUID()}"
                                        )
                                        try {
                                            temp.parentFile?.mkdirs()
                                            sourceZip.getInputStream(
                                                sourceZip.getFileHeader(sourceHolder.node.path)
                                            ).use { input ->
                                                temp.outputStream().use { output -> input.copyTo(output) }
                                            }
                                            destClient.uploadFile(temp.absolutePath, destPath) {}
                                        } finally {
                                            temp.delete()
                                        }
                                    }
                                    TaskContentStatus.SUCCESS
                                } catch (e: Exception) {
                                    logger.logError(e)
                                    TaskContentStatus.FAILED
                                }
                            }
                            else -> {}
                        }
                    }
                }
            }
        } catch (e: Exception) {
            throw RuntimeException(globalClass.getString(R.string.failed_to_extract_files_from_zip), e)
        }
    }

    private fun copyRemoteFilesToZip(sourcePath: String, destinationHolder: ZipFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        try {
            ZipFile(destinationHolder.zipTree.source.file).use { targetZipFile ->
                pendingFiles.forEachIndexed { index, item ->
                    if (!prepareItem(index, item)) return
                    val source = item.content as RemoteFileHolder
                    val targetPath = createZipEntryPath(destinationHolder.node.path, item.relativePath)
                    if (item.status == TaskContentStatus.PENDING) {
                        val existingHeader = targetZipFile.getFileHeader(targetPath)
                        val conflictExists = existingHeader != null && !existingHeader.isDirectory
                        if (conflictExists && !handleConflict(item)) return
                    }
                    when (item.status) {
                        TaskContentStatus.PENDING, TaskContentStatus.REPLACE -> {
                            item.status = try {
                                val params = ZipParameters().apply {
                                    isOverrideExistingFilesInZip = item.status == TaskContentStatus.REPLACE
                                    fileNameInZip = if (source.isFolder) "$targetPath/" else targetPath
                                }
                                if (source.isFolder) {
                                    targetZipFile.addStream(ByteArrayInputStream(ByteArray(0)), params)
                                } else {
                                    val temp = File(
                                        globalClass.cleanOnExitDir.file,
                                        "remote-zip-${UUID.randomUUID()}"
                                    )
                                    try {
                                        source.client.downloadFile(source.remotePath, temp.absolutePath) {}
                                        targetZipFile.addFile(temp, params)
                                    } finally {
                                        temp.delete()
                                    }
                                }
                                TaskContentStatus.SUCCESS
                            } catch (e: Exception) {
                                logger.logError(e)
                                TaskContentStatus.FAILED
                            }
                        }
                        else -> {}
                    }
                }
            }
            destinationHolder.zipTree.invalidate()
            destinationHolder.zipTree.prepare()
        } catch (e: Exception) {
            throw RuntimeException(globalClass.getString(R.string.failed_to_copy_files_to_zip), e)
        }
    }

    private fun joinUsbPath(base: String, relative: String): String {
        val cleanBase = UsbPartitionVolume.normalizeUsbPath(base)
        val cleanRel = relative.trim('/').replace('\\', '/')
        if (cleanRel.isEmpty()) return cleanBase
        return if (cleanBase == "/") "/$cleanRel" else "$cleanBase/$cleanRel"
    }

    private fun getUniqueUsbPath(vol: UsbPartitionVolume, usbPath: String): String {
        if (!vol.exists(usbPath)) return usbPath
        val parent = usbPath.substringBeforeLast('/', "").ifEmpty { "/" }
        val name = usbPath.substringAfterLast('/')
        val nameWithoutExt = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) ".${name.substringAfterLast('.')}" else ""
        var counter = 1
        var candidate = joinUsbPath(parent, "$nameWithoutExt ($counter)$ext")
        while (vol.exists(candidate)) {
            counter++
            candidate = joinUsbPath(parent, "$nameWithoutExt ($counter)$ext")
        }
        return candidate
    }

    private fun collectUsbItems(
        start: UsbFileHolder,
        relativeRoot: String
    ): List<TaskContentItem> {
        val result = mutableListOf<TaskContentItem>()
        fun walk(holder: UsbFileHolder, relative: String) {
            result.add(
                TaskContentItem(
                    content = holder,
                    relativePath = relative,
                    status = TaskContentStatus.PENDING,
                    rootFolderName = relativeRoot
                )
            )
            if (holder.isFolder) {
                holder.volume.listDir(holder.usbPath).forEach { entry ->
                    val childPath = joinUsbPath(holder.usbPath, entry.name)
                    val childHolder = UsbFileHolder(
                        volume = holder.volume,
                        rawPath = childPath,
                        cachedIsDir = entry.isDirectory,
                        cachedSize = entry.size,
                        cachedLastModified = entry.lastModifiedMs,
                        cachedIsHidden = entry.isHidden
                    )
                    val childRel = if (relative.isEmpty()) entry.name else "$relative/${entry.name}"
                    walk(childHolder, childRel)
                }
            }
        }
        walk(start, relativeRoot)
        return result
    }

    private fun checkUsbWritable(vol: UsbPartitionVolume): Boolean {
        if (!vol.isMounted) {
            markAsFailed("USB drive is disconnected")
            return false
        }
        if (vol.isReadOnly) {
            markAsFailed("USB drive (${vol.fileSystemType.displayName}) is mounted read-only")
            return false
        }
        return true
    }

    private fun copyToUsbFiles(sourcePath: String, destinationHolder: UsbFileHolder) {
        if (!checkUsbWritable(destinationHolder.volume)) return
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        val destVol = destinationHolder.volume
        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            val source = item.content
            var destPath = joinUsbPath(destinationHolder.usbPath, item.relativePath)

            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = !source.isFolder && destVol.exists(destPath)
                if (conflictExists && !handleConflict(item)) return
            }
            if (item.status == TaskContentStatus.AUTO_RENAME && destVol.exists(destPath)) {
                destPath = getUniqueUsbPath(destVol, destPath)
            }
            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE, TaskContentStatus.AUTO_RENAME -> {
                    item.status = try {
                        if (source.isFolder) {
                            if (destVol.mkdirs(destPath)) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                        } else {
                            if (item.status == TaskContentStatus.REPLACE && destVol.exists(destPath)) {
                                destVol.deleteRecursive(destPath)
                            }
                            val totalBytes = source.size.coerceAtLeast(1L)
                            val base = index.toFloat() / pendingFiles.size
                            val span = 1f / pendingFiles.size
                            val ok = when (source) {
                                is LocalFileHolder -> {
                                    source.file.inputStream().use { inp ->
                                        destVol.writeFromStream(
                                            path = destPath,
                                            input = inp,
                                            overwrite = true,
                                            isAborted = { aborted },
                                            onBytesWritten = { written ->
                                                val frac = (written.toFloat() / totalBytes).coerceIn(0f, 1f)
                                                progressMonitor.progress = (base + span * frac).coerceIn(0f, 1f)
                                            }
                                        )
                                    }
                                }
                                is RemoteFileHolder -> {
                                    val temp = source.downloadToCache()
                                    try {
                                        temp.file.inputStream().use { inp ->
                                            destVol.writeFromStream(
                                                path = destPath,
                                                input = inp,
                                                overwrite = true,
                                                isAborted = { aborted },
                                                onBytesWritten = { written ->
                                                    val frac = (written.toFloat() / totalBytes).coerceIn(0f, 1f)
                                                    progressMonitor.progress = (base + span * frac).coerceIn(0f, 1f)
                                                }
                                            )
                                        }
                                    } finally {
                                        temp.file.delete()
                                    }
                                }
                                is ShizukuFileHolder -> {
                                    val temp = File(globalClass.cleanOnExitDir.file, "shizuku_usb_${UUID.randomUUID()}")
                                    try {
                                        ShizukuManager.copyToLocal(source.uniquePath, temp)
                                        temp.inputStream().use { inp ->
                                            destVol.writeFromStream(
                                                path = destPath,
                                                input = inp,
                                                overwrite = true,
                                                isAborted = { aborted }
                                            )
                                        }
                                    } finally {
                                        temp.delete()
                                    }
                                }
                                else -> false
                            }
                            if (ok) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                        }
                    } catch (e: Exception) {
                        lastOperationException = e
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun copyUsbFilesToLocal(sourcePath: String, destinationHolder: LocalFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        val destRequiresSaf = com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destinationHolder.file)
        if (destRequiresSaf && !com.techflyers.compose.file.explorer.saf.SafStorageManager.ensureSafGrantBlocking(destinationHolder.file)) {
            markAsFailed(
                com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                    targetFile = destinationHolder.file
                )
            )
            return
        }

        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            val source = item.content as UsbFileHolder
            var destinationFile = File(destinationHolder.file, item.relativePath)

            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = destinationFile.exists() && destinationFile.isFile
                if (conflictExists && !handleConflict(item)) return
            }
            if (item.status == TaskContentStatus.AUTO_RENAME && destinationFile.exists()) {
                destinationFile = getUniqueLocalFile(destinationFile)
            }
            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE, TaskContentStatus.AUTO_RENAME -> {
                    item.status = try {
                        if (source.isFolder) {
                            val created = if (destRequiresSaf) {
                                com.techflyers.compose.file.explorer.saf.SafStorageManager.mkdirs(destinationFile, promptIfNeeded = true)
                            } else {
                                destinationFile.mkdirs() || destinationFile.exists()
                            }
                            if (created) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                        } else {
                            val totalBytes = source.size.coerceAtLeast(1L)
                            val base = index.toFloat() / pendingFiles.size
                            val span = 1f / pendingFiles.size
                            if (destRequiresSaf) {
                                val temp = File(globalClass.cleanOnExitDir.file, "usb_local_${UUID.randomUUID()}")
                                try {
                                    val readOk = source.volume.copyToLocalFile(
                                        srcPath = source.usbPath,
                                        destFile = temp,
                                        isAborted = { aborted },
                                        onBytesCopied = { copied ->
                                            val frac = (copied.toFloat() / totalBytes).coerceIn(0f, 1f)
                                            progressMonitor.progress = (base + span * frac).coerceIn(0f, 1f)
                                        }
                                    )
                                    val copied = readOk && com.techflyers.compose.file.explorer.saf.SafStorageManager.copyFromLocal(
                                        source = temp,
                                        destination = destinationFile,
                                        overwrite = true,
                                        promptIfNeeded = true
                                    )
                                    if (copied) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                                } finally {
                                    temp.delete()
                                }
                            } else {
                                val ok = source.volume.copyToLocalFile(
                                    srcPath = source.usbPath,
                                    destFile = destinationFile,
                                    isAborted = { aborted },
                                    onBytesCopied = { copied ->
                                        val frac = (copied.toFloat() / totalBytes).coerceIn(0f, 1f)
                                        progressMonitor.progress = (base + span * frac).coerceIn(0f, 1f)
                                    }
                                )
                                if (ok && source.lastModified > 0L) {
                                    runCatching { destinationFile.setLastModified(source.lastModified) }
                                }
                                if (ok) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                            }
                        }
                    } catch (e: Exception) {
                        lastOperationException = e
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun copyUsbFilesToUsb(sourcePath: String, destinationHolder: UsbFileHolder) {
        if (!checkUsbWritable(destinationHolder.volume)) return
        val sample = sourceFiles.first() as UsbFileHolder
        val sameVolume = sample.volume.volumeId == destinationHolder.volume.volumeId
        if (sameVolume && deleteSourceFiles) {
            moveUsbSameVolume(destinationHolder)
            return
        }

        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        val destVol = destinationHolder.volume
        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            val source = item.content as UsbFileHolder
            var destPath = joinUsbPath(destinationHolder.usbPath, item.relativePath)

            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = !source.isFolder && destVol.exists(destPath)
                if (conflictExists && !handleConflict(item)) return
            }
            if (item.status == TaskContentStatus.AUTO_RENAME && destVol.exists(destPath)) {
                destPath = getUniqueUsbPath(destVol, destPath)
            }
            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE, TaskContentStatus.AUTO_RENAME -> {
                    item.status = try {
                        if (source.isFolder) {
                            if (destVol.mkdirs(destPath)) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                        } else {
                            if (item.status == TaskContentStatus.REPLACE && destVol.exists(destPath)) {
                                destVol.deleteRecursive(destPath)
                            }
                            val totalBytes = source.size.coerceAtLeast(1L)
                            val base = index.toFloat() / pendingFiles.size
                            val span = 1f / pendingFiles.size
                            val temp = File(globalClass.cleanOnExitDir.file, "usb_usb_${UUID.randomUUID()}")
                            try {
                                val readOk = source.volume.copyToLocalFile(
                                    srcPath = source.usbPath,
                                    destFile = temp,
                                    isAborted = { aborted },
                                    onBytesCopied = { copied ->
                                        val frac = (copied.toFloat() / totalBytes).coerceIn(0f, 1f)
                                        progressMonitor.progress = (base + span * 0.5f * frac).coerceIn(0f, 1f)
                                    }
                                )
                                val ok = readOk && temp.inputStream().use { inp ->
                                    destVol.writeFromStream(
                                        path = destPath,
                                        input = inp,
                                        overwrite = true,
                                        isAborted = { aborted },
                                        onBytesWritten = { written ->
                                            val frac = (written.toFloat() / totalBytes).coerceIn(0f, 1f)
                                            progressMonitor.progress = (base + span * (0.5f + 0.5f * frac)).coerceIn(0f, 1f)
                                        }
                                    )
                                }
                                if (ok) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                            } finally {
                                temp.delete()
                            }
                        }
                    } catch (e: Exception) {
                        lastOperationException = e
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun moveUsbSameVolume(destinationHolder: UsbFileHolder) {
        skippedSourceDeletion = true
        val destVol = destinationHolder.volume
        var hasInvalidNesting = false
        if (pendingFiles.isEmpty()) {
            sourceFiles.forEach { source ->
                val usbSource = source as UsbFileHolder
                val srcPath = usbSource.usbPath
                val dstDir = destinationHolder.usbPath
                if (usbSource.isFolder && (dstDir == srcPath || dstDir.startsWith("$srcPath/"))) {
                    hasInvalidNesting = true
                } else {
                    pendingFiles.add(
                        TaskContentItem(
                            content = source,
                            relativePath = customTargetNames[source.uniquePath] ?: source.displayName,
                            status = TaskContentStatus.PENDING
                        )
                    )
                }
            }
            if (hasInvalidNesting) {
                markAsFailed(globalClass.getString(R.string.some_files_are_moved_into_their_subdirectories_those_will_be_excluded))
                return
            }
        }

        progressMonitor.apply {
            totalContent = pendingFiles.size
            processName = globalClass.resources.getString(R.string.moving)
        }

        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            val source = item.content as UsbFileHolder
            var destPath = joinUsbPath(destinationHolder.usbPath, item.relativePath)
            if (source.usbPath == destPath) {
                item.status = TaskContentStatus.SUCCESS
                return@forEachIndexed
            }
            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = destVol.exists(destPath) && !source.isFolder
                if (conflictExists && !handleConflict(item)) return
            }
            if (item.status == TaskContentStatus.AUTO_RENAME && destVol.exists(destPath)) {
                destPath = getUniqueUsbPath(destVol, destPath)
            }
            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE, TaskContentStatus.AUTO_RENAME -> {
                    item.status = try {
                        if (item.status == TaskContentStatus.REPLACE && destVol.exists(destPath)) {
                            destVol.deleteRecursive(destPath)
                        }
                        if (destVol.rename(source.usbPath, destPath)) {
                            destVol.sync()
                            TaskContentStatus.SUCCESS
                        } else {
                            TaskContentStatus.FAILED
                        }
                    } catch (e: Exception) {
                        lastOperationException = e
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun copyZipFilesToUsb(sourcePath: String, destinationHolder: UsbFileHolder) {
        if (!checkUsbWritable(destinationHolder.volume)) return
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        val firstHolder = sourceFiles.first() as ZipFileHolder
        val zipTree = firstHolder.zipTree
        val sourceFile = zipTree.source.file
        val destVol = destinationHolder.volume
        val tempExtractDir = File(globalClass.cleanOnExitDir.file, "zip-usb-${UUID.randomUUID()}").apply { mkdirs() }

        try {
            pendingFiles.forEachIndexed { index, item ->
                if (!prepareItem(index, item)) return
                val sourceHolder = item.content as ZipFileHolder
                val destPath = joinUsbPath(destinationHolder.usbPath, item.relativePath)
                if (item.status == TaskContentStatus.PENDING) {
                    val conflictExists = sourceHolder.isFile() && destVol.exists(destPath)
                    if (conflictExists && !handleConflict(item)) return
                }
            }

            val activeItems = pendingFiles.filter {
                it.status == TaskContentStatus.PENDING ||
                    it.status == TaskContentStatus.REPLACE ||
                    it.status == TaskContentStatus.AUTO_RENAME
            }
            if (activeItems.isNotEmpty()) {
                val isNative = ArchiveManager.isNativeArchivePath(sourceFile.name) ||
                    ArchiveManager.isNativeArchive(sourceFile.extension)
                if (isNative) {
                    runBlocking {
                        ArchiveManager.extractMembers(
                            archivePath = zipTree.archivePathForNative,
                            internalPaths = activeItems.map { (it.content as ZipFileHolder).node.path }.distinct(),
                            destinationDir = tempExtractDir.absolutePath,
                            password = zipTree.password
                        )
                    }
                } else {
                    val pwd = zipTree.password
                    val zf = if (pwd.isNullOrEmpty()) ZipFile(sourceFile) else ZipFile(sourceFile, pwd.toCharArray())
                    zf.use { zip ->
                        for (item in activeItems) {
                            val holder = item.content as ZipFileHolder
                            if (!holder.isFolder) {
                                zip.extractFile(holder.node.path, tempExtractDir.absolutePath)
                            }
                        }
                    }
                }

                activeItems.forEachIndexed { index, item ->
                    if (aborted) {
                        progressMonitor.status = TaskStatus.PAUSED
                        return
                    }
                    val sourceHolder = item.content as ZipFileHolder
                    var destPath = joinUsbPath(destinationHolder.usbPath, item.relativePath)
                    if (item.status == TaskContentStatus.AUTO_RENAME && destVol.exists(destPath)) {
                        destPath = getUniqueUsbPath(destVol, destPath)
                    }
                    updateProgress(index, sourceHolder.displayName)
                    item.status = try {
                        if (sourceHolder.isFolder) {
                            if (destVol.mkdirs(destPath)) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                        } else {
                            if (item.status == TaskContentStatus.REPLACE && destVol.exists(destPath)) {
                                destVol.deleteRecursive(destPath)
                            }
                            val extracted = File(tempExtractDir, sourceHolder.node.path)
                            if (extracted.exists()) {
                                val ok = extracted.inputStream().use { inp ->
                                    destVol.writeFromStream(destPath, inp, overwrite = true, isAborted = { aborted })
                                }
                                if (ok) TaskContentStatus.SUCCESS else TaskContentStatus.FAILED
                            } else {
                                TaskContentStatus.FAILED
                            }
                        }
                    } catch (e: Exception) {
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
            }
        } finally {
            tempExtractDir.deleteRecursively()
        }
    }

    private fun copyUsbFilesToZip(sourcePath: String, destinationHolder: ZipFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        try {
            ZipFile(destinationHolder.zipTree.source.file).use { targetZipFile ->
                pendingFiles.forEachIndexed { index, item ->
                    if (!prepareItem(index, item)) return
                    val source = item.content as UsbFileHolder
                    val targetPath = createZipEntryPath(destinationHolder.node.path, item.relativePath)
                    if (item.status == TaskContentStatus.PENDING) {
                        val existingHeader = targetZipFile.getFileHeader(targetPath)
                        val conflictExists = existingHeader != null && !existingHeader.isDirectory
                        if (conflictExists && !handleConflict(item)) return
                    }
                    when (item.status) {
                        TaskContentStatus.PENDING, TaskContentStatus.REPLACE -> {
                            item.status = try {
                                val params = ZipParameters().apply {
                                    isOverrideExistingFilesInZip = item.status == TaskContentStatus.REPLACE
                                    fileNameInZip = if (source.isFolder) "$targetPath/" else targetPath
                                }
                                if (source.isFolder) {
                                    targetZipFile.addStream(ByteArrayInputStream(ByteArray(0)), params)
                                    TaskContentStatus.SUCCESS
                                } else {
                                    val temp = File(globalClass.cleanOnExitDir.file, "usb-zip-${UUID.randomUUID()}")
                                    try {
                                        val readOk = source.volume.copyToLocalFile(source.usbPath, temp, isAborted = { aborted })
                                        if (readOk) {
                                            targetZipFile.addFile(temp, params)
                                            TaskContentStatus.SUCCESS
                                        } else {
                                            TaskContentStatus.FAILED
                                        }
                                    } finally {
                                        temp.delete()
                                    }
                                }
                            } catch (e: Exception) {
                                logger.logError(e)
                                TaskContentStatus.FAILED
                            }
                        }
                        else -> {}
                    }
                }
            }
            destinationHolder.zipTree.invalidate()
            destinationHolder.zipTree.prepare()
        } catch (e: Exception) {
            throw RuntimeException(globalClass.getString(R.string.failed_to_copy_files_to_zip), e)
        }
    }

    private fun copyUsbFilesToRemote(sourcePath: String, destinationHolder: RemoteFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        val client = destinationHolder.client
        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            val source = item.content as UsbFileHolder
            var destPath = RemotePaths.join(destinationHolder.remotePath, item.relativePath)
            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = !source.isFolder && client.exists(destPath)
                if (conflictExists && !handleConflict(item)) return
            }
            if (item.status == TaskContentStatus.AUTO_RENAME && client.exists(destPath)) {
                destPath = getUniqueRemotePath(client, destPath)
            }
            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE, TaskContentStatus.AUTO_RENAME -> {
                    item.status = try {
                        if (source.isFolder) {
                            client.ensureDirectory(destPath)
                            TaskContentStatus.SUCCESS
                        } else {
                            if (item.status == TaskContentStatus.REPLACE && client.exists(destPath)) {
                                client.delete(destPath, false)
                            }
                            client.ensureDirectory(RemotePaths.parent(destPath) ?: destinationHolder.remotePath)
                            val temp = File(globalClass.cleanOnExitDir.file, "usb_remote_${UUID.randomUUID()}")
                            try {
                                val readOk = source.volume.copyToLocalFile(source.usbPath, temp, isAborted = { aborted })
                                if (readOk) {
                                    client.uploadFile(temp.absolutePath, destPath) { byteProgress ->
                                        val base = index.toFloat() / pendingFiles.size
                                        val span = 1f / pendingFiles.size
                                        progressMonitor.progress = (base + span * byteProgress.toFloat()).coerceIn(0f, 1f)
                                    }
                                    TaskContentStatus.SUCCESS
                                } else {
                                    TaskContentStatus.FAILED
                                }
                            } finally {
                                temp.delete()
                            }
                        }
                    } catch (e: Exception) {
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun copyUsbFilesToShizuku(sourcePath: String, destinationHolder: ShizukuFileHolder) {
        progressMonitor.processName = globalClass.resources.getString(R.string.counting_files)
        preparePendingFiles(sourcePath)
        if (progressMonitor.status == TaskStatus.FAILED) return
        prepareCopyProgress()

        pendingFiles.forEachIndexed { index, item ->
            if (!prepareItem(index, item)) return
            val source = item.content as UsbFileHolder
            val destPath = if (destinationHolder.uniquePath == "/") "/${item.relativePath}" else "${destinationHolder.uniquePath}/${item.relativePath}"
            if (item.status == TaskContentStatus.PENDING) {
                val conflictExists = !source.isFolder && ShizukuManager.exists(destPath)
                if (conflictExists && !handleConflict(item)) return
            }
            when (item.status) {
                TaskContentStatus.PENDING, TaskContentStatus.REPLACE -> {
                    item.status = try {
                        if (source.isFolder) {
                            ShizukuManager.createDirectory(destPath)
                            TaskContentStatus.SUCCESS
                        } else {
                            val parentDir = destPath.substringBeforeLast('/')
                            if (parentDir.isNotEmpty()) ShizukuManager.createDirectory(parentDir)
                            val temp = File(globalClass.cleanOnExitDir.file, "usb_shizuku_${UUID.randomUUID()}")
                            try {
                                val readOk = source.volume.copyToLocalFile(source.usbPath, temp, isAborted = { aborted })
                                if (readOk) {
                                    ShizukuManager.copyFromLocal(temp, destPath)
                                    TaskContentStatus.SUCCESS
                                } else {
                                    TaskContentStatus.FAILED
                                }
                            } finally {
                                temp.delete()
                            }
                        }
                    } catch (e: Exception) {
                        logger.logError(e)
                        TaskContentStatus.FAILED
                    }
                }
                else -> {}
            }
        }
    }

    private fun prepareCopyProgress() {
        progressMonitor.apply {
            totalContent = pendingFiles.size
            processName = if (deleteSourceFiles)
                globalClass.resources.getString(R.string.moving)
            else globalClass.resources.getString(R.string.copying)
        }
    }

    private fun prepareItem(index: Int, item: TaskContentItem): Boolean {
        if (aborted) {
            progressMonitor.status = TaskStatus.PAUSED
            return false
        }
        if (item.status isNot TaskContentStatus.PENDING
            && item.status isNot TaskContentStatus.REPLACE
            && item.status isNot TaskContentStatus.CONFLICT
            && item.status isNot TaskContentStatus.AUTO_RENAME
            && item.status isNot TaskContentStatus.DUPLICATE_FOLDER
        ) {
            return true
        }
        if (item.status == TaskContentStatus.DUPLICATE_FOLDER) {
            applyDuplicateFolderResolution(item)
        }
        updateProgress(index, item.content.displayName)
        if (item.status == TaskContentStatus.CONFLICT && !handleConflict(item)) {
            return false
        }
        return true
    }
}