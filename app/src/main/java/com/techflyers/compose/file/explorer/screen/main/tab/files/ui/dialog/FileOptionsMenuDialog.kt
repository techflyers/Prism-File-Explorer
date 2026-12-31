package com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog

import com.techflyers.compose.file.explorer.screen.viewer.pdf.ui.dialog.PdfToMarkdownDialog
import androidx.compose.material.icons.rounded.Description
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.OpenInNewOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.BottomBarConfigUtils
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.BottomBarSelectionAction
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.core.content.pm.ShortcutManagerCompat.isRequestPinShortcutSupported
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.fromJson
import com.techflyers.compose.file.explorer.common.isNot
import com.techflyers.compose.file.explorer.common.toJson
import com.techflyers.compose.file.explorer.common.ui.BottomSheetDialog
import com.techflyers.compose.file.explorer.common.ui.Space
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.UsbFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ZipFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.DefaultOpeningMethods
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.apkBundleFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.task.ApksMergeTask
import com.techflyers.compose.file.explorer.screen.main.tab.files.task.ApksMergeTaskParameters
import com.techflyers.compose.file.explorer.screen.main.tab.files.task.CompressTask
import com.techflyers.compose.file.explorer.screen.main.tab.files.task.CopyTask
import com.techflyers.compose.file.explorer.screen.main.tab.files.task.CopyTaskParameters
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.FileIcon
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.ItemRow
import android.content.Intent
import androidx.compose.material.icons.rounded.Terminal
import com.techflyers.compose.file.explorer.screen.terminal.TerminalLauncher

