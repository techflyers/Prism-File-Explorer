package com.techflyers.compose.file.explorer.screen.main.tab.files.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddTask
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.SelectionRibbonSettingsDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import com.techflyers.compose.file.explorer.common.icons.getSortIcon
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.block
import com.techflyers.compose.file.explorer.common.detectVerticalSwipe
import com.techflyers.compose.file.explorer.common.ui.Space
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.task.CopyTask
import com.techflyers.compose.file.explorer.screen.main.tab.files.task.CopyTaskParameters
import com.techflyers.compose.file.explorer.screen.share.getSharedFileName
import com.techflyers.compose.file.explorer.screen.share.saveSharedFilesToFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BottomOptionsBar(tab: FilesTab, forceLandscapeOverride: Boolean = false) {
    val context = LocalContext.current
    val prefs = globalClass.preferencesManager
    val enableBottomToolbar = prefs.enableBottomToolbar && !forceLandscapeOverride
    LaunchedEffect(
        tab.activeFolder.uniquePath,
        prefs.defaultSortMethod,
        prefs.reverse,
        prefs.showFoldersFirst
    ) {
        tab.updateSortingConfig()
    }
    val bottomOptionsBarState by tab.bottomOptionsBarState.collectAsState()
    val isSelectionActive = tab.selectedFilesCount > 0 || bottomOptionsBarState.showQuickOptions || tab.selectedFiles.isNotEmpty()
    val isRecycleBin = bottomOptionsBarState.showEmptyRecycleBinButton || (tab.activeFolder is LocalFileHolder &&
            ((tab.activeFolder as LocalFileHolder).hasParent(globalClass.recycleBinDir) ||
                    tab.activeFolder.uniquePath == globalClass.recycleBinDir.uniquePath))

    val taskManager = globalClass.taskManager
    val version = taskManager.pendingTasksVersion
    val mostRecentCopyTask = remember(version) {
        taskManager.pendingTasks.filterIsInstance<CopyTask>().lastOrNull()
    }
    var showSettingsDialog by remember { mutableStateOf(false) }

    if (globalClass.isShareMode && (globalClass.shareUris.isNotEmpty() || !globalClass.shareText.isNullOrEmpty())) {
        ShareModeSaveBar(tab)
        return
    }

    if (isSelectionActive && tab.selectedFiles.isNotEmpty()) {
        val isTwoRows = globalClass.preferencesManager.selectionRibbonTwoRows
        val selectionConfigs = remember(globalClass.preferencesManager.selectionRibbonActions) {
            BottomBarConfigUtils.parseSelectionActions(globalClass.preferencesManager.selectionRibbonActions)
        }
        val enabledSelectionActions = selectionConfigs.filter { it.isEnabled }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .block(shape = RectangleShape)
                .combinedClickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {},
                    onLongClick = { showSettingsDialog = true }
                )
                .then(
                    if (!globalClass.preferencesManager.disableNavigationGestures) {
                        Modifier.detectVerticalSwipe(
                            onSwipeUp = {
                                tab.toggleFileOptionsMenu(tab.selectedFiles.values.first())
                            }
                        )
                    } else Modifier
                )
        ) {
            HorizontalDivider()
            @OptIn(ExperimentalMaterial3Api::class)
            @Composable
            fun RowScope.SelectionRibbonIconButton(
                tooltip: String,
                onClick: () -> Unit,
                content: @Composable () -> Unit
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                        tooltip = { PlainTooltip { Text(tooltip) } },
                        state = rememberTooltipState()
                    ) {
                        IconButton(onClick = onClick) {
                            content()
                        }
                    }
                }
            }

            if (isRecycleBin) {
                Row(Modifier.fillMaxWidth()) {
                    val isAllSelected = tab.dragSelectionVersion >= 0 && tab.areAllVisibleFilesSelected()
                    SelectionRibbonIconButton(
                        tooltip = stringResource(if (isAllSelected) R.string.deselect_all else R.string.select_all),
                        onClick = { tab.selectAllFiles(invertIfAllSelected = true) }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SelectAll,
                            contentDescription = stringResource(if (isAllSelected) R.string.deselect_all else R.string.select_all)
                        )
                    }
                    SelectionRibbonIconButton(
                        tooltip = stringResource(R.string.restore),
                        onClick = { tab.restoreSelectedFiles() }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestoreFromTrash,
                            contentDescription = stringResource(R.string.restore)
                        )
                    }
                    SelectionRibbonIconButton(
                        tooltip = stringResource(R.string.empty),
                        onClick = {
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
                    SelectionRibbonIconButton(
                        tooltip = stringResource(R.string.delete),
                        onClick = { tab.toggleDeleteConfirmationDialog(true) }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = stringResource(R.string.delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    SelectionRibbonIconButton(
                        tooltip = stringResource(R.string.file_properties),
                        onClick = { tab.toggleFilePropertiesDialog(true) }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = stringResource(R.string.file_properties)
                        )
                    }
                }
            } else {
                @Composable
                fun RowScope.RenderSelectionItem(actionId: String) {
                    when (actionId) {
                        BottomBarSelectionAction.SELECT_ALL.id -> {
                            val isAllSelected = tab.dragSelectionVersion >= 0 && tab.areAllVisibleFilesSelected()
                            SelectionRibbonIconButton(
                                tooltip = stringResource(if (isAllSelected) R.string.deselect_all else R.string.select_all),
                                onClick = { tab.selectAllFiles(invertIfAllSelected = true) }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SelectAll,
                                    contentDescription = stringResource(if (isAllSelected) R.string.deselect_all else R.string.select_all)
                                )
                            }
                        }
                        BottomBarSelectionAction.DELETE.id -> {
                            SelectionRibbonIconButton(
                                tooltip = stringResource(R.string.delete),
                                onClick = { tab.toggleDeleteConfirmationDialog(true) }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = stringResource(R.string.delete),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        BottomBarSelectionAction.CUT.id -> {
                            val crossTabItems = globalClass.mainActivityManager.getAllSelectedFilesAcrossTabs()
                            val tabsWithSel = globalClass.mainActivityManager.getTabsWithSelectionsCount()
                            val cutTooltip = if (tabsWithSel > 1) {
                                "${stringResource(R.string.cut)} (${crossTabItems.size} across $tabsWithSel tabs)"
                            } else {
                                stringResource(R.string.cut)
                            }
                            SelectionRibbonIconButton(
                                tooltip = cutTooltip,
                                onClick = {
                                    val capture = if (tabsWithSel > 1) crossTabItems else tab.selectedFiles.values.toList()
                                    val copyHereTarget = tab.copyHereTargetFolder
                                        ?: globalClass.mainActivityManager.state.value.tabs
                                            .filterIsInstance<FilesTab>()
                                            .firstOrNull { it.copyHereTargetFolder != null }
                                            ?.copyHereTargetFolder
                                    if (copyHereTarget != null) {
                                        tab.requestCopyHereTransfer(
                                            items = capture,
                                            targetFolder = copyHereTarget,
                                            deleteSourceFiles = true
                                        )
                                    } else {
                                        globalClass.taskManager.addTask(
                                            CopyTask(capture, deleteSourceFiles = true)
                                        )
                                        globalClass.mainActivityManager.clearAllTabSelections()
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCut,
                                    contentDescription = cutTooltip
                                )
                            }
                        }
                        BottomBarSelectionAction.COPY.id -> {
                            val crossTabItems = globalClass.mainActivityManager.getAllSelectedFilesAcrossTabs()
                            val tabsWithSel = globalClass.mainActivityManager.getTabsWithSelectionsCount()
                            val copyTooltip = if (tabsWithSel > 1) {
                                "${stringResource(R.string.copy)} (${crossTabItems.size} across $tabsWithSel tabs)"
                            } else {
                                stringResource(R.string.copy)
                            }
                            SelectionRibbonIconButton(
                                tooltip = copyTooltip,
                                onClick = {
                                    val capture = if (tabsWithSel > 1) crossTabItems else tab.selectedFiles.values.toList()
                                    val copyHereTarget = tab.copyHereTargetFolder
                                        ?: globalClass.mainActivityManager.state.value.tabs
                                            .filterIsInstance<FilesTab>()
                                            .firstOrNull { it.copyHereTargetFolder != null }
                                            ?.copyHereTargetFolder
                                    if (copyHereTarget != null) {
                                        tab.requestCopyHereTransfer(
                                            items = capture,
                                            targetFolder = copyHereTarget,
                                            deleteSourceFiles = false
                                        )
                                    } else {
                                        globalClass.taskManager.addTask(
                                            CopyTask(capture, deleteSourceFiles = false)
                                        )
                                        globalClass.mainActivityManager.clearAllTabSelections()
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FileCopy,
                                    contentDescription = copyTooltip
                                )
                            }
                        }
                        BottomBarSelectionAction.COPY_CONTENT.id -> {
                            val singleTextItem = if (tab.selectedFiles.size == 1) {
                                (tab.selectedFiles.values.first() as? LocalFileHolder)?.takeIf {
                                    it.isFile() && com.techflyers.compose.file.explorer.screen.main.tab.files.misc.GalleryBadgeMetadata.isTextOrCodeFile(it)
                                }
                            } else null
                            if (singleTextItem != null) {
                                val clipboardScope = rememberCoroutineScope()
                                SelectionRibbonIconButton(
                                    tooltip = "Copy file contents to clipboard",
                                    onClick = {
                                        clipboardScope.launch {
                                            if (singleTextItem.size > 1_048_576L) {
                                                globalClass.showMsg("File is larger than 1 MB; open it to copy")
                                                return@launch
                                            }
                                            val text = withContext(Dispatchers.IO) {
                                                runCatching { singleTextItem.file.readText(Charsets.UTF_8) }.getOrNull()
                                            }
                                            if (text != null) {
                                                val cb = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                                cb?.setPrimaryClip(android.content.ClipData.newPlainText(singleTextItem.displayName, text))
                                                globalClass.showMsg("Copied ${singleTextItem.displayName} contents")
                                            } else {
                                                globalClass.showMsg("Failed to read file contents")
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy file contents"
                                    )
                                }
                            }
                        }
                        BottomBarSelectionAction.RENAME.id -> {
                            SelectionRibbonIconButton(
                                tooltip = stringResource(R.string.rename),
                                onClick = { tab.toggleRenameDialog(true) }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FormatColorText,
                                    contentDescription = stringResource(R.string.rename)
                                )
                            }
                        }
                        BottomBarSelectionAction.SHARE.id -> {
                            SelectionRibbonIconButton(
                                tooltip = stringResource(R.string.share),
                                onClick = {
                                    val hasFolders = tab.selectedFiles.values.any { it.isFolder }
                                    if (hasFolders) {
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
                            val singleLocalFile = tab.selectedFiles.size == 1 &&
                                    tab.selectedFiles.values.first().let {
                                        it is LocalFileHolder && it.isFile()
                                    }
                            if (singleLocalFile) {
                                SelectionRibbonIconButton(
                                    tooltip = stringResource(R.string.open_with),
                                    onClick = {
                                        tab.targetFile = tab.selectedFiles.values.first()
                                        tab.toggleOpenWithDialog(true)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = stringResource(R.string.open_with)
                                    )
                                }
                            }
                        }
                        BottomBarSelectionAction.PROPERTIES.id -> {
                            SelectionRibbonIconButton(
                                tooltip = stringResource(R.string.file_properties),
                                onClick = { tab.toggleFilePropertiesDialog(true) }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = stringResource(R.string.file_properties)
                                )
                            }
                        }
                        BottomBarSelectionAction.MORE.id -> {
                            SelectionRibbonIconButton(
                                tooltip = stringResource(R.string.options),
                                onClick = {
                                    if (tab.selectedFiles.isNotEmpty()) {
                                        tab.toggleFileOptionsMenu(tab.selectedFiles.values.first())
                                    }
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

                if (isTwoRows && enabledSelectionActions.size > 2) {
                    val half = (enabledSelectionActions.size + 1) / 2
                    val row1 = enabledSelectionActions.take(half)
                    val row2 = enabledSelectionActions.drop(half)

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        row1.forEach { RenderSelectionItem(it.id) }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        row2.forEach { RenderSelectionItem(it.id) }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        enabledSelectionActions.forEach { RenderSelectionItem(it.id) }
                    }
                }
            }
        }
    }

    if (enableBottomToolbar && tab.selectedFiles.isEmpty()) {
        val state = bottomOptionsBarState

        HorizontalDivider()

        Row(
            Modifier
                .fillMaxWidth()
                .block(shape = RectangleShape)
                .then(
                    if (!globalClass.preferencesManager.disableNavigationGestures) {
                        Modifier.detectVerticalSwipe(
                            onSwipeUp = {
                                tab.toggleBookmarksDialog(true)
                            }
                        )
                    } else Modifier
                )
        ) {
            if (state.showEmptyRecycleBinButton) {
                BottomOptionsBarButton(Icons.Rounded.DeleteSweep, stringResource(R.string.empty)) {
                    tab.unselectAllFiles(false)
                    tab.activeFolderContent.forEach {
                        tab.selectedFiles[it.uniquePath] = it
                    }
                    tab.quickReloadFiles()
                    tab.toggleDeleteConfirmationDialog(true)
                }

                if (state.showRestoreButton && tab.selectedFiles.isNotEmpty()) {
                    BottomOptionsBarButton(Icons.Rounded.RestoreFromTrash, stringResource(R.string.restore)) {
                        tab.restoreSelectedFiles()
                    }
                }

                val pasteDestination = FilesTab.resolvePasteDestination(tab.activeFolder, tab.selectedCategory)
                if (mostRecentCopyTask != null && pasteDestination != null) {
                    BottomOptionsBarButton(
                        imageVector = Icons.Rounded.ContentPaste,
                        text = stringResource(if (mostRecentCopyTask.deleteSourceFiles) R.string.move_here else R.string.paste_here),
                        onLongClick = {
                            taskManager.runAllCopyTasks(CopyTaskParameters(pasteDestination))
                        }
                    ) {
                        taskManager.runTask(
                            mostRecentCopyTask.id,
                            CopyTaskParameters(pasteDestination)
                        )
                    }
                }
            } else {
                BottomOptionsBarButton(Icons.Rounded.AddTask, stringResource(R.string.tasks)) {
                    tab.toggleTasksPanel(true)
                }
            }

            BottomOptionsBarButton(Icons.Rounded.Search, stringResource(R.string.search)) {
                tab.toggleSearchPenal(true)
            }

            if (!state.showEmptyRecycleBinButton && state.showCreateNewContentButton) {
                BottomOptionsBarButton(Icons.Rounded.Add, stringResource(R.string.create)) {
                    tab.toggleCreateNewFileDialog(true)
                }
            }

            if (state.showMoreOptionsButton && tab.selectedFiles.isNotEmpty()) {
                val isAllSelected = tab.dragSelectionVersion >= 0 && tab.areAllVisibleFilesSelected()
                BottomOptionsBarButton(
                    Icons.Rounded.SelectAll,
                    stringResource(if (isAllSelected) R.string.deselect_all else R.string.select_all)
                ) {
                    tab.selectAllFiles(invertIfAllSelected = true)
                }

                BottomOptionsBarButton(Icons.Rounded.MoreVert, stringResource(R.string.options)) {
                    tab.toggleFileOptionsMenu(tab.selectedFiles.values.first())
                }
            } else {
                BottomOptionsBarButton(Icons.Rounded.Bookmark, stringResource(R.string.bookmarks)) {
                    tab.toggleBookmarksDialog(true)
                }
            }
        }
    }

    if (showSettingsDialog) {
        SelectionRibbonSettingsDialog(onDismiss = { showSettingsDialog = false })
    }
}

@Composable
fun RowScope.BottomOptionsBarButton(
    imageVector: ImageVector,
    text: String,
    view: @Composable () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val preferencesManager = globalClass.preferencesManager

    Column(
        modifier = Modifier
            .weight(1f)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (!preferencesManager.showBottomBarLabels) {
            Space(size = 4.dp)
        }

        Icon(
            modifier = Modifier.size(20.dp),
            imageVector = imageVector,
            contentDescription = text
        )

        Space(size = 4.dp)

        if (preferencesManager.showBottomBarLabels) {
            Text(
                text = text,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }

        view()
    }
}

@Composable
fun ShareModeSaveBar(tab: FilesTab) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isSaving by remember { mutableStateOf(false) }
    val fileLabel = when {
        globalClass.shareUris.size == 1 ->
            getSharedFileName(context, globalClass.shareUris[0])
                ?: stringResource(R.string.unknown_file)
        globalClass.shareUris.size > 1 ->
            stringResource(R.string.shared_files_count, globalClass.shareUris.size)
        else -> stringResource(R.string.share_saving_file).format("text")
    }

    HorizontalDivider()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = fileLabel,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = { globalClass.clearShareMode() }
            ) {
                Text(text = stringResource(R.string.cancel))
            }
            Button(
                modifier = Modifier.weight(1f),
                enabled = !isSaving && tab.activeFolder.canWrite,
                onClick = {
                    coroutineScope.launch {
                        isSaving = true
                        val ok = withContext(Dispatchers.IO) {
                            saveSharedFilesToFolder(
                                context,
                                globalClass.shareUris,
                                tab,
                                globalClass.shareText
                            )
                        }
                        isSaving = false
                        if (ok) {
                            globalClass.clearShareMode()
                            globalClass.showMsg(R.string.share_files_saved)
                            tab.reloadFiles()
                        } else {
                            globalClass.showMsg(R.string.share_failed_to_save)
                        }
                    }
                }
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Space(size = 8.dp)
                    Text(text = stringResource(R.string.saving))
                } else {
                    Icon(
                        modifier = Modifier.size(16.dp),
                        imageVector = Icons.Rounded.SaveAlt,
                        contentDescription = null
                    )
                    Space(size = 8.dp)
                    Text(text = stringResource(R.string.share_button_save_here))
                }
            }
        }
    }
}
