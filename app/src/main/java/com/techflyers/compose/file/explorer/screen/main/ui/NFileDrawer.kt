package com.techflyers.compose.file.explorer.screen.main.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.OverscrollConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.screen.main.tab.Tab
import com.techflyers.compose.file.explorer.screen.main.tab.home.HomeTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.RemoteFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.NetworkConnectionModel
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.NetworkConnectionsService
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.StorageDevice
import com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.RenameBookmarkDialog
import com.techflyers.compose.file.explorer.screen.main.tab.nfile_tools.*
import com.techflyers.compose.file.explorer.screen.preferences.PreferencesActivity
import com.techflyers.compose.file.explorer.common.toFormattedSize
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.StorageDeviceType.INTERNAL_STORAGE
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.StorageDeviceType.REMOTE_STORAGE
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.StorageDeviceType.ROOT
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.StorageDeviceType.USB_OTG
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.sp
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NFileDrawerContent(
    drawerState: DrawerState,
    onNavigate: () -> Unit
) {
    ModalDrawerSheet(
        modifier = Modifier
            .fillMaxHeight()
            .width(320.dp)
    ) {
        NFileSidebarBody(
            isVisible = drawerState.isOpen,
            onNavigate = onNavigate
        )
    }
}

/**
 * Persistent docked sidebar for large-screen landscape layouts.
 * Reuses the exact same customizable sections, bookmarks, storage bars, and remote connections
 * as the modal drawer, rendered inside a flat Material 3 surface with a subtle right divider.
 */
@Composable
fun NFileDockedSidebar(
    width: androidx.compose.ui.unit.Dp,
    onNavigate: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier.fillMaxHeight().width(width)) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            NFileSidebarBody(
                isVisible = true,
                onNavigate = onNavigate
            )
        }
        VerticalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    }
}

/**
 * Compact 64dp Material 3 navigation rail shown when the large-screen sidebar is collapsed
 * or auto-compacted for Dual-Pane on medium-large landscape screens.
 */
@Composable
fun NFileCompactRail(
    onExpandSidebar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val manager = globalClass.mainActivityManager
    val mainActivityState by manager.state.collectAsState()
    val activeTab = mainActivityState.tabs.getOrNull(mainActivityState.selectedTabIndex)
    val internalDevice = remember(mainActivityState.storageDevices) {
        mainActivityState.storageDevices.firstOrNull { it.type == INTERNAL_STORAGE }
    }

    val isHomeActive = activeTab is HomeTab
    val activeFolder = (activeTab as? FilesTab)?.activeFolder
    val isInternalActive = activeFolder is LocalFileHolder &&
        internalDevice != null &&
        activeFolder.uniquePath.startsWith(internalDevice.contentHolder.uniquePath)
    val isRecentActive = (activeFolder as? VirtualFileHolder)?.type == VirtualFileHolder.RECENT
    val isAllFilesActive = (activeFolder as? VirtualFileHolder)?.type == VirtualFileHolder.ALL_FILES
    val isRecycleBinActive = activeFolder is LocalFileHolder &&
        (activeFolder.uniquePath == globalClass.recycleBinDir.uniquePath ||
            activeFolder.hasParent(globalClass.recycleBinDir))
    val isVaultActive = activeTab is VaultTab

    Row(modifier = modifier.fillMaxHeight().width(64.dp)) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TooltipIconButton(
                    tooltip = "Expand sidebar",
                    onClick = onExpandSidebar
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MenuOpen,
                        contentDescription = "Expand sidebar",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )

                CompactRailDestination(
                    icon = Icons.Rounded.Home,
                    label = "Home",
                    selected = isHomeActive,
                    onClick = {
                        manager.replaceCurrentTabWith(HomeTab(), keepCurrentTabAsParent = true)
                    }
                )
                CompactRailDestination(
                    icon = Icons.Rounded.Smartphone,
                    label = "Storage",
                    selected = isInternalActive,
                    onClick = {
                        if (internalDevice != null) {
                            manager.openStorageDevice(context, internalDevice) {}
                        } else {
                            manager.replaceCurrentTabWith(
                                FilesTab(LocalFileHolder(android.os.Environment.getExternalStorageDirectory())),
                                keepCurrentTabAsParent = true
                            )
                        }
                    }
                )
                CompactRailDestination(
                    icon = Icons.Rounded.History,
                    label = "Recent",
                    selected = isRecentActive,
                    onClick = {
                        manager.replaceCurrentTabWith(
                            FilesTab(VirtualFileHolder(VirtualFileHolder.RECENT)),
                            keepCurrentTabAsParent = true
                        )
                    }
                )
                CompactRailDestination(
                    icon = Icons.Rounded.FolderCopy,
                    label = "Files",
                    selected = isAllFilesActive,
                    onClick = {
                        manager.replaceCurrentTabWith(
                            FilesTab(VirtualFileHolder(VirtualFileHolder.ALL_FILES)),
                            keepCurrentTabAsParent = true
                        )
                    }
                )
                CompactRailDestination(
                    icon = Icons.Rounded.DeleteSweep,
                    label = "Bin",
                    selected = isRecycleBinActive,
                    onClick = {
                        manager.replaceCurrentTabWith(
                            FilesTab(globalClass.recycleBinDir),
                            keepCurrentTabAsParent = true
                        )
                    }
                )
                CompactRailDestination(
                    icon = Icons.Rounded.VpnKey,
                    label = "Vault",
                    selected = isVaultActive,
                    onClick = {
                        manager.openToolInNewTab(VaultTab())
                    }
                )

                Spacer(modifier = Modifier.weight(1f))

                TooltipIconButton(
                    tooltip = stringResource(R.string.preferences),
                    onClick = {
                        context.startActivity(Intent(context, PreferencesActivity::class.java))
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.preferences),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        VerticalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    }
}

