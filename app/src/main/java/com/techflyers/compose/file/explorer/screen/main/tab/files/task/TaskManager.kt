package com.techflyers.compose.file.explorer.screen.main.tab.files.task

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.isNot
import com.techflyers.compose.file.explorer.common.showMsg
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.ContentOperationService.Companion.startNewBackgroundTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.techflyers.compose.file.explorer.common.fromJson
import com.techflyers.compose.file.explorer.common.toJson
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable

@Serializable
private data class PersistedCopyTask(
    val sourcePaths: List<String>,
    val deleteSourceFiles: Boolean,
    val customTargetNames: Map<String, String> = emptyMap()
)

class TaskManager {
    private val taskScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var isMonitoring = false

    private val allTasks = ConcurrentHashMap<String, Task>()

    var pendingTasksVersion by mutableStateOf(0)
    var taskAddedBannerVersion by mutableStateOf(0)
    var hasUnconsumedTaskBanner by mutableStateOf(false)
    var taskAddedBannerMessage by mutableStateOf(emptyString)

    val pendingTasks: MutableCollection<Task> = Collections.synchronizedList(mutableListOf<Task>())
    val runningTasks: MutableCollection<Task> = Collections.synchronizedList(mutableListOf<Task>())
    val pausedTasks: MutableCollection<Task> = Collections.synchronizedList(mutableListOf<Task>())
    val failedTasks: MutableCollection<Task> = Collections.synchronizedList(mutableListOf<Task>())
    val invalidTasks: MutableCollection<Task> = Collections.synchronizedList(mutableListOf<Task>())
    val completedTasks: MutableCollection<Task> =
        Collections.synchronizedList(mutableListOf<Task>())

    @Volatile
    var runningTaskDialogInfo = RunningTaskDialogInfo()
    val taskInterceptor = TaskConflict()

    init {
        taskScope.launch {
            restorePersistedPendingCopyTasks()
        }
    }

