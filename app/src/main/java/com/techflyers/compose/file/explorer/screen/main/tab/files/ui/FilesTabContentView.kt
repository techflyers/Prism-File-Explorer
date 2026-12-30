package com.techflyers.compose.file.explorer.screen.main.tab.files.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.showMsg
import com.techflyers.compose.file.explorer.saf.SafStorageManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager
import java.io.File
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ApkPreviewDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ArchiveErrorDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ArchivePasswordDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.BookmarksDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.CopyHereConfirmationDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.CreateNewFileDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.DeleteConfirmationDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.DragDropActionDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.FileCompressionDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.FileOptionsMenuDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.FilePropertiesDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.FileSortingMenuDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.FileViewConfigDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ImportPrefsDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.OpenWithAppListDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.RenameBookmarkDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.RenameDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.SavedDirectoryComparisonDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.SearchDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ShareFolderCompressDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.TaskConflictDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.TaskPanel
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.TaskRunningDialog

@Composable
fun ColumnScope.FilesTabContentView(tab: FilesTab) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val prefs = globalClass.preferencesManager
    val filterAtBottom = prefs.filterBarAtBottom

    androidx.compose.runtime.LaunchedEffect(tab.id) {
        if (!tab.isCreated) {
            tab.onTabStarted()
        }
    }

    Dialogs(tab)
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .onGloballyPositioned { coordinates ->
                tab.contentViewCoordinates = coordinates
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (prefs.showPathBar) {
                BreadcrumbBar(tab)
            }
            if (!filterAtBottom) {
                if (tab.activeFolder is VirtualFileHolder) {
                    FormatRibbon(tab, compact = isLandscape)
                } else {
                    TypeFilterRibbon(tab)
                }
            }
            InfoRow()
            val isRestrictedOrShizuku = tab.activeFolder is com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder ||
                (tab.activeFolder is LocalFileHolder && SafStorageManager.isRestrictedAndroidFolder(tab.activeFolder.uniquePath))
            if (isRestrictedOrShizuku && !ShizukuManager.isPrivileged) {
                val context = LocalContext.current
                val bannerText = when {
                    ShizukuManager.isBinderAlive && !ShizukuManager.isShizukuGranted ->
                        stringResource(R.string.shizuku_banner_authorize, ShizukuManager.detectedManagerName)
                    ShizukuManager.isShizukuInstalled ->
                        stringResource(R.string.shizuku_banner_disconnected, ShizukuManager.detectedManagerName)
                    else ->
                        stringResource(R.string.shizuku_banner_restricted)
                }
                val actionLabel = when {
                    ShizukuManager.isBinderAlive && !ShizukuManager.isShizukuGranted ->
                        stringResource(R.string.shizuku_action_authorize)
                    ShizukuManager.isShizukuInstalled ->
                        stringResource(R.string.shizuku_action_open_manager, ShizukuManager.detectedManagerName)
                    else ->
                        stringResource(R.string.shizuku_action_settings)
                }
                androidx.compose.material3.Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text(
                            text = bannerText,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                when {
                                    ShizukuManager.isBinderAlive && !ShizukuManager.isShizukuGranted -> {
                                        tab.pendingShizukuPermissionFolder = tab.activeFolder
                                        ShizukuManager.requestShizukuPermission()
                                    }
                                    ShizukuManager.isShizukuInstalled -> {
                                        tab.pendingShizukuPermissionFolder = tab.activeFolder
                                        if (!ShizukuManager.openManagerApp(context)) {
                                            context.startActivity(
                                                android.content.Intent(
                                                    context,
                                                    com.techflyers.compose.file.explorer.screen.preferences.PreferencesActivity::class.java
                                                )
                                            )
                                        }
                                    }
                                    else -> {
                                        context.startActivity(
                                            android.content.Intent(
                                                context,
                                                com.techflyers.compose.file.explorer.screen.preferences.PreferencesActivity::class.java
                                            )
                                        )
                                    }
                                }
                            }
                        ) {
                            Text(actionLabel)
                        }
                    }
                }
            }
            if (tab.showTextFilterBar && tab.activeFolder !is VirtualFileHolder) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = tab.filterQuery,
                        onValueChange = {
                            tab.filterQuery = it
                            tab.updateContentSnapshot()
                            tab.pruneSelectionToVisible()
                        },
                        singleLine = true,
                        placeholder = { Text("Filter current folder…") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    if (tab.filterQuery.isNotEmpty()) {
                                        tab.filterQuery = ""
                                        tab.updateContentSnapshot()
                                        tab.pruneSelectionToVisible()
                                    } else {
                                        tab.showTextFilterBar = false
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear or close filter",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            HorizontalDivider(modifier = Modifier, thickness = 1.dp)
            if (tab.isTreeViewEnabled && tab.activeFolder !is VirtualFileHolder) {
                DirectoryTreeView(tab = tab, modifier = Modifier.weight(1f))
            } else {
                FilesList(tab)
            }
            if (filterAtBottom) {
                HorizontalDivider(modifier = Modifier, thickness = 0.5.dp)
                if (tab.activeFolder is VirtualFileHolder) {
                    FormatRibbon(tab, compact = isLandscape)
                } else {
                    TypeFilterRibbon(tab)
                }
            }
            BottomOptionsBar(tab, forceLandscapeOverride = isLandscape)
        }
        DragDropFloatingPill(tab)
    }
}


