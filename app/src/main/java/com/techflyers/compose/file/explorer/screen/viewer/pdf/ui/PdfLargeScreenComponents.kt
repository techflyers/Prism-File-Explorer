package com.techflyers.compose.file.explorer.screen.viewer.pdf.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ViewSidebar
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.techflyers.compose.file.explorer.screen.viewer.pdf.DocumentHistoryEntry
import com.techflyers.compose.file.explorer.screen.viewer.pdf.DocumentTabEntry
import com.techflyers.compose.file.explorer.screen.viewer.pdf.operations.PdfAnnotationEntry
import com.techflyers.compose.file.explorer.screen.viewer.pdf.operations.PdfOutlineItem

/**
 * Browser-style document tab strip for switching between open PDF & Office documents,
 * opening additional documents (+), and restoring closed files via History.
 */
@Composable
fun PdfDocumentTabBar(
    tabs: List<DocumentTabEntry>,
    activeSourceUri: String,
    historyCount: Int,
    onSelectTab: (DocumentTabEntry) -> Unit,
    onCloseTab: (DocumentTabEntry) -> Unit,
    onOpenNewDocument: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(end = 6.dp)
                ) {
                    items(tabs, key = { it.sourceUri }) { tab ->
                        val isActive = tab.sourceUri == activeSourceUri
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isActive) {
                                MaterialTheme.colorScheme.surface
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
                            },
                            border = if (isActive) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                            } else null,
                            tonalElevation = if (isActive) 2.dp else 0.dp,
                            modifier = Modifier
                                .height(34.dp)
                                .widthIn(min = 120.dp, max = 230.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { if (!isActive) onSelectTab(tab) }
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 8.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (tab.isOfficeConverted) Icons.Rounded.Description else Icons.Rounded.PictureAsPdf,
                                    contentDescription = null,
                                    tint = if (tab.isOfficeConverted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = tab.fileName,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (isActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                IconButton(
                                    onClick = { onCloseTab(tab) },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Close tab",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Add (+) button to open another PDF or Office doc in a new tab
                IconButton(
                    onClick = onOpenNewDocument,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Open document in new tab",
                        modifier = Modifier.size(18.dp)
                    )
                }

                Spacer(Modifier.width(2.dp))

                // History / Restore Closed button
                IconButton(
                    onClick = onOpenHistory,
                    modifier = Modifier.size(34.dp)
                ) {
                    BadgedBox(
                        badge = {
                            if (historyCount > 0) {
                                Badge(containerColor = MaterialTheme.colorScheme.primary) {
                                    Text(
                                        text = if (historyCount > 9) "9+" else historyCount.toString(),
                                        fontSize = 9.sp
                                    )
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = "Closed documents history",
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        }
    }
}

/**
 * Docked desktop-grade top toolbar for large-screen landscape PDF & Office viewing.
 */
@Composable
fun PdfDesktopToolbar(
    title: String,
    currentPage: Int,
    totalPages: Int,
    isOfficeConverted: Boolean,
    isBookmarked: Boolean,
    hasUnsavedChanges: Boolean,
    sidebarVisible: Boolean,
    isHorizontalScrollLocked: Boolean,
    isVerticalScrollLocked: Boolean,
    isZoomLocked: Boolean,
    onToggleSidebar: () -> Unit,
    onBack: () -> Unit,
    onGoToPage: () -> Unit,
    onSearchClick: () -> Unit,
    onBookmarkToggle: () -> Unit,
    onAnnotateClick: () -> Unit,
    onSignClick: () -> Unit,
    onAddImageClick: () -> Unit,
    onAskAiClick: () -> Unit,
    onSaveClick: () -> Unit,
    onToggleHorizontalScrollLock: () -> Unit,
    onToggleVerticalScrollLock: () -> Unit,
    onToggleZoomLock: () -> Unit,
    onCompressClick: () -> Unit,
    onOrganizePagesClick: () -> Unit,
    onWatermarkClick: () -> Unit,
    onPageNumbersClick: () -> Unit,
    onSplitClick: () -> Unit,
    onProtectClick: () -> Unit,
    onConvertToImagesClick: () -> Unit,
    onExportMarkdownClick: () -> Unit,
    onInfoClick: () -> Unit,
    onPrintClick: () -> Unit,
    onShareClick: () -> Unit,
    onOpenWithClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var moreExpanded by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", modifier = Modifier.size(20.dp))
                }

                IconButton(onClick = onToggleSidebar, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.ViewSidebar,
                        contentDescription = if (sidebarVisible) "Hide sidebar" else "Show sidebar",
                        tint = if (sidebarVisible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Spacer(Modifier.width(4.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isOfficeConverted) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer
                            ) {
                                Text(
                                    text = "Office",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }

                // Page Jump Pill
                if (totalPages > 0) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onGoToPage() }
                    ) {
                        Text(
                            text = "${currentPage + 1} / $totalPages",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }

                IconButton(onClick = onSearchClick, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Search, contentDescription = "Search", modifier = Modifier.size(20.dp))
                }

                IconButton(onClick = onBookmarkToggle, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = "Bookmark page",
                        tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                VerticalDivider(modifier = Modifier.height(22.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                IconButton(onClick = onAnnotateClick, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Draw, contentDescription = "Annotate", modifier = Modifier.size(20.dp))
                }

                IconButton(onClick = onSignClick, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.EditNote, contentDescription = "Sign", modifier = Modifier.size(20.dp))
                }

                IconButton(onClick = onAddImageClick, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Add Image", modifier = Modifier.size(20.dp))
                }

                FilledTonalIconButton(onClick = onAskAiClick, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = "Ask AI", modifier = Modifier.size(18.dp))
                }

                if (hasUnsavedChanges) {
                    FilledTonalButton(
                        onClick = onSaveClick,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                Box {
                    IconButton(onClick = { moreExpanded = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "More tools", modifier = Modifier.size(20.dp))
                    }
                    DropdownMenu(expanded = moreExpanded, onDismissRequest = { moreExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("Save / Export") },
                            leadingIcon = { Icon(Icons.Rounded.Save, null) },
                            onClick = { moreExpanded = false; onSaveClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Organize Pages") },
                            onClick = { moreExpanded = false; onOrganizePagesClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Compress PDF") },
                            onClick = { moreExpanded = false; onCompressClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Split PDF") },
                            onClick = { moreExpanded = false; onSplitClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Watermark") },
                            onClick = { moreExpanded = false; onWatermarkClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Page Numbers") },
                            onClick = { moreExpanded = false; onPageNumbersClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Protect with Password") },
                            onClick = { moreExpanded = false; onProtectClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Convert to Images") },
                            onClick = { moreExpanded = false; onConvertToImagesClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Export to Markdown") },
                            onClick = { moreExpanded = false; onExportMarkdownClick() }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(if (isHorizontalScrollLocked) "Unlock Horizontal Scroll" else "Lock Horizontal Scroll") },
                            onClick = { moreExpanded = false; onToggleHorizontalScrollLock() }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isVerticalScrollLocked) "Unlock Vertical Scroll" else "Lock Vertical Scroll") },
                            onClick = { moreExpanded = false; onToggleVerticalScrollLock() }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZoomLocked) "Unlock Zoom" else "Lock Zoom") },
                            onClick = { moreExpanded = false; onToggleZoomLock() }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Print") },
                            leadingIcon = { Icon(Icons.Rounded.Print, null) },
                            onClick = { moreExpanded = false; onPrintClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Share") },
                            leadingIcon = { Icon(Icons.Rounded.Share, null) },
                            onClick = { moreExpanded = false; onShareClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Open with…") },
                            onClick = { moreExpanded = false; onOpenWithClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Document Info") },
                            leadingIcon = { Icon(Icons.Rounded.Info, null) },
                            onClick = { moreExpanded = false; onInfoClick() }
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        }
    }
}

/**
 * Persistent docked left sidebar for large-screen landscape PDF & Office viewing:
 * Contents (Outline), Bookmarks, and Annotations with quick page navigation footer.
 */
@Composable
fun PdfLargeScreenSidebar(
    width: Dp,
    outline: List<PdfOutlineItem>?,
    bookmarkedPages: List<Int>,
    annotations: List<PdfAnnotationEntry>?,
    currentPage: Int,
    totalPages: Int,
    onJumpToPage: (Int) -> Unit,
    onBookmarkCurrentPage: () -> Unit,
    onRemoveBookmark: (Int) -> Unit,
    onRefreshContents: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Outline, 1 = Bookmarks, 2 = Notes

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .width(width)
            .fillMaxHeight()
    ) {
        Column(Modifier.fillMaxSize()) {
            // Segmented tab row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val tabs = listOf(
                    Triple(0, "Contents", Icons.Rounded.FormatListBulleted),
                    Triple(1, "Marks (${bookmarkedPages.size})", Icons.Rounded.Bookmark),
                    Triple(2, "Notes (${annotations?.size ?: 0})", Icons.Rounded.EditNote)
                )
                tabs.forEach { (idx, label, icon) ->
                    val active = selectedTab == idx
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                selectedTab = idx
                                onRefreshContents()
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                tint = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // Tab body
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTab) {
                    0 -> {
                        val itemsList = outline.orEmpty()
                        if (itemsList.isEmpty()) {
                            Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "No table of contents in this document.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(vertical = 6.dp, horizontal = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                items(itemsList) { item ->
                                    val isCurrent = item.pageIndex == currentPage
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent)
                                            .clickable { onJumpToPage(item.pageIndex) }
                                            .padding(
                                                start = (10 + item.level.coerceAtMost(4) * 12).dp,
                                                end = 8.dp,
                                                top = 8.dp,
                                                bottom = 8.dp
                                            ),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontWeight = if (isCurrent || item.level == 0) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "${item.pageIndex + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        Column(Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = onBookmarkCurrentPage) {
                                    Icon(Icons.Rounded.Bookmark, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (currentPage in bookmarkedPages) "Remove p.${currentPage + 1}" else "Bookmark p.${currentPage + 1}",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                            if (bookmarkedPages.isEmpty()) {
                                Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "No bookmarks yet. Bookmark pages to jump back quickly.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                LazyColumn(
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    items(bookmarkedPages) { page ->
                                        val isCurrent = page == currentPage
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceContainer,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { onJumpToPage(page) }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Bookmark,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = "Page ${page + 1}",
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                    modifier = Modifier.weight(1f)
                                                )
                                                IconButton(
                                                    onClick = { onRemoveBookmark(page) },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.DeleteOutline,
                                                        contentDescription = "Remove bookmark",
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        val annots = annotations.orEmpty()
                        if (annots.isEmpty()) {
                            Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "No annotations or stamps on this document yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(annots) { entry ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onJumpToPage(entry.pageIndex) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = entry.typeLabel,
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                                )
                                                if (entry.previewText.isNotBlank()) {
                                                    Text(
                                                        text = entry.previewText,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "p.${entry.pageIndex + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Quick Page Stepper Footer
            if (totalPages > 1) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = { if (currentPage > 0) onJumpToPage(currentPage - 1) },
                        enabled = currentPage > 0,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous page")
                    }
                    Text(
                        text = "Page ${currentPage + 1} of $totalPages",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(
                        onClick = { if (currentPage < totalPages - 1) onJumpToPage(currentPage + 1) },
                        enabled = currentPage < totalPages - 1,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Next page")
                    }
                }
            }
        }
    }
}

/**
 * Sheet for viewing and restoring recently closed PDF & Office documents,
 * plus switching open tabs on compact screens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfHistoryAndTabsSheet(
    openTabs: List<DocumentTabEntry>,
    activeSourceUri: String,
    history: List<DocumentHistoryEntry>,
    showTabsSection: Boolean,
    isHistoryDisabled: Boolean = false,
    onSelectTab: (DocumentTabEntry) -> Unit,
    onCloseTab: (DocumentTabEntry) -> Unit,
    onOpenNewDocument: () -> Unit,
    onRestoreHistory: (DocumentHistoryEntry) -> Unit,
    onRemoveHistory: (DocumentHistoryEntry) -> Unit,
    onClearHistory: () -> Unit,
    onDismiss: () -> Unit
) {
    var filterMode by remember { mutableIntStateOf(0) } // 0=All, 1=PDF, 2=Office
    val filteredHistory = remember(history, filterMode) {
        when (filterMode) {
            1 -> history.filter { !it.isOfficeConverted }
            2 -> history.filter { it.isOfficeConverted }
            else -> history
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = if (showTabsSection) "Tabs & Closed History" else "Recently Closed Documents",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { onDismiss(); onOpenNewDocument() }) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Open")
                    }
                    if (history.isNotEmpty()) {
                        TextButton(onClick = onClearHistory) {
                            Text("Clear")
                        }
                    }
                }
            }

            if (showTabsSection && openTabs.isNotEmpty()) {
                Text(
                    text = "Open Tabs (${openTabs.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    openTabs.forEach { tab ->
                        val isActive = tab.sourceUri == activeSourceUri
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onDismiss()
                                    if (!isActive) onSelectTab(tab)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (tab.isOfficeConverted) Icons.Rounded.Description else Icons.Rounded.PictureAsPdf,
                                    contentDescription = null,
                                    tint = if (tab.isOfficeConverted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tab.fileName,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = buildString {
                                        append(tab.extensionBadge)
                                        if (tab.totalPages > 0) append(" • Page ${tab.lastPage + 1} / ${tab.totalPages}")
                                        if (isActive) append(" • Active")
                                    }
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onCloseTab(tab) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close tab", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }

            // Reopen Last Closed quick action
            if (history.isNotEmpty()) {
                val latest = history.first()
                FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onRestoreHistory(latest)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Reopen last closed: ${latest.fileName}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Filter chips: All / PDF / Office
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = filterMode == 0,
                        onClick = { filterMode = 0 },
                        label = { Text("All (${history.size})") }
                    )
                    FilterChip(
                        selected = filterMode == 1,
                        onClick = { filterMode = 1 },
                        label = { Text("PDF (${history.count { !it.isOfficeConverted }})") }
                    )
                    FilterChip(
                        selected = filterMode == 2,
                        onClick = { filterMode = 2 },
                        label = { Text("Office (${history.count { it.isOfficeConverted }})") }
                    )
                }
            }

            if (filteredHistory.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isHistoryDisabled) {
                            "Closed PDF tab history is disabled in Settings."
                        } else {
                            "No recently closed PDF or Office documents yet."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((filteredHistory.size * 64).coerceAtMost(320).dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filteredHistory, key = { it.sourceUri }) { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onDismiss()
                                    onRestoreHistory(item)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (item.isOfficeConverted) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = item.extensionBadge,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (item.isOfficeConverted) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.fileName,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val detail = buildString {
                                        if (item.totalPages > 0) {
                                            append("Page ${item.lastPage + 1} of ${item.totalPages}")
                                        } else {
                                            append(if (item.isOfficeConverted) "Office Document" else "PDF Document")
                                        }
                                        append(" • Tap to restore")
                                    }
                                    Text(
                                        text = detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveHistory(item) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove from history",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
