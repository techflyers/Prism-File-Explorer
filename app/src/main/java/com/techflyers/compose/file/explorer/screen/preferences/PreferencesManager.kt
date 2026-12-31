package com.techflyers.compose.file.explorer.screen.preferences

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.fromJson
import com.techflyers.compose.file.explorer.common.toJson
import com.techflyers.compose.file.explorer.screen.main.startup.StartupTabs
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.DefaultOpeningMethods
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.OpeningMethod
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.RecentOpenWithApps
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.RecentOpenWithEntry
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileSortingPrefs
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.SortingMethod.SORT_BY_DATE
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.SortingMethod.SORT_BY_NAME
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ViewConfigs
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ViewType
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.home.data.getDefaultHomeLayout
import com.techflyers.compose.file.explorer.screen.preferences.constant.DragDropAction
import com.techflyers.compose.file.explorer.screen.preferences.constant.FileItemSize
import com.techflyers.compose.file.explorer.screen.preferences.constant.TerminalAppPreference
import com.techflyers.compose.file.explorer.screen.preferences.constant.ThemePreference
import com.techflyers.compose.file.explorer.screen.preferences.constant.ImageDecoderMode
import com.techflyers.compose.file.explorer.screen.preferences.constant.VideoDecoderMode
import com.techflyers.compose.file.explorer.screen.preferences.misc.prefDataStore
import com.techflyers.compose.file.explorer.screen.preferences.misc.prefMutableState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class PreferencesManager {
    val singleChoiceDialog = SingleChoiceDialog()

    //---------- Onboarding -------------//
    var hasShownOnboarding by prefMutableState(
        keyName = "hasShownOnboarding",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    // Only an explicit "Don't remind again". New key on purpose: the old one was also set when the app
    // was merely exempt at the time, which hid the reminder after an update reset the exemption (#130).
    var batteryOptimizationReminderDeclined by prefMutableState(
        keyName = "batteryOptimizationReminderDeclined",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    //---------- Appearance -------------//
    var theme by prefMutableState(
        keyName = "theme",
        defaultValue = ThemePreference.DARK.ordinal,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    /** Wallpaper colors on Android 12+; off uses the Prism palette. */
    var dynamicColor by prefMutableState(
        keyName = "dynamicColor",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var useCustomLauncherName by prefMutableState(
        keyName = "useCustomLauncherName",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var customLauncherAliasId by prefMutableState(
        keyName = "customLauncherAliasId",
        defaultValue = "files",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var showBottomBarLabels by prefMutableState(
        keyName = "showBottomBarLabels",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var enableBottomToolbar by prefMutableState(
        keyName = "enableBottomToolbar",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var selectionRibbonTwoRows by prefMutableState(
        keyName = "selectionRibbonTwoRows",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var selectionRibbonActions by prefMutableState(
        keyName = "selectionRibbonActions",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var topToolbarButtonsConfig by prefMutableState(
        keyName = "topToolbarButtonsConfig",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var topToolbarOverflowConfig by prefMutableState(
        keyName = "topToolbarOverflowConfig",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var emptyAreaMenuOrder by prefMutableState(
        keyName = "emptyAreaMenuOrder",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var emptyAreaMenuHidden by prefMutableState(
        keyName = "emptyAreaMenuHidden",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var pinnedFilesInTabs by prefMutableState(
        keyName = "pinnedFilesInTabs",
        defaultValue = emptySet<String>(),
        getPreferencesKey = { stringSetPreferencesKey(it) }
    )

    var showToolbarSubtitle by prefMutableState(
        keyName = "showToolbarSubtitle",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var homeTabLayout by prefMutableState(
        keyName = "homeTabLayout",
        defaultValue = getDefaultHomeLayout().toJson(),
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var dateTimeFormat by prefMutableState(
        keyName = "dateTimeFormat",
        defaultValue = "dd/MM/yy • HH:mm",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var showPathBar by prefMutableState(
        keyName = "showPathBar",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var pathBarMultilineWrap by prefMutableState(
        keyName = "pathBarMultilineWrap",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var hideHomeSearchBar by prefMutableState(
        keyName = "hideHomeSearchBar",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var searchExternalStorageFromHome by prefMutableState(
        keyName = "searchExternalStorageFromHome",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var searchAtBottom by prefMutableState(
        keyName = "searchAtBottom",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var searchScope by prefMutableState(
        keyName = "searchScope",
        defaultValue = "CURRENT_AND_SUBDIRS",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var ocrInContentSearch by prefMutableState(
        keyName = "ocrInContentSearch",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var disableTabBar by prefMutableState(
        keyName = "disableTabBar",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var tabBarPlusButtonOnLeft by prefMutableState(
        keyName = "tabBarPlusButtonOnLeft",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var hideToolbar by prefMutableState(
        keyName = "hideToolbar",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var autoHideToolbars by prefMutableState(
        keyName = "autoHideToolbars",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var autoHideToolbarsLandscape by prefMutableState(
        keyName = "autoHideToolbarsLandscape",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var moveToolbarToBottom by prefMutableState(
        keyName = "moveToolbarToBottom",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var moveTabsToBottom by prefMutableState(
        keyName = "moveTabsToBottom",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var use12HourFormat by prefMutableState(
        keyName = "use12HourFormat",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var showTabsInDrawer by prefMutableState(
        keyName = "showTabsInDrawer",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var showBookmarksInDrawer by prefMutableState(
        keyName = "showBookmarksInDrawer",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    //---------- Large-Screen Landscape Layout -------------//
    var largeScreenSidebarExpanded by prefMutableState(
        keyName = "largeScreenSidebarExpanded",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var largeScreenDualPaneEnabled by prefMutableState(
        keyName = "largeScreenDualPaneEnabled",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var largeScreenInspectorEnabled by prefMutableState(
        keyName = "largeScreenInspectorEnabled",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )



    //---------- File List -------------//
    var itemSize by prefMutableState(
        keyName = "fileListSize",
        defaultValue = FileItemSize.MEDIUM.ordinal,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var showFolderContentCount by prefMutableState(
        keyName = "showFolderContentCount",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var showDirectoryTypeFilterRibbon by prefMutableState(
        keyName = "showDirectoryTypeFilterRibbon",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var deepEmptyFolderCheck by prefMutableState(
        keyName = "deepEmptyFolderCheck",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var showHiddenFiles by prefMutableState(
        keyName = "showHiddenFiles",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var hideFileExtensions by prefMutableState(
        keyName = "hideFileExtensions",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var useDecimalFileSizes by prefMutableState(
        keyName = "useDecimalFileSizes",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var filenameEndCharsCount by prefMutableState(
        keyName = "filenameEndCharsCount",
        defaultValue = 0,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    // -1 means "same as portrait" (inherits filenameEndCharsCount)
    var filenameEndCharsCountLandscape by prefMutableState(
        keyName = "filenameEndCharsCountLandscape",
        defaultValue = -1,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var filenameMaxLines by prefMutableState(
        keyName = "filenameMaxLines",
        defaultValue = 1,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var showFileListDivider by prefMutableState(
        keyName = "showFileListDivider",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var showParentDirectoryEntry by prefMutableState(
        keyName = "showParentDirectoryEntry",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var showSourceBadges by prefMutableState(
        keyName = "showSourceBadges",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var folderScanForTint by prefMutableState(
        keyName = "folderScanForTint",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var deepScanCategories by prefMutableState(
        keyName = "deepScanCategories",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var sizeTintEnabled by prefMutableState(
        keyName = "sizeTintEnabled",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    //---------- Behavior -------------//
    var showFileOptionMenuOnLongClick by prefMutableState(
        keyName = "showFileOptionMenuOnLongClick",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var disableEnterFocusExtension by prefMutableState(
        keyName = "disableEnterFocusExtension",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var dragDropAction by prefMutableState(
        keyName = "dragDropAction",
        defaultValue = DragDropAction.ASK.ordinal,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var showVideoDuration by prefMutableState(
        keyName = "showVideoDuration",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var disablePullDownToRefresh by prefMutableState(
        keyName = "disablePullDownToRefresh",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var disableNavigationGestures by prefMutableState(
        keyName = "disableNavigationGestures",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var gestureSensitivityPercent by prefMutableState(
        keyName = "gestureSensitivityPercent",
        defaultValue = 100,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var useSystemBrightness by prefMutableState(
        keyName = "useSystemBrightness",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var disableSpringEffect by prefMutableState(
        keyName = "disableSpringEffect",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var skipHomeWhenTabClosed by prefMutableState(
        keyName = "skipHomeWhenTabClosed",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    /** 0 = Left-adjacent tab, 1 = Most recently used tab, 2 = Return to Home tab (#131). */
    var tabCloseTarget by prefMutableState(
        keyName = "tabCloseTarget",
        defaultValue = 0,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var alwaysShowDrawerTabDragHandles by prefMutableState(
        keyName = "alwaysShowDrawerTabDragHandles",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var showFolderSizeInList by prefMutableState(
        keyName = "showFolderSizeInList",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var autoOpenSystemFilesForRestrictedFolders by prefMutableState(
        keyName = "autoOpenSystemFilesForRestrictedFolders",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var closeTabOnBackPress by prefMutableState(
        keyName = "closeTabOnBackPress",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var confirmBeforeAppClose by prefMutableState(
        keyName = "confirmBeforeAppClose",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var rememberLastSession by prefMutableState(
        keyName = "rememberLastSession",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var lastSessionTabs by prefMutableState(
        keyName = "lastSessionTabs",
        defaultValue = StartupTabs.default().toJson(),
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var useBuiltInViewer by prefMutableState(
        keyName = "useBuiltInViewer",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var autoHideVideoControls by prefMutableState(
        keyName = "autoHideVideoControls",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var mediaQueueAutoplay by prefMutableState(
        keyName = "mediaQueueAutoplay",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var resumeVideoPlayback by prefMutableState(
        keyName = "resumeVideoPlayback",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var shizukuAccessMode by prefMutableState(
        keyName = "shizukuAccessMode",
        defaultValue = "NONE",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var videoDecoderMode by prefMutableState(
        keyName = "videoDecoderMode",
        defaultValue = VideoDecoderMode.AUTO.ordinal,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    // 0 = Ask on HW error, 1 = Auto-use LibVLC when installed, 2 = Manual only
    var libVlcFallbackPolicy by prefMutableState(
        keyName = "libVlcFallbackPolicy",
        defaultValue = 0,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var imageDecoderMode by prefMutableState(
        keyName = "imageDecoderMode",
        defaultValue = ImageDecoderMode.AUTO.ordinal,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    // 0 = Ask on built-in image decode/save error, 1 = Auto-use ImageMagick when installed, 2 = Manual only
    var magickFallbackPolicy by prefMutableState(
        keyName = "magickFallbackPolicy",
        defaultValue = 0,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var magickThumbnailPreviews by prefMutableState(
        keyName = "magickThumbnailPreviews",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var startupTabs by prefMutableState(
        keyName = "startupTabs",
        defaultValue = StartupTabs.default().toJson(),
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    private var legacyBookmarks by prefMutableState(
        keyName = "bookmarks",
        defaultValue = emptySet(),
        getPreferencesKey = { stringSetPreferencesKey(it) }
    )

    private var bookmarksOrderJson by prefMutableState(
        keyName = "bookmarksOrderJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var bookmarks: List<String>
        get() = fromJson<List<String>>(bookmarksOrderJson) ?: legacyBookmarks.toList()
        set(value) {
            val deduped = value.distinct()
            bookmarksOrderJson = deduped.toJson()
            legacyBookmarks = deduped.toSet()
        }

    fun moveBookmark(fromIndex: Int, toIndex: Int) {
        val list = bookmarks.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        bookmarks = list
    }

    fun replaceBookmarkPath(oldPath: String, newPath: String) {
        val list = bookmarks.toMutableList()
        val idx = list.indexOf(oldPath)
        if (idx >= 0) {
            list[idx] = newPath
            bookmarks = list
        } else {
            bookmarks = list + newPath
        }
        val existingTitle = getBookmarkTitle(oldPath)
        if (oldPath in bookmarkTitles) {
            val titles = bookmarkTitles.toMutableMap()
            titles.remove(oldPath)
            if (existingTitle != null) {
                titles[newPath] = existingTitle
            }
            bookmarkTitles = titles
        }
    }

    private var bookmarkTitlesJson by prefMutableState(
        keyName = "bookmarkTitlesJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var bookmarkTitles: Map<String, String>
        get() = fromJson<Map<String, String>>(bookmarkTitlesJson) ?: emptyMap()
        set(value) {
            bookmarkTitlesJson = value.toJson()
        }

    fun getBookmarkTitle(path: String): String? = bookmarkTitles[path]?.takeIf { it.isNotBlank() }

    fun setBookmarkTitle(path: String, title: String) {
        val trimmed = title.trim()
        val current = bookmarkTitles.toMutableMap()
        if (trimmed.isEmpty()) {
            current.remove(path)
        } else {
            current[path] = trimmed
        }
        bookmarkTitles = current
    }

    fun removeBookmark(path: String) {
        bookmarks = bookmarks.filter { it != path }
        if (path in bookmarkTitles) {
            val current = bookmarkTitles.toMutableMap()
            current.remove(path)
            bookmarkTitles = current
        }
    }

    // Stores the IDs of sidebar drawer sections that have been collapsed by the user.
    var drawerCollapsedSections by prefMutableState(
        keyName = "drawerCollapsedSections",
        defaultValue = emptySet<String>(),
        getPreferencesKey = { stringSetPreferencesKey(it) }
    )

    private var drawerSectionsOrderJson by prefMutableState(
        keyName = "drawerSectionsOrderJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var drawerSectionsOrder: List<String>
        get() {
            val defaultOrder = listOf("tabs", "bookmarks", "navigation", "storage", "tools", "remote")
            if (drawerSectionsOrderJson.isEmpty()) return defaultOrder
            val parsed = fromJson<List<String>>(drawerSectionsOrderJson) ?: return defaultOrder
            return (parsed.filter { it in defaultOrder } + defaultOrder.filter { it !in parsed })
        }
        set(value) {
            drawerSectionsOrderJson = value.toJson()
        }

    var drawerHiddenItems by prefMutableState(
        keyName = "drawerHiddenItems",
        defaultValue = emptySet<String>(),
        getPreferencesKey = { stringSetPreferencesKey(it) }
    )

    var drawerAlwaysScrollToTop by prefMutableState(
        keyName = "drawerAlwaysScrollToTop",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var drawerPinnedSections by prefMutableState(
        keyName = "drawerPinnedSections",
        defaultValue = emptySet<String>(),
        getPreferencesKey = { stringSetPreferencesKey(it) }
    )

    var showSettingsInDrawer by prefMutableState(
        keyName = "showSettingsInDrawer",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var showAboutInDrawer by prefMutableState(
        keyName = "showAboutInDrawer",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var migratedDrawerVisibilityFlags by prefMutableState(
        keyName = "migratedDrawerVisibilityFlags",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    fun migrateDrawerVisibilityIfNeeded() {
        if (migratedDrawerVisibilityFlags) return
        val updated = drawerHiddenItems.toMutableSet()
        if (!showSettingsInDrawer) updated.add("drawer_settings")
        if (!showAboutInDrawer) updated.add("drawer_about")
        drawerHiddenItems = updated
        showSettingsInDrawer = true
        showAboutInDrawer = true
        migratedDrawerVisibilityFlags = true
    }

    fun setDrawerItemHidden(id: String, hidden: Boolean) {
        migrateDrawerVisibilityIfNeeded()
        val updated = drawerHiddenItems.toMutableSet()
        if (hidden) updated.add(id) else updated.remove(id)
        drawerHiddenItems = updated
    }

    //---------- Home Pinned View & Preferences State -------------//
    var pinnedFilesAsRows by prefMutableState(
        keyName = "pinnedFilesAsRows",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var prefsExpandedSections by prefMutableState(
        keyName = "prefsExpandedSections",
        defaultValue = emptySet<String>(),
        getPreferencesKey = { stringSetPreferencesKey(it) }
    )

    var prefsLastScrollIndex by prefMutableState(
        keyName = "prefsLastScrollIndex",
        defaultValue = 0,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var prefsLastScrollOffset by prefMutableState(
        keyName = "prefsLastScrollOffset",
        defaultValue = 0,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var prefsLastSelectedCategory by prefMutableState(
        keyName = "prefsLastSelectedCategory",
        defaultValue = "appearance",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    //---------- Manual Hide & Viewer Settings -------------//
    var manuallyHiddenPaths by prefMutableState(
        keyName = "manuallyHiddenPaths",
        defaultValue = emptySet<String>(),
        getPreferencesKey = { stringSetPreferencesKey(it) }
    )

    var imageViewerEdgeTapNavigation by prefMutableState(
        keyName = "imageViewerEdgeTapNavigation",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var imageViewerOrientationMode by prefMutableState(
        keyName = "imageViewerOrientationMode",
        defaultValue = "auto_sensor",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var videoPlayerOrientationMode by prefMutableState(
        keyName = "videoPlayerOrientationMode",
        defaultValue = "auto_sensor",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    //---------- Dynamic Performance Tuner -------------//
    var dynamicPerformanceTier by prefMutableState(
        keyName = "dynamicPerformanceTier",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var viewerOffscreenPages by prefMutableState(
        keyName = "viewerOffscreenPages",
        defaultValue = 1,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var thumbnailDecodePxCap by prefMutableState(
        keyName = "thumbnailDecodePxCap",
        defaultValue = 512,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var drawerCompactStorageView by prefMutableState(
        keyName = "drawerCompactStorageView",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var middleSwipeZoneWidthPercent by prefMutableState(
        keyName = "middleSwipeZoneWidthPercent",
        defaultValue = 33,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    private var pinnedFilesJson by prefMutableState(
        keyName = "pinnedFilesJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var pinnedFiles: List<String>
        get() {
            if (pinnedFilesJson.isEmpty()) {
                val oldSetKey = stringSetPreferencesKey("pinnedFiles")
                val oldSet = com.techflyers.compose.file.explorer.screen.preferences.misc.getInitialPreferencesSnapshot()[oldSetKey]
                if (oldSet != null) {
                    val list = oldSet.toList()
                    pinnedFilesJson = list.toJson()
                    com.techflyers.compose.file.explorer.screen.preferences.misc.prefWriteScope.launch {
                        try {
                            globalClass.prefDataStore.edit {
                                it.remove(oldSetKey)
                            }
                        } catch (_: Exception) {}
                    }
                    return list
                }
                return emptyList()
            }
            return fromJson<List<String>>(pinnedFilesJson) ?: emptyList()
        }
        set(value) {
            pinnedFilesJson = value.toJson()
        }

    private var pinnedFileNamesJson by prefMutableState(
        keyName = "pinnedFileNamesJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )
    var pinnedFileNames: Map<String, String>
        get() = fromJson<Map<String, String>>(pinnedFileNamesJson) ?: emptyMap()
        set(value) {
            pinnedFileNamesJson = value.toJson()
        }

    // Pinned home tiles: path -> icon key (see TileIcons) and path -> ARGB color int as a string.
    private var pinnedFileIconsJson by prefMutableState(
        keyName = "pinnedFileIconsJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )
    var pinnedFileIcons: Map<String, String>
        get() = fromJson<Map<String, String>>(pinnedFileIconsJson) ?: emptyMap()
        set(value) {
            pinnedFileIconsJson = value.toJson()
        }

    private var pinnedFileColorsJson by prefMutableState(
        keyName = "pinnedFileColorsJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )
    var pinnedFileColors: Map<String, String>
        get() = fromJson<Map<String, String>>(pinnedFileColorsJson) ?: emptyMap()
        set(value) {
            pinnedFileColorsJson = value.toJson()
        }

    /** Unpins from the home tab and drops each item's custom name, icon and color. */
    fun unpinFiles(paths: Collection<String>) {
        val set = paths.toSet()
        pinnedFiles = pinnedFiles - set
        pinnedFileNames = pinnedFileNames - set
        pinnedFileIcons = pinnedFileIcons - set
        pinnedFileColors = pinnedFileColors - set
    }

    var hideRootStorage by prefMutableState(
        keyName = "hideRootStorage",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var excludedPathsFromRecentFiles by prefMutableState(
        keyName = "excludedPathFromRecentFiles",
        defaultValue = emptySet(),
        getPreferencesKey = { stringSetPreferencesKey(it) }
    )

    var removeHiddenPathsFromRecentFiles by prefMutableState(
        keyName = "removeHiddenPathsFromRecentFiles",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var hideTempAndDbFilesFromRecentFiles by prefMutableState(
        keyName = "hideTempAndDbFilesFromRecentFiles",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var showRecentInSidebar by prefMutableState(
        keyName = "showRecentInSidebar",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var showRecentInCategories by prefMutableState(
        keyName = "showRecentInCategories",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var disableRecentOnHomeTab by prefMutableState(
        keyName = "disableRecentOnHomeTab",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var disabledHomeCategories by prefMutableState(
        keyName = "disabledHomeCategories",
        defaultValue = emptySet<String>(),
        getPreferencesKey = { stringSetPreferencesKey(it) }
    )

    private var homeCategoriesOrderJson by prefMutableState(
        keyName = "homeCategoriesOrderJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var homeCategoriesOrder: List<String>
        get() {
            val defaultOrder = listOf("recent", "all_files", "images", "videos", "audios", "documents", "archives", "apk", "apps")
            if (homeCategoriesOrderJson.isEmpty()) return defaultOrder
            val parsed = fromJson<List<String>>(homeCategoriesOrderJson) ?: return defaultOrder
            return (parsed.filter { it in defaultOrder } + defaultOrder.filter { it !in parsed })
        }
        set(value) {
            homeCategoriesOrderJson = value.toJson()
        }

    //---------- File Operation -------------//
    var autoRenameOnConflict by prefMutableState(
        keyName = "autoRenameOnConflictV2",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var saveToPrismHistoryJson by prefMutableState(
        keyName = "saveToPrismHistoryJson",
        defaultValue = "[]",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var saveToPrismHistory: List<SaveLocationHistoryItem>
        get() = fromJson<List<SaveLocationHistoryItem>>(saveToPrismHistoryJson) ?: emptyList()
        set(value) {
            saveToPrismHistoryJson = value.toJson()
        }

    fun addSaveLocationToHistory(path: String, title: String, isRemote: Boolean) {
        val current = saveToPrismHistory.toMutableList()
        current.removeAll { it.path == path }
        current.add(0, SaveLocationHistoryItem(path = path, title = title, isRemote = isRemote))
        saveToPrismHistory = if (current.size > 8) current.take(8) else current
    }

    fun clearSaveLocationHistory() {
        saveToPrismHistory = emptyList()
    }

    var signMergedApkBundleFiles by prefMutableState(
        keyName = "signMergedApkBundleFiles",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var moveToRecycleBin by prefMutableState(
        keyName = "moveToRecycleBin",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    /** Deletes are always permanent and the recycle bin is hidden (the folder and its items stay). */
    var disableRecycleBin by prefMutableState(
        keyName = "disableRecycleBin",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var autoEmptyRecycleBin by prefMutableState(
        keyName = "autoEmptyRecycleBin",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var recycleBinRetentionDays by prefMutableState(
        keyName = "recycleBinRetentionDays",
        defaultValue = 30,
        getPreferencesKey = { intPreferencesKey(it) }
    )


    var defaultOpeningMethods by prefMutableState(
        keyName = "defaultOpeningMethods",
        defaultValue = DefaultOpeningMethods().toJson(),
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    fun getDefaultOpeningMethodsList(): List<OpeningMethod> {
        val methods: DefaultOpeningMethods? = fromJson(defaultOpeningMethods)
        return methods?.openingMethods ?: emptyList()
    }

    fun getDefaultOpeningMethod(extension: String): OpeningMethod? {
        val ext = extension.lowercase().removePrefix(".")
        return getDefaultOpeningMethodsList().firstOrNull {
            it.extension.lowercase().removePrefix(".") == ext
        }
    }

    fun hasDefaultOpeningMethod(extension: String): Boolean {
        return getDefaultOpeningMethod(extension) != null
    }

    fun setDefaultOpeningMethod(extension: String, packageName: String, className: String) {
        val ext = extension.lowercase().removePrefix(".")
        val current = getDefaultOpeningMethodsList().filter {
            it.extension.lowercase().removePrefix(".") != ext
        }
        val updated = current + OpeningMethod(
            extension = ext,
            packageName = packageName,
            className = className
        )
        defaultOpeningMethods = DefaultOpeningMethods(updated).toJson()
    }

    fun clearDefaultOpeningMethod(extension: String) {
        val ext = extension.lowercase().removePrefix(".")
        val current = getDefaultOpeningMethodsList().filter {
            it.extension.lowercase().removePrefix(".") != ext
        }
        defaultOpeningMethods = DefaultOpeningMethods(current).toJson()
    }

    fun clearAllDefaultOpeningMethods() {
        defaultOpeningMethods = DefaultOpeningMethods(emptyList()).toJson()
    }

    var recentOpenWithApps by prefMutableState(
        keyName = "recentOpenWithApps",
        defaultValue = RecentOpenWithApps().toJson(),
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var disableKeyForOfflineWebSharing by prefMutableState(
        keyName = "disableKeyForOfflineWebSharing",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    /**
     * Records [packageName]/[className] as the most-recently-used app for [extension].
     * Keeps at most 20 entries per extension (oldest are dropped); duplicates are removed
     * before the new entry is prepended so the new timestamp always wins.
     */
    fun recordOpenWith(extension: String, packageName: String, className: String) {
        val current: RecentOpenWithApps =
            fromJson(recentOpenWithApps) ?: RecentOpenWithApps()
        val newEntry = RecentOpenWithEntry(
            extension = extension.lowercase(),
            packageName = packageName,
            className = className,
            timestamp = System.currentTimeMillis()
        )
        // Remove any existing entry for the same extension + app, then prepend the fresh one
        val filtered = current.history.filter { entry ->
            !(entry.extension == newEntry.extension &&
                    entry.packageName == newEntry.packageName &&
                    entry.className == newEntry.className)
        }
        // Keep at most 20 entries per extension
        val perExtension = filtered
            .filter { it.extension == newEntry.extension }
            .take(19) // leave room for the new entry
        val others = filtered.filter { it.extension != newEntry.extension }
        recentOpenWithApps = RecentOpenWithApps(
            history = listOf(newEntry) + perExtension + others
        ).toJson()
    }

    //---------- Text Editor -------------//
    var pinLineNumber by prefMutableState(
        keyName = "pinLineNumber",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var symbolPairAutoCompletion by prefMutableState(
        keyName = "symbolPairAutoCompletion",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var autoIndent by prefMutableState(
        keyName = "autoIndent",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var enableMagnifier by prefMutableState(
        keyName = "enableMagnifier",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var useICULibToSelectWords by prefMutableState(
        keyName = "useICULibToSelectWords",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var deleteEmptyLineFast by prefMutableState(
        keyName = "deleteEmptyLineFast",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var deleteMultiSpaces by prefMutableState(
        keyName = "deleteMultiSpaces",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var recentFilesLimit by prefMutableState(
        keyName = "textEditorRecentFilesLimit",
        defaultValue = 500,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var readOnly by prefMutableState(
        keyName = "readOnly",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    // Opening a file resets readOnly to this value (#133).
    var openReadOnlyByDefault by prefMutableState(
        keyName = "openReadOnlyByDefault",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var wordWrap by prefMutableState(
        keyName = "wordWrap",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var codeCompletion by prefMutableState(
        keyName = "codeCompletion",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var snippetSuggestions by prefMutableState(
        keyName = "snippetSuggestions",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var autoCloseTags by prefMutableState(
        keyName = "autoCloseTags",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var bulletContinuation by prefMutableState(
        keyName = "bulletContinuation",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var textEditorTheme by prefMutableState(
        keyName = "textEditorTheme",
        defaultValue = "auto",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var autoDetectCodeLanguage by prefMutableState(
        keyName = "autoDetectCodeLanguage",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var indentSize by prefMutableState(
        keyName = "indentSize",
        defaultValue = "2",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    //---------- Convertio & AI -------------//
    var convertioApiKey by prefMutableState(
        keyName = "convertioApiKey",
        defaultValue = emptyString,
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var aiModelVariant by prefMutableState(
        keyName = "aiModelVariant",
        defaultValue = "none", // "none", "quantized", "full"
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var aiModelDownloaded by prefMutableState(
        keyName = "aiModelDownloaded",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var disableMagikaExtOverride by prefMutableState(
        keyName = "disableMagikaExtOverride",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var customCodeRunners by prefMutableState(
        keyName = "customCodeRunners",
        defaultValue = "{}",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    //---------- Terminal -------------//
    var terminalApp by prefMutableState(
        keyName = "terminalApp",
        defaultValue = TerminalAppPreference.BUILT_IN.ordinal,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var customTerminalPackage by prefMutableState(
        keyName = "customTerminalPackage",
        defaultValue = "com.termux",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var customTerminalCommand by prefMutableState(
        keyName = "customTerminalCommand",
        defaultValue = "cd {dir}",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    // //---------- File Sorting -------------//
    var defaultSortMethod by prefMutableState(
        keyName = "filesSortingMethod",
        defaultValue = SORT_BY_NAME,
        getPreferencesKey = { intPreferencesKey(it) }
    )

    var showFoldersFirst by prefMutableState(
        keyName = "showFoldersFirst",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var reverse by prefMutableState(
        keyName = "reverseFilesSortingMethod",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var onlyRefreshSortIconOnNavigation by prefMutableState(
        keyName = "onlyRefreshSortIconOnNavigation",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var disableAutoScrollOnBottomSelection by prefMutableState(
        keyName = "disableAutoScrollOnBottomSelection",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    private val folderSortingPrefsCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val folderViewConfigPrefsCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile
    private var cachedDefaultViewConfigPrefs: ViewConfigs? = null

    var pendingCopyTasksJson by prefMutableState(
        keyName = "pendingCopyTasksJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    fun getSortingPrefsFor(content: ContentHolder): FileSortingPrefs {
        val key = "fileSortingPrefs_${content.uniquePath}"
        val cachedJson = folderSortingPrefsCache[key] ?: run {
            val raw = com.techflyers.compose.file.explorer.screen.preferences.misc.getInitialPreferencesSnapshot()[stringPreferencesKey(key)] ?: ""
            folderSortingPrefsCache[key] = raw
            raw
        }
        if (cachedJson.isNotEmpty()) {
            fromJson<FileSortingPrefs>(cachedJson)?.let { return it }
        }
        return if (content is VirtualFileHolder && (content.type == VirtualFileHolder.RECENT || content.type == VirtualFileHolder.ALL_FILES) &&
            defaultSortMethod == SORT_BY_NAME && !reverse
        ) {
            FileSortingPrefs(
                sortMethod = SORT_BY_DATE,
                showFoldersFirst = false,
                reverseSorting = false,
                applyForThisFileOnly = false
            )
        } else {
            getDefaultSortingPrefs()
        }
    }

    fun getDefaultSortingPrefs() = FileSortingPrefs(
        sortMethod = defaultSortMethod,
        showFoldersFirst = showFoldersFirst,
        reverseSorting = reverse,
        applyForThisFileOnly = false
    )

    fun getDefaultViewConfigPrefs(): ViewConfigs {
        cachedDefaultViewConfigPrefs?.let { return it }
        val raw = com.techflyers.compose.file.explorer.screen.preferences.misc.getInitialPreferencesSnapshot()[stringPreferencesKey("viewConfigPrefs")]
        val resolved = fromJson<ViewConfigs>(raw) ?: ViewConfigs()
        cachedDefaultViewConfigPrefs = resolved
        return resolved
    }

    fun setDefaultViewConfigPrefs(prefs: ViewConfigs) {
        itemSize = prefs.itemSize
        cachedDefaultViewConfigPrefs = prefs
        val json = prefs.toJson()
        com.techflyers.compose.file.explorer.screen.preferences.misc.prefWriteScope.launch {
            try {
                globalClass.prefDataStore.edit {
                    it[stringPreferencesKey("viewConfigPrefs")] = json
                }
            } catch (_: Exception) {}
        }
    }

    fun setGlobalItemSize(newSize: Int) {
        itemSize = newSize
        val current = getDefaultViewConfigPrefs()
        setDefaultViewConfigPrefs(current.copy(itemSize = newSize))
        try {
            globalClass.mainActivityManager.state.value.tabs.forEach { tab ->
                if (tab is com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab) {
                    val folderConfig = getViewConfigPrefsFor(tab.activeFolder)
                    tab.viewConfig = folderConfig.copy(itemSize = newSize)
                }
            }
        } catch (_: Exception) {}
    }

    fun setGlobalFilenameMaxLines(newMaxLines: Int) {
        filenameMaxLines = newMaxLines
        val current = getDefaultViewConfigPrefs()
        setDefaultViewConfigPrefs(current.copy(filenameMaxLines = newMaxLines))
        try {
            globalClass.mainActivityManager.state.value.tabs.forEach { tab ->
                if (tab is com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab) {
                    val folderConfig = getViewConfigPrefsFor(tab.activeFolder)
                    tab.viewConfig = folderConfig.copy(filenameMaxLines = newMaxLines)
                }
            }
        } catch (_: Exception) {}
    }

    fun reloadFromDataStore() {
        val currentPrefs = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            globalClass.prefDataStore.data.first()
        }
        reloadFromPreferences(currentPrefs)
    }

    fun reloadFromPreferences(currentPrefs: androidx.datastore.preferences.core.Preferences) {
        folderSortingPrefsCache.clear()
        folderViewConfigPrefsCache.clear()
        cachedDefaultViewConfigPrefs = null
        com.techflyers.compose.file.explorer.screen.preferences.misc.reloadAllPrefMutableStates(currentPrefs)
        try {
            globalClass.mainActivityManager.state.value.tabs.forEach { tab ->
                if (tab is com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab) {
                    tab.viewConfig = getViewConfigPrefsFor(tab.activeFolder)
                }
            }
        } catch (_: Exception) {}
    }

    fun hasCustomViewConfigPrefsFor(content: ContentHolder): Boolean {
        val key = "viewConfigPrefs_${content.uniquePath}"
        val cachedJson = folderViewConfigPrefsCache[key] ?: run {
            val raw = com.techflyers.compose.file.explorer.screen.preferences.misc.getInitialPreferencesSnapshot()[stringPreferencesKey(key)] ?: ""
            folderViewConfigPrefsCache[key] = raw
            raw
        }
        return cachedJson.isNotEmpty()
    }

    fun getViewConfigPrefsFor(content: ContentHolder): ViewConfigs {
        val key = "viewConfigPrefs_${content.uniquePath}"
        val cachedJson = folderViewConfigPrefsCache[key] ?: run {
            val raw = com.techflyers.compose.file.explorer.screen.preferences.misc.getInitialPreferencesSnapshot()[stringPreferencesKey(key)] ?: ""
            folderViewConfigPrefsCache[key] = raw
            raw
        }
        if (cachedJson.isNotEmpty()) {
            fromJson<ViewConfigs>(cachedJson)?.let { return it }
        }
        return categoryGalleryDefault(content) ?: getDefaultViewConfigPrefs()
    }

    private fun categoryGalleryDefault(content: ContentHolder): ViewConfigs? {
        val type = (content as? VirtualFileHolder)?.type ?: return null
        if (type == VirtualFileHolder.IMAGE || type == VirtualFileHolder.VIDEO ||
            type == VirtualFileHolder.APK || type == VirtualFileHolder.DOCUMENT
        ) {
            val defaultCfg = getDefaultViewConfigPrefs()
            return defaultCfg.copy(
                viewType = ViewType.GALLERY,
                galleryMode = true,
                galleryColumnCount = maxOf(defaultCfg.galleryColumnCount, 3),
                columnCount = maxOf(defaultCfg.galleryColumnCount, 3)
            )
        }
        return null
    }

    fun clearViewConfigPrefsFor(content: ContentHolder) {
        val key = "viewConfigPrefs_${content.uniquePath}"
        folderViewConfigPrefsCache[key] = ""
        com.techflyers.compose.file.explorer.screen.preferences.misc.prefWriteScope.launch {
            try {
                globalClass.prefDataStore.edit {
                    it.remove(stringPreferencesKey(key))
                }
            } catch (_: Exception) {}
        }
    }

    fun setViewConfigPrefsFor(content: ContentHolder, prefs: ViewConfigs) {
        val key = "viewConfigPrefs_${content.uniquePath}"
        val baseline = categoryGalleryDefault(content) ?: getDefaultViewConfigPrefs()
        if (prefs == baseline) {
            folderViewConfigPrefsCache[key] = ""
            com.techflyers.compose.file.explorer.screen.preferences.misc.prefWriteScope.launch {
                try {
                    globalClass.prefDataStore.edit {
                        it.remove(stringPreferencesKey(key))
                    }
                } catch (_: Exception) {}
            }
        } else {
            val json = prefs.toJson()
            folderViewConfigPrefsCache[key] = json
            com.techflyers.compose.file.explorer.screen.preferences.misc.prefWriteScope.launch {
                try {
                    globalClass.prefDataStore.edit {
                        it[stringPreferencesKey(key)] = json
                    }
                } catch (_: Exception) {}
            }
        }
    }

    fun setSortingPrefsFor(content: ContentHolder, prefs: FileSortingPrefs) {
        val key = "fileSortingPrefs_${content.uniquePath}"
        val json = prefs.toJson()
        folderSortingPrefsCache[key] = json
        com.techflyers.compose.file.explorer.screen.preferences.misc.prefWriteScope.launch {
            try {
                globalClass.prefDataStore.edit {
                    it[stringPreferencesKey(key)] = json
                }
            } catch (_: Exception) {}
        }
    }

    fun deleteSortingPrefsFor(content: ContentHolder) {
        val key = "fileSortingPrefs_${content.uniquePath}"
        folderSortingPrefsCache[key] = ""
        com.techflyers.compose.file.explorer.screen.preferences.misc.prefWriteScope.launch {
            try {
                globalClass.prefDataStore.edit {
                    it.remove(stringPreferencesKey(key))
                }
            } catch (_: Exception) {}
        }
    }

    /**
     * Deletes all files in the app's cache directory and any temp extraction folders.
     * @return the total number of bytes freed.
     */
    fun clearTemporaryFiles(): Long {
        var bytesFreed = 0L
        fun deleteRecursively(file: java.io.File) {
            if (file.isDirectory) {
                file.listFiles()?.forEach { deleteRecursively(it) }
            }
            bytesFreed += file.length()
            file.delete()
        }

        globalClass.cacheDir?.listFiles()?.forEach { deleteRecursively(it) }
        // Also clear the external cache dirs
        globalClass.externalCacheDirs?.forEach { dir ->
            dir?.listFiles()?.forEach { deleteRecursively(it) }
        }
        com.techflyers.compose.file.explorer.screen.viewer.pdf.PdfDocumentSessionManager.onCacheCleared()
        return bytesFreed
    }

    //---------- Filters & Customization -------------//
    var generalFiltersConfigJson by prefMutableState(
        keyName = "generalFiltersConfigJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var searchFiltersConfigJson by prefMutableState(
        keyName = "searchFiltersConfigJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var categoryFiltersConfigJson by prefMutableState(
        keyName = "categoryFiltersConfigJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var filterBarAtBottom by prefMutableState(
        keyName = "filterBarAtBottom",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var filterConfigVersion by mutableStateOf(0)

    var timeFilterMigrated by prefMutableState(
        keyName = "timeFilterMigrated",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var textFilterMigrated by prefMutableState(
        keyName = "textFilterMigrated",
        defaultValue = false,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var customTimeRangesHoursJson by prefMutableState(
        keyName = "customTimeRangesHoursJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    //---------- PDF Viewer -------------//
    /**
     * How long (in hours) closed PDF/document tab history is retained in cache.
     *  -1 = Keep forever (until cache is cleared)
     *   0 = Don't keep closed tab history
     *  >0 = Retain entries closed within the last N hours
     */
    var pdfClosedTabHistoryRetentionHours by prefMutableState(
        keyName = "pdfClosedTabHistoryRetentionHours",
        defaultValue = 168, // 7 days
        getPreferencesKey = { intPreferencesKey(it) }
    )

    //---------- Launcher Viewer Shortcuts -------------//
    /**
     * JSON list of viewer shortcut IDs (up to 3) shown alongside the "All Viewers"
     * hub shortcut when long-pressing the app launcher icon.
     */
    var launcherFavoriteViewerIdsJson by prefMutableState(
        keyName = "launcherFavoriteViewerIdsJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    //---------- Folder Security & Encryption -------------//
    var encryptLockedFolders by prefMutableState(
        keyName = "encryptLockedFolders",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var autoEncryptLargeFolders by prefMutableState(
        keyName = "autoEncryptLargeFolders",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    //---------- Selection & Directory Loading -------------//
    var twoTapLongPressRangeSelection by prefMutableState(
        keyName = "twoTapLongPressRangeSelection",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    var stabilizeDirectoryLoading by prefMutableState(
        keyName = "stabilizeDirectoryLoading",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    //---------- Directory Comparison -------------//
    var comparisonHashAlgorithm by prefMutableState(
        keyName = "comparisonHashAlgorithm",
        defaultValue = "xxHash3", // "xxHash3", "SHA-256", "MD5"
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var lastDirectoryComparisonJson by prefMutableState(
        keyName = "lastDirectoryComparisonJson",
        defaultValue = "",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var comparisonTableColumnsJson by prefMutableState(
        keyName = "comparisonTableColumnsJson",
        defaultValue = "[\"filename\",\"result\"]",
        getPreferencesKey = { stringPreferencesKey(it) }
    )

    var autoStartComparison by prefMutableState(
        keyName = "autoStartComparison",
        defaultValue = true,
        getPreferencesKey = { booleanPreferencesKey(it) }
    )

    class SingleChoiceDialog {
        var show by mutableStateOf(false)

        var title = emptyString
            private set
        var description = emptyString
            private set
        var choices = mutableListOf<String>()
            private set
        var onSelect: (choice: Int) -> Unit = {}
            private set
        var selectedChoice = -1

        fun dismiss() {
            show = false
            title = emptyString
            description = emptyString
            choices.clear()
            selectedChoice = -1
            onSelect = {}
        }

        fun show(
            title: String,
            description: String,
            choices: List<String>,
            selectedChoice: Int,
            onSelect: (choice: Int) -> Unit
        ) {
            this.title = title
            this.description = description
            this.choices.clear()
            this.choices.addAll(choices)
            this.onSelect = onSelect
            this.selectedChoice = selectedChoice
            show = true
        }
    }
}