@Composable
fun Dialogs(tab: FilesTab) {
    val dialogsState = tab.dialogsState.collectAsState()

    ApkPreviewDialog(
        show = dialogsState.value.showApkDialog && tab.targetFile != null && tab.targetFile is LocalFileHolder,
        tab = tab,
        onDismissRequest = { tab.toggleApkDialog(null) }
    )

    OpenWithAppListDialog(
        show = dialogsState.value.showOpenWithDialog && tab.targetFile != null && (
            tab.targetFile is LocalFileHolder ||
                tab.targetFile is com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder
            ),
        tab = tab,
        onDismissRequest = { tab.toggleOpenWithDialog(false) }
    )

    BookmarksDialog(
        show = dialogsState.value.showBookmarkDialog,
        tab = tab,
        onDismissRequest = { tab.toggleBookmarksDialog(false) }
    )

    val bookmarkToRename = dialogsState.value.bookmarkToRename
    if (bookmarkToRename != null) {
        val currentTitle = globalClass.preferencesManager.getBookmarkTitle(bookmarkToRename.uniquePath)
            ?: bookmarkToRename.displayName
        RenameBookmarkDialog(
            show = true,
            currentName = currentTitle,
            targetPath = bookmarkToRename.uniquePath,
            onDismissRequest = { tab.toggleRenameBookmarkDialog(null) },
            onConfirm = { newName ->
                globalClass.preferencesManager.setBookmarkTitle(bookmarkToRename.uniquePath, newName)
                tab.toggleRenameBookmarkDialog(null)
                tab.reloadFiles()
            }
        )
    }

    SearchDialog(
        show = dialogsState.value.showSearchPenal,
        tab = tab,
        onDismissRequest = { tab.toggleSearchPenal(false) }
    )

    FileSortingMenuDialog(
        show = dialogsState.value.showSortingMenu,
        tab = tab,
        onDismissRequest = {
            tab.toggleSortingMenu(false)
        }
    )

    FileViewConfigDialog(
        show = dialogsState.value.showViewConfigDialog,
        tab = tab,
        onDismissRequest = {
            tab.toggleViewConfigDialog(false)
            tab.updateDisplayConfig()
        }
    )

    DeleteConfirmationDialog(
        show = dialogsState.value.showConfirmDeleteDialog,
        tab = tab,
        onDismissRequest = { tab.toggleDeleteConfirmationDialog(false) }
    )

    CreateNewFileDialog(
        show = dialogsState.value.showCreateNewFileDialog,
        tab = tab,
        onDismissRequest = { tab.toggleCreateNewFileDialog(false) }
    )

    RenameDialog(
        show = dialogsState.value.showRenameDialog && tab.selectedFiles.isNotEmpty(),
        tab = tab,
        onDismissRequest = { tab.toggleRenameDialog(false) }
    )

    FileCompressionDialog(
        show = dialogsState.value.showNewZipFileDialog && tab.compressTaskHolder != null,
        tab = tab,
        onDismissRequest = { tab.toggleCompressTaskDialog(null) }
    )

    FileOptionsMenuDialog(
        show = dialogsState.value.showFileOptionsDialog && tab.targetFile != null,
        tab = tab,
        onDismissRequest = { tab.toggleFileOptionsMenu(null, false) }
    )

    FilePropertiesDialog(
        show = dialogsState.value.showFileProperties,
        tab = tab,
        customSelection = tab.propertiesSelectionOverride,
        onDismissRequest = {
            tab.propertiesSelectionOverride = null
            tab.toggleFilePropertiesDialog(false)
        }
    )

    SavedDirectoryComparisonDialog(
        show = tab.showSavedComparisonDialog,
        tab = tab,
        onDismissRequest = { tab.showSavedComparisonDialog = false }
    )

    TaskPanel(
        show = dialogsState.value.showTasksPanel,
        tab = tab,
        onDismissRequest = { tab.toggleTasksPanel(false) }
    )

    ImportPrefsDialog(
        show = dialogsState.value.showImportPrefsDialog,
        tab = tab,
        onDismissRequest = { tab.toggleImportPrefsDialog(null) }
    )

    ArchivePasswordDialog(
        show = dialogsState.value.showArchivePasswordDialog,
        tab = tab,
        onDismissRequest = { tab.toggleArchivePasswordDialog(null) }
    )

    ArchiveErrorDialog(
        show = dialogsState.value.showArchiveErrorDialog,
        archiveName = tab.archiveErrorTitle,
        summary = tab.archiveErrorSummary,
        diagnosticLog = tab.archiveErrorLog,
        onDismissRequest = { tab.dismissArchiveErrorDialog() }
    )

    ShareFolderCompressDialog(
        show = dialogsState.value.showShareFolderCompressDialog && (tab.selectedFiles.isNotEmpty() || tab.targetFile != null),
        tab = tab,
        onDismissRequest = { tab.toggleShareFolderCompressDialog(false) }
    )

    tab.pendingLockPath?.let { path ->
        com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.FolderLockDialog(
            path = path,
            mode = tab.pendingLockMode,
            onUnlocked = {
                val targetPath = tab.pendingLockPath
                val mode = tab.pendingLockMode
                tab.pendingLockPath = null
                if (mode == com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.FolderLockDialogMode.UNLOCK) {
                    val target = tab.activeFolderContent.find { it.uniquePath == targetPath }
                    if (target != null) {
                        tab.openFolder(target)
                    }
                } else {
                    tab.reloadFiles()
                }
            },
            onDismiss = {
                tab.pendingLockPath = null
            }
        )
    }

    com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.CreateScheduledTaskDialog(
        show = tab.showCreateTaskDialog,
        defaultSource = tab.activeFolder.uniquePath,
        defaultDest = tab.activeFolder.uniquePath,
        onDismiss = { tab.showCreateTaskDialog = false }
    )

    TaskRunningDialog()

    TaskConflictDialog()

    DragDropActionDialog(tab = tab)

    CopyHereConfirmationDialog(tab = tab)

    LaunchedEffect(
        ShizukuManager.isShizukuGranted,
        ShizukuManager.accessMode,
        ShizukuManager.permissionDeniedVersion,
        tab.pendingShizukuPermissionFolder
    ) {
        val pendingFolder = tab.pendingShizukuPermissionFolder
        if (pendingFolder != null && ShizukuManager.isPrivileged) {
            tab.pendingShizukuPermissionFolder = null
            tab.openFolder(pendingFolder)
        } else if (pendingFolder != null && ShizukuManager.permissionDeniedVersion > 0 && !ShizukuManager.isShizukuGranted) {
            tab.pendingShizukuPermissionFolder = null
        }
    }

    val autoLaunchPath = tab.pendingAutoLaunchSystemFilesPath
    if (autoLaunchPath != null) {
        val context = LocalContext.current
        LaunchedEffect(autoLaunchPath) {
            tab.pendingAutoLaunchSystemFilesPath = null
            if (!SafStorageManager.launchSystemFilesActivity(context, autoLaunchPath)) {
                showMsg("System Files app not found")
            }
        }
    }

    val restrictedFolderPath = tab.pendingSystemFilesConfirmPath
    if (restrictedFolderPath != null) {
        val context = LocalContext.current
        val folderName = File(restrictedFolderPath).name.ifBlank { restrictedFolderPath }
        AlertDialog(
            onDismissRequest = { tab.pendingSystemFilesConfirmPath = null },
            title = { Text("Restricted folder") },
            text = {
                Text(
                    if (ShizukuManager.isShizukuInstalled) {
                        "Android restricts direct access to \"$folderName\" unless ${ShizukuManager.detectedManagerName} is running. Do you want to open it in the system Files app instead?"
                    } else {
                        "Android restricts direct access to \"$folderName\" without Shizuku. Do you want to open this folder in the system Files app?"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        tab.pendingSystemFilesConfirmPath = null
                        if (!SafStorageManager.launchSystemFilesActivity(context, restrictedFolderPath)) {
                            showMsg("System Files app not found")
                        }
                    }
                ) {
                    Text("Open System Files")
                }
            },
            dismissButton = {
                TextButton(onClick = { tab.pendingSystemFilesConfirmPath = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}
