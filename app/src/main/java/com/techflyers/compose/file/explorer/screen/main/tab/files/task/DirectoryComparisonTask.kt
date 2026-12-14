package com.techflyers.compose.file.explorer.screen.main.tab.files.task

import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.toFormattedDate
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.provider.ComparisonSessionManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.provider.PropertiesState
import kotlinx.coroutines.delay

class DirectoryComparisonTask(
    val sourceContent: List<ContentHolder>
) : Task() {
    private var parameters: DirectoryComparisonTaskParameters? = null

    override val metadata = System.currentTimeMillis().toFormattedDate().let { time ->
        val names = sourceContent.joinToString(", ") { it.displayName }
        TaskMetadata(
            id = id,
            creationTime = time,
            title = "Directory Comparison",
            subtitle = "${sourceContent.size} items",
            displayDetails = names,
            fullDetails = "${sourceContent.joinToString("\n") { it.uniquePath }}\n\n$time",
            isCancellable = true,
            canMoveToBackground = true
        )
    }

    override val progressMonitor = TaskProgressMonitor(
        status = TaskStatus.PENDING,
        taskTitle = metadata.title
    )

    override fun getCurrentStatus() = progressMonitor.status

    override fun setParameters(params: TaskParameters) {
        if (params is DirectoryComparisonTaskParameters) {
            parameters = params
        }
    }

    override suspend fun validate() = sourceContent.size >= 2

    override fun abortTask() {
        super.abortTask()
        ComparisonSessionManager.getExisting(sourceContent)?.pause()
    }

    override suspend fun run() {
        run(parameters ?: DirectoryComparisonTaskParameters())
    }

    override suspend fun run(params: TaskParameters) {
        parameters = params as? DirectoryComparisonTaskParameters ?: DirectoryComparisonTaskParameters()
        aborted = false
        progressMonitor.status = TaskStatus.RUNNING
        protect = false

        val provider = ComparisonSessionManager.getOrCreate(sourceContent)
        provider.currentTaskId = id
        provider.startComparison()

        while (!aborted && !provider.isDisposed) {
            val state = provider.uiState.value.details as? PropertiesState.MultipleContentProperties
            val statusMsg = state?.directoryComparisonStatus?.value
                ?: state?.checksumStatus?.value
                ?: "Comparing..."
            val prog = state?.directoryComparisonProgress?.value ?: state?.checksumProgress?.value

            progressMonitor.apply {
                processName = if (provider.isPaused.value) "Paused" else statusMsg
                contentName = sourceContent.firstOrNull()?.displayName ?: ""
                progress = if (prog != null && prog.total > 0L) {
                    (prog.current.toFloat() / prog.total.toFloat()).coerceIn(0f, 1f)
                } else {
                    -1f
                }
                totalContent = prog?.totalFiles?.toInt() ?: sourceContent.size
                remainingContent = ((prog?.totalFiles ?: 0L) - (prog?.filesProcessed ?: 0L))
                    .toInt().coerceAtLeast(0)
            }

            if (provider.isCompleted.value) {
                progressMonitor.apply {
                    status = TaskStatus.SUCCESS
                    progress = 1f
                    summary = statusMsg
                }
                return
            }

            if (provider.isPaused.value && aborted) {
                break
            }
            delay(250)
        }

        if (aborted) {
            progressMonitor.apply {
                status = TaskStatus.PAUSED
                summary = globalClass.getString(R.string.task_aborted)
            }
        }
    }

    override suspend fun continueTask() {
        ComparisonSessionManager.getExisting(sourceContent)?.resume()
        run(parameters ?: DirectoryComparisonTaskParameters())
    }
}
