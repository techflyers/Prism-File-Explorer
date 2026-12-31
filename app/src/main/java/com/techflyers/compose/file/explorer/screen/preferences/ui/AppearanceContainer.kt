package com.techflyers.compose.file.explorer.screen.preferences.ui

import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BorderBottom
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CallToAction
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Dock
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Nightlight
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.TabUnselected
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.ViewStream
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.showMsg
import com.techflyers.compose.file.explorer.common.toJson
import com.techflyers.compose.file.explorer.common.ui.Space
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.SelectionRibbonSettingsDialog
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.CustomizeEmptyAreaMenuDialog
import com.techflyers.compose.file.explorer.screen.main.ui.TopToolbarSettingsDialog
import com.techflyers.compose.file.explorer.screen.main.tab.home.data.HomeLayout
import com.techflyers.compose.file.explorer.screen.main.tab.home.data.HomeSectionIds
import com.techflyers.compose.file.explorer.screen.preferences.constant.ThemePreference
import com.techflyers.compose.file.explorer.screen.preferences.misc.LauncherAlias
import com.techflyers.compose.file.explorer.screen.preferences.misc.LauncherAliasManager
import com.techflyers.compose.file.explorer.common.appJson
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun AppearanceContainer() {
    val prefs = globalClass.preferencesManager
    var showSelectionRibbonSettingsDialog by remember { mutableStateOf(false) }
    var showTopToolbarSettingsDialog by remember { mutableStateOf(false) }
    var showEmptyAreaMenuDialog by remember { mutableStateOf(false) }

    Container(
        sectionId = "appearance",
        title = stringResource(R.string.appearance),
        icon = Icons.Rounded.Palette
    ) {
        PreferenceItem(
            label = stringResource(R.string.theme),
            supportingText = when (prefs.theme) {
                ThemePreference.LIGHT.ordinal -> "Light theme (${stringResource(R.string.light)})"
                ThemePreference.DARK.ordinal -> "Dark theme (${stringResource(R.string.dark)})"
                else -> "Match system theme (${stringResource(R.string.follow_system)})"
            },
            icon = Icons.Rounded.Nightlight,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = globalClass.getString(R.string.theme),
                    description = globalClass.getString(R.string.select_theme_preference),
                    choices = listOf(
                        globalClass.getString(R.string.light),
                        globalClass.getString(R.string.dark),
                        globalClass.getString(R.string.follow_system)
                    ),
                    selectedChoice = prefs.theme,
                    onSelect = { prefs.theme = it }
                )
            }
        )

        // Wallpaper colors only exist on Android 12+.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PreferenceDivider()

            PreferenceItem(
                label = stringResource(R.string.dynamic_color),
                supportingText = stringResource(R.string.dynamic_color_desc),
                icon = Icons.Rounded.ColorLens,
                switchState = prefs.dynamicColor,
                onSwitchChange = { prefs.dynamicColor = it }
            )
        }

        PreferenceDivider()

        val systemDefaultLabel = stringResource(R.string.language_system_default)
        val languageTags = listOf("", "en", "es", "fa", "fr", "pl", "pt-BR", "ru", "tr", "zh")
        val languageNames = listOf(
            systemDefaultLabel,
            "English",
            "Español",
            "فارسی",
            "Français",
            "Polski",
            "Português (Brasil)",
            "Русский",
            "Türkçe",
            "中文"
        )
        val currentLocales = AppCompatDelegate.getApplicationLocales()
        val activeTag = currentLocales.toLanguageTags()
        val selectedLangIdx = when {
            currentLocales.isEmpty || activeTag.isBlank() -> 0
            else -> languageTags.indexOfFirst { tag ->
                tag.isNotEmpty() && (activeTag.equals(tag, ignoreCase = true) ||
                    activeTag.startsWith(tag.substringBefore('-'), ignoreCase = true) && tag != "pt-BR")
            }.takeIf { it >= 0 } ?: 0
        }

        PreferenceItem(
            label = stringResource(R.string.app_language),
            supportingText = languageNames[selectedLangIdx],
            icon = Icons.Rounded.Language,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = globalClass.getString(R.string.app_language),
                    description = globalClass.getString(R.string.app_language_desc),
                    choices = languageNames,
                    selectedChoice = selectedLangIdx,
                    onSelect = { idx ->
                        val chosenTag = languageTags.getOrElse(idx) { "" }
                        val nextLocales = if (chosenTag.isEmpty()) {
                            LocaleListCompat.getEmptyLocaleList()
                        } else {
                            LocaleListCompat.forLanguageTags(chosenTag)
                        }
                        AppCompatDelegate.setApplicationLocales(nextLocales)
                    }
                )
            }
        )

        PreferenceDivider()

        val selectedLauncherAlias = LauncherAlias.fromId(prefs.customLauncherAliasId)
        val selectedLauncherLabel = stringResource(selectedLauncherAlias.labelRes)
        val defaultLauncherLabel = stringResource(R.string.app_name)
        PreferenceItem(
            label = "Custom launcher app name",
            supportingText = if (prefs.useCustomLauncherName) {
                "Launcher uses \"$selectedLauncherLabel\" instead of \"$defaultLauncherLabel\" (may take a moment for launcher to refresh)"
            } else {
                "Using default launcher name (\"$defaultLauncherLabel\")"
            },
            icon = Icons.Rounded.Apps,
            switchState = prefs.useCustomLauncherName,
            onSwitchChange = { enabled ->
                prefs.useCustomLauncherName = enabled
                LauncherAliasManager.applyLauncherAlias(
                    context = globalClass,
                    useCustomName = enabled,
                    customAliasId = prefs.customLauncherAliasId
                )
            }
        )

        if (prefs.useCustomLauncherName) {
            PreferenceDivider()

            val aliasChoices = LauncherAlias.customEntries.map { stringResource(it.labelRes) }
            val currentAliasIdx = LauncherAlias.customEntries.indexOf(selectedLauncherAlias).coerceAtLeast(0)
            PreferenceItem(
                label = "Launcher app name",
                supportingText = "Active launcher alias: $selectedLauncherLabel",
                icon = Icons.Rounded.Badge,
                onClick = {
                    prefs.singleChoiceDialog.show(
                        title = "Launcher app name",
                        description = "Choose the app name displayed on your device's launcher",
                        choices = aliasChoices,
                        selectedChoice = currentAliasIdx,
                        onSelect = { idx ->
                            val chosen = LauncherAlias.customEntries[idx]
                            prefs.customLauncherAliasId = chosen.id
                            LauncherAliasManager.applyLauncherAlias(
                                context = globalClass,
                                useCustomName = true,
                                customAliasId = chosen.id
                            )
                        }
                    )
                }
            )
        }

        PreferenceDivider()

        var showFavoriteViewersDialog by remember { mutableStateOf(false) }
        val favoriteViewerLabels = remember(prefs.launcherFavoriteViewerIdsJson) {
            com.techflyers.compose.file.explorer.screen.viewer.LauncherViewerShortcuts
                .getFavoriteViewerIds()
                .mapNotNull { com.techflyers.compose.file.explorer.screen.viewer.ViewerShortcutItem.fromId(it)?.title }
                .joinToString(", ")
                .ifBlank { "None (only All Viewers)" }
        }
        PreferenceItem(
            label = "Launcher viewer shortcuts",
            supportingText = "All Viewers + $favoriteViewerLabels",
            icon = Icons.Rounded.Apps,
            onClick = { showFavoriteViewersDialog = true }
        )
        if (showFavoriteViewersDialog) {
            com.techflyers.compose.file.explorer.screen.viewer.ui.FavoriteViewerShortcutsDialog(
                onDismiss = { showFavoriteViewersDialog = false }
            )
        }

        PreferenceDivider()

        PreferenceItem(
            label = if (prefs.enableBottomToolbar) "Customize bottom toolbar" else "Customize top toolbar",
            supportingText = "Reorder or toggle toolbar buttons (including hamburger menu) and overflow menu (⋮) items",
            icon = Icons.Rounded.Tune,
            onClick = { showTopToolbarSettingsDialog = true }
        )
        if (showTopToolbarSettingsDialog) {
            TopToolbarSettingsDialog(onDismiss = { showTopToolbarSettingsDialog = false })
        }

        PreferenceDivider()

        PreferenceItem(
            label = "Customize empty-area context menu",
            supportingText = "Reorder or toggle actions shown when long-pressing empty space in Files tab",
            icon = Icons.Rounded.CallToAction,
            onClick = { showEmptyAreaMenuDialog = true }
        )
        if (showEmptyAreaMenuDialog) {
            CustomizeEmptyAreaMenuDialog(onDismiss = { showEmptyAreaMenuDialog = false })
        }

        PreferenceDivider()

        PreferenceItem(
            label = "Show directory path bar",
            supportingText = "Display the interactive breadcrumb path bar above the file list",
            icon = Icons.Rounded.FolderOpen,
            switchState = prefs.showPathBar,
            onSwitchChange = { prefs.showPathBar = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Multiline wrap in path bar",
            supportingText = "Wrap long paths and folder names across multiple lines instead of scrolling horizontally",
            icon = Icons.Rounded.ViewStream,
            switchState = prefs.pathBarMultilineWrap,
            onSwitchChange = { prefs.pathBarMultilineWrap = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Hide Home tab search bar",
            supportingText = "Hide the search box on the Home tab while keeping the toolbar search icon visible",
            icon = Icons.Rounded.SearchOff,
            switchState = prefs.hideHomeSearchBar,
            onSwitchChange = { hide ->
                prefs.hideHomeSearchBar = hide
                try {
                    val currentLayout = appJson.decodeFromString<HomeLayout>(prefs.homeTabLayout)
                    val updatedSections = currentLayout.getSections().map {
                        if (it.id == HomeSectionIds.SEARCH_BAR) it.copy(isEnabled = !hide) else it
                    }
                    prefs.homeTabLayout = HomeLayout(updatedSections).toJson()
                } catch (_: Exception) {}
            }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Disable tab bar (Single-row top bar)",
            supportingText = "Replace the separate tab bar with a compact dropdown tab switcher in the main toolbar",
            icon = Icons.Rounded.TabUnselected,
            switchState = prefs.disableTabBar,
            onSwitchChange = { prefs.disableTabBar = it }
        )

        PreferenceDivider()

        val plusPositionChoices = listOf("Right (Default)", "Left")
        PreferenceItem(
            label = "Tab bar '+' button position",
            supportingText = if (prefs.tabBarPlusButtonOnLeft) "Left side of the tab bar" else "Right side of the tab bar",
            icon = Icons.Rounded.Tab,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = "Tab bar '+' button position",
                    description = "Choose whether the '+' (New Tab) button appears on the left or right side of the tab bar",
                    choices = plusPositionChoices,
                    selectedChoice = if (prefs.tabBarPlusButtonOnLeft) 1 else 0,
                    onSelect = { idx ->
                        prefs.tabBarPlusButtonOnLeft = (idx == 1)
                    }
                )
            }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.show_tabs_in_drawer),
            supportingText = stringResource(R.string.show_tabs_in_drawer_desc),
            icon = Icons.Rounded.Tab,
            switchState = prefs.showTabsInDrawer,
            onSwitchChange = { prefs.showTabsInDrawer = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.show_bookmarks_in_drawer),
            supportingText = stringResource(R.string.show_bookmarks_in_drawer_desc),
            icon = Icons.Rounded.Bookmark,
            switchState = prefs.showBookmarksInDrawer,
            onSwitchChange = { prefs.showBookmarksInDrawer = it }
        )

        PreferenceDivider()

        val settingsVisible = "drawer_settings" !in prefs.drawerHiddenItems
        PreferenceItem(
            label = stringResource(R.string.show_settings_in_drawer),
            supportingText = stringResource(R.string.show_settings_in_drawer_desc),
            icon = Icons.Rounded.Settings,
            switchState = settingsVisible,
            onSwitchChange = { prefs.setDrawerItemHidden("drawer_settings", !it) }
        )

        PreferenceDivider()

        val aboutVisible = "drawer_about" !in prefs.drawerHiddenItems
        PreferenceItem(
            label = stringResource(R.string.show_about_in_drawer),
            supportingText = stringResource(R.string.show_about_in_drawer_desc),
            icon = Icons.Rounded.Info,
            switchState = aboutVisible,
            onSwitchChange = { prefs.setDrawerItemHidden("drawer_about", !it) }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.drawer_always_scroll_top),
            supportingText = stringResource(R.string.drawer_always_scroll_top_desc),
            icon = Icons.Rounded.VerticalAlignTop,
            switchState = prefs.drawerAlwaysScrollToTop,
            onSwitchChange = { prefs.drawerAlwaysScrollToTop = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Show Home pinned items as rows",
            supportingText = "Display pinned Home items as compact full-width rows instead of category tiles",
            icon = Icons.Rounded.Dock,
            switchState = prefs.pinnedFilesAsRows,
            onSwitchChange = { prefs.pinnedFilesAsRows = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.compact_storage_in_drawer),
            supportingText = stringResource(R.string.compact_storage_in_drawer_desc),
            icon = Icons.Rounded.Dock,
            switchState = prefs.drawerCompactStorageView,
            onSwitchChange = { prefs.drawerCompactStorageView = it }
        )

        PreferenceDivider()

        val customFormatLabel = stringResource(R.string.custom_format)
        val commonDateFormat = arrayListOf(
            "dd/MM/yy • HH:mm",
            "dd/MM/yy • HH:mm:ss",
            "dd/MM/yyyy • HH:mm",
            "dd/MM/yyyy • HH:mm:ss",
            "dd-MM-yyyy HH:mm",
            "dd-MM-yyyy HH:mm:ss",
            "dd MMM yyyy • HH:mm",
            "MMM dd, yyyy HH:mm:ss",
            "MMM dd, yyyy",
            "MMMM dd, yyyy",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd",
            customFormatLabel
        )

        var showCustomDateDialog by remember { mutableStateOf(false) }
        var customDateInput by remember { mutableStateOf(prefs.dateTimeFormat) }

        if (showCustomDateDialog) {
            AlertDialog(
                onDismissRequest = { showCustomDateDialog = false },
                title = { Text(text = stringResource(R.string.custom_date_format)) },
                text = {
                    Column {
                        Text(
                            text = stringResource(R.string.enter_date_format_pattern),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Space(8.dp)
                        OutlinedTextField(
                            value = customDateInput,
                            onValueChange = { customDateInput = it },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (customDateInput.isNotBlank()) {
                                try {
                                    SimpleDateFormat(customDateInput.trim(), Locale.getDefault())
                                    prefs.dateTimeFormat = customDateInput.trim()
                                    showCustomDateDialog = false
                                } catch (_: Exception) {
                                    showMsg(globalClass.getString(R.string.invalid_file_name))
                                }
                            }
                        }
                    ) {
                        Text(stringResource(R.string.confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showCustomDateDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }

        PreferenceItem(
            label = stringResource(R.string.date_time_format),
            supportingText = "Format for file modification timestamps (${prefs.dateTimeFormat})",
            icon = Icons.Rounded.CalendarToday,
            onClick = {
                val selectedIndex = commonDateFormat.indexOf(prefs.dateTimeFormat).let {
                    if (it >= 0) it else commonDateFormat.lastIndex
                }
                prefs.singleChoiceDialog.show(
                    title = globalClass.getString(R.string.date_time_format),
                    description = globalClass.getString(R.string.select_date_format),
                    choices = commonDateFormat,
                    selectedChoice = selectedIndex,
                    onSelect = {
                        if (it == commonDateFormat.lastIndex) {
                            customDateInput = prefs.dateTimeFormat
                            showCustomDateDialog = true
                        } else {
                            prefs.dateTimeFormat = commonDateFormat[it]
                        }
                    }
                )
            }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "12-hour time format",
            supportingText = if (prefs.use12HourFormat) "Display timestamps in 12-hour AM/PM format" else "Display timestamps in 24-hour format",
            icon = Icons.Rounded.AccessTime,
            switchState = prefs.use12HourFormat,
            onSwitchChange = { prefs.use12HourFormat = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Hide main toolbar",
            supportingText = "Hide the top application bar to maximize screen space for files",
            icon = Icons.Rounded.VerticalAlignTop,
            switchState = prefs.hideToolbar,
            onSwitchChange = { prefs.hideToolbar = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Auto-hide toolbars on scroll (Portrait)",
            supportingText = "Collapse the toolbar and tab bar when scrolling down in portrait mode",
            icon = Icons.Rounded.UnfoldLess,
            switchState = prefs.autoHideToolbars,
            onSwitchChange = { prefs.autoHideToolbars = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Auto-hide toolbars on scroll (Landscape)",
            supportingText = "Collapse the toolbar and tab bar when scrolling down in landscape mode",
            icon = Icons.Rounded.ScreenRotation,
            switchState = prefs.autoHideToolbarsLandscape,
            onSwitchChange = { prefs.autoHideToolbarsLandscape = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.move_toolbar_to_bottom),
            supportingText = "Position the main navigation toolbar at the bottom of the screen for easier one-handed reach",
            icon = Icons.Rounded.CallToAction,
            switchState = prefs.moveToolbarToBottom,
            onSwitchChange = { prefs.moveToolbarToBottom = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.move_tabs_to_bottom),
            supportingText = "Position the tab bar at the bottom of the screen above the navigation bar",
            icon = Icons.Rounded.BorderBottom,
            switchState = prefs.moveTabsToBottom,
            onSwitchChange = { prefs.moveTabsToBottom = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.enable_bottom_toolbar),
            supportingText = stringResource(R.string.enable_bottom_toolbar_desc),
            icon = Icons.Rounded.Dock,
            switchState = prefs.enableBottomToolbar,
            onSwitchChange = { prefs.enableBottomToolbar = it }
        )

        if (prefs.enableBottomToolbar) {
            PreferenceDivider()

            PreferenceItem(
                label = stringResource(R.string.show_bottom_bar_labels),
                supportingText = "Display text captions underneath icons in the persistent bottom toolbar",
                icon = Icons.AutoMirrored.Rounded.Label,
                switchState = prefs.showBottomBarLabels,
                onSwitchChange = { prefs.showBottomBarLabels = it }
            )
        }

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.selection_ribbon_two_rows),
            supportingText = stringResource(R.string.selection_ribbon_two_rows_desc),
            icon = Icons.Rounded.ViewStream,
            switchState = prefs.selectionRibbonTwoRows,
            onSwitchChange = { prefs.selectionRibbonTwoRows = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.customize_selection_ribbon),
            supportingText = stringResource(R.string.customize_selection_ribbon_desc),
            icon = Icons.Rounded.Tune,
            onClick = { showSelectionRibbonSettingsDialog = true }
        )
        if (showSelectionRibbonSettingsDialog) {
            SelectionRibbonSettingsDialog(onDismiss = { showSelectionRibbonSettingsDialog = false })
        }
    }
}
