package com.techflyers.compose.file.explorer.screen.main.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.common.ui.LocalAdaptiveLayout
import com.techflyers.compose.file.explorer.screen.main.MainActivityManager
import com.techflyers.compose.file.explorer.screen.main.MainActivityState
import com.techflyers.compose.file.explorer.screen.main.tab.Tab
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.task.CopyTask
import com.techflyers.compose.file.explorer.screen.main.tab.files.task.CopyTaskParameters

private enum class SplitPaneSide { LEFT, RIGHT }

/**
 * Large-screen landscape workspace shell (used ONLY when [LocalAdaptiveLayout.current.isLargeScreenLandscape] is true).
 *
 * Architecture:
 * - Top unified [Toolbar] with inline tabs + Sidebar, Dual-Pane, and Inspector toggles.
 * - Left persistent collapsible sidebar ([NFileDockedSidebar]) <-> 64dp navigation rail ([NFileCompactRail]).
 * - Center workspace supporting Single-Pane (existing [TabsPager]) and Dual-Pane split view with
 *   active-pane focus tracking, per-pane tab pickers, one-tap Copy/Move to Opposite Pane, and Swap.
 * - Optional right-side Quick Preview & Details [LargeScreenInspectorPane].
 */
@Composable
fun LargeScreenMainLayout(
    state: MainActivityState,
    mainActivityManager: MainActivityManager,
    singlePaneContent: @Composable ColumnScope.() -> Unit,
    tabContent: @Composable ColumnScope.(Tab) -> Unit
) {
    val adaptive = LocalAdaptiveLayout.current
    val prefs = globalClass.preferencesManager

    val sidebarExpanded = prefs.largeScreenSidebarExpanded
    val dualPaneEnabled = prefs.largeScreenDualPaneEnabled
    val inspectorEnabled = prefs.largeScreenInspectorEnabled

    // Track which two tab IDs occupy the left and right panes in Dual-Pane mode
    var leftTabId by rememberSaveable { mutableIntStateOf(-1) }
    var rightTabId by rememberSaveable { mutableIntStateOf(-1) }
    var focusedSide by rememberSaveable { mutableStateOf(SplitPaneSide.LEFT) }

    val activeTab = state.tabs.getOrNull(state.selectedTabIndex)

    // Ensure at least 2 tabs exist when Dual-Pane is active
    LaunchedEffect(dualPaneEnabled, state.tabs.size) {
        if (dualPaneEnabled && state.tabs.size == 1) {
            mainActivityManager.addDefaultOrOverriddenNewTab()
        }
    }

    // Keep leftTabId & rightTabId synchronized when tabs are added, removed, or selected via toolbar/sidebar
    LaunchedEffect(dualPaneEnabled, state.tabs, state.selectedTabIndex) {
        if (!dualPaneEnabled || state.tabs.isEmpty()) return@LaunchedEffect

        val ids = state.tabs.map { it.id }.toSet()
        val selectedId = activeTab?.id ?: state.tabs.first().id

        if (leftTabId !in ids) {
            leftTabId = selectedId
        }
        if (rightTabId !in ids || rightTabId == leftTabId) {
            rightTabId = state.tabs.firstOrNull { it.id != leftTabId }?.id ?: -1
        }

        // Sync focus or load newly selected tab into the focused pane
        when (selectedId) {
            leftTabId -> focusedSide = SplitPaneSide.LEFT
            rightTabId -> focusedSide = SplitPaneSide.RIGHT
            else -> {
                if (focusedSide == SplitPaneSide.LEFT) {
                    leftTabId = selectedId
                } else {
                    rightTabId = selectedId
                }
            }
        }
    }

    val effectiveDualPane = dualPaneEnabled && state.tabs.size >= 2
    val effectiveInspectorVisible = inspectorEnabled && (!effectiveDualPane || adaptive.isExtraLargeLandscape)

    Column(modifier = Modifier.fillMaxSize()) {
        if (!prefs.hideToolbar) {
            Toolbar(
                title = state.title,
                subtitle = state.subtitle,
                hasNewUpdate = state.hasNewUpdate,
                onToggleAppInfoDialog = {
                    prefs.largeScreenSidebarExpanded = !prefs.largeScreenSidebarExpanded
                },
                isLargeScreenLandscape = true,
                isSidebarExpanded = sidebarExpanded,
                onToggleSidebar = {
                    prefs.largeScreenSidebarExpanded = !prefs.largeScreenSidebarExpanded
                },
                isDualPane = dualPaneEnabled,
                onToggleDualPane = {
                    val next = !prefs.largeScreenDualPaneEnabled
                    prefs.largeScreenDualPaneEnabled = next
                    if (next) {
                        // On 840..1119dp screens, auto-compact sidebar & hide inspector so both panes stay spacious
                        if (!adaptive.isExtraLargeLandscape) {
                            prefs.largeScreenSidebarExpanded = false
                            prefs.largeScreenInspectorEnabled = false
                        }
                        if (state.tabs.size < 2) {
                            mainActivityManager.addDefaultOrOverriddenNewTab()
                        }
                    }
                },
                isInspectorVisible = effectiveInspectorVisible,
                onToggleInspector = {
                    val next = !prefs.largeScreenInspectorEnabled
                    prefs.largeScreenInspectorEnabled = next
                    if (next && !adaptive.isExtraLargeLandscape && prefs.largeScreenDualPaneEnabled) {
                        prefs.largeScreenDualPaneEnabled = false
                    }
                }
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            // 1. Left Persistent Sidebar or Compact Navigation Rail
            AnimatedContent(
                targetState = sidebarExpanded,
                transitionSpec = {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(150))
                },
                label = "largeScreenSidebarTransition"
            ) { expanded ->
                if (expanded) {
                    NFileDockedSidebar(
                        width = adaptive.sidebarWidth,
                        onNavigate = {}
                    )
                } else {
                    NFileCompactRail(
                        onExpandSidebar = {
                            prefs.largeScreenSidebarExpanded = true
                        }
                    )
                }
            }

            // 2. Center Workspace: Single-Pane or Dual-Pane
            if (!effectiveDualPane) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    singlePaneContent()
                }
            } else {
                val leftTab = state.tabs.firstOrNull { it.id == leftTabId } ?: state.tabs.first()
                val rightTab = state.tabs.firstOrNull { it.id == rightTabId && it.id != leftTab.id }
                    ?: state.tabs.firstOrNull { it.id != leftTab.id }
                    ?: leftTab

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    DualPaneColumn(
                        side = SplitPaneSide.LEFT,
                        tab = leftTab,
                        oppositeTab = rightTab,
                        allTabs = state.tabs,
                        isFocused = focusedSide == SplitPaneSide.LEFT,
                        onFocus = {
                            focusedSide = SplitPaneSide.LEFT
                            val idx = state.tabs.indexOfFirst { it.id == leftTab.id }
                            if (idx >= 0 && idx != state.selectedTabIndex) {
                                mainActivityManager.selectTabAt(idx, true)
                            }
                        },
                        onSelectTabForPane = { chosenTab ->
                            if (chosenTab.id == rightTab.id) {
                                // Swap if user picks the tab currently in the other pane
                                val prevLeft = leftTab.id
                                leftTabId = chosenTab.id
                                rightTabId = prevLeft
                            } else {
                                leftTabId = chosenTab.id
                            }
                            focusedSide = SplitPaneSide.LEFT
                            val idx = state.tabs.indexOfFirst { it.id == chosenTab.id }
                            if (idx >= 0) mainActivityManager.selectTabAt(idx, true)
                        },
                        onNewTabForPane = {
                            focusedSide = SplitPaneSide.LEFT
                            mainActivityManager.addDefaultOrOverriddenNewTab()
                        },
                        onSwapPanes = null,
                        onCloseSplit = null,
                        tabContent = tabContent,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )

                    VerticalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    )

                    DualPaneColumn(
                        side = SplitPaneSide.RIGHT,
                        tab = rightTab,
                        oppositeTab = leftTab,
                        allTabs = state.tabs,
                        isFocused = focusedSide == SplitPaneSide.RIGHT,
                        onFocus = {
                            focusedSide = SplitPaneSide.RIGHT
                            val idx = state.tabs.indexOfFirst { it.id == rightTab.id }
                            if (idx >= 0 && idx != state.selectedTabIndex) {
                                mainActivityManager.selectTabAt(idx, true)
                            }
                        },
                        onSelectTabForPane = { chosenTab ->
                            if (chosenTab.id == leftTab.id) {
                                val prevRight = rightTab.id
                                rightTabId = chosenTab.id
                                leftTabId = prevRight
                            } else {
                                rightTabId = chosenTab.id
                            }
                            focusedSide = SplitPaneSide.RIGHT
                            val idx = state.tabs.indexOfFirst { it.id == chosenTab.id }
                            if (idx >= 0) mainActivityManager.selectTabAt(idx, true)
                        },
                        onNewTabForPane = {
                            focusedSide = SplitPaneSide.RIGHT
                            mainActivityManager.addDefaultOrOverriddenNewTab()
                        },
                        onSwapPanes = {
                            val oldLeft = leftTab.id
                            val oldRight = rightTab.id
                            leftTabId = oldRight
                            rightTabId = oldLeft
                            focusedSide = if (focusedSide == SplitPaneSide.LEFT) {
                                SplitPaneSide.RIGHT
                            } else {
                                SplitPaneSide.LEFT
                            }
                        },
                        onCloseSplit = {
                            prefs.largeScreenDualPaneEnabled = false
                        },
                        tabContent = tabContent,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }

            // 3. Optional Right-Side Inspector Pane
            AnimatedVisibility(
                visible = effectiveInspectorVisible,
                enter = expandHorizontally(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.End
                ) + fadeIn(tween(180)),
                exit = shrinkHorizontally(
                    animationSpec = tween(180, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.End
                ) + fadeOut(tween(140))
            ) {
                LargeScreenInspectorPane(
                    activeTab = activeTab,
                    width = adaptive.inspectorWidth,
                    onClose = {
                        prefs.largeScreenInspectorEnabled = false
                    }
                )
            }
        }
    }
}