@Composable
private fun CompactRailDestination(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        Color.Transparent
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor)
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = contentColor
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun NFileSidebarBody(
    isVisible: Boolean,
    onNavigate: () -> Unit
) {
    val context = LocalContext.current
    val manager = globalClass.mainActivityManager
    val preferencesManager = globalClass.preferencesManager
    val scope = rememberCoroutineScope()

    val mainActivityState by manager.state.collectAsState()
    val storageList = mainActivityState.storageDevices
    var remoteConnections by remember {
        mutableStateOf(emptyList<NetworkConnectionModel>())
    }
    var isRefreshing by remember { mutableStateOf(false) }
    val editingSections = remember { mutableStateMapOf<String, Boolean>() }

    val refreshDrawer: () -> Unit = {
        isRefreshing = true
        scope.launch {
            withContext(Dispatchers.IO) {
                val d1 = async { manager.updateStorageDevices() }
                val d2 = async { remoteConnections = NetworkConnectionsService.getConnections(context) }
                d1.await()
                d2.await()
            }
            delay(150)
            isRefreshing = false
        }
    }

    val drawerScroll = rememberScrollState()

    // Refresh connections & storage when sidebar is visible, and auto-update storage periodically
    LaunchedEffect(isVisible) {
        if (isVisible) {
            if (preferencesManager.drawerAlwaysScrollToTop) {
                drawerScroll.scrollTo(0)
            }
            withContext(Dispatchers.IO) {
                remoteConnections = NetworkConnectionsService.getConnections(context)
                manager.updateStorageDevices()
            }
            while (isActive && isVisible) {
                delay(15_000)
                manager.updateStorageDevices()
            }
        }
    }

    fun toggleItemHidden(itemId: String) {
        val current = preferencesManager.drawerHiddenItems.toMutableSet()
        if (itemId in current) current.remove(itemId) else current.add(itemId)
        preferencesManager.drawerHiddenItems = current
    }

    fun toggleSectionPinned(sectionId: String) {
        val current = preferencesManager.drawerPinnedSections.toMutableSet()
        if (sectionId in current) current.remove(sectionId) else current.add(sectionId)
        preferencesManager.drawerPinnedSections = current
    }

    fun moveSection(sectionId: String, delta: Int) {
        val currentOrder = preferencesManager.drawerSectionsOrder.toMutableList()
        val idx = currentOrder.indexOf(sectionId)
        if (idx == -1) return
        val targetIdx = (idx + delta).coerceIn(0, currentOrder.lastIndex)
        if (idx != targetIdx) {
            currentOrder.add(targetIdx, currentOrder.removeAt(idx))
            preferencesManager.drawerSectionsOrder = currentOrder
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val overscrollConfig = if (preferencesManager.disableSpringEffect) null else OverscrollConfiguration()

        val renderDrawerSection: @Composable (String, Int, Int) -> Unit = { sectionId, sectionIndex, totalSections ->
            val isEditMode = editingSections[sectionId] == true
            val canMoveUp = sectionIndex > 0
            val canMoveDown = sectionIndex < totalSections - 1
            val isPinned = sectionId in preferencesManager.drawerPinnedSections
            val hiddenItems = preferencesManager.drawerHiddenItems

            when (sectionId) {
                "tabs" -> {
                if (preferencesManager.showTabsInDrawer) {
                    val tabs = mainActivityState.tabs
                    val tabsTitle = stringResource(R.string.tabs)
                    val alwaysShowHandles = preferencesManager.alwaysShowDrawerTabDragHandles
                    var isReorderingTabs by remember { mutableStateOf(alwaysShowHandles) }

                    CollapsibleDrawerSection(
                        sectionId = "tabs",
                        title = "$tabsTitle (${tabs.size})",
                        isEditMode = isEditMode,
                        isPinned = isPinned,
                        onTogglePin = { toggleSectionPinned("tabs") },
                        onToggleEditMode = { editingSections["tabs"] = !isEditMode },
                        onMoveSectionUp = if (canMoveUp) ({ moveSection("tabs", -1) }) else null,
                        onMoveSectionDown = if (canMoveDown) ({ moveSection("tabs", 1) }) else null,
                        action = if (tabs.size > 1) {
                            {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            val next = !alwaysShowHandles
                                            preferencesManager.alwaysShowDrawerTabDragHandles = next
                                            isReorderingTabs = next
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (alwaysShowHandles) Icons.Rounded.DragIndicator else Icons.Rounded.DragHandle,
                                            contentDescription = "Always show tab drag handles",
                                            modifier = Modifier.size(16.dp),
                                            tint = if (alwaysShowHandles) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(2.dp))
                                    IconButton(
                                        onClick = { isReorderingTabs = !isReorderingTabs },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SwapVert,
                                            contentDescription = stringResource(R.string.rearrange_tabs),
                                            modifier = Modifier.size(18.dp),
                                            tint = if (isReorderingTabs) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                        )
                                    }
                                }
                            }
                        } else null
                    ) {
                        tabs.forEachIndexed { index, tab ->
                            key(tab.id) {
                                val label = (tab as? FilesTab)?.tabViewLabel ?: tab.header
                                val isCopyHereActive = (tab as? FilesTab)?.copyHereTargetFolder != null
                                val isActive = index == mainActivityState.selectedTabIndex
                                DrawerTabItem(
                                    tabKey = tab.id,
                                    label = label,
                                    isActive = isActive,
                                    isPinned = tab.isPinned,
                                    isCopyHereDestination = isCopyHereActive,
                                    index = index,
                                    totalTabs = tabs.size,
                                    isReorderMode = isReorderingTabs || alwaysShowHandles,
                                    onSelect = {
                                        manager.selectTabAt(index, true)
                                        onNavigate()
                                    },
                                    onClose = {
                                        manager.removeTabAt(index)
                                    },
                                    onMoveUp = {
                                        if (index > 0) {
                                            manager.reorderTabs(index, index - 1)
                                        }
                                    },
                                    onMoveDown = {
                                        if (index < tabs.size - 1) {
                                            manager.reorderTabs(index, index + 1)
                                        }
                                    }
                                )
                            }
                        }
                        val newTabItemId = "tabs_new_tab"
                        val isNewTabHidden = newTabItemId in hiddenItems
                        if (isEditMode || !isNewTabHidden) {
                            DrawerItem(
                                icon = Icons.Rounded.Add,
                                label = stringResource(R.string.new_tab),
                                tint = MaterialTheme.colorScheme.secondary,
                                textColor = MaterialTheme.colorScheme.secondary,
                                isEditMode = isEditMode,
                                isHiddenItem = isNewTabHidden,
                                onToggleVisibility = { toggleItemHidden(newTabItemId) }
                            ) {
                                manager.addDefaultOrOverriddenNewTab()
                                onNavigate()
                            }
                        }
                    }
                }
                }

                "bookmarks" -> {
                if (preferencesManager.showBookmarksInDrawer) {
                    var showAddBookmarkDialog by remember { mutableStateOf(false) }
                    var bookmarkToRename by remember { mutableStateOf<Pair<String, String>?>(null) }
                    val bookmarks = preferencesManager.bookmarks
                    val bookmarksTitle = stringResource(R.string.bookmarks)

                    if (showAddBookmarkDialog) {
                        val currentTabPath = (manager.getActiveTab() as? FilesTab)?.activeFolder?.uniquePath ?: ""
                        com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.AddCustomFolderDialog(
                            show = showAddBookmarkDialog,
                            initialPath = currentTabPath,
                            onDismissRequest = { showAddBookmarkDialog = false },
                            onConfirm = { path ->
                                preferencesManager.bookmarks = preferencesManager.bookmarks + path
                            }
                        )
                    }

                    if (bookmarkToRename != null) {
                        val (path, currentTitle) = bookmarkToRename!!
                        RenameBookmarkDialog(
                            show = true,
                            currentName = currentTitle,
                            targetPath = path,
                            onDismissRequest = { bookmarkToRename = null },
                            onConfirm = { newName ->
                                preferencesManager.setBookmarkTitle(path, newName)
                                bookmarkToRename = null
                            }
                        )
                    }

                    CollapsibleDrawerSection(
                        sectionId = "bookmarks",
                        title = "$bookmarksTitle (${bookmarks.size})",
                        isEditMode = isEditMode,
                        isPinned = isPinned,
                        onTogglePin = { toggleSectionPinned("bookmarks") },
                        onToggleEditMode = { editingSections["bookmarks"] = !isEditMode },
                        onMoveSectionUp = if (canMoveUp) ({ moveSection("bookmarks", -1) }) else null,
                        onMoveSectionDown = if (canMoveDown) ({ moveSection("bookmarks", 1) }) else null,
                        action = {
                            IconButton(
                                onClick = { showAddBookmarkDialog = true },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = stringResource(R.string.add_to_bookmarks),
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    ) {
                        if (bookmarks.isEmpty()) {
                            Text(
                                text = stringResource(R.string.no_bookmarks_available),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                            )
                        } else {
                            bookmarks.forEachIndexed { index, path ->
                                androidx.compose.runtime.key(path) {
                                val itemId = "bookmark_$path"
                                val isHidden = itemId in hiddenItems
                                if (isEditMode || !isHidden) {
                                    val file = File(path)
                                    val customTitle = preferencesManager.getBookmarkTitle(path)
                                    val label = customTitle ?: file.name.ifEmpty { path }
                                    var dragOffsetY by remember(path) { mutableFloatStateOf(0f) }
                                    var isBookmarkDragging by remember(path) { mutableStateOf(false) }
                                    val currentIndex by rememberUpdatedState(index)
                                    val currentSize by rememberUpdatedState(bookmarks.size)
                                    val itemHeightPx = with(LocalDensity.current) { 48.dp.toPx() }
                                    DrawerItem(
                                        icon = Icons.Rounded.Bookmark,
                                        label = label,
                                        isEditMode = isEditMode,
                                        isHiddenItem = isHidden,
                                        dragOffsetY = dragOffsetY,
                                        isDragging = isBookmarkDragging,
                                        onToggleVisibility = { toggleItemHidden(itemId) },
                                        onEdit = { bookmarkToRename = path to label },
                                        onOpenInNewTab = if (!isEditMode && file.isDirectory) {
                                            {
                                                manager.addTabAndSelect(FilesTab(LocalFileHolder(file, cachedName = customTitle)))
                                                onNavigate()
                                            }
                                        } else null,
                                        onDragHandleModifier = if (bookmarks.size > 1) {
                                            Modifier.pointerInput(path) {
                                                detectVerticalDragGestures(
                                                    onDragStart = {
                                                        isBookmarkDragging = true
                                                        dragOffsetY = 0f
                                                    },
                                                    onDragEnd = {
                                                        isBookmarkDragging = false
                                                        dragOffsetY = 0f
                                                    },
                                                    onDragCancel = {
                                                        isBookmarkDragging = false
                                                        dragOffsetY = 0f
                                                    },
                                                    onVerticalDrag = { change, dragAmount ->
                                                        change.consume()
                                                        dragOffsetY += dragAmount
                                                        if (dragOffsetY > itemHeightPx * 0.55f && currentIndex < currentSize - 1) {
                                                            preferencesManager.moveBookmark(currentIndex, currentIndex + 1)
                                                            dragOffsetY -= itemHeightPx
                                                        } else if (dragOffsetY < -itemHeightPx * 0.55f && currentIndex > 0) {
                                                            preferencesManager.moveBookmark(currentIndex, currentIndex - 1)
                                                            dragOffsetY += itemHeightPx
                                                        }
                                                    }
                                                )
                                            }
                                        } else null
                                    ) {
                                        val holder = LocalFileHolder(file, cachedName = customTitle)
                                        if (!file.exists()) {
                                            globalClass.showMsg(
                                                if (file.isDirectory) R.string.folder_does_not_exist else R.string.file_no_longer_exists
                                            )
                                        } else if (file.isFile) {
                                            val activeTab = manager.getActiveTab()
                                            if (activeTab is FilesTab) {
                                                activeTab.openFile(context, holder)
                                            } else {
                                                holder.open(
                                                    context = context,
                                                    anonymous = false,
                                                    skipSupportedExtensions = !globalClass.preferencesManager.useBuiltInViewer,
                                                    customMimeType = null
                                                )
                                            }
                                            onNavigate()
                                        } else {
                                            manager.replaceCurrentTabWith(
                                                FilesTab(holder),
                                                keepCurrentTabAsParent = true
                                            )
                                            onNavigate()
                                        }
                                    }
                                }
                                }
                            }
                        }
                    }
                }
                }

                "navigation" -> {
                CollapsibleDrawerSection(
                    sectionId = "navigation",
                    title = "Navigation",
                    isEditMode = isEditMode,
                    isPinned = isPinned,
                    onTogglePin = { toggleSectionPinned("navigation") },
                    onToggleEditMode = { editingSections["navigation"] = !isEditMode },
                    onMoveSectionUp = if (canMoveUp) ({ moveSection("navigation", -1) }) else null,
                    onMoveSectionDown = if (canMoveDown) ({ moveSection("navigation", 1) }) else null
                ) {
                    val navHomeHidden = "nav_home" in hiddenItems
                    if (isEditMode || !navHomeHidden) {
                        DrawerItem(
                            icon = Icons.Rounded.Home,
                            label = "Dashboard Home",
                            isEditMode = isEditMode,
                            isHiddenItem = navHomeHidden,
                            onToggleVisibility = { toggleItemHidden("nav_home") }
                        ) {
                            manager.replaceCurrentTabWith(HomeTab(), keepCurrentTabAsParent = true)
                            onNavigate()
                        }
                    }

                    if (preferencesManager.showRecentInSidebar) {
                        val navRecentHidden = "nav_recent_files" in hiddenItems
                        if (isEditMode || !navRecentHidden) {
                            DrawerItem(
                                icon = Icons.Rounded.History,
                                label = stringResource(R.string.recent_files),
                                isEditMode = isEditMode,
                                isHiddenItem = navRecentHidden,
                                onToggleVisibility = { toggleItemHidden("nav_recent_files") }
                            ) {
                                manager.replaceCurrentTabWith(
                                    FilesTab(VirtualFileHolder(VirtualFileHolder.RECENT)),
                                    keepCurrentTabAsParent = true
                                )
                                onNavigate()
                            }
                        }
                    }

                    val navAllFilesHidden = "nav_all_files" in hiddenItems
                    if (isEditMode || !navAllFilesHidden) {
                        DrawerItem(
                            icon = Icons.Rounded.FolderCopy,
                            label = "All Files",
                            isEditMode = isEditMode,
                            isHiddenItem = navAllFilesHidden,
                            onToggleVisibility = { toggleItemHidden("nav_all_files") }
                        ) {
                            manager.replaceCurrentTabWith(
                                FilesTab(VirtualFileHolder(VirtualFileHolder.ALL_FILES)),
                                keepCurrentTabAsParent = true
                            )
                            onNavigate()
                        }
                    }

                    val navRootHidden = "nav_root" in hiddenItems
                    if (isEditMode || !navRootHidden) {
                        DrawerItem(
                            icon = Icons.Rounded.Dns,
                            label = "System Root",
                            isEditMode = isEditMode,
                            isHiddenItem = navRootHidden,
                            onToggleVisibility = { toggleItemHidden("nav_root") }
                        ) {
                            manager.replaceCurrentTabWith(
                                FilesTab(LocalFileHolder(File("/"))),
                                keepCurrentTabAsParent = true
                            )
                            onNavigate()
                        }
                    }

                    val navBinHidden = "nav_recycle_bin" in hiddenItems
                    if (isEditMode || !navBinHidden) {
                        DrawerItem(
                            icon = Icons.Rounded.DeleteSweep,
                            label = "Recycle Bin",
                            isEditMode = isEditMode,
                            isHiddenItem = navBinHidden,
                            onToggleVisibility = { toggleItemHidden("nav_recycle_bin") }
                        ) {
                            manager.replaceCurrentTabWith(
                                FilesTab(globalClass.recycleBinDir),
                                keepCurrentTabAsParent = true
                            )
                            onNavigate()
                        }
                    }
                }
                }

                "storage" -> {
                if (storageList.isNotEmpty()) {
                    val visibleExternalCount = storageList.count {
                        it.type != INTERNAL_STORAGE && (isEditMode || "storage_${it.title}" !in hiddenItems)
                    }
                    CollapsibleDrawerSection(
                        sectionId = "storage",
                        title = "Storage Devices",
                        isEditMode = isEditMode,
                        isPinned = isPinned,
                        onTogglePin = { toggleSectionPinned("storage") },
                        onToggleEditMode = { editingSections["storage"] = !isEditMode },
                        onMoveSectionUp = if (canMoveUp) ({ moveSection("storage", -1) }) else null,
                        onMoveSectionDown = if (canMoveDown) ({ moveSection("storage", 1) }) else null,
                        action = if (isEditMode) {
                            {
                                IconButton(
                                    onClick = {
                                        preferencesManager.drawerCompactStorageView = !preferencesManager.drawerCompactStorageView
                                    },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(
                                        imageVector = if (preferencesManager.drawerCompactStorageView) Icons.Rounded.ViewStream else Icons.Rounded.UnfoldLess,
                                        contentDescription = stringResource(R.string.compact_storage_in_drawer),
                                        modifier = Modifier.size(16.dp),
                                        tint = if (preferencesManager.drawerCompactStorageView) MaterialTheme.colorScheme.primary
                                               else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    )
                                }
                            }
                        } else null
                    ) {
                        for (device in storageList) {
                            val itemId = "storage_${device.title}"
                            val isHidden = itemId in hiddenItems
                            if (isEditMode || !isHidden) {
                                val shouldShowLabel = device.type != INTERNAL_STORAGE && visibleExternalCount > 1
                                StorageDrawerItem(
                                    device = device,
                                    isEditMode = isEditMode,
                                    isHiddenItem = isHidden,
                                    isCompact = preferencesManager.drawerCompactStorageView,
                                    showLabel = shouldShowLabel,
                                    onEject = device.usbVolumeId?.let { volId ->
                                        { manager.ejectUsbStorageDevice(volId) }
                                    },
                                    onToggleVisibility = { toggleItemHidden(itemId) }
                                ) {
                                    manager.openStorageDevice(context, device) {
                                        onNavigate()
                                    }
                                }
                            }
                        }
                        if (!isEditMode) {
                            DrawerItem(
                                icon = Icons.Rounded.Add,
                                label = "Add storage (System Files)",
                                isEditMode = false,
                                isHiddenItem = false,
                                onToggleVisibility = {}
                            ) {
                                manager.addCustomSafStorage(context) {
                                    onNavigate()
                                }
                            }
                        }
                    }
                }
                }

                "tools" -> {
                CollapsibleDrawerSection(
                    sectionId = "tools",
                    title = "Servers & Tools",
                    isEditMode = isEditMode,
                    isPinned = isPinned,
                    onTogglePin = { toggleSectionPinned("tools") },
                    onToggleEditMode = { editingSections["tools"] = !isEditMode },
                    onMoveSectionUp = if (canMoveUp) ({ moveSection("tools", -1) }) else null,
                    onMoveSectionDown = if (canMoveDown) ({ moveSection("tools", 1) }) else null
                ) {
                    val vaultHidden = "tool_vault" in hiddenItems
                    if (isEditMode || !vaultHidden) {
                        DrawerItem(
                            icon = Icons.Rounded.VpnKey,
                            label = "Private Wallet",
                            isEditMode = isEditMode,
                            isHiddenItem = vaultHidden,
                            onToggleVisibility = { toggleItemHidden("tool_vault") }
                        ) {
                            manager.openToolInNewTab(VaultTab())
                            onNavigate()
                        }
                    }

                    val ftpHidden = "tool_ftp" in hiddenItems
                    if (isEditMode || !ftpHidden) {
                        DrawerItem(
                            icon = Icons.Rounded.SettingsEthernet,
                            label = "FTP Server",
                            isEditMode = isEditMode,
                            isHiddenItem = ftpHidden,
                            onToggleVisibility = { toggleItemHidden("tool_ftp") }
                        ) {
                            manager.openToolInNewTab(FtpServerTab())
                            onNavigate()
                        }
                    }

                    val webShareHidden = "tool_web_share" in hiddenItems
                    if (isEditMode || !webShareHidden) {
                        DrawerItem(
                            icon = Icons.Rounded.Share,
                            label = "Web Sharing",
                            isEditMode = isEditMode,
                            isHiddenItem = webShareHidden,
                            onToggleVisibility = { toggleItemHidden("tool_web_share") }
                        ) {
                            val currentDir = ((manager.getActiveTab() as? FilesTab)?.activeFolder as? LocalFileHolder)?.file?.let {
                                if (it.isDirectory) it.absolutePath else it.parentFile?.absolutePath
                            }
                            manager.openToolInNewTab(WebSharingTab(initialDirectoryPath = currentDir))
                            onNavigate()
                        }
                    }

                    val storageAnalysisHidden = "tool_storage_analysis" in hiddenItems
                    if (isEditMode || !storageAnalysisHidden) {
                        DrawerItem(
                            icon = Icons.Rounded.PieChart,
                            label = stringResource(R.string.storage_analysis),
                            isEditMode = isEditMode,
                            isHiddenItem = storageAnalysisHidden,
                            onToggleVisibility = { toggleItemHidden("tool_storage_analysis") }
                        ) {
                            manager.openToolInNewTab(StorageAnalysisTab())
                            onNavigate()
                        }
                    }

                    val duplicateFinderHidden = "tool_duplicate_finder" in hiddenItems
                    if (isEditMode || !duplicateFinderHidden) {
                        DrawerItem(
                            icon = Icons.Rounded.Difference,
                            label = stringResource(R.string.duplicate_finder),
                            isEditMode = isEditMode,
                            isHiddenItem = duplicateFinderHidden,
                            onToggleVisibility = { toggleItemHidden("tool_duplicate_finder") }
                        ) {
                            manager.openToolInNewTab(DuplicateFinderTab())
                            onNavigate()
                        }
                    }
                }
                }

                "remote" -> {
                CollapsibleDrawerSection(
                    sectionId = "remote",
                    title = "Remote Connections",
                    isEditMode = isEditMode,
                    isPinned = isPinned,
                    onTogglePin = { toggleSectionPinned("remote") },
                    onToggleEditMode = { editingSections["remote"] = !isEditMode },
                    onMoveSectionUp = if (canMoveUp) ({ moveSection("remote", -1) }) else null,
                    onMoveSectionDown = if (canMoveDown) ({ moveSection("remote", 1) }) else null
                ) {
                    for (conn in remoteConnections) {
                        val itemId = "remote_${conn.id}"
                        val isHidden = itemId in hiddenItems
                        if (isEditMode || !isHidden) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 2.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .alpha(if (isHidden) 0.45f else 1f)
                                    .clickable {
                                        if (isEditMode) {
                                            toggleItemHidden(itemId)
                                        } else {
                                            manager.replaceCurrentTabWith(
                                                FilesTab(RemoteFileHolder.rootHolder(conn)),
                                                keepCurrentTabAsParent = true
                                            )
                                            onNavigate()
                                        }
                                    }
                                    .padding(vertical = 10.dp, horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = when (conn.type) {
                                        "FTP" -> Icons.Rounded.SettingsEthernet
                                        "SFTP" -> Icons.Rounded.Dns
                                        "WebDav" -> Icons.Rounded.Cloud
                                        else -> Icons.Rounded.NetworkWifi
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Text(
                                    text = conn.name,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                if (isEditMode) {
                                    IconButton(
                                        onClick = { toggleItemHidden(itemId) },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                            contentDescription = if (isHidden) "Show item" else "Hide item",
                                            tint = if (isHidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(4.dp))
                                }
                                IconButton(
                                    onClick = {
                                        manager.openToolInNewTab(NetworkConnectionWizardTab(editingConnection = conn))
                                        onNavigate()
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "Edit Connection",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                IconButton(
                                    onClick = {
                                        NetworkConnectionsService.deleteConnection(context, conn.id)
                                        remoteConnections = NetworkConnectionsService.getConnections(context)
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = "Delete Connection",
                                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }

                    val remoteAddHidden = "remote_add" in hiddenItems
                    if (isEditMode || !remoteAddHidden) {
                        DrawerItem(
                            icon = Icons.Rounded.AddLink,
                            label = "Add Remote Connection",
                            tint = MaterialTheme.colorScheme.secondary,
                            isEditMode = isEditMode,
                            isHiddenItem = remoteAddHidden,
                            onToggleVisibility = { toggleItemHidden("remote_add") }
                        ) {
                            manager.openToolInNewTab(NetworkConnectionWizardTab())
                            onNavigate()
                        }
                    }
                }
                }
            }
        }

        val drawerContent = @Composable {
            LaunchedEffect(Unit) {
                preferencesManager.migrateDrawerVisibilityIfNeeded()
            }
            val sectionOrder = preferencesManager.drawerSectionsOrder
            val pinnedSet = preferencesManager.drawerPinnedSections
            val pinnedSections = sectionOrder.filter { it in pinnedSet }
            val unpinnedSections = sectionOrder.filter { it !in pinnedSet }
            val isAnySectionEditing = editingSections.values.any { it }
            val hiddenItems = preferencesManager.drawerHiddenItems

            val isSettingsHidden = "drawer_settings" in hiddenItems
            val isAboutHidden = "drawer_about" in hiddenItems

            Column(modifier = Modifier.fillMaxSize()) {
                if (pinnedSections.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.5f))
                    ) {
                        pinnedSections.forEachIndexed { index, sectionId ->
                            androidx.compose.runtime.key(sectionId) {
                                renderDrawerSection(sectionId, index, pinnedSections.size)
                            }
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            thickness = 1.dp
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(drawerScroll)
                ) {
                    unpinnedSections.forEachIndexed { index, sectionId ->
                        androidx.compose.runtime.key(sectionId) {
                            renderDrawerSection(sectionId, index, unpinnedSections.size)
                        }
                    }

                    // Settings / Preferences button
                    if (isAnySectionEditing || !isSettingsHidden) {
                        DrawerItem(
                            icon = Icons.Rounded.Settings,
                            label = stringResource(R.string.preferences),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            isEditMode = isAnySectionEditing,
                            isHiddenItem = isSettingsHidden,
                            onToggleVisibility = {
                                preferencesManager.setDrawerItemHidden("drawer_settings", !isSettingsHidden)
                            }
                        ) {
                            context.startActivity(Intent(context, PreferencesActivity::class.java))
                            onNavigate()
                        }
                    }

                    // About button
                    if (isAnySectionEditing || !isAboutHidden) {
                        DrawerItem(
                            icon = Icons.Rounded.Info,
                            label = "About App",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            isEditMode = isAnySectionEditing,
                            isHiddenItem = isAboutHidden,
                            onToggleVisibility = {
                                preferencesManager.setDrawerItemHidden("drawer_about", !isAboutHidden)
                            }
                        ) {
                            manager.toggleAppInfoDialog(true)
                            onNavigate()
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }

        CompositionLocalProvider(LocalOverscrollConfiguration provides overscrollConfig) {
            if (preferencesManager.disablePullDownToRefresh) {
                drawerContent()
            } else if (preferencesManager.disableSpringEffect) {
                val noSpringState = rememberPullToRefreshState()
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = refreshDrawer,
                    modifier = Modifier.fillMaxSize(),
                    state = noSpringState,
                    indicator = {
                        PullToRefreshDefaults.Indicator(
                            state = noSpringState,
                            isRefreshing = isRefreshing,
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                ) {
                    drawerContent()
                }
            } else {
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = refreshDrawer,
                    modifier = Modifier.fillMaxSize()
                ) {
                    drawerContent()
                }
            }
        }
    }
}

@Composable
private fun CollapsibleDrawerSection(
    sectionId: String,
    title: String,
    isEditMode: Boolean = false,
    isPinned: Boolean = false,
    onTogglePin: (() -> Unit)? = null,
    onToggleEditMode: (() -> Unit)? = null,
    onMoveSectionUp: (() -> Unit)? = null,
    onMoveSectionDown: (() -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val prefs = globalClass.preferencesManager
    val isCollapsed = sectionId in prefs.drawerCollapsedSections
    val arrowRotation by animateFloatAsState(
        targetValue = if (isCollapsed) -90f else 0f,
        animationSpec = tween(200),
        label = "arrowRotation_$sectionId"
    )

    var isSectionDragging by remember(sectionId) { mutableStateOf(false) }
    var sectionDragOffsetY by remember(sectionId) { mutableFloatStateOf(0f) }
    val currentOnMoveUp by rememberUpdatedState(onMoveSectionUp)
    val currentOnMoveDown by rememberUpdatedState(onMoveSectionDown)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = sectionDragOffsetY
                shadowElevation = if (isSectionDragging) 8f else 0f
            }
            .zIndex(if (isSectionDragging) 10f else 0f)
            .clickable {
                if (isEditMode) {
                    onToggleEditMode?.invoke()
                    val current = prefs.drawerCollapsedSections.toMutableSet()
                    current.add(sectionId)
                    prefs.drawerCollapsedSections = current
                } else {
                    val current = prefs.drawerCollapsedSections.toMutableSet()
                    if (isCollapsed) current.remove(sectionId) else current.add(sectionId)
                    prefs.drawerCollapsedSections = current
                }
            }
            .padding(horizontal = 24.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
            modifier = Modifier.weight(1f)
        )
        if (isEditMode) {
            onTogglePin?.let { togglePin ->
                IconButton(
                    onClick = togglePin,
                    modifier = Modifier.size(22.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = if (isPinned) stringResource(R.string.unpin_section) else stringResource(R.string.pin_section),
                        modifier = Modifier.size(16.dp),
                        tint = if (isPinned) MaterialTheme.colorScheme.primary
                               else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    )
                }
            }
            if (onMoveSectionUp != null || onMoveSectionDown != null) {
                val threshold = with(LocalDensity.current) { 36.dp.toPx() }
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .pointerInput(sectionId) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    isSectionDragging = true
                                    sectionDragOffsetY = 0f
                                },
                                onDragEnd = {
                                    isSectionDragging = false
                                    sectionDragOffsetY = 0f
                                },
                                onDragCancel = {
                                    isSectionDragging = false
                                    sectionDragOffsetY = 0f
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    sectionDragOffsetY += dragAmount
                                    if (sectionDragOffsetY > threshold && currentOnMoveDown != null) {
                                        currentOnMoveDown?.invoke()
                                        sectionDragOffsetY -= threshold
                                    } else if (sectionDragOffsetY < -threshold && currentOnMoveUp != null) {
                                        currentOnMoveUp?.invoke()
                                        sectionDragOffsetY += threshold
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DragHandle,
                        contentDescription = "Drag to reorder section",
                        modifier = Modifier.size(18.dp),
                        tint = if (isSectionDragging) MaterialTheme.colorScheme.primary
                               else MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
            }
        }
        if (action != null) {
            action()
            Spacer(modifier = Modifier.width(6.dp))
        }
        if (onToggleEditMode != null) {
            IconButton(
                onClick = onToggleEditMode,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = if (isEditMode) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                    contentDescription = "Edit section items and order",
                    modifier = Modifier.size(16.dp),
                    tint = if (isEditMode) MaterialTheme.colorScheme.primary
                           else MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                )
            }
            // Increased separation between the eye and arrow icons
            Spacer(modifier = Modifier.width(14.dp))
        }
        Icon(
            imageVector = Icons.Rounded.ExpandMore,
            contentDescription = null,
            modifier = Modifier
                .size(18.dp)
                .rotate(arrowRotation),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
        )
    }

    AnimatedVisibility(
        visible = !isCollapsed || isEditMode,
        enter = expandVertically(),
        exit = shrinkVertically()
    ) {
        Column { content() }
    }
}

@Composable
private fun DrawerTabItem(
    tabKey: Int,
    label: String,
    isActive: Boolean,
    isPinned: Boolean = false,
    isCopyHereDestination: Boolean = false,
    index: Int,
    totalTabs: Int,
    isReorderMode: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    var dragOffsetY by remember(tabKey) { mutableFloatStateOf(0f) }
    var isDragging by remember(tabKey) { mutableStateOf(false) }
    val currentIndex by rememberUpdatedState(index)
    val currentTotalTabs by rememberUpdatedState(totalTabs)
    val currentOnMoveUp by rememberUpdatedState(onMoveUp)
    val currentOnMoveDown by rememberUpdatedState(onMoveDown)
    val density = LocalDensity.current
    val itemHeightPx = with(density) { 44.dp.toPx() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .graphicsLayer {
                translationY = dragOffsetY
                shadowElevation = if (isDragging) 8f else 0f
            }
            .zIndex(if (isDragging) 10f else 1f)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (isDragging) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                else if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else Color.Transparent
            )
            .clickable { onSelect() }
            .padding(vertical = 4.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = when {
                isCopyHereDestination -> Icons.Rounded.MoveToInbox
                isPinned -> Icons.Rounded.PushPin
                else -> Icons.Rounded.Tab
            },
            contentDescription = null,
            tint = if (isActive || isCopyHereDestination) MaterialTheme.colorScheme.primary
                   else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isActive) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (isReorderMode && totalTabs > 1) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .pointerInput(tabKey) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                isDragging = true
                                dragOffsetY = 0f
                            },
                            onDragEnd = {
                                isDragging = false
                                dragOffsetY = 0f
                            },
                            onDragCancel = {
                                isDragging = false
                                dragOffsetY = 0f
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                dragOffsetY += dragAmount
                                if (dragOffsetY > itemHeightPx * 0.55f && currentIndex < currentTotalTabs - 1) {
                                    currentOnMoveDown()
                                    dragOffsetY -= itemHeightPx
                                } else if (dragOffsetY < -itemHeightPx * 0.55f && currentIndex > 0) {
                                    currentOnMoveUp()
                                    dragOffsetY += itemHeightPx
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = "Drag to reorder tab",
                    modifier = Modifier.size(18.dp),
                    tint = if (isDragging) MaterialTheme.colorScheme.primary
                           else MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                )
            }
        }

        if (!isPinned) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close_tab),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }
    }
}

@Composable
private fun DrawerSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    fontWeight: FontWeight? = null,
    isEditMode: Boolean = false,
    isHiddenItem: Boolean = false,
    dragOffsetY: Float = 0f,
    isDragging: Boolean = false,
    onToggleVisibility: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onOpenInNewTab: (() -> Unit)? = null,
    onDragHandleModifier: Modifier? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .graphicsLayer {
                translationY = dragOffsetY
                shadowElevation = if (isDragging) 8f else 0f
            }
            .zIndex(if (isDragging) 10f else 0f)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (isDragging) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                else Color.Transparent
            )
            .alpha(if (isHiddenItem) 0.45f else 1f)
            .combinedClickable(
                onClick = {
                    if (isEditMode && onToggleVisibility != null) {
                        onToggleVisibility()
                    } else {
                        onClick()
                    }
                },
                onLongClick = onLongClick
            )
            .padding(vertical = 12.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = textColor,
            fontWeight = fontWeight,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (onOpenInNewTab != null) {
            IconButton(
                onClick = onOpenInNewTab,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = "Open in new tab",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(modifier = Modifier.width(2.dp))
        }
        if (onDragHandleModifier != null) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .then(onDragHandleModifier),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = "Drag to reorder",
                    tint = if (isDragging) MaterialTheme.colorScheme.primary
                           else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(2.dp))
        }
        if (isEditMode && onMoveUp != null) {
            IconButton(
                onClick = onMoveUp,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "Move up",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
        }
        if (isEditMode && onMoveDown != null) {
            IconButton(
                onClick = onMoveDown,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Move down",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
        }
        if (isEditMode && onEdit != null) {
            IconButton(
                onClick = onEdit,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = stringResource(R.string.rename),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }
        if (isEditMode && onToggleVisibility != null) {
            IconButton(
                onClick = onToggleVisibility,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = if (isHiddenItem) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (isHiddenItem) "Show item" else "Hide item",
                    tint = if (isHiddenItem) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun StorageDrawerItem(
    device: StorageDevice,
    isEditMode: Boolean = false,
    isHiddenItem: Boolean = false,
    isCompact: Boolean = false,
    showLabel: Boolean = false,
    onEject: (() -> Unit)? = null,
    onToggleVisibility: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val progress = if (device.totalSize > 0) {
        (device.usedSize.toFloat() / device.totalSize).coerceIn(0f, 1f)
    } else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "storageProgress"
    )
    val freeSize = (device.totalSize - device.usedSize).coerceAtLeast(0L)

    val deviceIcon = when (device.type) {
        INTERNAL_STORAGE -> Icons.Rounded.Smartphone
        ROOT -> Icons.Rounded.Dns
        REMOTE_STORAGE -> Icons.Rounded.Cloud
        USB_OTG -> Icons.Rounded.Usb
        else -> Icons.Rounded.SdStorage
    }

    if (isCompact) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = if (showLabel) 3.dp else 2.dp)
                .clip(RoundedCornerShape(8.dp))
                .alpha(if (isHiddenItem) 0.45f else 1f)
                .clickable {
                    if (isEditMode && onToggleVisibility != null) {
                        onToggleVisibility()
                    } else {
                        onClick()
                    }
                }
                .padding(vertical = if (showLabel) 4.dp else 4.dp, horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = deviceIcon,
                contentDescription = device.title,
                tint = if (device.type == INTERNAL_STORAGE) MaterialTheme.colorScheme.primary
                       else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(
                modifier = Modifier.weight(1f)
            ) {
                if (showLabel) {
                    Text(
                        text = device.title,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }
                val barAccentColor = if (progress > 0.85f) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (showLabel) 19.dp else 21.dp)
                        .clip(RoundedCornerShape(if (showLabel) 9.dp else 10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .border(
                            width = 1.dp,
                            color = barAccentColor.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(if (showLabel) 9.dp else 10.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (device.totalSize > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(animatedProgress)
                                .align(Alignment.CenterStart)
                                .background(barAccentColor.copy(alpha = 0.22f))
                        )
                        val usedStr = device.usedSize.toFormattedSize()
                        val totalStr = device.totalSize.toFormattedSize()
                        val usedCompact = if (usedStr.substringAfterLast(' ', "") == totalStr.substringAfterLast(' ', "")) {
                            usedStr.substringBeforeLast(' ')
                        } else usedStr
                        Text(
                            text = "$usedCompact / $totalStr • ${freeSize.toFormattedSize()} free",
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = if (showLabel) 10.sp else 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    } else {
                        Text(
                            text = device.subtitle ?: if (showLabel) "Unavailable" else device.title,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                }
            }
            if (!isEditMode && onEject != null) {
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onEject,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Eject,
                        contentDescription = "Eject USB drive",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            if (isEditMode && onToggleVisibility != null) {
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = onToggleVisibility,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = if (isHiddenItem) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (isHiddenItem) "Show item" else "Hide item",
                        tint = if (isHiddenItem) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp)
                .clip(RoundedCornerShape(8.dp))
                .alpha(if (isHiddenItem) 0.45f else 1f)
                .clickable {
                    if (isEditMode && onToggleVisibility != null) {
                        onToggleVisibility()
                    } else {
                        onClick()
                    }
                }
                .padding(vertical = 10.dp, horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = deviceIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (!device.subtitle.isNullOrBlank()) "${device.title} (${device.subtitle})" else device.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (device.totalSize > 0) {
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp),
                        strokeCap = StrokeCap.Round,
                        color = if (progress > 0.85f) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${device.usedSize.toFormattedSize()} used • ${freeSize.toFormattedSize()} free",
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!isEditMode && onEject != null) {
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onEject,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Eject,
                        contentDescription = "Eject USB drive",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (isEditMode && onToggleVisibility != null) {
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = onToggleVisibility,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = if (isHiddenItem) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (isHiddenItem) "Show item" else "Hide item",
                        tint = if (isHiddenItem) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