    private suspend fun restorePersistedPendingCopyTasks() {
        try {
            val raw = globalClass.preferencesManager.pendingCopyTasksJson
            if (raw.isEmpty()) return
            val persistedList = fromJson<List<PersistedCopyTask>>(raw) ?: return
            val restoredTasks = mutableListOf<CopyTask>()
            for (entry in persistedList) {
                val holders = entry.sourcePaths
                    .map { File(it) }
                    .filter { it.exists() }
                    .map { LocalFileHolder(it) }
                if (holders.isNotEmpty()) {
                    val copyTask = CopyTask(holders, entry.deleteSourceFiles).apply {
                        customTargetNames.putAll(entry.customTargetNames)
                    }
                    restoredTasks.add(copyTask)
                }
            }
            if (restoredTasks.isNotEmpty()) {
                for (task in restoredTasks) {
                    allTasks[task.id] = task
                    pendingTasks.add(task)
                }
                withContext(Dispatchers.Main) {
                    pendingTasksVersion++
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun savePendingCopyTasksSnapshot() {
        taskScope.launch {
            try {
                val snapshot = synchronized(pendingTasks) {
                    pendingTasks.filterIsInstance<CopyTask>().mapNotNull { copyTask ->
                        val localPaths = copyTask.sourceFiles.filterIsInstance<LocalFileHolder>().map { it.uniquePath }
                        if (localPaths.isNotEmpty()) {
                            PersistedCopyTask(
                                sourcePaths = localPaths,
                                deleteSourceFiles = copyTask.deleteSourceFiles,
                                customTargetNames = HashMap(copyTask.customTargetNames)
                            )
                        } else null
                    }
                }
                globalClass.preferencesManager.pendingCopyTasksJson = if (snapshot.isEmpty()) "" else snapshot.toJson()
            } catch (_: Exception) {
            }
        }
    }

    fun addTask(
        task: Task,
        notifyUser: Boolean = true
    ) {
        allTasks[task.id] = task
        pendingTasks.add(task)
        pendingTasksVersion++
        savePendingCopyTasksSnapshot()
        if (notifyUser) {
            taskAddedBannerMessage = globalClass.resources.getString(R.string.new_task_has_been_added)
            hasUnconsumedTaskBanner = true
            taskAddedBannerVersion++
        }
    }

    fun addTaskAndRun(task: Task, parameters: TaskParameters) {
        addTask(task, false)
        runTask(task.id, parameters)
    }

    fun addTaskAndRunInBackground(task: Task, parameters: TaskParameters) {
        addTask(task, false)
        if (task.getCurrentStatus() isNot TaskStatus.PENDING) return
        moveTaskToRunning(task)
        task.setParameters(parameters)
        startNewBackgroundTask(globalClass, task.id)
    }

    fun removeTask(id: String) {
        allTasks[id]?.abortTask()
        allTasks.remove(id)

        val removed = pendingTasks.removeIf { it.id == id }
        if (removed) {
            pendingTasksVersion++
            savePendingCopyTasksSnapshot()
        }
        runningTasks.removeIf { it.id == id }
        pausedTasks.removeIf { it.id == id }
        failedTasks.removeIf { it.id == id }
        invalidTasks.removeIf { it.id == id }
        completedTasks.removeIf { it.id == id }
    }

    suspend fun validateTasks(onFinished: (() -> Unit)? = null) {
        val iterator = pendingTasks.iterator()
        var changed = false
        while (iterator.hasNext()) {
            val task = iterator.next()
            if (!task.validate()) {
                invalidTasks.add(task)
                // Use the iterator's remove method, which is safe
                iterator.remove()
                changed = true
            }
        }
        if (changed) {
            pendingTasksVersion++
            savePendingCopyTasksSnapshot()
        }
        onFinished?.invoke()
    }

    fun runTask(id: String, taskParameters: TaskParameters) {
        val task = allTasks[id]

        if (task == null) {
            showMsg(R.string.task_not_found)
            return
        }

        if (task.getCurrentStatus() isNot TaskStatus.PENDING) {
            showMsg(R.string.task_is_not_in_pending_state)
            return
        }

        moveTaskToRunning(task)
        task.setParameters(taskParameters)
        bringToForeground(task)
        startNewBackgroundTask(globalClass, task.id)
    }

    fun runAllCopyTasks(taskParameters: CopyTaskParameters) {
        val queuedCopyTasks = synchronized(pendingTasks) {
            pendingTasks.filterIsInstance<CopyTask>().toList()
        }
        if (queuedCopyTasks.isEmpty()) {
            showMsg("No queued copy/move tasks")
            return
        }
        taskScope.launch {
            for (copyTask in queuedCopyTasks) {
                if (copyTask.getCurrentStatus() != TaskStatus.PENDING) continue
                withContext(Dispatchers.Main) {
                    runTask(copyTask.id, taskParameters)
                }
                // If runTask refused to start the task, avoid polling forever.
                if (copyTask.getCurrentStatus() == TaskStatus.PENDING) continue
                // Wait for this task to leave RUNNING/CONFLICT state before starting the next queued task.
                while (copyTask.getCurrentStatus() == TaskStatus.RUNNING ||
                    copyTask.getCurrentStatus() == TaskStatus.CONFLICT
                ) {
                    delay(150)
                    if (!allTasks.containsKey(copyTask.id)) break
                }
                if (copyTask.getCurrentStatus() == TaskStatus.PAUSED) break
            }
        }
    }

    fun continueTask(taskId: String) {
        val task = allTasks[taskId]
        if (task == null) {
            showMsg(R.string.task_not_found)
            return
        }

        val currentStatus = task.getCurrentStatus()

        if (currentStatus isNot TaskStatus.CONFLICT
            && currentStatus isNot TaskStatus.FAILED
            && currentStatus isNot TaskStatus.PAUSED
        ) {
            showMsg(
                globalClass.getString(
                    R.string.task_cannot_be_continued_from_current_state,
                    currentStatus
                )
            )
            return
        }

        // Move task back to running
        pausedTasks.removeIf { it.id == taskId }
        failedTasks.removeIf { it.id == taskId }

        if (!runningTasks.any { it.id == taskId }) {
            runningTasks.add(task)
        }

        bringToForeground(task)
        startNewBackgroundTask(globalClass, task.id)
    }

    private fun moveTaskToRunning(task: Task) {
        val removed = pendingTasks.removeIf { it.id == task.id }
        if (removed) {
            pendingTasksVersion++
            savePendingCopyTasksSnapshot()
        }
        pausedTasks.removeIf { it.id == task.id }
        failedTasks.removeIf { it.id == task.id }

        if (!runningTasks.any { it.id == task.id }) {
            runningTasks.add(task)
        }
    }

    fun handleTaskStatusChange(task: Task, newStatus: TaskStatus) {
        when (newStatus) {
            TaskStatus.SUCCESS -> {
                runningTasks.removeIf { it.id == task.id }
                completedTasks.add(task)
                showMsg(R.string.task_completed)
                globalClass.mainActivityManager.refreshAllTabs()
            }

            TaskStatus.FAILED -> {
                runningTasks.removeIf { it.id == task.id }
                failedTasks.add(task)
                val summary = task.progressMonitor.summary.trim()
                if (summary.isNotEmpty()) {
                    showMsg(
                        com.techflyers.compose.file.explorer.common.FileOperationError.formatMessage(
                            globalClass.getString(R.string.task_failed),
                            summary
                        )
                    )
                } else {
                    showMsg(R.string.task_failed)
                }
            }

            TaskStatus.PAUSED -> {
                runningTasks.removeIf { it.id == task.id }
                pausedTasks.add(task)
                showMsg(R.string.task_paused)
            }

            TaskStatus.CONFLICT -> {
                runningTasks.removeIf { it.id == task.id }
                pausedTasks.add(task)
                // Conflict will be handled by the UI
            }

            else -> {
                // No action needed for other states
            }
        }
    }

    fun getTask(id: String): Task? = allTasks[id]

    fun overrideConflicts(taskId: String, resolution: TaskContentStatus) {
        allTasks[taskId]?.overrideConflicts(resolution)
    }

    fun bringToForeground(task: Task) {
        if (!isMonitoring) {
            taskScope.launch {
                monitorRunningTask(task)
            }
        }
    }

    private suspend fun monitorRunningTask(task: Task) {
        isMonitoring = true
        runningTaskDialogInfo.show(task)
        try {
            // Initial update so dialog shows something immediately
            runningTaskDialogInfo.updateInfo(task.progressMonitor)
            delay(50)

            while (runningTaskDialogInfo.showDialog) {
                runningTaskDialogInfo.updateInfo(task.progressMonitor)

                val status = task.getCurrentStatus()
                if (status == TaskStatus.SUCCESS ||
                    status == TaskStatus.FAILED ||
                    status == TaskStatus.PAUSED
                ) {
                    // Final update already done above, now break
                    break
                }

                if (!runningTasks.any { it.id == task.id }) {
                    break
                }

                delay(160)
            }
        } finally {
            isMonitoring = false
            runningTaskDialogInfo.hide()
        }
    }

    fun hideRunningTaskDialog() {
        runningTaskDialogInfo.hide()
    }

    class TaskConflict {
        var hasConflict by mutableStateOf(false)
            private set
        var message by mutableStateOf(emptyString)
            private set
        var isFolderConflict by mutableStateOf(false)
            private set
        var rootFolderName by mutableStateOf<String?>(null)
            private set
        var taskContentItem by mutableStateOf<TaskContentItem?>(null)
            private set
        var task by mutableStateOf<Task?>(null)
            private set

        fun interceptTask(taskContentItem: TaskContentItem, task: Task) {
            this.hasConflict = true
            val folderName = taskContentItem.rootFolderName
            this.isFolderConflict = folderName != null || taskContentItem.content.isFolder
            this.rootFolderName = folderName
                ?: if (taskContentItem.content.isFolder) taskContentItem.content.displayName else null
            this.message = if (taskContentItem.content.isFolder) {
                globalClass.resources.getString(
                    R.string.file_already_exists,
                    taskContentItem.content.displayName
                )
            } else if (folderName != null) {
                "\"${taskContentItem.content.displayName}\" already exists in folder \"$folderName\"."
            } else {
                globalClass.resources.getString(
                    R.string.file_already_exists,
                    taskContentItem.content.displayName
                )
            }
            this.taskContentItem = taskContentItem
            this.task = task
        }

        private fun reset() {
            hasConflict = false
            task = null
            message = emptyString
            isFolderConflict = false
            rootFolderName = null
            taskContentItem = null
        }

        fun hide() {
            reset()
        }

        fun cancel() {
            val currentTask = task
            reset()
            if (currentTask != null) {
                globalClass.taskManager.removeTask(currentTask.id)
                globalClass.taskManager.hideRunningTaskDialog()
            }
        }

        fun resolve(resolution: TaskContentStatus, applyToAllConflicts: Boolean = false) {
            val currentTask = task
            val currentItem = taskContentItem

            if (currentTask == null || currentItem == null) return

            currentItem.status = resolution

            if (applyToAllConflicts) {
                globalClass.taskManager.overrideConflicts(currentTask.id, resolution)
            }

            // Reset before continuing to avoid race conditions
            hide()

            // Continue the task
            globalClass.taskManager.continueTask(currentTask.id)
        }
    }

    class RunningTaskDialogInfo {
        var linkedTask by mutableStateOf<Task?>(null)
        var showDialog by mutableStateOf(false)
            private set
        var progressMonitor by mutableStateOf<TaskProgressMonitor?>(null)

        fun show(task: Task) {
            if (showDialog) return

            linkedTask = task
            showDialog = true
        }

        fun hide() {
            if (!showDialog) return

            showDialog = false
            reset()
        }

        private fun reset() {
            linkedTask = null
            progressMonitor = null
        }

        fun updateInfo(progressMonitor: TaskProgressMonitor) {
            val current = this.progressMonitor
            if (current != null &&
                current.status == progressMonitor.status &&
                current.taskTitle == progressMonitor.taskTitle &&
                current.processName == progressMonitor.processName &&
                current.contentName == progressMonitor.contentName &&
                current.totalContent == progressMonitor.totalContent &&
                current.remainingContent == progressMonitor.remainingContent &&
                current.progress == progressMonitor.progress &&
                current.summary == progressMonitor.summary
            ) {
                return
            }
            this.progressMonitor = TaskProgressMonitor(
                status = progressMonitor.status,
                taskTitle = progressMonitor.taskTitle,
                processName = progressMonitor.processName,
                contentName = progressMonitor.contentName,
                totalContent = progressMonitor.totalContent,
                remainingContent = progressMonitor.remainingContent,
                progress = progressMonitor.progress,
                summary = progressMonitor.summary
            )
        }
    }
}