@Composable
fun FileOptionsMenuDialog(
    show: Boolean,
    tab: FilesTab,
    onDismissRequest: () -> Unit
) {
    if (show) {
        val context = LocalContext.current

        val targetFiles = remember(tab.dragSelectionVersion, tab.targetFile) {
            if (tab.selectedFiles.isNotEmpty() && tab.targetFile?.let { tab.selectedFiles.containsKey(it.uniquePath) } == true) {
                tab.selectedFiles.values.toList()
            } else if (tab.targetFile != null) {
                listOf(tab.targetFile!!)
            } else {
                tab.selectedFiles.values.toList()
            }
        }

        LaunchedEffect(tab.targetFile) {
            val target = tab.targetFile
            if (target != null && !tab.selectedFiles.containsKey(target.uniquePath)) {
                tab.selectedFiles[target.uniquePath] = target
                tab.selectedFilesCount = tab.selectedFiles.size
                tab.dragSelectionVersion++
                tab.onSelectionChange()
            }
        }

        val targetContentHolder = tab.targetFile ?: targetFiles.firstOrNull() ?: return

        val selectedFilesCount = targetFiles.size
        val isMultipleSelection = selectedFilesCount > 1
        val isSingleFile = !isMultipleSelection && targetContentHolder.isFile()
        val isSingleFolder = !isMultipleSelection && targetContentHolder.isFolder

        val isRecycleBin = tab.activeFolder is LocalFileHolder &&
                ((tab.activeFolder as LocalFileHolder).hasParent(globalClass.recycleBinDir) ||
                        tab.activeFolder.uniquePath == globalClass.recycleBinDir.uniquePath)

        val hasFolders = targetFiles.any { it.isFolder }

        BottomSheetDialog(onDismissRequest = { tab.toggleFileOptionsMenu(null) }) {
            var details by remember {
                mutableStateOf(
                    if (selectedFilesCount > 1) {
                        "and %d more".format(selectedFilesCount - 1)
                    } else {
                        emptyString
                    }
                )
            }

            LaunchedEffect(Unit) {
                if (details.isEmpty()) details = targetContentHolder.getDetails()
            }

            val formattedSubtitle = remember(details) {
                if (details.contains("\t")) {
                    val parts = details.split("\t", limit = 2)
                    val left = parts.getOrNull(0)?.trim().orEmpty()
                    val right = parts.getOrNull(1)?.trim().orEmpty()
                    if (left.isNotEmpty() && right.isNotEmpty()) {
                        "$left $right"
                    } else {
                        left.ifEmpty { right }
                    }
                } else {
                    details
                }
            }

            ItemRow(
                title = targetContentHolder.displayName,
                subtitle = formattedSubtitle,
                ignoreSizePreferences = true,
                icon = {
                    FileIcon(
                        contentHolder = targetContentHolder,
                        ignoreSizePreferences = true
                    )
                }
            )

            Space(size = 6.dp)
            HorizontalDivider()
            Space(size = 6.dp)

            Row {
                if (isRecycleBin) {
                    // Restore
                    IconButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onDismissRequest()
                            tab.restoreSelectedFiles()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestoreFromTrash,
                            contentDescription = stringResource(R.string.restore)
                        )
                    }

                    // Empty Recycle Bin
                    IconButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onDismissRequest()
                            tab.unselectAllFiles(false)
                            tab.activeFolderContent.forEach {
                                tab.selectedFiles[it.uniquePath] = it
                            }
                            tab.quickReloadFiles()
                            tab.toggleDeleteConfirmationDialog(true)
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = stringResource(R.string.empty),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }

                    // Delete (Permanent)
                    IconButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onDismissRequest()
                            tab.toggleDeleteConfirmationDialog(true)
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = stringResource(R.string.delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }

                    // Cut
                    IconButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onDismissRequest()
                            tab.unselectAllFiles()
                            globalClass.taskManager.addTask(
                                CopyTask(
                                    targetFiles,
                                    deleteSourceFiles = true
                                )
                            )
                        }
                    ) {
                        Icon(imageVector = Icons.Rounded.ContentCut, contentDescription = null)
                    }

                    // Copy
                    IconButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onDismissRequest()
                            tab.unselectAllFiles()
                            globalClass.taskManager.addTask(
                                CopyTask(
                                    targetFiles,
                                    deleteSourceFiles = false
                                )
                            )
                        }
                    ) {
                        Icon(imageVector = Icons.Rounded.FileCopy, contentDescription = null)
                    }

                    // Properties
                    IconButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onDismissRequest()
                            tab.toggleFilePropertiesDialog(true)
                        }
                    ) {
                        Icon(imageVector = Icons.Rounded.Info, contentDescription = null)
                    }
                } else {
                    val selectionConfigs = remember(globalClass.preferencesManager.selectionRibbonActions) {
                        BottomBarConfigUtils.parseSelectionActions(globalClass.preferencesManager.selectionRibbonActions)
                    }
                    val topActions = remember(selectionConfigs) {
                        val enabled = selectionConfigs.filter { it.isEnabled }
                        (if (enabled.size >= 6) enabled else selectionConfigs).take(6)
                    }

                    @Composable
                    fun RenderTopAction(actionId: String) {
                        when (actionId) {
                            BottomBarSelectionAction.SELECT_ALL.id -> {
                                val isAllSelected = tab.dragSelectionVersion >= 0 && tab.areAllVisibleFilesSelected()
                                IconButton(
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onDismissRequest()
                                        tab.selectAllFiles(invertIfAllSelected = true)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SelectAll,
                                        contentDescription = stringResource(if (isAllSelected) R.string.deselect_all else R.string.select_all)
                                    )
                                }
                            }
                            BottomBarSelectionAction.DELETE.id -> {
                                IconButton(
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onDismissRequest()
                                        tab.toggleDeleteConfirmationDialog(true)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.delete),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            BottomBarSelectionAction.CUT.id -> {
                                IconButton(
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onDismissRequest()
                                        tab.unselectAllFiles()
                                        globalClass.taskManager.addTask(
                                            CopyTask(
                                                targetFiles,
                                                deleteSourceFiles = true
                                            )
                                        )
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCut,
                                        contentDescription = stringResource(R.string.cut)
                                    )
                                }
                            }
                            BottomBarSelectionAction.COPY.id -> {
                                IconButton(
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onDismissRequest()
                                        tab.unselectAllFiles()
                                        globalClass.taskManager.addTask(
                                            CopyTask(
                                                targetFiles,
                                                deleteSourceFiles = false
                                            )
                                        )
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FileCopy,
                                        contentDescription = stringResource(R.string.copy)
                                    )
                                }
                            }
                            BottomBarSelectionAction.RENAME.id -> {
                                IconButton(
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onDismissRequest()
                                        tab.toggleRenameDialog(true)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FormatColorText,
                                        contentDescription = stringResource(R.string.rename)
                                    )
                                }
                            }
                            BottomBarSelectionAction.SHARE.id -> {
                                IconButton(
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onDismissRequest()
                                        if (tab.selectedFiles.isEmpty()) {
                                            tab.selectedFiles[targetContentHolder.uniquePath] = targetContentHolder
                                            tab.selectedFilesCount = 1
                                        }
                                        val foldersPresent = hasFolders || targetContentHolder.isFolder || tab.selectedFiles.values.any { it.isFolder }
                                        if (foldersPresent) {
                                            tab.toggleShareFolderCompressDialog(true)
                                        } else {
                                            tab.shareSelectedFiles(context)
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = stringResource(R.string.share)
                                    )
                                }
                            }
                            BottomBarSelectionAction.OPEN_WITH.id -> {
                                IconButton(
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onDismissRequest()
                                        tab.targetFile = targetContentHolder
                                        tab.toggleOpenWithDialog(true)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = stringResource(R.string.open_with)
                                    )
                                }
                            }
                            BottomBarSelectionAction.PROPERTIES.id -> {
                                IconButton(
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onDismissRequest()
                                        tab.toggleFilePropertiesDialog(true)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = stringResource(R.string.file_properties)
                                    )
                                }
                            }
                            BottomBarSelectionAction.MORE.id -> {
                                IconButton(
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onDismissRequest()
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreHoriz,
                                        contentDescription = stringResource(R.string.options)
                                    )
                                }
                            }
                        }
                    }

                    topActions.forEach { config ->
                        RenderTopAction(config.id)
                    }
                }
            }

            Space(size = 6.dp)
            HorizontalDivider()

            if (isRecycleBin) {
                FileOption(
                    Icons.Rounded.RestoreFromTrash,
                    stringResource(R.string.restore)
                ) {
                    onDismissRequest()
                    tab.restoreSelectedFiles()
                }

                FileOption(
                    Icons.Rounded.DeleteSweep,
                    stringResource(R.string.empty)
                ) {
                    onDismissRequest()
                    tab.unselectAllFiles(false)
                    tab.activeFolderContent.forEach {
                        tab.selectedFiles[it.uniquePath] = it
                    }
                    tab.quickReloadFiles()
                    tab.toggleDeleteConfirmationDialog(true)
                }

                val version = globalClass.taskManager.pendingTasksVersion
                val mostRecentCopyTask = remember(version) {
                    globalClass.taskManager.pendingTasks.filterIsInstance<CopyTask>().lastOrNull()
                }
                val pasteDestination = FilesTab.resolvePasteDestination(tab.activeFolder, tab.selectedCategory)
                if (mostRecentCopyTask != null && pasteDestination != null) {
                    FileOption(
                        Icons.Rounded.ContentPaste,
                        stringResource(if (mostRecentCopyTask.deleteSourceFiles) R.string.move_here else R.string.paste_here)
                    ) {
                        onDismissRequest()
                        globalClass.taskManager.runTask(
                            mostRecentCopyTask.id,
                            CopyTaskParameters(pasteDestination)
                        )
                        tab.unselectAllFiles()
                    }
                }
            }

            if (!isRecycleBin && isSingleFolder) {
                FileOption(
                    Icons.AutoMirrored.Rounded.OpenInNew,
                    stringResource(R.string.open_in_new_tab)
                ) {
                    onDismissRequest()
                    tab.requestNewTab(FilesTab(targetContentHolder))
                    tab.unselectAllFiles()
                }

                // Open in Terminal
                val terminalPath = when (targetContentHolder) {
                    is LocalFileHolder -> targetContentHolder.file.absolutePath
                    is com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder -> targetContentHolder.uniquePath
                    else -> null
                }
                if (terminalPath != null) {
                    FileOption(
                        Icons.Rounded.Terminal,
                        stringResource(R.string.open_in_terminal)
                    ) {
                        onDismissRequest()
                        TerminalLauncher.openTerminal(context, terminalPath)
                        tab.unselectAllFiles()
                    }
                }
                if (targetContentHolder is LocalFileHolder) {

                    val hasLock = com.techflyers.compose.file.explorer.screen.main.tab.files.service.FolderLockStore.hasLock(targetContentHolder.uniquePath)
                    val isCurrentlyLocked = com.techflyers.compose.file.explorer.screen.main.tab.files.service.FolderLockStore.isLocked(targetContentHolder.uniquePath)
                    val isEncrypted = com.techflyers.compose.file.explorer.screen.main.tab.files.service.FolderLockStore.isFolderEncrypted(targetContentHolder.uniquePath)
                    if (hasLock && !isCurrentlyLocked) {
                        FileOption(
                            Icons.Rounded.Lock,
                            if (isEncrypted) "Re-lock & Encrypt Folder Now" else "Re-lock Folder Now"
                        ) {
                            onDismissRequest()
                            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                                com.techflyers.compose.file.explorer.screen.main.tab.files.service.FolderLockStore.relockSession(targetContentHolder.uniquePath)
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    globalClass.showMsg(if (isEncrypted) "Folder re-locked and AES-256 encrypted" else "Folder re-locked")
                                    tab.reloadFiles()
                                }
                            }
                            tab.unselectAllFiles()
                        }
                    }
                    FileOption(
                        Icons.Rounded.Lock,
                        if (hasLock) {
                            if (isEncrypted) "${stringResource(R.string.remove_folder_lock)} & Decrypt" else stringResource(R.string.remove_folder_lock)
                        } else {
                            "${stringResource(R.string.lock_folder)} / Encrypt"
                        }
                    ) {
                        onDismissRequest()
                        tab.pendingLockPath = targetContentHolder.uniquePath
                        tab.pendingLockMode = if (hasLock) {
                            com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.FolderLockDialogMode.REMOVE
                        } else {
                            com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.FolderLockDialogMode.CREATE
                        }
                    }
                }
            }

            if (isSingleFile && (
                    targetContentHolder is LocalFileHolder ||
                        targetContentHolder is com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder
                    )
            ) {
                FileOption(
                    Icons.AutoMirrored.Rounded.OpenInNew,
                    stringResource(R.string.open_with)
                ) {
                    onDismissRequest()
                    tab.toggleOpenWithDialog(true)
                }
            }

            val parentFolder = androidx.compose.runtime.produceState<com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder?>(
                initialValue = null,
                targetContentHolder
            ) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    targetContentHolder.getParent()
                }
            }.value
            if (parentFolder != null && (tab.activeFolder is VirtualFileHolder || parentFolder.uniquePath != tab.activeFolder.uniquePath)) {
                FileOption(
                    Icons.Rounded.FolderOpen,
                    stringResource(R.string.open_parent_folder)
                ) {
                    onDismissRequest()
                    tab.unselectAllFiles()
                    tab.locateFile(targetContentHolder)
                }

                FileOption(
                    Icons.AutoMirrored.Rounded.OpenInNew,
                    stringResource(R.string.open_parent_folder_in_new_tab)
                ) {
                    onDismissRequest()
                    tab.unselectAllFiles()
                    tab.requestNewTab(FilesTab(targetContentHolder))
                }
            }

            if (tab.activeFolder is VirtualFileHolder && (tab.activeFolder as VirtualFileHolder).type == VirtualFileHolder.BOOKMARKS) {
                if (targetFiles.size == 1) {
                    val target = targetFiles.first()
                    FileOption(
                        Icons.Rounded.Edit,
                        stringResource(R.string.rename)
                    ) {
                        onDismissRequest()
                        tab.toggleRenameBookmarkDialog(target)
                    }
                }
                FileOption(
                    Icons.Rounded.BookmarkAdd,
                    stringResource(R.string.remove_from_bookmarks)
                ) {
                    onDismissRequest()
                    val toRemove = targetFiles.map { it.uniquePath }
                    toRemove.forEach { globalClass.preferencesManager.removeBookmark(it) }
                    tab.unselectAllFiles()
                    tab.reloadFiles()
                }
            }

            if (tab.activeFolder is LocalFileHolder ||
                tab.activeFolder is com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder ||
                (tab.activeFolder is VirtualFileHolder && (tab.activeFolder as VirtualFileHolder).type isNot VirtualFileHolder.BOOKMARKS)
            ) {
                FileOption(Icons.Rounded.BookmarkAdd, stringResource(R.string.add_to_bookmarks)) {
                    onDismissRequest()
                    globalClass.preferencesManager.bookmarks += targetFiles.map { it.uniquePath }
                    globalClass.showMsg(R.string.added_to_bookmarks)
                    tab.unselectAllFiles()
                }
            }

            if (targetFiles.isNotEmpty()) {
                val allPinnedInTab = targetFiles.all { tab.isPinned(it) }
                FileOption(
                    Icons.Rounded.PushPin,
                    if (allPinnedInTab) "Unpin from top" else "Pin to top"
                ) {
                    onDismissRequest()
                    tab.togglePin(targetFiles)
                }
            }

            val isPinable = targetFiles.isNotEmpty() && targetFiles.all {
                it is LocalFileHolder || (
                    it is com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder &&
                        java.io.File(it.uniquePath).let { f -> f.exists() && f.canRead() }
                    )
            }
            if (isPinable) {
                val pinnedFiles = globalClass.preferencesManager.pinnedFiles
                val allPinned = targetFiles.all { it.uniquePath in pinnedFiles }
                if (allPinned) {
                    FileOption(
                        Icons.Rounded.PushPin,
                        stringResource(R.string.unpin_from_home_tab)
                    ) {
                        onDismissRequest()
                        globalClass.preferencesManager.unpinFiles(targetFiles.map { it.uniquePath })
                        globalClass.showMsg(R.string.done)
                        tab.unselectAllFiles()
                    }
                } else {
                    FileOption(Icons.Rounded.PushPin, stringResource(R.string.pin_to_home_tab)) {
                        onDismissRequest()
                        val oldList = globalClass.preferencesManager.pinnedFiles
                        globalClass.preferencesManager.pinnedFiles =
                            oldList + targetFiles.map { it.uniquePath }.filter { it !in oldList }
                        globalClass.showMsg(R.string.done)
                        tab.unselectAllFiles()
                    }
                }
            }

            if (isRequestPinShortcutSupported(context) &&
                tab.activeFolder is LocalFileHolder &&
                targetContentHolder is LocalFileHolder &&
                (isSingleFile || isSingleFolder)
            ) {
                var showShortcutNameDialog by remember { mutableStateOf(false) }

                FileOption(Icons.Rounded.Home, stringResource(R.string.add_to_home_screen)) {
                    showShortcutNameDialog = true
                }

                if (showShortcutNameDialog) {
                    var shortcutName by remember { mutableStateOf(targetContentHolder.displayName) }
                    AlertDialog(
                        onDismissRequest = { showShortcutNameDialog = false },
                        title = { Text(stringResource(R.string.add_to_home_screen)) },
                        text = {
                            OutlinedTextField(
                                value = shortcutName,
                                onValueChange = { shortcutName = it },
                                label = { Text(stringResource(R.string.shortcut_name)) },
                                singleLine = true
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                showShortcutNameDialog = false
                                onDismissRequest()
                                tab.addToHomeScreen(
                                    context,
                                    targetContentHolder as LocalFileHolder,
                                    shortcutName.trim().ifBlank { targetContentHolder.displayName }
                                )
                                tab.unselectAllFiles()
                            }) { Text(stringResource(R.string.add_to_home_screen)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showShortcutNameDialog = false }) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    )
                }
            }

            if (isSingleFile && (
                    targetContentHolder is LocalFileHolder ||
                        targetContentHolder is com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder
                    )
            ) {
                FileOption(Icons.Rounded.EditNote, stringResource(R.string.edit_with_text_editor)) {
                    onDismissRequest()
                    val editorTarget = when (targetContentHolder) {
                        is LocalFileHolder -> targetContentHolder
                        else -> LocalFileHolder(java.io.File(targetContentHolder.uniquePath))
                    }
                    globalClass.textEditorManager.openTextEditor(
                        editorTarget,
                        context,
                        knownSize = targetContentHolder.size
                    )
                    tab.unselectAllFiles()
                }
                if (targetContentHolder is LocalFileHolder) {
                    if (!targetContentHolder.isFolder) {
                        FileOption(Icons.Rounded.Image, "Open in Image Viewer") {
                            onDismissRequest()
                            targetContentHolder.openFileWithPackage(
                                context,
                                context.packageName,
                                com.techflyers.compose.file.explorer.screen.viewer.image.ImageViewerActivity::class.java.name
                            )
                            tab.unselectAllFiles()
                        }
                    }

                    if (com.techflyers.compose.file.explorer.screen.textEditor.FileRunner.isRunnable(targetContentHolder.file)) {
                        FileOption(Icons.Rounded.Terminal, "Run (${com.techflyers.compose.file.explorer.screen.textEditor.FileRunner.getRunnerLabel(targetContentHolder.file)})") {
                            onDismissRequest()
                            com.techflyers.compose.file.explorer.screen.textEditor.FileRunner.runFile(context, targetContentHolder.file)
                            tab.unselectAllFiles()
                        }
                    }

                    if (targetContentHolder.isApkBundle()) {
                        FileOption(Icons.Rounded.Merge, stringResource(R.string.convert_to_apk)) {
                            onDismissRequest()
                            globalClass.taskManager.addTaskAndRun(
                                ApksMergeTask(targetContentHolder),
                                ApksMergeTaskParameters(
                                    globalClass.preferencesManager.signMergedApkBundleFiles
                                )
                            )
                            tab.unselectAllFiles()
                        }
                    }
                }
            }

            if (tab.activeFolder is LocalFileHolder ||
                tab.activeFolder is com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder ||
                tab.activeFolder is com.techflyers.compose.file.explorer.screen.main.tab.files.holder.SafFileHolder
            ) {
                FileOption(Icons.Rounded.Compress, stringResource(R.string.compress)) {
                    CompressTask(targetFiles).let { task ->
                        globalClass.taskManager.addTask(task, false)
                        tab.toggleCompressTaskDialog(task)
                    }
                    onDismissRequest()
                    tab.unselectAllFiles()
                }
            }

            if (tab.activeFolder !is ZipFileHolder) {
                val isArchive = targetFiles.isNotEmpty() && targetFiles.all {
                    when (it) {
                        is LocalFileHolder -> com.techflyers.compose.file.explorer.screen.main.tab.files.zip.ArchiveManager.isSupportedArchiveFile(it.file)
                        is UsbFileHolder,
                        is com.techflyers.compose.file.explorer.screen.main.tab.files.holder.SafFileHolder,
                        is com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder -> !it.isFolder && (
                            com.techflyers.compose.file.explorer.screen.main.tab.files.zip.ArchiveManager.isNativeArchivePath(it.displayName) ||
                                com.techflyers.compose.file.explorer.screen.main.tab.files.zip.ArchiveManager.isNativeArchive(it.extension)
                            )
                        else -> false
                    }
                }

                if (isArchive) {
                    var showPasswordPrompt by remember { mutableStateOf(false) }
                    var pendingExtractInParentDirect by remember { mutableStateOf(false) }

                    fun triggerExtraction(extractInParentDirect: Boolean) {
                        val hasEncryptedZip = targetFiles.any { file ->
                            if (file !is LocalFileHolder) return@any false
                            val resolved = com.techflyers.compose.file.explorer.screen.main.tab.files.zip.ArchiveManager
                                .resolveMultiPartArchive(file.file).primaryFile
                            resolved.extension.lowercase() == "zip" && try {
                                net.lingala.zip4j.ZipFile(resolved).isEncrypted
                            } catch (e: Exception) {
                                false
                            }
                        }
                        if (hasEncryptedZip) {
                            pendingExtractInParentDirect = extractInParentDirect
                            showPasswordPrompt = true
                        } else {
                            onDismissRequest()
                            val task = com.techflyers.compose.file.explorer.screen.main.tab.files.task.ExtractTask(targetFiles)
                            globalClass.taskManager.addTaskAndRun(
                                task,
                                com.techflyers.compose.file.explorer.screen.main.tab.files.task.ExtractTaskParameters(
                                    extractInParentDirect = extractInParentDirect
                                )
                            )
                            tab.unselectAllFiles()
                        }
                    }

                    FileOption(Icons.Rounded.Merge, "Extract to Folder") {
                        triggerExtraction(extractInParentDirect = false)
                    }

                    FileOption(Icons.Rounded.FolderOpen, "Extract Here (in Parent Folder)") {
                        triggerExtraction(extractInParentDirect = true)
                    }

                    if (showPasswordPrompt) {
                        com.techflyers.compose.file.explorer.screen.viewer.pdf.ui.PdfPasswordDialog(
                            onPasswordSubmit = { password ->
                                showPasswordPrompt = false
                                onDismissRequest()
                                val task = com.techflyers.compose.file.explorer.screen.main.tab.files.task.ExtractTask(targetFiles)
                                globalClass.taskManager.addTaskAndRun(
                                    task,
                                    com.techflyers.compose.file.explorer.screen.main.tab.files.task.ExtractTaskParameters(
                                        password = password,
                                        extractInParentDirect = pendingExtractInParentDirect
                                    )
                                )
                                tab.unselectAllFiles()
                            },
                            onDismiss = {
                                showPasswordPrompt = false
                            }
                        )
                    }
                }
            }

            val imageExtensions = com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.imageFileType
            val isAllImages = selectedFilesCount >= 2 && targetFiles.all {
                it is LocalFileHolder && it.isFile() && it.extension.lowercase() in imageExtensions
            }

            if (isAllImages) {
                var showMergeImagesDialog by remember { mutableStateOf(false) }
                FileOption(Icons.Rounded.Merge, "Merge Images") {
                    showMergeImagesDialog = true
                }

                if (showMergeImagesDialog) {
                    MergeImagesDialog(
                        show = showMergeImagesDialog,
                        targetFiles = targetFiles,
                        tab = tab,
                        onDismissRequest = {
                            showMergeImagesDialog = false
                            onDismissRequest()
                        }
                    )
                }
            }

            val hasImageFiles = selectedFilesCount >= 1 && targetFiles.all {
                it is LocalFileHolder && it.isFile() && it.extension.lowercase() in imageExtensions
            }

            if (hasImageFiles) {
                var showImagesToPdfDialog by remember { mutableStateOf(false) }
                FileOption(Icons.Rounded.PictureAsPdf, if (selectedFilesCount > 1) "Convert Images to PDF" else "Convert to PDF") {
                    showImagesToPdfDialog = true
                }

                if (showImagesToPdfDialog) {
                    ImagesToPdfDialog(
                        show = showImagesToPdfDialog,
                        targetFiles = targetFiles,
                        tab = tab,
                        onDismissRequest = {
                            showImagesToPdfDialog = false
                            onDismissRequest()
                        }
                    )
                }

                var showConvertImageFormatDialog by remember { mutableStateOf(false) }
                val label = if (selectedFilesCount > 1) "Batch Convert Images" else "Convert Image Format"
                FileOption(Icons.Rounded.Transform, label) {
                    showConvertImageFormatDialog = true
                }

                if (showConvertImageFormatDialog) {
                    ConvertImageFormatDialog(
                        show = showConvertImageFormatDialog,
                        targetFiles = targetFiles,
                        tab = tab,
                        onDismissRequest = {
                            showConvertImageFormatDialog = false
                            onDismissRequest()
                        }
                    )
                }
            }

            val isAllPdfs = selectedFilesCount >= 2 && targetFiles.all {
                it is LocalFileHolder && it.isFile() && it.extension.lowercase() == "pdf"
            }

            if (isAllPdfs) {
                var showMergePdfDialog by remember { mutableStateOf(false) }
                FileOption(Icons.Rounded.Merge, "Merge PDFs") {
                    showMergePdfDialog = true
                }

                if (showMergePdfDialog) {
                    MergePdfDialog(
                        show = showMergePdfDialog,
                        targetFiles = targetFiles,
                        tab = tab,
                        onDismissRequest = {
                            showMergePdfDialog = false
                            onDismissRequest()
                        }
                    )
                }
            }

            if (isSingleFile && targetContentHolder is LocalFileHolder &&
                targetContentHolder.file.extension.equals("pdf", ignoreCase = true)
            ) {
                var showMarkdownDialog by remember { mutableStateOf(false) }
                FileOption(Icons.Rounded.Description, stringResource(R.string.convert_to_markdown)) {
                    showMarkdownDialog = true
                }

                if (showMarkdownDialog) {
                    PdfToMarkdownDialog(
                        sourceUri = Uri.fromFile(targetContentHolder.file),
                        pdfName = targetContentHolder.file.name,
                        saveFolder = targetContentHolder.file.parentFile,
                        onSaved = {
                            showMarkdownDialog = false
                            tab.unselectAllFiles()
                            tab.reloadFiles()
                            onDismissRequest()
                        },
                        onDismiss = {
                            showMarkdownDialog = false
                            onDismissRequest()
                        }
                    )
                }
            }

            val audioExtensions = listOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "wma")
            val isAllAudio = selectedFilesCount >= 2 && targetFiles.all {
                it is LocalFileHolder && it.isFile() && it.extension.lowercase() in audioExtensions
            }

            if (isAllAudio) {
                var showMergeAudioDialog by remember { mutableStateOf(false) }
                FileOption(Icons.Rounded.Merge, "Merge Audio") {
                    showMergeAudioDialog = true
                }

                if (showMergeAudioDialog) {
                    MergeAudioDialog(
                        show = showMergeAudioDialog,
                        targetFiles = targetFiles,
                        tab = tab,
                        onDismissRequest = {
                            showMergeAudioDialog = false
                            onDismissRequest()
                        }
                    )
                }
            }

            val videoExtensions = listOf("mp4", "mkv", "mov", "webm", "3gp", "avi", "ts")
            val isAllVideo = selectedFilesCount >= 2 && targetFiles.all {
                it is LocalFileHolder && it.isFile() && it.extension.lowercase() in videoExtensions
            }

            if (isAllVideo) {
                var showMergeVideoDialog by remember { mutableStateOf(false) }
                FileOption(Icons.Rounded.Merge, "Merge Videos") {
                    showMergeVideoDialog = true
                }

                if (showMergeVideoDialog) {
                    MergeVideoDialog(
                        show = showMergeVideoDialog,
                        targetFiles = targetFiles,
                        tab = tab,
                        onDismissRequest = {
                            showMergeVideoDialog = false
                            onDismissRequest()
                        }
                    )
                }
            }

            if (isSingleFile && targetContentHolder is LocalFileHolder &&
                targetContentHolder.file.extension.isNotEmpty() &&
                globalClass.preferencesManager.hasDefaultOpeningMethod(targetContentHolder.file.extension)
            ) {
                FileOption(
                    Icons.Rounded.OpenInNewOff,
                    stringResource(R.string.remove_default_opening_method)
                ) {
                    val ext = targetContentHolder.file.extension
                    globalClass.preferencesManager.clearDefaultOpeningMethod(ext)
                    globalClass.showMsg(
                        context.getString(R.string.default_cleared_for, ext)
                    )
                    onDismissRequest()
                }
            }

            if (targetFiles.isNotEmpty()) {
                val hiddenPaths = globalClass.preferencesManager.manuallyHiddenPaths
                val allHidden = targetFiles.all { it.uniquePath in hiddenPaths }
                FileOption(
                    if (allHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                    if (allHidden) "Unhide" else "Hide"
                ) {
                    val updated = hiddenPaths.toMutableSet()
                    if (allHidden) {
                        targetFiles.forEach { updated.remove(it.uniquePath) }
                    } else {
                        targetFiles.forEach { updated.add(it.uniquePath) }
                    }
                    globalClass.preferencesManager.manuallyHiddenPaths = updated
                    tab.updateContentSnapshot()
                    tab.unselectAllFiles()
                    globalClass.showMsg(
                        if (allHidden) "Unhidden ${targetFiles.size} item(s)"
                        else "Hidden ${targetFiles.size} item(s)"
                    )
                    onDismissRequest()
                }
            }
        }
    }
}

@Composable
fun FileOption(
    icon: ImageVector,
    text: String,
    highlight: Color = Color.Unspecified,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable {
                onClick()
            }
            .padding(vertical = 16.dp, horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            modifier = Modifier.size(21.dp),
            imageVector = icon,
            tint = if (highlight == Color.Unspecified) MaterialTheme.colorScheme.onSurface else highlight,
            contentDescription = null
        )
        Space(size = 12.dp)
        Text(
            text = text,
            color = if (highlight == Color.Unspecified) MaterialTheme.colorScheme.onSurface else highlight
        )
    }
}
