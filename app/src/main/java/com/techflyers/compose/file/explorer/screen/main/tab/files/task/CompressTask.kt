package com.techflyers.compose.file.explorer.screen.main.tab.files.task

import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.toFormattedDate
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.zip.ArchiveManager
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import java.io.File

class CompressTask(
    val sourceContent: List<ContentHolder>
) : Task() {
    private var parameters: CompressTaskParameters? = null
    private var pendingContent = arrayListOf<TaskContentItem>()

    override val metadata = System.currentTimeMillis().toFormattedDate().let { time ->
        TaskMetadata(
            id = id,
            creationTime = time,
            title = globalClass.resources.getString(R.string.compress),
            subtitle = globalClass.resources.getString(R.string.task_subtitle, sourceContent.size),
            displayDetails = sourceContent.joinToString(", ") { it.displayName },
            fullDetails = buildString {
                sourceContent.forEachIndexed { _, source ->
                    append(source.displayName)
                    append("\n")
                }
                append("\n")
                append(time)
            },
            isCancellable = true,
            canMoveToBackground = true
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
        parameters = params as CompressTaskParameters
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

        val basePath = sourceContent[0].getParent()?.uniquePath ?: emptyString

        if (pendingContent.isEmpty()) {
            sourceContent.forEach { content ->
                pendingContent.add(
                    TaskContentItem(
                        content = content,
                        relativePath = content.uniquePath.removePrefix("/$basePath"),
                        status = TaskContentStatus.PENDING
                    )
                )
            }
        }

        progressMonitor.apply {
            totalContent = pendingContent.size
            remainingContent = pendingContent.size
            processName = "${globalClass.getString(R.string.compressing)} (0%)"
            progress = 0f
        }

        // Determine the output extension to decide which engine to use
        val destSafFolder = parameters?.destSafFolder
        val destShizukuFolder = parameters?.destShizukuFolder
        val destFileName = parameters?.destFileName ?: File(parameters!!.destPath).name
        val destPath = parameters!!.destPath
        val destExt = destFileName.substringAfterLast('.', "").lowercase()
        val splitVolumeSize = parameters?.splitVolumeSize?.takeIf { it.isNotBlank() }

        // lib7za handles all formats including zip and split archives
        val useNativeCompression = ArchiveManager.isNativeCompressFormat(destExt) ||
                ArchiveManager.isCompoundArchive(destFileName) ||
                splitVolumeSize != null

        val hasNonLocalSource = sourceContent.any {
            it is com.techflyers.compose.file.explorer.screen.main.tab.files.holder.SafFileHolder ||
                (it is com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder &&
                    !File(it.uniquePath).let { f ->
                        f.exists() && f.canRead() && (!it.isFolder || f.listFiles() != null)
                    })
        }
        val needsStaging = hasNonLocalSource || destSafFolder != null || destShizukuFolder != null
        val tempRoot = if (needsStaging) {
            File(globalClass.cleanOnExitDir.file, "compress_stage_${java.util.UUID.randomUUID()}").apply { mkdirs() }
        } else null
        val stageSrcDir = tempRoot?.let { File(it, "src").apply { mkdirs() } }
        val stageOutDir = tempRoot?.let { File(it, "out").apply { mkdirs() } }

        suspend fun stageHolder(holder: ContentHolder, dest: File) {
            if (aborted) return
            when (holder) {
                is com.techflyers.compose.file.explorer.screen.main.tab.files.holder.SafFileHolder -> {
                    if (holder.isFolder) {
                        dest.mkdirs()
                        holder.listContent().forEach { child -> stageHolder(child, File(dest, child.displayName)) }
                    } else {
                        dest.parentFile?.mkdirs()
                        val ins = holder.openInputStream()
                            ?: throw java.io.IOException("Failed to read SAF item: ${holder.displayName}")
                        ins.use { input -> dest.outputStream().use { outs -> input.copyTo(outs, 64 * 1024) } }
                    }
                }
                is com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder -> {
                    if (holder.isFolder) {
                        dest.mkdirs()
                        holder.listContent().forEach { child -> stageHolder(child, File(dest, child.displayName)) }
                    } else {
                        dest.parentFile?.mkdirs()
                        val direct = File(holder.uniquePath)
                        if (direct.exists() && direct.canRead()) {
                            direct.inputStream().use { input -> dest.outputStream().use { outs -> input.copyTo(outs, 64 * 1024) } }
                        } else if (!com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.copyToLocal(holder.uniquePath, dest)) {
                            throw java.io.IOException("Failed to read privileged item: ${holder.displayName}")
                        }
                    }
                }
                is com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder -> {
                    if (holder.isFolder) {
                        dest.mkdirs()
                        holder.file.listFiles()?.forEach { child ->
                            stageHolder(
                                com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder(child),
                                File(dest, child.name)
                            )
                        }
                    } else {
                        dest.parentFile?.mkdirs()
                        holder.file.inputStream().use { input -> dest.outputStream().use { outs -> input.copyTo(outs, 64 * 1024) } }
                    }
                }
                else -> throw IllegalStateException("Unsupported source type for compression: ${holder::class.java.simpleName}")
            }
        }

        val effectiveDestPath = if (destSafFolder != null || destShizukuFolder != null) {
            File(stageOutDir!!, destFileName).absolutePath
        } else destPath

        try {
            if (aborted) {
                markAsAborted()
                return
            }

            val stagedNames = mutableListOf<String>()
            if (hasNonLocalSource && stageSrcDir != null) {
                pendingContent.forEachIndexed { index, item ->
                    if (aborted) {
                        markAsAborted()
                        return
                    }
                    progressMonitor.contentName = item.content.displayName
                    progressMonitor.processName = "${globalClass.getString(R.string.preparing)} (${index + 1}/${pendingContent.size})"
                    val stagedTarget = File(stageSrcDir, item.content.displayName)
                    stageHolder(item.content, stagedTarget)
                    stagedNames.add(stagedTarget.name)
                }
            }

            if (useNativeCompression) {
                val parentPath = if (hasNonLocalSource && stageSrcDir != null) {
                    stageSrcDir.absolutePath
                } else {
                    sourceContent.firstOrNull()?.getParent()?.uniquePath?.takeIf {
                        it.isNotEmpty() && File(it).isDirectory
                    }
                }
                val sourcePaths = if (hasNonLocalSource) {
                    stagedNames
                } else if (parentPath != null) {
                    pendingContent.map { it.content.displayName }
                } else {
                    pendingContent.map { it.content.uniquePath }
                }

                progressMonitor.apply {
                    processName = "${globalClass.getString(R.string.compressing)} (0%)"
                    progress = 0f
                }
                var lastCompressProgressMs = 0L
                ArchiveManager.compress(
                    sourcePaths = sourcePaths,
                    archivePath = effectiveDestPath,
                    password = parameters?.password,
                    compressionLevel = parameters?.compressionLevel ?: 5,
                    splitVolumeSize = splitVolumeSize,
                    workingDir = parentPath,
                    isAborted = { aborted },
                    onProgress = { subPercent, currentFile ->
                        if (aborted) return@compress
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastCompressProgressMs < 150L && subPercent < 0.99f) return@compress
                        lastCompressProgressMs = now
                        if (subPercent >= 0f) {
                            val pct = subPercent.coerceIn(0.01f, 0.99f)
                            val pctInt = (pct * 100).toInt()
                            progressMonitor.apply {
                                progress = pct
                                if (currentFile.isNotEmpty()) {
                                    contentName = currentFile
                                }
                                processName = "${globalClass.getString(R.string.compressing)} ($pctInt%)"
                            }
                        } else if (currentFile.isNotEmpty()) {
                            progressMonitor.contentName = currentFile
                        }
                    }
                )
                if (aborted) {
                    markAsAborted()
                    return
                }
            } else {
                // Fallback ZIP creation via zip4j with active background progress tracking
                val pwd = parameters?.password
                val destFile = File(effectiveDestPath)
                val useSafForZip = destSafFolder == null && destShizukuFolder == null &&
                    com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(destFile)
                if (useSafForZip && !com.techflyers.compose.file.explorer.saf.SafStorageManager.ensureSafGrant(destFile)) {
                    val reason = com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                        targetFile = destFile,
                        isFolder = false
                    )
                    markAsFailed(
                        globalClass.resources.getString(
                            R.string.task_summary_failed,
                            reason
                        )
                    )
                    return
                }
                val zipTargetFile = if (useSafForZip) {
                    File(globalClass.cleanOnExitDir.file, "compress_${System.currentTimeMillis()}_${destFile.name}")
                } else {
                    destFile
                }
                try {
                    ZipFile(zipTargetFile).use { zipOut ->
                        if (!pwd.isNullOrEmpty()) {
                            zipOut.setPassword(pwd.toCharArray())
                        }
                        zipOut.isRunInThread = true
                        val pm = zipOut.progressMonitor

                        pendingContent.forEachIndexed { index, itemToCompress ->
                            if (aborted) {
                                markAsAborted()
                                return
                            }

                            if (itemToCompress.status == TaskContentStatus.PENDING) {
                                progressMonitor.apply {
                                    contentName = itemToCompress.content.displayName
                                    remainingContent = pendingContent.size - index
                                }

                                try {
                                    val stagedLocal = if (hasNonLocalSource && stageSrcDir != null) {
                                        File(stageSrcDir, itemToCompress.content.displayName)
                                    } else null
                                    if (itemToCompress.content.isFolder) {
                                        if (stagedLocal != null) zipOut.addFolder(stagedLocal, getZipParameters())
                                        else addFolderToZip(zipOut, itemToCompress.content)
                                    } else {
                                        if (stagedLocal != null) zipOut.addFile(stagedLocal, getZipParameters())
                                        else addFileToZip(zipOut, itemToCompress.content)
                                    }

                                    while (pm.state == net.lingala.zip4j.progress.ProgressMonitor.State.BUSY) {
                                        if (aborted) {
                                            pm.isCancelAllTasks = true
                                            markAsAborted()
                                            return
                                        }
                                        val subPct = (pm.percentDone / 100f).coerceIn(0f, 1f)
                                        val overallProgress =
                                            ((index + subPct) / pendingContent.size).coerceIn(0f, 0.99f)
                                        val pct = (overallProgress * 100).toInt()

                                        progressMonitor.apply {
                                            if (!pm.fileName.isNullOrEmpty()) {
                                                contentName = pm.fileName.substringAfterLast('/')
                                            }
                                            remainingContent = pendingContent.size - index
                                            progress = overallProgress
                                            processName = "${globalClass.getString(R.string.compressing)} ($pct%)"
                                        }
                                        kotlinx.coroutines.delay(50)
                                    }

                                    if (pm.result == net.lingala.zip4j.progress.ProgressMonitor.Result.ERROR) {
                                        throw pm.exception ?: Exception("zip4j compression error")
                                    }

                                    itemToCompress.status = TaskContentStatus.SUCCESS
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
                    if (useSafForZip) {
                        if (!com.techflyers.compose.file.explorer.saf.SafStorageManager.copyFromLocal(
                                source = zipTargetFile,
                                destination = destFile,
                                overwrite = true,
                                promptIfNeeded = false,
                                isAborted = { aborted }
                            )
                        ) {
                            throw java.io.IOException("Failed to write compressed archive to SD card")
                        }
                    }
                } finally {
                    if (useSafForZip) {
                        zipTargetFile.delete()
                    }
                }
            }

            if (stageOutDir != null && (destSafFolder != null || destShizukuFolder != null)) {
                val produced = stageOutDir.listFiles()
                    ?.filter { it.isFile }
                    .orEmpty()
                if (produced.isEmpty()) {
                    throw java.io.IOException("Compressed archive output was not created")
                }
                for (outFile in produced) {
                    if (aborted) {
                        markAsAborted()
                        return
                    }
                    progressMonitor.contentName = outFile.name
                    if (destSafFolder != null) {
                        var targetSaf = destSafFolder.findFile(outFile.name) as? com.techflyers.compose.file.explorer.screen.main.tab.files.holder.SafFileHolder
                        if (targetSaf == null) {
                            destSafFolder.createSubFile(outFile.name) {
                                targetSaf = it as? com.techflyers.compose.file.explorer.screen.main.tab.files.holder.SafFileHolder
                            }
                        }
                        val out = targetSaf?.openOutputStream("wt")
                            ?: throw java.io.IOException("Failed to create archive in SAF folder: ${outFile.name}")
                        out.use { outs ->
                            outFile.inputStream().use { ins -> ins.copyTo(outs, 64 * 1024) }
                        }
                    } else if (destShizukuFolder != null) {
                        val destShizukuPath = if (destShizukuFolder.uniquePath == "/") "/${outFile.name}" else "${destShizukuFolder.uniquePath}/${outFile.name}"
                        if (!com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.copyFromLocal(outFile, destShizukuPath)) {
                            throw java.io.IOException("Failed to write archive via privileged shell: ${outFile.name}")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            if (aborted) {
                markAsAborted()
                return
            }
            logger.logError(e)
            if (e is ArchiveManager.ArchiveOperationException) {
                val activeTab = globalClass.mainActivityManager.getActiveTab() as? FilesTab
                activeTab?.showArchiveErrorDialog(
                    archiveName = destFileName,
                    summary = e.summary,
                    diagnosticLog = e.diagnosticLog
                )
                markAsFailed("${e.summary}\n\n${e.diagnosticLog}")
                return
            }
            val reason = com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                targetFile = if (destSafFolder != null) null else File(destPath),
                throwable = e
            )
            markAsFailed(
                globalClass.resources.getString(
                    R.string.task_summary_failed,
                    reason
                )
            )
            return
        } finally {
            tempRoot?.deleteRecursively()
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

    private fun getZipParameters(): ZipParameters {
        val params = ZipParameters()
        val p = parameters
        if (p != null) {
            if (!p.password.isNullOrEmpty()) {
                params.isEncryptFiles = true
                params.encryptionMethod = net.lingala.zip4j.model.enums.EncryptionMethod.AES
                params.aesKeyStrength = net.lingala.zip4j.model.enums.AesKeyStrength.KEY_STRENGTH_256
            }
            params.compressionLevel = when (p.compressionLevel) {
                0 -> net.lingala.zip4j.model.enums.CompressionLevel.NO_COMPRESSION
                1 -> net.lingala.zip4j.model.enums.CompressionLevel.FASTEST
                3 -> net.lingala.zip4j.model.enums.CompressionLevel.FAST
                5 -> net.lingala.zip4j.model.enums.CompressionLevel.NORMAL
                7 -> net.lingala.zip4j.model.enums.CompressionLevel.MAXIMUM
                9 -> net.lingala.zip4j.model.enums.CompressionLevel.ULTRA
                else -> net.lingala.zip4j.model.enums.CompressionLevel.NORMAL
            }
        }
        return params
    }

    private fun addFileToZip(zipOut: ZipFile, fileToCompress: ContentHolder) {
        zipOut.addFile(File(fileToCompress.uniquePath), getZipParameters())
    }

    private fun addFolderToZip(zipOut: ZipFile, folderToCompress: ContentHolder) {
        zipOut.addFolder(File(folderToCompress.uniquePath), getZipParameters())
    }

    override fun setParameters(params: TaskParameters) {
        parameters = params as CompressTaskParameters
    }

    override suspend fun continueTask() {
        if (parameters == null) {
            markAsFailed(globalClass.getString(R.string.unable_to_continue_task))
            return
        }
        run(parameters!!)
    }
}