@Composable
private fun DualPaneColumn(
    side: SplitPaneSide,
    tab: Tab,
    oppositeTab: Tab,
    allTabs: List<Tab>,
    isFocused: Boolean,
    onFocus: () -> Unit,
    onSelectTabForPane: (Tab) -> Unit,
    onNewTabForPane: () -> Unit,
    onSwapPanes: (() -> Unit)?,
    onCloseSplit: (() -> Unit)?,
    tabContent: @Composable ColumnScope.(Tab) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.pointerInput(tab.id, isFocused) {
            if (!isFocused) {
                awaitEachGesture {
                    awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial
                    )
                    onFocus()
                }
            }
        }
    ) {
        DualPaneHeaderBar(
            side = side,
            tab = tab,
            oppositeTab = oppositeTab,
            allTabs = allTabs,
            isFocused = isFocused,
            onFocus = onFocus,
            onSelectTabForPane = onSelectTabForPane,
            onNewTabForPane = onNewTabForPane,
            onSwapPanes = onSwapPanes,
            onCloseSplit = onCloseSplit
        )

        key(tab.id) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                tabContent(tab)
            }
        }
    }
}

@Composable
private fun DualPaneHeaderBar(
    side: SplitPaneSide,
    tab: Tab,
    oppositeTab: Tab,
    allTabs: List<Tab>,
    isFocused: Boolean,
    onFocus: () -> Unit,
    onSelectTabForPane: (Tab) -> Unit,
    onNewTabForPane: () -> Unit,
    onSwapPanes: (() -> Unit)?,
    onCloseSplit: (() -> Unit)?
) {
    var showTabMenu by remember { mutableStateOf(false) }
    val label = (tab as? FilesTab)?.tabViewLabel ?: tab.header

    val filesTab = tab as? FilesTab
    val oppositeFilesTab = oppositeTab as? FilesTab
    val selectionCount = filesTab?.let { it.selectedFilesCount.coerceAtLeast(it.selectedFiles.size) } ?: 0
    val canTransferToOpposite = filesTab != null &&
        oppositeFilesTab != null &&
        selectionCount > 0 &&
        oppositeFilesTab.activeFolder.canAddNewContent &&
        oppositeFilesTab.activeFolder !is VirtualFileHolder &&
        filesTab.activeFolder.uniquePath != oppositeFilesTab.activeFolder.uniquePath

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isFocused) MaterialTheme.colorScheme.surfaceContainerHigh
                else MaterialTheme.colorScheme.surfaceContainerLow
            )
            .clickable { onFocus() }
    ) {
        // Active focus accent bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(
                    if (isFocused) MaterialTheme.colorScheme.primary
                    else Color.Transparent
                )
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Pane indicator pill + tab picker dropdown
            Box(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            onFocus()
                            showTabMenu = true
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = if (isFocused) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (isFocused) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    ) {
                        Text(
                            text = if (side == SplitPaneSide.LEFT) "L" else "R",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isFocused) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = "Switch pane tab",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }

                DropdownMenu(
                    expanded = showTabMenu,
                    onDismissRequest = { showTabMenu = false },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    allTabs.forEach { candidate ->
                        val isCurrent = candidate.id == tab.id
                        val candidateLabel = (candidate as? FilesTab)?.tabViewLabel ?: candidate.header
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = candidateLabel,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.Unspecified
                                )
                            },
                            leadingIcon = if (isCurrent) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            onClick = {
                                showTabMenu = false
                                onSelectTabForPane(candidate)
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("New Tab in Pane") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            showTabMenu = false
                            onNewTabForPane()
                        }
                    )
                }
            }

            // One-tap Copy / Move to opposite pane when files are selected
            if (canTransferToOpposite && filesTab != null && oppositeFilesTab != null) {
                val directionIcon = if (side == SplitPaneSide.LEFT) {
                    Icons.AutoMirrored.Rounded.ArrowForward
                } else {
                    Icons.AutoMirrored.Rounded.ArrowBack
                }

                PaneTransferChip(
                    icon = Icons.Rounded.FileCopy,
                    directionIcon = directionIcon,
                    label = "Copy",
                    onClick = {
                        val items = filesTab.selectedFiles.values.toList()
                        globalClass.taskManager.addTaskAndRun(
                            CopyTask(items, deleteSourceFiles = false),
                            CopyTaskParameters(oppositeFilesTab.activeFolder)
                        )
                        filesTab.unselectAllFiles()
                    }
                )
                PaneTransferChip(
                    icon = Icons.Rounded.ContentCut,
                    directionIcon = directionIcon,
                    label = "Move",
                    onClick = {
                        val items = filesTab.selectedFiles.values.toList()
                        globalClass.taskManager.addTaskAndRun(
                            CopyTask(items, deleteSourceFiles = true),
                            CopyTaskParameters(oppositeFilesTab.activeFolder)
                        )
                        filesTab.unselectAllFiles()
                    }
                )
            }

            if (onSwapPanes != null) {
                IconButton(
                    onClick = onSwapPanes,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = "Swap panes",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (onCloseSplit != null) {
                IconButton(
                    onClick = onCloseSplit,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close dual pane",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    }
}

@Composable
private fun PaneTransferChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    directionIcon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            Icon(
                imageVector = directionIcon,
                contentDescription = null,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}
