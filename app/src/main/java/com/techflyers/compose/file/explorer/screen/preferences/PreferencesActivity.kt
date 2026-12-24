package com.techflyers.compose.file.explorer.screen.preferences

import android.annotation.SuppressLint
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.screen.preferences.ui.AboutContainer
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.base.BaseActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import com.techflyers.compose.file.explorer.common.ui.LocalAdaptiveLayout
import com.techflyers.compose.file.explorer.common.ui.ProvideAdaptiveLayout
import com.techflyers.compose.file.explorer.common.ui.SafeSurface
import com.techflyers.compose.file.explorer.common.ui.fastScrollbar
import com.techflyers.compose.file.explorer.screen.preferences.ui.AppInfoContainer
import com.techflyers.compose.file.explorer.screen.preferences.ui.AppearanceContainer
import com.techflyers.compose.file.explorer.screen.preferences.ui.BehaviorContainer
import com.techflyers.compose.file.explorer.screen.preferences.ui.FileListContainer
import com.techflyers.compose.file.explorer.screen.preferences.ui.FileOperationContainer
import com.techflyers.compose.file.explorer.screen.preferences.ui.LocalPreferenceSearchQuery
import com.techflyers.compose.file.explorer.screen.preferences.ui.RecentFilesContainer
import com.techflyers.compose.file.explorer.screen.preferences.ui.ShizukuContainer
import com.techflyers.compose.file.explorer.screen.preferences.ui.SingleChoiceDialog
import com.techflyers.compose.file.explorer.screen.preferences.ui.TerminalContainer
import com.techflyers.compose.file.explorer.screen.preferences.ui.TextEditorContainer
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme

private data class PreferenceCategoryItem(
    val id: String,
    val title: String,
    val icon: ImageVector
)

class PreferencesActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        checkPermissions()
    }

    @SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
    override fun onPermissionGranted() {
        setContent {
            FileExplorerTheme {
                SafeSurface {
                    ProvideAdaptiveLayout {
                        val adaptive = LocalAdaptiveLayout.current
                        val prefs = globalClass.preferencesManager
                        val allSectionIds = remember {
                            setOf(
                                "appearance",
                                "file_list",
                                "file_operation",
                                "file_security",
                                "behavior",
                                "shizuku",
                                "recent_files",
                                "text_editor",
                                "terminal",
                                "app_info",
                                "about"
                            )
                        }
                        val prefsListState = androidx.compose.foundation.lazy.rememberLazyListState(
                            initialFirstVisibleItemIndex = prefs.prefsLastScrollIndex.coerceAtLeast(0),
                            initialFirstVisibleItemScrollOffset = prefs.prefsLastScrollOffset.coerceAtLeast(0)
                        )
                        LaunchedEffect(prefsListState) {
                            snapshotFlow {
                                prefsListState.firstVisibleItemIndex to prefsListState.firstVisibleItemScrollOffset
                            }.distinctUntilChanged().collectLatest { (idx, offset) ->
                                prefs.prefsLastScrollIndex = idx
                                prefs.prefsLastScrollOffset = offset
                            }
                        }
                        DisposableEffect(prefsListState) {
                            onDispose {
                                prefs.prefsLastScrollIndex = prefsListState.firstVisibleItemIndex
                                prefs.prefsLastScrollOffset = prefsListState.firstVisibleItemScrollOffset
                            }
                        }
                        var isSearchOpen by rememberSaveable { mutableStateOf(false) }
                        var searchQuery by rememberSaveable { mutableStateOf("") }
                        var selectedCategoryId by rememberSaveable {
                            mutableStateOf(prefs.prefsLastSelectedCategory.ifBlank { "appearance" })
                        }
                        LaunchedEffect(selectedCategoryId) {
                            prefs.prefsLastSelectedCategory = selectedCategoryId
                        }
                        val anyExpanded = prefs.prefsExpandedSections.isNotEmpty()

                        BackHandler(enabled = isSearchOpen) {
                            isSearchOpen = false
                            searchQuery = ""
                        }

                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(60.dp)
                                    .background(color = colorScheme.surfaceContainer)
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isSearchOpen) {
                                    val focusRequester = remember { FocusRequester() }
                                    LaunchedEffect(Unit) {
                                        focusRequester.requestFocus()
                                    }
                                    IconButton(onClick = {
                                        isSearchOpen = false
                                        searchQuery = ""
                                    }) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                            contentDescription = stringResource(id = R.string.back)
                                        )
                                    }
                                    TextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusRequester(focusRequester),
                                        placeholder = {
                                            Text(
                                                text = "Search settings…",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = colorScheme.onSurfaceVariant
                                            )
                                        },
                                        singleLine = true,
                                        colors = TextFieldDefaults.colors(
                                            focusedContainerColor = Color.Transparent,
                                            unfocusedContainerColor = Color.Transparent,
                                            disabledContainerColor = Color.Transparent,
                                            focusedIndicatorColor = Color.Transparent,
                                            unfocusedIndicatorColor = Color.Transparent,
                                            disabledIndicatorColor = Color.Transparent
                                        ),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(onSearch = { })
                                    )
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Clear search"
                                            )
                                        }
                                    }
                                } else {
                                    IconButton(onClick = { onBackPressedDispatcher.onBackPressed() }) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                            contentDescription = stringResource(id = R.string.back)
                                        )
                                    }
                                    Text(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(start = 8.dp),
                                        text = stringResource(id = R.string.preferences),
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    IconButton(
                                        onClick = {
                                            prefs.prefsExpandedSections = if (anyExpanded) emptySet() else allSectionIds
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (anyExpanded) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
                                            contentDescription = if (anyExpanded) "Collapse all sections" else "Expand all sections"
                                        )
                                    }
                                    IconButton(onClick = { isSearchOpen = true }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = stringResource(id = R.string.search)
                                        )
                                    }
                                }
                            }

                            SingleChoiceDialog()

                            CompositionLocalProvider(LocalPreferenceSearchQuery provides searchQuery) {
                                if (adaptive.isLargeScreenLandscape) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )
                                    LargeScreenPreferencesContent(
                                        sidebarWidth = adaptive.sidebarWidth,
                                        selectedCategoryId = selectedCategoryId,
                                        onSelectCategory = { selectedCategoryId = it },
                                        isSearching = searchQuery.isNotBlank()
                                    )
                                } else {
                                    androidx.compose.foundation.lazy.LazyColumn(
                                        state = prefsListState,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .fastScrollbar(prefsListState),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        item(key = "appearance") { AppearanceContainer() }
                                        item(key = "file_list") { FileListContainer() }
                                        item(key = "file_operation") { FileOperationContainer() }
                                        item(key = "behavior") { BehaviorContainer() }
                                        item(key = "shizuku") { ShizukuContainer() }
                                        item(key = "recent_files") { RecentFilesContainer() }
                                        item(key = "text_editor") { TextEditorContainer() }
                                        item(key = "terminal") { TerminalContainer() }
                                        item(key = "app_info") { AppInfoContainer() }
                                        item(key = "about") { AboutContainer() }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LargeScreenPreferencesContent(
    sidebarWidth: androidx.compose.ui.unit.Dp,
    selectedCategoryId: String,
    onSelectCategory: (String) -> Unit,
    isSearching: Boolean
) {
    val categories = remember {
        listOf(
            PreferenceCategoryItem("appearance", "Appearance", Icons.Rounded.Palette),
            PreferenceCategoryItem("file_list", "File List", Icons.Rounded.FolderCopy),
            PreferenceCategoryItem("file_operation", "File Operations", Icons.Rounded.DriveFileMove),
            PreferenceCategoryItem("behavior", "Behavior", Icons.Rounded.Tune),
            PreferenceCategoryItem("shizuku", "Shizuku & Root", Icons.Rounded.Security),
            PreferenceCategoryItem("recent_files", "Recent Files", Icons.Rounded.History),
            PreferenceCategoryItem("text_editor", "Text Editor", Icons.Rounded.Code),
            PreferenceCategoryItem("terminal", "Terminal", Icons.Rounded.Terminal),
            PreferenceCategoryItem("app_info", "Backup & Restore", Icons.Rounded.Tune),
            PreferenceCategoryItem("about", "About", Icons.Rounded.Info)
        )
    }
    val prefs = globalClass.preferencesManager
    val detailListState = androidx.compose.foundation.lazy.rememberLazyListState(
        initialFirstVisibleItemIndex = prefs.prefsLastScrollIndex.coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = prefs.prefsLastScrollOffset.coerceAtLeast(0)
    )
    var lastCategory by rememberSaveable { mutableStateOf(selectedCategoryId) }

    LaunchedEffect(selectedCategoryId) {
        if (selectedCategoryId != lastCategory) {
            lastCategory = selectedCategoryId
            detailListState.scrollToItem(0)
        }
    }
    LaunchedEffect(detailListState) {
        snapshotFlow {
            detailListState.firstVisibleItemIndex to detailListState.firstVisibleItemScrollOffset
        }.distinctUntilChanged().collectLatest { (idx, offset) ->
            prefs.prefsLastScrollIndex = idx
            prefs.prefsLastScrollOffset = offset
        }
    }
    DisposableEffect(detailListState) {
        onDispose {
            prefs.prefsLastScrollIndex = detailListState.firstVisibleItemIndex
            prefs.prefsLastScrollOffset = detailListState.firstVisibleItemScrollOffset
        }
    }

    Row(modifier = Modifier.fillMaxSize()) {
        // Master category list
        Surface(
            modifier = Modifier
                .width(sidebarWidth)
                .fillMaxHeight(),
            color = colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                categories.forEach { category ->
                    val isSelected = !isSearching && category.id == selectedCategoryId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isSelected) colorScheme.secondaryContainer
                                else Color.Transparent
                            )
                            .clickable { onSelectCategory(category.id) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = category.icon,
                            contentDescription = null,
                            tint = if (isSelected) colorScheme.onSecondaryContainer
                            else colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = category.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) colorScheme.onSecondaryContainer
                            else colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        VerticalDivider(
            thickness = 1.dp,
            color = colorScheme.outlineVariant.copy(alpha = 0.5f)
        )

        // Detail pane (shows selected category, or all matching categories while searching)
        androidx.compose.foundation.lazy.LazyColumn(
            state = detailListState,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .fastScrollbar(detailListState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isSearching) {
                item(key = "appearance") { AppearanceContainer() }
                item(key = "file_list") { FileListContainer() }
                item(key = "file_operation") { FileOperationContainer() }
                item(key = "behavior") { BehaviorContainer() }
                item(key = "shizuku") { ShizukuContainer() }
                item(key = "recent_files") { RecentFilesContainer() }
                item(key = "text_editor") { TextEditorContainer() }
                item(key = "terminal") { TerminalContainer() }
                item(key = "app_info") { AppInfoContainer() }
                item(key = "about") { AboutContainer() }
            } else {
                item(key = selectedCategoryId) {
                    when (selectedCategoryId) {
                        "appearance" -> AppearanceContainer()
                        "file_list" -> FileListContainer()
                        "file_operation" -> FileOperationContainer()
                        "behavior" -> BehaviorContainer()
                        "shizuku" -> ShizukuContainer()
                        "recent_files" -> RecentFilesContainer()
                        "text_editor" -> TextEditorContainer()
                        "terminal" -> TerminalContainer()
                        "app_info" -> AppInfoContainer()
                        "about" -> AboutContainer()
                        else -> AppearanceContainer()
                    }
                }
            }
        }
    }
}
