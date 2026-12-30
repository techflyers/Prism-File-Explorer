package com.techflyers.compose.file.explorer.screen.main.tab.home.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.Surface
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Checkbox
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.SearchDialog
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import java.io.File
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Work
import coil3.compose.AsyncImage
import com.techflyers.compose.file.explorer.common.appJson
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.ui.LocalAdaptiveLayout
import com.techflyers.compose.file.explorer.common.ui.Space
import com.techflyers.compose.file.explorer.common.ui.fastScrollbar
import com.techflyers.compose.file.explorer.screen.main.MainActivityManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.coil.buildThumbnailImageRequest
import com.techflyers.compose.file.explorer.screen.main.tab.files.coil.canUseCoil
import com.techflyers.compose.file.explorer.screen.main.tab.files.coil.thumbnailGateVersion
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.SourceFolderResolver
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.SourceFolderBadge
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.StorageDevice
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder.Companion.BOOKMARKS
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder.Companion.RECENT
import com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.FileContentIcon
import com.techflyers.compose.file.explorer.screen.main.tab.home.HomeTab
import com.techflyers.compose.file.explorer.screen.main.tab.home.holder.HomeCategory
import com.techflyers.compose.file.explorer.screen.main.tab.home.data.HomeLayout
import com.techflyers.compose.file.explorer.screen.main.tab.home.data.HomeSectionConfig
import com.techflyers.compose.file.explorer.screen.main.tab.home.data.HomeSectionType
import com.techflyers.compose.file.explorer.screen.main.tab.home.data.getDefaultHomeLayout
import com.techflyers.compose.file.explorer.screen.main.ui.SimpleNewTabViewItem
import com.techflyers.compose.file.explorer.screen.main.ui.StorageDeviceView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.OverscrollConfiguration
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.techflyers.compose.file.explorer.common.ui.DialogStatusBar
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ColumnScope.HomeTabContentView(tab: HomeTab) {
    val mainActivityManager = globalClass.mainActivityManager
    val preferencesManager = globalClass.preferencesManager
    val scope = rememberCoroutineScope()
    val enabledSections = remember { mutableStateListOf<HomeSectionConfig>() }
    var isRefreshing by remember { mutableStateOf(false) }

    val refreshHome: () -> Unit = {
        isRefreshing = true
        scope.launch {
            withContext(Dispatchers.IO) {
                val d1 = async { tab.refreshRecentFilesSuspend(forceInvalidate = true) }
                val d2 = async { tab.loadPinnedFiles() }
                val d3 = async { mainActivityManager.updateStorageDevices() }
                d1.await()
                d2.await()
                d3.await()
            }
            delay(150)
            isRefreshing = false
        }
    }

    LaunchedEffect(tab.id) {
        val config = withContext(Dispatchers.IO) {
            try {
                appJson.decodeFromString<HomeLayout>(globalClass.preferencesManager.homeTabLayout)
            } catch (e: Exception) {
                logger.logError(e)
                getDefaultHomeLayout()
            }.getSections().filter { it.isEnabled }.sortedBy { it.order }
        }
        enabledSections.clear()
        enabledSections.addAll(config)

        withContext(Dispatchers.IO) {
            val d1 = async { tab.fetchRecentFiles() }
            val d2 = async { tab.loadPinnedFiles() }
            val d3 = async { mainActivityManager.updateStorageDevices() }
            d1.await()
            d2.await()
            d3.await()
        }
        // Auto-update storage stats periodically only while Home tab is the active tab
        while (isActive) {
            delay(15_000)
            if (mainActivityManager.getActiveTab() === tab) {
                mainActivityManager.updateStorageDevices()
            }
        }
    }

    if (tab.showCustomizeHomeTabDialog) {
        HomeLayoutSettingsScreen { sections ->
            tab.showCustomizeHomeTabDialog = false
            var isAllDisabled = false

            // Prevent disabling all sections
            if (sections.all { !it.isEnabled }) {
                isAllDisabled = true
            }

            sections.forEachIndexed { index, config ->
                config.order = index
            }

            enabledSections.apply {
                clear()
                if (isAllDisabled) {
                    addAll(getDefaultHomeLayout(true).getSections().filter { it.isEnabled }
                        .sortedBy { it.order })
                } else {
                    addAll(sections.filter { it.isEnabled }.sortedBy { it.order })
                }

            }

            scope.launch {
                if (isAllDisabled) {
                    globalClass.preferencesManager.homeTabLayout = appJson.encodeToString(
                        getDefaultHomeLayout(true)
                    )
                } else {
                    globalClass.preferencesManager.homeTabLayout = appJson.encodeToString(
                        HomeLayout(sections)
                    )
                }
            }
        }
    }

    if (tab.showSearchDialog) {
        SearchDialog(
            show = true,
            tab = tab.getOrCreateSearchTab(),
            onDismissRequest = { tab.showSearchDialog = false }
        )
    }

    val homeScroll = tab.scrollState
    val overscrollConfig = if (preferencesManager.disableSpringEffect) null else OverscrollConfiguration()

    val adaptive = LocalAdaptiveLayout.current
    val renderHomeSection: @Composable (HomeSectionConfig) -> Unit = { section ->
        when (section.type) {
            HomeSectionType.SEARCH_BAR -> {
                if (!preferencesManager.hideHomeSearchBar) {
                    // Quick Search Internal Storage bar on Home tab
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(top = 4.dp)
                            .background(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                            .border(
                                width = 0.5.dp,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { tab.showSearchDialog = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.search),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (preferencesManager.searchExternalStorageFromHome) {
                                "Search Internal & External Storage"
                            } else {
                                "Search Internal Storage"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            HomeSectionType.RECENT_FILES -> {
                if (!tab.isRecentDisabledOnHome()) {
                    RecentFilesSection(tab = tab, mainActivityManager = mainActivityManager)
                }
            }

            HomeSectionType.CATEGORIES -> {
                CategoriesSection(tab = tab)
            }

            HomeSectionType.STORAGE -> {
                StorageSection(
                    mainActivityManager = mainActivityManager
                )
            }

            HomeSectionType.BOOKMARKS -> {
                BookmarksSection(mainActivityManager = mainActivityManager)
            }

            HomeSectionType.RECYCLE_BIN -> {
                if (!preferencesManager.disableRecycleBin) {
                    RecycleBinSection(mainActivityManager = mainActivityManager)
                }
            }

            HomeSectionType.JUMP_TO_PATH -> {
                JumpToPathSection(mainActivityManager = mainActivityManager)
            }

            HomeSectionType.PINNED_FILES -> {
                PinnedFilesSection(tab = tab, mainActivityManager = mainActivityManager)
            }
        }
    }

    val homeSectionsContent = @Composable {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useBentoTwoColumn = adaptive.isLargeScreenLandscape && maxWidth >= 620.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(homeScroll)
                    .fastScrollbar(homeScroll)
                    // Space after the last section, whichever it is, so it clears the gesture bar; the
                    // navigation-bar inset can read 0 here while the bar is still drawn over the content.
                    .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (useBentoTwoColumn) {
                    val fullWidthTypes = setOf(HomeSectionType.SEARCH_BAR, HomeSectionType.RECENT_FILES)
                    val leftColumnTypes = setOf(HomeSectionType.CATEGORIES, HomeSectionType.PINNED_FILES)

                    val topSections = enabledSections.filter { it.type in fullWidthTypes }
                    val leftSections = enabledSections.filter { it.type in leftColumnTypes }
                    val rightSections = enabledSections.filter { it.type !in fullWidthTypes && it.type !in leftColumnTypes }

                    topSections.forEach { renderHomeSection(it) }

                    if (leftSections.isNotEmpty() || rightSections.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            if (leftSections.isNotEmpty()) {
                                Column(
                                    modifier = Modifier.weight(1.15f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    leftSections.forEach { renderHomeSection(it) }
                                }
                            }
                            if (rightSections.isNotEmpty()) {
                                Column(
                                    modifier = Modifier.weight(0.85f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rightSections.forEach { renderHomeSection(it) }
                                }
                            }
                        }
                    }
                } else {
                    enabledSections.forEach { section ->
                        renderHomeSection(section)
                    }
                }
            }
        }
    }

    CompositionLocalProvider(LocalOverscrollConfiguration provides overscrollConfig) {
        if (preferencesManager.disablePullDownToRefresh) {
            homeSectionsContent()
        } else if (preferencesManager.disableSpringEffect) {
            val noSpringState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = refreshHome,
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
                homeSectionsContent()
            }
        } else {
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = refreshHome,
                modifier = Modifier.fillMaxSize()
            ) {
                homeSectionsContent()
            }
        }
    }
}

@Composable
fun PinnedFilesSection(
    tab: HomeTab,
    mainActivityManager: MainActivityManager
) {
    val context = LocalContext.current
    var editTarget by remember { mutableStateOf<LocalFileHolder?>(null) }
    var adding by remember { mutableStateOf(false) }
    val pinnedFiles = remember {
        mutableStateListOf<LocalFileHolder>().apply {
            addAll(tab.pinnedFiles)
        }
    }

    LaunchedEffect(tab.pinnedFiles.size) {
        pinnedFiles.clear()
        pinnedFiles.addAll(tab.pinnedFiles)
    }

    // The header shows even with nothing pinned, so the + button stays reachable.
    run {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.pinned_files),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )

            var showReorderDialog by remember { mutableStateOf(false) }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val prefsHeader = globalClass.preferencesManager
                IconButton(
                    onClick = { prefsHeader.pinnedFilesAsRows = !prefsHeader.pinnedFilesAsRows },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = if (prefsHeader.pinnedFilesAsRows) Icons.Rounded.GridView else Icons.AutoMirrored.Rounded.ViewList,
                        contentDescription = if (prefsHeader.pinnedFilesAsRows) "Show as tiles" else "Show as rows",
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                }
                IconButton(onClick = { adding = true }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.pin_to_home_tab),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                if (pinnedFiles.size > 1) {
                    IconButton(
                        onClick = { showReorderDialog = true },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Reorder,
                            contentDescription = stringResource(R.string.reorder_pinned_files),
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        )
                    }
                }
            }

            if (showReorderDialog) {
                ReorderPinnedFilesDialog(
                    pinnedFilesList = pinnedFiles,
                    onDismiss = { showReorderDialog = false },
                    onSave = { newOrder ->
                        pinnedFiles.clear()
                        pinnedFiles.addAll(newOrder)
                        tab.pinnedFiles.clear()
                        tab.pinnedFiles.addAll(newOrder)
                        globalClass.preferencesManager.pinnedFiles = newOrder.map { it.uniquePath }
                        showReorderDialog = false
                    }
                )
            }
        }

        val prefs = globalClass.preferencesManager
        val adaptive = LocalAdaptiveLayout.current
        val names = prefs.pinnedFileNames
        val icons = prefs.pinnedFileIcons
        val colors = prefs.pinnedFileColors
        BoxWithConstraints(Modifier.animateContentSize().fillMaxWidth().padding(horizontal = 12.dp)) {
            if (prefs.pinnedFilesAsRows) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    pinnedFiles.forEach { item ->
                        val accent = colors[item.uniquePath]?.toIntOrNull()?.let { Color(it) }
                        val customIcon = icons[item.uniquePath]?.let { key -> TileIcons.firstOrNull { it.first == key }?.third }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .combinedClickable(
                                    onLongClickLabel = stringResource(R.string.customize_pinned_item),
                                    onLongClick = { editTarget = item },
                                    onClick = {
                                        if (item.isFile()) {
                                            item.open(
                                                context = context,
                                                anonymous = false,
                                                skipSupportedExtensions = !prefs.useBuiltInViewer,
                                                customMimeType = null
                                            )
                                        } else {
                                            mainActivityManager.replaceCurrentTabWith(FilesTab(item), keepCurrentTabAsParent = true)
                                        }
                                    }
                                ),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                                    if (customIcon != null || accent != null) {
                                        Icon(
                                            imageVector = customIcon ?: if (item.isFile()) Icons.Rounded.Description else Icons.Rounded.Folder,
                                            contentDescription = null,
                                            tint = accent ?: LocalContentColor.current,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    } else {
                                        FileContentIcon(item)
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = names[item.uniquePath] ?: item.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.uniquePath,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val cols = if (adaptive.isLargeScreenLandscape) {
                    (maxWidth.value / 115f).toInt().coerceIn(3, 5)
                } else {
                    3
                }
                Column(Modifier.fillMaxWidth()) {
                    pinnedFiles.chunked(cols).forEach { rowItems ->
                        Row(Modifier.fillMaxWidth()) {
                            rowItems.forEach { item ->
                                val accent = colors[item.uniquePath]?.toIntOrNull()?.let { Color(it) }
                                val customIcon = icons[item.uniquePath]?.let { key -> TileIcons.firstOrNull { it.first == key }?.third }
                                HomeTile(
                                    name = names[item.uniquePath] ?: item.displayName,
                                    modifier = Modifier.weight(1f),
                                    accent = accent,
                                    onLongClickLabel = stringResource(R.string.customize_pinned_item),
                                    onLongClick = { editTarget = item },
                                    onClick = {
                                        if (item.isFile()) {
                                            item.open(
                                                context = context,
                                                anonymous = false,
                                                skipSupportedExtensions = !prefs.useBuiltInViewer,
                                                customMimeType = null
                                            )
                                        } else {
                                            mainActivityManager.replaceCurrentTabWith(FilesTab(item), keepCurrentTabAsParent = true)
                                        }
                                    }
                                ) {
                                    if (customIcon != null || accent != null) {
                                        Icon(
                                            imageVector = customIcon ?: if (item.isFile()) Icons.Rounded.Description else Icons.Rounded.Folder,
                                            contentDescription = null,
                                            tint = accent ?: LocalContentColor.current
                                        )
                                    } else {
                                        FileContentIcon(item)
                                    }
                                }
                            }
                            repeat(cols - rowItems.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }

    if (adding) {
        val prefs = globalClass.preferencesManager
        CustomizeTileDialog(
            title = stringResource(R.string.pin_to_home_tab),
            currentPath = "",
            currentName = "",
            currentIcon = null,
            currentColor = null,
            takenPaths = prefs.pinnedFiles.toSet(),
            onDismiss = { adding = false },
            onSave = { path, name, iconKey, color ->
                val customName = name.trim().takeIf { it.isNotEmpty() && it != File(path).name }
                prefs.pinnedFiles = prefs.pinnedFiles + path
                val holder = LocalFileHolder(File(path))
                tab.pinnedFiles.add(holder)
                pinnedFiles.add(holder)
                if (customName != null) prefs.pinnedFileNames = prefs.pinnedFileNames + (path to customName)
                if (iconKey != null) prefs.pinnedFileIcons = prefs.pinnedFileIcons + (path to iconKey)
                if (color != null) prefs.pinnedFileColors = prefs.pinnedFileColors + (path to color.toString())
                adding = false
            }
        )
    }

    editTarget?.let { target ->
        val prefs = globalClass.preferencesManager
        val oldPath = target.uniquePath
        CustomizeTileDialog(
            title = stringResource(R.string.customize_pinned_item),
            currentPath = oldPath,
            currentName = prefs.pinnedFileNames[oldPath] ?: target.displayName,
            currentIcon = prefs.pinnedFileIcons[oldPath],
            currentColor = prefs.pinnedFileColors[oldPath]?.toIntOrNull(),
            takenPaths = prefs.pinnedFiles.toSet() - oldPath,
            onDismiss = { editTarget = null },
            onRemove = {
                pinnedFiles.remove(target)
                tab.removePinnedFile(target)
                editTarget = null
            },
            onSave = { path, name, iconKey, color ->
                val customName = name.trim().takeIf { it.isNotEmpty() && it != File(path).name }
                if (path != oldPath) {
                    // Keep the tile's place in the list; unpinFiles drops the old path's name, icon and color.
                    val order = prefs.pinnedFiles.map { if (it == oldPath) path else it }
                    prefs.unpinFiles(listOf(oldPath))
                    prefs.pinnedFiles = order
                    val moved = LocalFileHolder(File(path))
                    pinnedFiles.replaceAll { if (it.uniquePath == oldPath) moved else it }
                    tab.pinnedFiles.replaceAll { if (it.uniquePath == oldPath) moved else it }
                }
                prefs.pinnedFileNames = if (customName == null) prefs.pinnedFileNames - path else prefs.pinnedFileNames + (path to customName)
                prefs.pinnedFileIcons = if (iconKey == null) prefs.pinnedFileIcons - path else prefs.pinnedFileIcons + (path to iconKey)
                prefs.pinnedFileColors = if (color == null) prefs.pinnedFileColors - path else prefs.pinnedFileColors + (path to color.toString())
                if (path == oldPath) FilesTab.updateHomeScreenShortcutLabel(context, target, customName ?: target.displayName)
                editTarget = null
            }
        )
    }
}

@Composable
private fun RecentFilesSection(
    tab: HomeTab,
    mainActivityManager: MainActivityManager
) {
    if (globalClass.preferencesManager.recentFilesLimit == 0) return
    val context = LocalContext.current
    val isUpdatingInBackground = (tab.isLoadingRecentFiles || StorageProvider.isIndexingRecentFiles) && tab.recentFiles.isNotEmpty()
    val effectiveRecentProgress = when {
        StorageProvider.isIndexingRecentFiles && tab.isLoadingRecentFiles ->
            maxOf(tab.recentFilesLoadingProgress, StorageProvider.indexingProgress)
        StorageProvider.isIndexingRecentFiles -> StorageProvider.indexingProgress
        else -> tab.recentFilesLoadingProgress
    }.coerceIn(0.05f, 1f)

    // Recent files header + percentage-based fluid circular progress pill
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.recent_files),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            AnimatedVisibility(visible = isUpdatingInBackground) {
                com.techflyers.compose.file.explorer.common.ui.FluidPercentProgressPill(
                    progress = effectiveRecentProgress,
                    label = "Updating"
                )
            }
        }
    }

    if (tab.recentFiles.isEmpty() && tab.isLoadingRecentFiles) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            com.techflyers.compose.file.explorer.common.ui.FluidPercentProgressCircle(
                progress = effectiveRecentProgress,
                size = 56.dp,
                strokeWidth = 4.5.dp,
                label = "Loading recent files…"
            )
        }
    } else if (tab.recentFiles.isEmpty()) {
        Text(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .clickable {
                    mainActivityManager.replaceCurrentTabWith(
                        FilesTab(VirtualFileHolder(RECENT)),
                        keepCurrentTabAsParent = true
                    )
                },
            text = stringResource(R.string.no_recent_files),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
    } else {
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item { Space(6.dp) }

            items(tab.recentFiles, key = { it.path }) {
                Column(
                    modifier = Modifier
                        .size(110.dp, 140.dp)
                        .padding(horizontal = 6.dp)
                        .background(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                        .border(
                            width = 0.5.dp,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clip(RoundedCornerShape(8.dp))
                        .combinedClickable(
                            onClick = {
                                val prefsHome = globalClass.preferencesManager
                                val mqPair = if (prefsHome.useBuiltInViewer &&
                                    com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager.classifyKind(it.file.extension) != null
                                ) {
                                    com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager
                                        .buildSessionFromHolders(
                                            context = context,
                                            holders = tab.recentFiles.map { rf -> rf.file },
                                            clickedItem = it.file,
                                            originLabel = "Recent Files"
                                        )
                                } else null
                                if (mqPair != null) {
                                    com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager.openEntry(
                                        context = context,
                                        session = mqPair.first,
                                        rawIndex = mqPair.second,
                                        replaceCurrent = false
                                    )
                                } else {
                                    it.file.open(
                                        context = context,
                                        anonymous = false,
                                        skipSupportedExtensions = !prefsHome.useBuiltInViewer,
                                        customMimeType = null
                                    )
                                }
                            },
                            onLongClick = {
                                mainActivityManager.replaceCurrentTabWith(
                                    FilesTab(it.file),
                                    keepCurrentTabAsParent = true
                                )
                            }
                        )
                ) {
                    val thumbGate = thumbnailGateVersion()
                    var useCoil by remember(it.file.uniquePath, it.file.size, it.file.lastModified, thumbGate) {
                        mutableStateOf(canUseCoil(it.file))
                    }

                    Box(modifier = Modifier.weight(2f)) {
                        if (useCoil) {
                            AsyncImage(
                                modifier = Modifier.fillMaxSize(),
                                model = buildThumbnailImageRequest(globalClass, it.file, 320),
                                filterQuality = FilterQuality.Low,
                                contentScale = ContentScale.Crop,
                                contentDescription = null,
                                onError = { useCoil = false }
                            )
                        } else {
                            FileContentIcon(it.file)
                        }

                        if (globalClass.preferencesManager.showSourceBadges) {
                            val sourceInfo = remember(it.path) {
                                SourceFolderResolver.resolve(it.file)
                            }
                            if (sourceInfo != null) {
                                SourceFolderBadge(
                                    sourceInfo = sourceInfo,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp),
                                    badgeSize = 20.dp,
                                    iconSize = 14.dp
                                )
                            }
                        }
                    }
                    Box(modifier = Modifier
                        .weight(1.2f)
                        .padding(6.dp)
                    ) {
                        Text(
                            modifier = Modifier
                                .fillMaxSize(),
                            text = it.name,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = true
                        )
                    }
                }
            }
            item {
                TextButton(
                    onClick = {
                        mainActivityManager.replaceCurrentTabWith(
                            FilesTab(VirtualFileHolder(RECENT)),
                            keepCurrentTabAsParent = true
                        )
                    }
                ) {
                    Text(text = stringResource(R.string.more))
                }
            }

            item { Space(6.dp) }
        }
    }
}

@Composable
private fun CategoriesSection(
    tab: HomeTab
) {
    val prefs = globalClass.preferencesManager
    // Quick access tiles header with Customize Categories icon + optional indexing progress circle
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = stringResource(R.string.categories),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnimatedVisibility(visible = StorageProvider.isIndexingRecentFiles) {
                com.techflyers.compose.file.explorer.common.ui.FluidPercentProgressPill(
                    progress = StorageProvider.indexingProgress,
                    label = "Indexing"
                )
            }
            IconButton(
                onClick = { tab.showCustomizeCategoriesDialog = true },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Customize Categories",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }

    if (tab.showCustomizeCategoriesDialog) {
        CustomizeCategoriesDialog(
            tab = tab,
            onDismiss = { tab.showCustomizeCategoriesDialog = false }
        )
    }

    val categories = remember(
        prefs.showRecentInCategories,
        prefs.disabledHomeCategories,
        prefs.homeCategoriesOrder,
        tab.showCustomizeCategoriesDialog
    ) {
        tab.getMainCategories()
    }
    val adaptive = LocalAdaptiveLayout.current
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
    ) {
        val cols = if (adaptive.isLargeScreenLandscape) {
            (maxWidth.value / 115f).toInt().coerceIn(3, 5)
        } else {
            3
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            val remainder = categories.size % cols
            val mainChunk = if (remainder == 1) categories.dropLast(1) else categories
            mainChunk.chunked(cols).forEach { rowItems ->
                Row(Modifier.fillMaxWidth()) {
                    rowItems.forEach { category ->
                        HomeCategoryTile(category, Modifier.weight(1f))
                    }
                    if (rowItems.size < cols && (cols != 3 || remainder != 2)) {
                        repeat(cols - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            if (remainder == 1) {
                categories.lastOrNull()?.let { category ->
                    HomeCategoryTile(category, Modifier.fillMaxWidth(), fullWidth = true)
                }
            }
        }
    }
}

@Composable
private fun HomeCategoryTile(
    category: HomeCategory,
    modifier: Modifier,
    fullWidth: Boolean = false
) {
    val tileModifier = modifier
        .padding(4.dp)
        .background(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        )
        .border(
            width = 0.5.dp,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shape = RoundedCornerShape(8.dp)
        )
        .clickable { category.onClick() }
        .padding(8.dp)

    if (fullWidth) {
        Row(
            modifier = tileModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(imageVector = category.icon, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(text = category.name, maxLines = 1)
        }
    } else {
        HomeTile(name = category.name, modifier = modifier, onClick = category.onClick) {
            Icon(imageVector = category.icon, contentDescription = null)
        }
    }
}

/** Square tile used by Categories and Pinned Files: icon above a marquee name. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeTile(
    name: String,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    accent: Color? = null,
    icon: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .padding(4.dp)
            .background(
                shape = RoundedCornerShape(8.dp),
                color = accent?.copy(alpha = 0.15f) ?: MaterialTheme.colorScheme.surfaceContainerLow
            )
            .border(
                width = 0.5.dp,
                color = accent?.copy(alpha = 0.5f) ?: MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = RoundedCornerShape(8.dp)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = onLongClickLabel)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.padding(8.dp).size(24.dp), contentAlignment = Alignment.Center) { icon() }
        Text(
            modifier = Modifier.basicMarquee(velocity = 90.dp),
            text = name,
            maxLines = 1
        )
    }
}

@Composable
private fun StorageSection(
    mainActivityManager: MainActivityManager
) {
    val mainActivityState by mainActivityManager.state.collectAsState()
    val storageList = mainActivityState.storageDevices

    if (storageList.isNotEmpty()) {
        // Storage options
        Text(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(top = 12.dp),
            text = stringResource(R.string.storage),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .background(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                )
                .border(
                    width = 0.5.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(12.dp)
                )
                .clip(RoundedCornerShape(12.dp))
        ) {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            storageList.forEachIndexed { index, device ->
                StorageDeviceView(
                    storageDevice = device,
                    onEject = device.usbVolumeId?.let { volId ->
                        { mainActivityManager.ejectUsbStorageDevice(volId) }
                    },
                    onRemove = device.safRootId?.let { rootId ->
                        { mainActivityManager.removeCustomSafStorage(ctx, rootId) }
                    }
                ) {
                    mainActivityManager.openStorageDevice(ctx, device)
                }
                HorizontalDivider(thickness = 0.5.dp)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { mainActivityManager.addCustomSafStorage(ctx) }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Space(size = 16.dp)
                Column {
                    Text(
                        text = "Add storage (System Files)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "OTG drives, Termux home, or app folders",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
            }
        }
    }
}

@Composable
private fun BookmarksSection(
    mainActivityManager: MainActivityManager
) {
    if (globalClass.preferencesManager.bookmarks.isNotEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .background(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                )
                .border(
                    width = 0.5.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(12.dp)
                )
                .clip(RoundedCornerShape(12.dp))
        ) {
            SimpleNewTabViewItem(
                title = stringResource(R.string.bookmarks),
                imageVector = Icons.Rounded.Bookmark
            ) {
                mainActivityManager.replaceCurrentTabWith(
                    FilesTab(VirtualFileHolder(BOOKMARKS)),
                    keepCurrentTabAsParent = true
                )
            }
        }
    }
}

/** Icons offered for pinned home tiles: saved key, spoken label, icon. Keys are persisted, so never rename one. */
private val TileIcons: List<Triple<String, String, ImageVector>> = listOf(
    Triple("folder", "Folder", Icons.Rounded.Folder),
    Triple("star", "Star", Icons.Rounded.Star),
    Triple("favorite", "Heart", Icons.Rounded.Favorite),
    Triple("home", "Home", Icons.Rounded.Home),
    Triple("work", "Work", Icons.Rounded.Work),
    Triple("school", "School", Icons.Rounded.School),
    Triple("book", "Book", Icons.Rounded.Book),
    Triple("description", "Document", Icons.Rounded.Description),
    Triple("photo", "Photo", Icons.Rounded.Photo),
    Triple("movie", "Movie", Icons.Rounded.Movie),
    Triple("music", "Music", Icons.Rounded.MusicNote),
    Triple("download", "Download", Icons.Rounded.Download),
    Triple("code", "Code", Icons.Rounded.Code),
    Triple("cloud", "Cloud", Icons.Rounded.Cloud),
    Triple("games", "Games", Icons.Rounded.SportsEsports),
    Triple("lock", "Lock", Icons.Rounded.Lock)
)

private val TileColors: List<Pair<String, Color>> = listOf(
    "Red" to Color(0xFFE57373),
    "Orange" to Color(0xFFFFB74D),
    "Yellow" to Color(0xFFFFD54F),
    "Green" to Color(0xFF81C784),
    "Teal" to Color(0xFF4DB6AC),
    "Blue" to Color(0xFF64B5F6),
    "Purple" to Color(0xFF9575CD),
    "Pink" to Color(0xFFF06292)
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomizeTileDialog(
    title: String,
    currentPath: String,
    currentName: String,
    currentIcon: String?,
    currentColor: Int?,
    onDismiss: () -> Unit,
    takenPaths: Set<String>,
    onRemove: (() -> Unit)? = null,
    onSave: (path: String, name: String, iconKey: String?, color: Int?) -> Unit
) {
    var path by remember { mutableStateOf(currentPath) }
    var name by remember { mutableStateOf(currentName) }
    val cleanPath = path.trim().let { if (it.length > 1) it.trimEnd('/') else it }
    val pathError = when {
        cleanPath.isEmpty() -> null
        !cleanPath.startsWith("/") || !File(cleanPath).exists() -> R.string.invalid_path
        cleanPath in takenPaths -> R.string.folder_already_bookmarked
        else -> null
    }
    var iconKey by remember { mutableStateOf(currentIcon) }
    var color by remember { mutableStateOf(currentColor) }

    @Composable
    fun Swatch(selected: Boolean, label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
        Box(
            modifier = Modifier
                .padding(4.dp)
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(
                    width = if (selected) 2.dp else 0.5.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(12.dp)
                )
                .clickable(onClickLabel = label, onClick = onClick)
                .semantics { contentDescription = label; this.selected = selected },
            contentAlignment = Alignment.Center
        ) { content() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text(stringResource(R.string.path)) },
                    placeholder = { Text("/storage/emulated/0/...") },
                    isError = pathError != null,
                    supportingText = pathError?.let { { Text(stringResource(it)) } },
                    modifier = Modifier.fillMaxWidth()
                )
                Space(size = 8.dp)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Space(size = 16.dp)
                Text(stringResource(R.string.icon), style = MaterialTheme.typography.labelLarge)
                FlowRow {
                    Swatch(iconKey == null, stringResource(R.string.default_text), { iconKey = null }) {
                        Icon(Icons.Rounded.Block, contentDescription = null)
                    }
                    TileIcons.forEach { (key, label, vector) ->
                        Swatch(iconKey == key, label, { iconKey = key }) {
                            Icon(vector, contentDescription = null, tint = color?.let { Color(it) } ?: LocalContentColor.current)
                        }
                    }
                }
                Space(size = 16.dp)
                Text(stringResource(R.string.color), style = MaterialTheme.typography.labelLarge)
                FlowRow {
                    Swatch(color == null, stringResource(R.string.default_text), { color = null }) {
                        Icon(Icons.Rounded.Block, contentDescription = null)
                    }
                    TileColors.forEach { (label, swatch) ->
                        val argb = swatch.toArgb()
                        Swatch(color == argb, label, { color = argb }) {
                            Box(Modifier.size(28.dp).background(swatch, CircleShape)) {
                                if (color == argb) Icon(Icons.Rounded.Check, null, tint = Color.Black, modifier = Modifier.align(Alignment.Center))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(cleanPath, name, iconKey, color) },
                enabled = cleanPath.isNotEmpty() && pathError == null
            ) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = {
            Row {
                if (onRemove != null) {
                    TextButton(onClick = onRemove) {
                        Text(stringResource(R.string.unpin_from_home_tab), color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        }
    )
}

@Composable
private fun RecycleBinSection(
    mainActivityManager: MainActivityManager
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .background(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            )
            .border(
                width = 0.5.dp,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = RoundedCornerShape(12.dp)
            )
            .clip(RoundedCornerShape(12.dp))
    ) {
        SimpleNewTabViewItem(
            title = stringResource(R.string.recycle_bin),
            imageVector = Icons.Rounded.DeleteSweep
        ) {
            mainActivityManager.replaceCurrentTabWith(FilesTab(globalClass.recycleBinDir), keepCurrentTabAsParent = true)
        }
    }
}

@Composable
private fun JumpToPathSection(
    mainActivityManager: MainActivityManager
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .background(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            )
            .border(
                width = 0.5.dp,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = RoundedCornerShape(12.dp)
            )
            .clip(RoundedCornerShape(12.dp))
    ) {
        SimpleNewTabViewItem(
            title = stringResource(R.string.jump_to_path),
            imageVector = Icons.Rounded.ArrowOutward
        ) {
            mainActivityManager.toggleJumpToPathDialog(true)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReorderPinnedFilesDialog(
    pinnedFilesList: List<LocalFileHolder>,
    onDismiss: () -> Unit,
    onSave: (List<LocalFileHolder>) -> Unit
) {
    val items = remember { mutableStateListOf<LocalFileHolder>().apply { addAll(pinnedFilesList) } }
    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(
        lazyListState = lazyListState,
        onMove = { from, to ->
            items.add(to.index, items.removeAt(from.index))
        }
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
            usePlatformDefaultWidth = false
        )
    ) {
        val color = MaterialTheme.colorScheme.surfaceContainerHigh
        val useDarkIcons = !isSystemInDarkTheme()
        DialogStatusBar(color = color, darkIcons = useDarkIcons)

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.reorder_pinned_files),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = null
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { onSave(items) }) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Save"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(vertical = 16.dp)
            ) {
                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items, key = { it.uniquePath }) { item ->
                        ReorderableItem(
                            state = reorderableState,
                            key = item.uniquePath
                        ) { isDragging ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isDragging)
                                        MaterialTheme.colorScheme.surfaceVariant
                                    else
                                        MaterialTheme.colorScheme.surface
                                ),
                                elevation = CardDefaults.cardElevation(
                                    defaultElevation = if (isDragging) 8.dp else 2.dp
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier.size(36.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        FileContentIcon(item)
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = item.displayName,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .padding(end = 8.dp)
                                            .draggableHandle()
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomizeCategoriesDialog(
    tab: HomeTab,
    onDismiss: () -> Unit
) {
    val prefs = globalClass.preferencesManager
    val allAvailable = remember { tab.getAllAvailableCategories().toMap() }
    val orderedIds = remember {
        mutableStateListOf<String>().apply {
            addAll(prefs.homeCategoriesOrder)
        }
    }
    var disabledSet by remember {
        mutableStateOf(prefs.disabledHomeCategories)
    }
    var showRecentInCategories by remember {
        mutableStateOf(prefs.showRecentInCategories)
    }

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(
        lazyListState = lazyListState,
        onMove = { from, to ->
            orderedIds.add(to.index, orderedIds.removeAt(from.index))
        }
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
            usePlatformDefaultWidth = false
        )
    ) {
        val color = MaterialTheme.colorScheme.surfaceContainerHigh
        val useDarkIcons = !isSystemInDarkTheme()
        DialogStatusBar(color = color, darkIcons = useDarkIcons)

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "Customize Categories",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = null
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                prefs.homeCategoriesOrder = orderedIds.toList()
                                prefs.disabledHomeCategories = disabledSet
                                prefs.showRecentInCategories = showRecentInCategories
                                if (!showRecentInCategories && !prefs.showRecentInSidebar) {
                                    prefs.disableRecentOnHomeTab = false
                                }
                                onDismiss()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Save"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(vertical = 16.dp)
            ) {
                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(orderedIds, key = { it }) { id ->
                        val category = allAvailable[id] ?: return@items
                        val isEnabled = if (id == "recent") {
                            showRecentInCategories && id !in disabledSet
                        } else {
                            id !in disabledSet
                        }
                        ReorderableItem(
                            state = reorderableState,
                            key = id
                        ) { isDragging ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isDragging)
                                        MaterialTheme.colorScheme.surfaceVariant
                                    else
                                        MaterialTheme.colorScheme.surface
                                ),
                                elevation = CardDefaults.cardElevation(
                                    defaultElevation = if (isDragging) 8.dp else 2.dp
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .background(
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                shape = RoundedCornerShape(10.dp)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = category.icon,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = category.name,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .padding(end = 8.dp)
                                            .draggableHandle()
                                    )
                                    Checkbox(
                                        checked = isEnabled,
                                        onCheckedChange = { checked ->
                                            if (id == "recent") {
                                                showRecentInCategories = checked
                                            }
                                            disabledSet = if (checked) {
                                                disabledSet - id
                                            } else {
                                                disabledSet + id
                                            }
                                        }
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

