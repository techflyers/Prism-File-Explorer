package com.techflyers.compose.file.explorer.screen.main.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.copyToClipboard
import com.techflyers.compose.file.explorer.common.showMsg
import com.techflyers.compose.file.explorer.common.toFormattedDate
import com.techflyers.compose.file.explorer.common.toFormattedSize
import com.techflyers.compose.file.explorer.screen.main.tab.Tab
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.coil.buildThumbnailImageRequest
import com.techflyers.compose.file.explorer.screen.main.tab.files.coil.canUseCoil
import com.techflyers.compose.file.explorer.screen.main.tab.files.coil.thumbnailGateVersion
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.task.CopyTask
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.FileContentIcon

/**
 * Right-side Quick Preview & Details Inspector pane for large-screen landscape devices.
 *
 * Adapts automatically to the active tab's selection state:
 * - 1 selected item: rich thumbnail/icon preview, metadata table, copyable path, and quick actions.
 * - 2+ selected items: multi-selection breakdown (folders/files/total size) and batch quick actions.
 * - 0 selected items: current folder overview with item counts and path details.
 */
@Composable
fun LargeScreenInspectorPane(
    activeTab: Tab?,
    width: Dp,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier.fillMaxHeight().width(width)) {
        VerticalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Inspector",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close inspector",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                val filesTab = activeTab as? FilesTab
                if (filesTab == null) {
                    EmptyInspectorState(
                        title = activeTab?.header ?: "No Folder Open",
                        subtitle = "Open a folder or select files to inspect details, previews, and quick actions."
                    )
                } else {
                    // Observe selection changes reactively
                    val selectionVersion = filesTab.dragSelectionVersion
                    val selectedItems = remember(selectionVersion, filesTab.selectedFilesCount, filesTab.activeFolder.uniquePath) {
                        filesTab.selectedFiles.values.toList()
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        when (selectedItems.size) {
                            0 -> CurrentFolderInspectorContent(filesTab)
                            1 -> SingleItemInspectorContent(filesTab, selectedItems.first())
                            else -> MultiSelectionInspectorContent(filesTab, selectedItems)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyInspectorState(
    title: String,
    subtitle: String
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.size(40.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CurrentFolderInspectorContent(tab: FilesTab) {
    val folder = tab.activeFolder
    val isVirtual = folder is VirtualFileHolder

    // Preview Header Card
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = folder.displayName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${tab.foldersCount} folders • ${tab.filesCount} files",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    // Metadata Card
    InspectorMetadataCard(title = "Folder Details") {
        InspectorMetaRow("Type", if (isVirtual) "Virtual Collection" else "Directory")
        if (!isVirtual && folder.lastModified > 0L) {
            InspectorMetaRow("Modified", folder.lastModified.toFormattedDate())
        }
        InspectorMetaRow(
            "Access",
            when {
                folder.canRead && folder.canWrite -> "Read & Write"
                folder.canRead -> "Read-only"
                else -> "Restricted"
            }
        )
        if (!isVirtual) {
            InspectorCopyablePathRow(folder.uniquePath)
        }
    }

    if (!isVirtual) {
        FilledTonalButton(
            onClick = {
                tab.targetFile = folder
                tab.toggleFilePropertiesDialog(true)
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.file_properties))
        }
    }

    Text(
        text = "Select any file or folder to inspect its preview and quick actions.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SingleItemInspectorContent(
    tab: FilesTab,
    item: ContentHolder
) {
    val context = LocalContext.current
    val thumbGate = thumbnailGateVersion()
    var useCoil by remember(item.uniquePath, item.size, item.lastModified, thumbGate) {
        mutableStateOf(canUseCoil(item))
    }

    // Visual Preview Box
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.35f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (useCoil) {
                    AsyncImage(
                        model = buildThumbnailImageRequest(globalClass, item, 512),
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.Medium,
                        modifier = Modifier.fillMaxSize(),
                        onError = { useCoil = false }
                    )
                } else {
                    Box(modifier = Modifier.size(64.dp)) {
                        FileContentIcon(item)
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (item.isFolder) {
                    "Folder"
                } else {
                    val ext = item.extension.uppercase().ifEmpty { "FILE" }
                    "$ext • ${item.size.toFormattedSize()}"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    // Primary Open Action
    FilledTonalButton(
        onClick = {
            if (item.isFile()) {
                tab.openFile(context, item)
            } else {
                tab.unselectAllFiles()
                tab.openFolder(item)
            }
        },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = if (item.isFolder) "Open Folder" else stringResource(R.string.open))
    }

    // Quick Action Chips
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        InspectorActionChip(
            icon = Icons.Rounded.FileCopy,
            label = stringResource(R.string.copy),
            onClick = {
                globalClass.taskManager.addTask(CopyTask(listOf(item), deleteSourceFiles = false))
                tab.unselectAllFiles()
            }
        )
        InspectorActionChip(
            icon = Icons.Rounded.ContentCut,
            label = stringResource(R.string.cut),
            onClick = {
                globalClass.taskManager.addTask(CopyTask(listOf(item), deleteSourceFiles = true))
                tab.unselectAllFiles()
            }
        )
        InspectorActionChip(
            icon = Icons.Rounded.FormatColorText,
            label = stringResource(R.string.rename),
            onClick = { tab.toggleRenameDialog(true) }
        )
        InspectorActionChip(
            icon = Icons.Rounded.Share,
            label = stringResource(R.string.share),
            onClick = {
                if (item.isFolder) {
                    tab.toggleShareFolderCompressDialog(true)
                } else {
                    tab.shareSelectedFiles(context)
                }
            }
        )
        InspectorActionChip(
            icon = Icons.Rounded.Info,
            label = stringResource(R.string.file_properties),
            onClick = { tab.toggleFilePropertiesDialog(true) }
        )
        InspectorActionChip(
            icon = Icons.Rounded.Delete,
            label = stringResource(R.string.delete),
            isDestructive = true,
            onClick = { tab.toggleDeleteConfirmationDialog(true) }
        )
    }

    // Metadata
    InspectorMetadataCard(title = "Details") {
        if (!item.isFolder) {
            InspectorMetaRow("Size", item.size.toFormattedSize())
            val mime = (item as? LocalFileHolder)?.mimeType
            if (!mime.isNullOrBlank()) {
                InspectorMetaRow("MIME", mime)
            }
        }
        if (item.lastModified > 0L) {
            InspectorMetaRow("Modified", item.lastModified.toFormattedDate())
        }
        InspectorMetaRow(
            "Permissions",
            buildString {
                if (item.canRead) append("Read")
                if (item.canWrite) {
                    if (isNotEmpty()) append(" • ")
                    append("Write")
                }
                if (isEmpty()) append("Restricted")
            }
        )
        if (item.isHidden()) {
            InspectorMetaRow("Visibility", "Hidden")
        }
        InspectorCopyablePathRow(item.uniquePath)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MultiSelectionInspectorContent(
    tab: FilesTab,
    items: List<ContentHolder>
) {
    val context = LocalContext.current
    val folderCount = items.count { it.isFolder }
    val fileCount = items.size - folderCount

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Rounded.Layers,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "${items.size} items selected",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "$folderCount folders • $fileCount files",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = tab.selectedFilesTotalSize.toFormattedSize() +
                    if (tab.isCalculatingSelectedSize) "…" else "",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        InspectorActionChip(
            icon = Icons.Rounded.FileCopy,
            label = stringResource(R.string.copy),
            onClick = {
                globalClass.taskManager.addTask(CopyTask(items, deleteSourceFiles = false))
                tab.unselectAllFiles()
            }
        )
        InspectorActionChip(
            icon = Icons.Rounded.ContentCut,
            label = stringResource(R.string.cut),
            onClick = {
                globalClass.taskManager.addTask(CopyTask(items, deleteSourceFiles = true))
                tab.unselectAllFiles()
            }
        )
        InspectorActionChip(
            icon = Icons.Rounded.Share,
            label = stringResource(R.string.share),
            onClick = {
                if (folderCount > 0) {
                    tab.toggleShareFolderCompressDialog(true)
                } else {
                    tab.shareSelectedFiles(context)
                }
            }
        )
        InspectorActionChip(
            icon = Icons.Rounded.Info,
            label = stringResource(R.string.file_properties),
            onClick = { tab.toggleFilePropertiesDialog(true) }
        )
        InspectorActionChip(
            icon = Icons.Rounded.Delete,
            label = stringResource(R.string.delete),
            isDestructive = true,
            onClick = { tab.toggleDeleteConfirmationDialog(true) }
        )
    }

    InspectorMetadataCard(title = "Selected Items") {
        items.take(8).forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(18.dp)) {
                    FileContentIcon(item)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (items.size > 8) {
            Text(
                text = "+${items.size - 8} more items",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun InspectorMetadataCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun InspectorMetaRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(82.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun InspectorCopyablePathRow(path: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f))
            .border(
                width = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(8.dp)
            )
            .clickable {
                path.copyToClipboard()
                showMsg(R.string.path_copied_to_clipboard)
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Path",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = "Copy path",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
        }
        Text(
            text = path,
            style = MaterialTheme.typography.bodySmall,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InspectorActionChip(
    icon: ImageVector,
    label: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    AssistChip(
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
        },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(15.dp)
            )
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    )
}
