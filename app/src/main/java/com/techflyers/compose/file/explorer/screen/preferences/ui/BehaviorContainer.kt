package com.techflyers.compose.file.explorer.screen.preferences.ui

import com.techflyers.compose.file.explorer.common.toFormattedSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.FlipToBack
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.LowPriority
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Restore
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwipeVertical
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.VideoSettings
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.techflyers.compose.file.explorer.engine.OnDemandEngineController
import com.techflyers.compose.file.explorer.engine.OnDemandEngineState
import com.techflyers.compose.file.explorer.plugin.HostPluginRegistry
import com.techflyers.compose.file.explorer.plugin.PluginInstallDialog
import com.techflyers.prism.plugin.api.PrismPlugin
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickDownloadDialog
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickEngine
import com.techflyers.compose.file.explorer.screen.viewer.latex.engine.TectonicDownloadDialog
import com.techflyers.compose.file.explorer.screen.viewer.latex.engine.TectonicEngine
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.LibVlcDownloadDialog
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcEngine
import com.techflyers.compose.file.explorer.screen.viewer.model3d.engine.FilamentEngine
import com.techflyers.compose.file.explorer.screen.preferences.constant.ImageDecoderMode
import com.techflyers.compose.file.explorer.screen.preferences.constant.ViewerOrientationMode
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.BuildConfig
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.office.OfficeEngine
import com.techflyers.compose.file.explorer.office.OfficeEngineMode
import com.techflyers.compose.file.explorer.office.OfficeEngineState
import com.techflyers.compose.file.explorer.screen.preferences.constant.DragDropAction
import com.techflyers.compose.file.explorer.screen.preferences.constant.VideoDecoderMode

@Composable
fun BehaviorContainer() {
    val prefs = globalClass.preferencesManager
    val context = LocalContext.current

    val defaultOpeningMethodsList = remember(prefs.defaultOpeningMethods) {
        prefs.getDefaultOpeningMethodsList()
    }
    var showDefaultAppsDialog by remember { mutableStateOf(false) }

    if (showDefaultAppsDialog) {
        DefaultAppsDialog(
            show = true,
            onDismissRequest = { showDefaultAppsDialog = false }
        )
    }

    Container(
        sectionId = "behavior",
        title = stringResource(R.string.behavior),
        icon = Icons.Rounded.Tune
    ) {
        PreferenceItem(
            label = stringResource(R.string.default_opening_methods),
            supportingText = if (defaultOpeningMethodsList.isNotEmpty()) {
                stringResource(R.string.default_opening_methods_count, defaultOpeningMethodsList.size)
            } else {
                stringResource(R.string.no_default_opening_methods)
            },
            icon = Icons.AutoMirrored.Rounded.OpenInNew,
            onClick = { showDefaultAppsDialog = true }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.show_files_options_menu_on_long_click),
            supportingText = "Open the file actions menu when long-pressing an already-selected item",
            icon = Icons.Rounded.TouchApp,
            switchState = prefs.showFileOptionMenuOnLongClick,
            onSwitchChange = { prefs.showFileOptionMenuOnLongClick = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Rename: do not focus extension field on Enter",
            supportingText = "When renaming a file, pressing Enter in the filename field confirms rename instead of moving focus to the extension field",
            icon = Icons.Rounded.Gesture,
            switchState = prefs.disableEnterFocusExtension,
            onSwitchChange = { prefs.disableEnterFocusExtension = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Range selection using long presses",
            supportingText = "Long-press one item and then long-press another item to select all items between them",
            icon = Icons.Rounded.SelectAll,
            switchState = prefs.twoTapLongPressRangeSelection,
            onSwitchChange = { prefs.twoTapLongPressRangeSelection = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.drag_and_drop_action),
            supportingText = when (prefs.dragDropAction) {
                DragDropAction.ALWAYS_MOVE.ordinal -> stringResource(R.string.drag_drop_move)
                DragDropAction.ALWAYS_COPY.ordinal -> stringResource(R.string.drag_drop_copy)
                else -> stringResource(R.string.drag_drop_ask)
            },
            icon = Icons.Rounded.LowPriority,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = globalClass.getString(R.string.drag_and_drop_action),
                    description = globalClass.getString(R.string.drag_and_drop_action_desc),
                    choices = listOf(
                        globalClass.getString(R.string.drag_drop_ask),
                        globalClass.getString(R.string.drag_drop_copy),
                        globalClass.getString(R.string.drag_drop_move)
                    ),
                    selectedChoice = prefs.dragDropAction,
                    onSelect = { prefs.dragDropAction = it }
                )
            }
        )

        PreferenceDivider()

        val hashChoices = listOf(
            "xxHash3 (Fast non-cryptographic comparison)",
            "SHA-256 (Cryptographic integrity verification)",
            "MD5 (Legacy compatibility checksum)"
        )
        val hashKeys = listOf("xxHash3", "SHA-256", "MD5")
        val currentHashIdx = hashKeys.indexOf(prefs.comparisonHashAlgorithm).takeIf { it >= 0 } ?: 0

        PreferenceItem(
            label = "Directory comparison hash algorithm",
            supportingText = hashChoices[currentHashIdx],
            icon = Icons.AutoMirrored.Rounded.CompareArrows,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = "Directory Comparison Hash Algorithm",
                    description = "xxHash3 is recommended for fast routine comparisons. SHA-256 is always available on demand for cryptographic integrity checks.",
                    choices = hashChoices,
                    selectedChoice = currentHashIdx,
                    onSelect = { idx ->
                        prefs.comparisonHashAlgorithm = hashKeys.getOrElse(idx) { "xxHash3" }
                    }
                )
            }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.auto_start_comparison),
            supportingText = stringResource(R.string.auto_start_comparison_desc),
            icon = Icons.Rounded.PlayArrow,
            switchState = prefs.autoStartComparison,
            onSwitchChange = { prefs.autoStartComparison = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.show_video_duration),
            supportingText = stringResource(R.string.show_video_duration_desc),
            icon = Icons.Rounded.VideoFile,
            switchState = prefs.showVideoDuration,
            onSwitchChange = { prefs.showVideoDuration = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.disable_pull_down_to_refresh),
            supportingText = "Disable the pull-down gesture that reloads the current directory",
            icon = Icons.Rounded.Refresh,
            switchState = prefs.disablePullDownToRefresh,
            onSwitchChange = { prefs.disablePullDownToRefresh = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Disable navigation gestures",
            supportingText = "Turn off swipe shortcuts in the file list and tab bar",
            icon = Icons.Rounded.Gesture,
            switchState = prefs.disableNavigationGestures,
            onSwitchChange = { prefs.disableNavigationGestures = it }
        )

        val searchQuery = LocalPreferenceSearchQuery.current.trim()
        if (!prefs.disableNavigationGestures &&
            (searchQuery.isEmpty() || matchesPreferenceQuery(searchQuery, "Gesture Sensitivity", "gesture", "sensitivity", "swipe", "tabs", "new tab"))
        ) {
            PreferenceDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Gesture Sensitivity (${prefs.gestureSensitivityPercent}%)",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = "Lower values require longer, more deliberate swipes for switching tabs, opening new tabs, drawer edge swipe, categories, and closing tabs",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Slider(
                    value = prefs.gestureSensitivityPercent.toFloat(),
                    onValueChange = {
                        prefs.gestureSensitivityPercent =
                            com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity.roundPercent(it)
                    },
                    valueRange = com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity.MIN_PERCENT.toFloat()..
                        com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity.MAX_PERCENT.toFloat()
                )
            }
        }

        if (!prefs.disableNavigationGestures &&
            (searchQuery.isEmpty() || matchesPreferenceQuery(searchQuery, "Middle Swipe Area Width", "swipe", "sub-categories"))
        ) {
            PreferenceDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Middle Swipe Area Width (${prefs.middleSwipeZoneWidthPercent}%)",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = "Center zone swipes between sub-categories; left and right zones swipe between main tabs",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Slider(
                    value = prefs.middleSwipeZoneWidthPercent.toFloat(),
                    onValueChange = { prefs.middleSwipeZoneWidthPercent = it.toInt().coerceIn(20, 70) },
                    valueRange = 20f..70f
                )
            }
        }

        PreferenceDivider()

        PreferenceItem(
            label = "Disable spring / bounce effect",
            supportingText = "Remove elastic overscroll bounce from file lists and pull-to-refresh",
            icon = Icons.Rounded.SwipeVertical,
            switchState = prefs.disableSpringEffect,
            onSwitchChange = { prefs.disableSpringEffect = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.auto_open_system_files_restricted),
            supportingText = stringResource(R.string.auto_open_system_files_restricted_desc),
            icon = Icons.AutoMirrored.Rounded.OpenInNew,
            switchState = prefs.autoOpenSystemFilesForRestrictedFolders,
            onSwitchChange = { prefs.autoOpenSystemFilesForRestrictedFolders = it }
        )

        PreferenceDivider()

        val tabCloseTargetChoices = listOf(
            "Switch to left-adjacent tab",
            "Switch to most recently used tab",
            "Return to Home tab"
        )
        PreferenceItem(
            label = "After closing a tab",
            supportingText = tabCloseTargetChoices.getOrElse(prefs.tabCloseTarget) { tabCloseTargetChoices[0] },
            icon = Icons.Rounded.FlipToBack,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = "After closing a tab",
                    description = "Choose which tab becomes active when you close the currently open tab",
                    choices = tabCloseTargetChoices,
                    selectedChoice = prefs.tabCloseTarget.coerceIn(0, tabCloseTargetChoices.lastIndex),
                    onSelect = { prefs.tabCloseTarget = it }
                )
            }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.skip_home_when_tab_closed),
            supportingText = "When you press Back at the start of a tab's history, don't replace the tab with a Home tab. Back then closes the tab (if \"Back navigation to close tabs\" is on) or leaves the app. The tab close button is not affected.",
            icon = Icons.Rounded.Home,
            switchState = prefs.skipHomeWhenTabClosed,
            onSwitchChange = { prefs.skipHomeWhenTabClosed = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.close_tab_on_back_nav),
            supportingText = "Close the current tab when pressing Back at the root of its navigation history",
            icon = Icons.Rounded.FlipToBack,
            switchState = prefs.closeTabOnBackPress,
            onSwitchChange = { prefs.closeTabOnBackPress = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.remember_last_session),
            supportingText = stringResource(R.string.remember_last_session_desc),
            icon = Icons.Rounded.Restore,
            switchState = prefs.rememberLastSession,
            onSwitchChange = { prefs.rememberLastSession = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.confirm_before_exit),
            supportingText = "Prompt for confirmation before closing Prism when pressing Back on the final tab",
            icon = Icons.Rounded.Warning,
            switchState = prefs.confirmBeforeAppClose,
            onSwitchChange = { prefs.confirmBeforeAppClose = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Position search bar at bottom",
            supportingText = "Display the search input bar at the bottom of the Search screen for easier one-handed reach",
            icon = Icons.Rounded.FindReplace,
            switchState = prefs.searchAtBottom,
            onSwitchChange = { prefs.searchAtBottom = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Use OCR in content & AI search",
            supportingText = "Extract text from images and scanned PDFs during In Content and AI search. Results are cached, but the first scan can be slow on folders with many images or PDFs.",
            icon = Icons.Rounded.ImageSearch,
            switchState = prefs.ocrInContentSearch,
            onSwitchChange = { prefs.ocrInContentSearch = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.use_builtin_viewers),
            supportingText = stringResource(R.string.use_builtin_viewers_desc),
            icon = Icons.Rounded.OpenInBrowser,
            switchState = prefs.useBuiltInViewer,
            onSwitchChange = { prefs.useBuiltInViewer = it }
        )

        PreferenceDivider()

        val pdfRetentionPresets = listOf(
            0 to "Disabled (don't keep)",
            1 to "1 hour",
            6 to "6 hours",
            24 to "24 hours (1 day)",
            72 to "3 days",
            168 to "7 days",
            720 to "30 days",
            -1 to "Forever (until cache cleared)"
        )
        var showCustomPdfRetentionDialog by remember { mutableStateOf(false) }
        val currentPdfRetention = prefs.pdfClosedTabHistoryRetentionHours
        val currentPdfRetentionLabel = pdfRetentionPresets.firstOrNull { it.first == currentPdfRetention }?.second
            ?: "$currentPdfRetention hours (custom)"

        if (showCustomPdfRetentionDialog) {
            var hoursInput by remember(currentPdfRetention) {
                mutableStateOf(if (currentPdfRetention > 0) currentPdfRetention.toString() else "24")
            }
            AlertDialog(
                onDismissRequest = { showCustomPdfRetentionDialog = false },
                title = { Text("Custom retention (hours)") },
                text = {
                    OutlinedTextField(
                        value = hoursInput,
                        onValueChange = { s -> hoursInput = s.filter { it.isDigit() }.take(5) },
                        label = { Text("Hours to keep closed PDF tabs") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val parsed = hoursInput.toIntOrNull()?.coerceAtLeast(1) ?: return@TextButton
                            prefs.pdfClosedTabHistoryRetentionHours = parsed
                            com.techflyers.compose.file.explorer.screen.viewer.pdf.PdfDocumentSessionManager.pruneExpiredHistory(context)
                            showCustomPdfRetentionDialog = false
                        }
                    ) { Text(stringResource(R.string.apply)) }
                },
                dismissButton = {
                    TextButton(onClick = { showCustomPdfRetentionDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }

        PreferenceItem(
            label = "Closed PDF tab history retention",
            supportingText = "Stored in app cache • $currentPdfRetentionLabel",
            icon = Icons.Rounded.History,
            onClick = {
                val choices = pdfRetentionPresets.map { it.second } + "Custom hours…"
                val selectedIdx = pdfRetentionPresets.indexOfFirst { it.first == currentPdfRetention }
                    .let { if (it >= 0) it else pdfRetentionPresets.size }
                prefs.singleChoiceDialog.show(
                    title = "Closed PDF tab history retention",
                    description = "Choose how long recently closed PDF and Office document tabs remain cached before expiring",
                    choices = choices,
                    selectedChoice = selectedIdx,
                    onSelect = { idx ->
                        if (idx == pdfRetentionPresets.size) {
                            showCustomPdfRetentionDialog = true
                        } else {
                            prefs.pdfClosedTabHistoryRetentionHours = pdfRetentionPresets[idx].first
                            com.techflyers.compose.file.explorer.screen.viewer.pdf.PdfDocumentSessionManager.pruneExpiredHistory(context)
                        }
                    }
                )
            }
        )

        PreferenceDivider()

        // Document Viewer / LibreOffice Engine Preferences
        val installer = remember(context) { OfficeEngine.installer(context) }
        val engineState by installer.state.collectAsState()
        var currentEngineModeOrd by remember {
            mutableIntStateOf(OfficeEngine.getEngineMode(context).ordinal)
        }
        var showResetEngineConfirm by remember { mutableStateOf(false) }

        val engineModeChoices = listOf(
            "Ask on demand (use LibreOffice when installed)",
            "Prefer LibreOffice Engine (high fidelity)",
            "Always use Built-in Viewer (fast fallback)"
        )

        PreferenceItem(
            label = "Default Office Document Engine",
            supportingText = engineModeChoices.getOrElse(currentEngineModeOrd) { engineModeChoices[0] },
            icon = Icons.Rounded.Description,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = "Default Office Document Engine",
                    description = "Choose which rendering engine to use when opening Office documents (.docx, .pptx, .xlsx, .doc, .ppt, .xls)",
                    choices = engineModeChoices,
                    selectedChoice = currentEngineModeOrd,
                    onSelect = { selected ->
                        currentEngineModeOrd = selected
                        val mode = OfficeEngineMode.entries.getOrElse(selected) { OfficeEngineMode.ASK }
                        OfficeEngine.setEngineMode(context, mode)
                    }
                )
            }
        )

        PreferenceDivider()

        if (!BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) {
            var showOfficePluginDialog by remember { mutableStateOf(false) }
            PreferenceItem(
                label = "LibreOffice Document Engine",
                supportingText = "Available as the separate Prism Office Plugin on ${HostPluginRegistry.distribution.storeDisplayName}",
                icon = Icons.Rounded.Extension,
                onClick = { showOfficePluginDialog = true }
            )
            if (showOfficePluginDialog) {
                PluginInstallDialog(
                    plugin = PrismPlugin.OFFICE,
                    icon = Icons.Rounded.Description,
                    onDismiss = { showOfficePluginDialog = false }
                )
            }
        } else {
            val engineStatusText = when (val st = engineState) {
                is OfficeEngineState.Installed ->
                    "Installed (v${st.version} • ${st.sizeBytes.toFormattedSize()}) — Tap to reset or remove"
                is OfficeEngineState.Downloading -> {
                    val pct = if (st.total > 0) ((st.downloaded * 100) / st.total).toInt() else 0
                    if (st.waitingForNetwork) "Waiting for network… (Tap to cancel/reset)"
                    else "Downloading ($pct%) — Tap to cancel/reset"
                }
                is OfficeEngineState.Installing ->
                    "Installing engine… (Tap to cancel/reset)"
                is OfficeEngineState.Failed ->
                    "Failed: ${st.message} — Tap to reset or retry"
                is OfficeEngineState.Unsupported ->
                    "Not supported on this device architecture"
                else ->
                    "Not installed — Tap to download (~45 MB) or reset state"
            }

            PreferenceItem(
                label = "LibreOffice Document Engine",
                supportingText = engineStatusText,
                icon = if (engineState is OfficeEngineState.NotInstalled) Icons.Rounded.CloudDownload else Icons.Rounded.Build,
                onClick = {
                    when (engineState) {
                        is OfficeEngineState.NotInstalled, is OfficeEngineState.Failed -> {
                            installer.install()
                            globalClass.showMsg("Started LibreOffice engine download")
                        }
                        else -> {
                            showResetEngineConfirm = true
                        }
                    }
                }
            )

            PreferenceDivider()

            PreferenceItem(
                label = "Reset LibreOffice Engine",
                supportingText = "Cancel stuck downloads, clear cached engine files, and restore the viewer prompt",
                icon = Icons.Rounded.RestartAlt,
                onClick = { showResetEngineConfirm = true }
            )

            if (showResetEngineConfirm) {
                AlertDialog(
                    onDismissRequest = { showResetEngineConfirm = false },
                    title = { Text("Reset LibreOffice Engine?") },
                    text = {
                        Text(
                            "This will cancel any active or stuck LibreOffice download, remove partial or installed engine files and conversion cache, and restore the prompt to choose between LibreOffice and the built-in viewer."
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showResetEngineConfirm = false
                                OfficeEngine.resetEngine(context)
                                globalClass.showMsg("LibreOffice engine reset successfully")
                            }
                        ) {
                            Text("Reset", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showResetEngineConfirm = false }) {
                            Text(stringResource(android.R.string.cancel))
                        }
                    }
                )
            }
        }

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.auto_hide_video_controls),
            supportingText = stringResource(R.string.auto_hide_video_controls_summary),
            icon = Icons.Rounded.SmartDisplay,
            switchState = prefs.autoHideVideoControls,
            onSwitchChange = { prefs.autoHideVideoControls = it }
        )

        PreferenceDivider()

        val lifecycleOwner = LocalLifecycleOwner.current
        var hasWriteSettings by remember {
            mutableStateOf(runCatching { Settings.System.canWrite(context) }.getOrDefault(false))
        }
        DisposableEffect(lifecycleOwner, context) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    hasWriteSettings = runCatching { Settings.System.canWrite(context) }.getOrDefault(false)
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
        PreferenceItem(
            label = "Control system brightness",
            supportingText = if (prefs.useSystemBrightness && !hasWriteSettings) {
                "Permission needed — toggle off/on or grant 'Modify system settings' for full system max brightness"
            } else {
                "Image & video brightness swipes adjust system brightness directly so peak/Extra Brightness applies"
            },
            icon = Icons.Rounded.SettingsBrightness,
            switchState = prefs.useSystemBrightness,
            onSwitchChange = { enabled ->
                prefs.useSystemBrightness = enabled
                if (enabled && !Settings.System.canWrite(context)) {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    }.onFailure {
                        globalClass.showMsg("Could not open Modify system settings")
                    }
                }
            }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.autoplay_media_queue),
            supportingText = stringResource(R.string.autoplay_media_queue_desc),
            icon = Icons.Rounded.PlayArrow,
            switchState = prefs.mediaQueueAutoplay,
            onSwitchChange = { prefs.mediaQueueAutoplay = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.resume_video_playback),
            supportingText = stringResource(R.string.resume_video_playback_desc),
            icon = Icons.Rounded.PlayArrow,
            switchState = prefs.resumeVideoPlayback,
            onSwitchChange = { prefs.resumeVideoPlayback = it }
        )

        PreferenceDivider()

        val orientationModes = ViewerOrientationMode.entries
        val orientationLabels = orientationModes.map { it.label }
        val currentVideoOrientIdx = orientationModes.indexOfFirst { it.value == prefs.videoPlayerOrientationMode }.coerceAtLeast(0)
        PreferenceItem(
            label = "Video player orientation",
            supportingText = orientationLabels[currentVideoOrientIdx],
            icon = Icons.Rounded.SmartDisplay,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = "Video player orientation",
                    description = "Override rotation behavior for the video player independently from the rest of the app.",
                    choices = orientationLabels,
                    selectedChoice = currentVideoOrientIdx,
                    onSelect = { idx ->
                        prefs.videoPlayerOrientationMode = orientationModes[idx].value
                    }
                )
            }
        )

        PreferenceDivider()

        val currentImageOrientIdx = orientationModes.indexOfFirst { it.value == prefs.imageViewerOrientationMode }.coerceAtLeast(0)
        PreferenceItem(
            label = "Image viewer orientation",
            supportingText = orientationLabels[currentImageOrientIdx],
            icon = Icons.Rounded.ViewInAr,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = "Image viewer orientation",
                    description = "Override rotation behavior for the image viewer independently from the rest of the app.",
                    choices = orientationLabels,
                    selectedChoice = currentImageOrientIdx,
                    onSelect = { idx ->
                        prefs.imageViewerOrientationMode = orientationModes[idx].value
                    }
                )
            }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Image viewer edge-tap navigation",
            supportingText = "Tap left or right 20% edge to navigate previous/next image; center toggles controls",
            icon = Icons.AutoMirrored.Rounded.OpenInNew,
            switchState = prefs.imageViewerEdgeTapNavigation,
            onSwitchChange = { prefs.imageViewerEdgeTapNavigation = it }
        )

        PreferenceDivider()

        val decoderChoices = listOf(
            "Auto (Hardware first, fallback to LibVLC on error)",
            "LibVLC (Software / broad codec priority)",
            "Hardware (MediaCodec / GPU only)"
        )
        val currentDecoderIdx = prefs.videoDecoderMode.coerceIn(0, decoderChoices.lastIndex)

        PreferenceItem(
            label = "Media Decoder Mode",
            supportingText = decoderChoices[currentDecoderIdx],
            icon = Icons.Rounded.VideoFile,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = "Media Decoder Mode",
                    description = "Auto starts with Hardware (MediaCodec) for high performance and power efficiency, and falls back to LibVLC when a codec or container is unsupported.",
                    choices = decoderChoices,
                    selectedChoice = currentDecoderIdx,
                    onSelect = { idx ->
                        prefs.videoDecoderMode = VideoDecoderMode.fromOrdinal(idx).ordinal
                    }
                )
            }
        )

        PreferenceDivider()

        OnDemandEnginePreferenceItem(
            controller = VlcEngine,
            label = if (BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) "LibVLC Engine (On-Demand)" else "LibVLC Engine (Plugin)",
            notInstalledDescription = { estMb ->
                if (BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) {
                    "Software decoder (~${String.format("%.1f MB", estMb)}) for unsupported HW codecs • Tap to download"
                } else {
                    "Software decoder for unsupported HW codecs • Available as companion plugin on ${HostPluginRegistry.distribution.storeDisplayName}"
                }
            },
            removeDialogTitle = "Remove LibVLC Engine?",
            removeDialogMessage = "Removes downloaded LibVLC native libraries from app storage. Hardware Media3 playback remains intact.",
            icon = Icons.Rounded.VideoSettings,
            companionPlugin = if (BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) null else PrismPlugin.VLC,
            installDialogContent = { onClose ->
                LibVlcDownloadDialog(onInstalledReady = onClose, onDismiss = onClose)
            }
        )

        PreferenceDivider()

        val vlcPolicyChoices = listOf(
            "Ask to download / switch when HW decoder errors",
            "Auto-switch to LibVLC when installed",
            "Manual only"
        )
        val currentVlcPolicy = prefs.libVlcFallbackPolicy.coerceIn(0, vlcPolicyChoices.lastIndex)
        PreferenceItem(
            label = "LibVLC on HW Decoder Error",
            supportingText = vlcPolicyChoices[currentVlcPolicy],
            icon = Icons.Rounded.VideoSettings,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = "LibVLC on HW Decoder Error",
                    description = "Choose what Prism does when MediaCodec hardware decoding errors on audio or video.",
                    choices = vlcPolicyChoices,
                    selectedChoice = currentVlcPolicy,
                    onSelect = { idx -> prefs.libVlcFallbackPolicy = idx }
                )
            }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Filament 3D Engine (Bundled)",
            supportingText = "Built-in PBR 3D renderer v${FilamentEngine.VERSION} for GLB, glTF, OBJ, STL, PLY, 3MF",
            icon = Icons.Rounded.ViewInAr,
            onClick = {}
        )

        PreferenceDivider()

        OnDemandEnginePreferenceItem(
            controller = TectonicEngine,
            label = if (BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) "Tectonic LaTeX Engine (On-Demand)" else "Tectonic LaTeX Engine (Plugin)",
            notInstalledDescription = { estMb ->
                if (BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) {
                    "Offline LaTeX to PDF compiler (~${String.format("%.1f MB", estMb)}) • Tap to download"
                } else {
                    "Offline LaTeX to PDF compiler • Available as companion plugin on ${HostPluginRegistry.distribution.storeDisplayName}"
                }
            },
            removeDialogTitle = "Remove Tectonic LaTeX Engine?",
            removeDialogMessage = "Removes the downloaded Tectonic binary from app storage. Previously cached LaTeX packages remain available if you re-download Tectonic later.",
            icon = Icons.Rounded.Functions,
            companionPlugin = if (BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) null else PrismPlugin.LATEX,
            installDialogContent = { onClose ->
                TectonicDownloadDialog(onInstalledReady = onClose, onDismiss = onClose)
            }
        )

        PreferenceDivider()

        val imageEngineChoices = listOf(
            "Auto (Built-in first, fallback to ImageMagick SW on error)",
            "ImageMagick (Software / broad format priority)",
            "Built-in (Android Bitmap / Coil only)"
        )
        val currentImageModeIdx = prefs.imageDecoderMode.coerceIn(0, imageEngineChoices.lastIndex)

        PreferenceItem(
            label = "Image Viewer & Editor Engine",
            supportingText = imageEngineChoices[currentImageModeIdx],
            icon = Icons.Rounded.AutoFixHigh,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = "Image Viewer & Editor Engine",
                    description = "Auto uses Android's hardware/built-in decoders for speed and falls back to ImageMagick (libMagickWand) for unsupported formats like PSD, XCF, TIFF, TGA, DDS, JP2, QOI, PCX, and HDR.",
                    choices = imageEngineChoices,
                    selectedChoice = currentImageModeIdx,
                    onSelect = { idx ->
                        prefs.imageDecoderMode = ImageDecoderMode.fromOrdinal(idx).ordinal
                    }
                )
            }
        )

        PreferenceDivider()

        OnDemandEnginePreferenceItem(
            controller = MagickEngine,
            label = if (BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) "ImageMagick Engine (On-Demand)" else "ImageMagick Engine (Plugin)",
            notInstalledDescription = { estMb ->
                if (BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) {
                    "Software image decoder & editor (~${String.format("%.1f MB", estMb)}) for PSD, XCF, TIFF, TGA, DDS, JP2, QOI, PCX • Tap to download"
                } else {
                    "Software image decoder & editor for PSD, XCF, TIFF, TGA, DDS, JP2, QOI, PCX • Available as companion plugin on ${HostPluginRegistry.distribution.storeDisplayName}"
                }
            },
            removeDialogTitle = "Remove ImageMagick Engine?",
            removeDialogMessage = "Removes downloaded ImageMagick (libMagickWand) native libraries from app storage. Built-in Android image viewing and editing remain intact.",
            icon = Icons.Rounded.AutoFixHigh,
            companionPlugin = if (BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) null else PrismPlugin.MAGICK,
            installDialogContent = { onClose ->
                MagickDownloadDialog(onInstalledReady = onClose, onDismiss = onClose)
            }
        )

        PreferenceDivider()

        val magickPolicyChoices = listOf(
            "Ask to download / switch when built-in fails",
            "Auto-switch to ImageMagick when installed",
            "Manual only"
        )
        val currentMagickPolicy = prefs.magickFallbackPolicy.coerceIn(0, magickPolicyChoices.lastIndex)
        PreferenceItem(
            label = "ImageMagick on Decode/Save Error",
            supportingText = magickPolicyChoices[currentMagickPolicy],
            icon = Icons.Rounded.AutoFixHigh,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = "ImageMagick on Decode/Save Error",
                    description = "Choose what Prism does when built-in Bitmap/Coil decoding or saving fails on an image.",
                    choices = magickPolicyChoices,
                    selectedChoice = currentMagickPolicy,
                    onSelect = { idx -> prefs.magickFallbackPolicy = idx }
                )
            }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "ImageMagick folder thumbnails",
            supportingText = when {
                prefs.imageDecoderMode == ImageDecoderMode.BUILTIN.ordinal ->
                    "Inactive while Image Engine is set to Built-in only"
                prefs.imageDecoderMode != ImageDecoderMode.MAGICK.ordinal && prefs.magickFallbackPolicy == 2 ->
                    "Inactive while fallback policy is set to Manual only"
                else ->
                    "Preview verified specialty formats (PSD, TIFF, XCF, TGA, DDS, HDR, QOI, PNM, ICO) in file lists when ImageMagick is installed"
            },
            icon = Icons.Rounded.AutoFixHigh,
            switchState = prefs.magickThumbnailPreviews,
            onSwitchChange = { prefs.magickThumbnailPreviews = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.disable_magika_ext_override),
            supportingText = stringResource(R.string.disable_magika_ext_override_desc),
            icon = Icons.Rounded.FindReplace,
            switchState = prefs.disableMagikaExtOverride,
            onSwitchChange = { prefs.disableMagikaExtOverride = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.hide_root_storage),
            supportingText = stringResource(R.string.hide_root_storage_desc),
            icon = Icons.Rounded.Storage,
            switchState = prefs.hideRootStorage,
            onSwitchChange = { prefs.hideRootStorage = it }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Disable key for offline web sharing",
            supportingText = "Allow Local Wi-Fi web sharing without requiring an access key in the URL",
            icon = Icons.Rounded.VpnKey,
            switchState = prefs.disableKeyForOfflineWebSharing,
            onSwitchChange = { prefs.disableKeyForOfflineWebSharing = it }
        )

        PreferenceDivider()

        val showApiKeyDialogState = remember { mutableStateOf(false) }

        PreferenceItem(
            label = "Convertio API Key",
            supportingText = if (prefs.convertioApiKey.isBlank()) "Configure API key for online document and PDF conversion" else "Key configured: " + "•".repeat(prefs.convertioApiKey.length.coerceAtMost(8)),
            icon = Icons.Rounded.VpnKey,
            onClick = { showApiKeyDialogState.value = true }
        )

        if (showApiKeyDialogState.value) {
            com.techflyers.compose.file.explorer.common.ConvertioApiKeyDialog(
                onDismiss = { showApiKeyDialogState.value = false },
                onConfirm = { key ->
                    prefs.convertioApiKey = key
                    showApiKeyDialogState.value = false
                }
            )
        }

        PreferenceDivider()

        CompanionPluginsPreferenceSection()
    }
}

@Composable
private fun CompanionPluginsPreferenceSection() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var selectedPlugin by remember { mutableStateOf<PrismPlugin?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                HostPluginRegistry.invalidateCache()
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val pluginIcons = remember {
        mapOf(
            PrismPlugin.LATEX to Icons.Rounded.Functions,
            PrismPlugin.MAGICK to Icons.Rounded.AutoFixHigh,
            PrismPlugin.VLC to Icons.Rounded.VideoSettings,
            PrismPlugin.OFFICE to Icons.Rounded.Description
        )
    }

    PrismPlugin.entries.forEachIndexed { index, plugin ->
        if (index > 0) PreferenceDivider()
        val installState = remember(plugin, refreshTick) {
            HostPluginRegistry.inspect(context, plugin)
        }
        val statusText = when (installState) {
            HostPluginRegistry.PluginInstallState.NotInstalled ->
                "Not installed • Tap to get on ${HostPluginRegistry.distribution.storeDisplayName}"
            is HostPluginRegistry.PluginInstallState.InstalledTrusted -> {
                val badge = if (installState.viaUserConsent) "Trusted by you" else "Verified"
                "Installed v${installState.versionName} ($badge) • Tap to manage"
            }
            is HostPluginRegistry.PluginInstallState.NeedsUserConsent ->
                "Installed v${installState.versionName} • Tap to review certificate"
            is HostPluginRegistry.PluginInstallState.Untrusted ->
                "Signature verification failed • Tap to manage"
        }
        PreferenceItem(
            label = plugin.displayName,
            supportingText = statusText,
            icon = pluginIcons[plugin] ?: Icons.Rounded.Extension,
            onClick = { selectedPlugin = plugin }
        )
    }

    val activePlugin = selectedPlugin
    if (activePlugin != null) {
        PluginInstallDialog(
            plugin = activePlugin,
            icon = pluginIcons[activePlugin] ?: Icons.Rounded.Extension,
            onPluginReady = { refreshTick++ },
            onDismiss = {
                selectedPlugin = null
                refreshTick++
            }
        )
    }
}


@Composable
private fun OnDemandEnginePreferenceItem(
    controller: OnDemandEngineController,
    label: String,
    notInstalledDescription: (Float) -> String,
    removeDialogTitle: String,
    removeDialogMessage: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    companionPlugin: PrismPlugin? = null,
    installDialogContent: @Composable (onClose: () -> Unit) -> Unit
) {
    val ctx = LocalContext.current
    val state by controller.state.collectAsState()
    var showInstallDialog by remember { mutableStateOf(false) }
    var showUninstallDialog by remember { mutableStateOf(false) }
    var pluginRefreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        controller.refreshState(ctx)
    }

    val supporting = if (companionPlugin != null) {
        val pluginState = remember(companionPlugin, pluginRefreshTick) {
            HostPluginRegistry.inspect(ctx, companionPlugin)
        }
        when (pluginState) {
            HostPluginRegistry.PluginInstallState.NotInstalled ->
                notInstalledDescription(0f)
            is HostPluginRegistry.PluginInstallState.InstalledTrusted -> {
                val badge = if (pluginState.viaUserConsent) "Trusted by you" else "Verified"
                "Companion plugin v${pluginState.versionName} ($badge) • Tap to manage"
            }
            is HostPluginRegistry.PluginInstallState.NeedsUserConsent ->
                "Companion plugin v${pluginState.versionName} • Tap to review certificate"
            is HostPluginRegistry.PluginInstallState.Untrusted ->
                "Signature verification failed • Tap to manage"
        }
    } else {
        when (val st = state) {
            is OnDemandEngineState.Installed ->
                "Installed v${st.version} (${st.abi}, ${st.sizeBytes.toFormattedSize()}) • Tap to remove"
            is OnDemandEngineState.Downloading ->
                st.statusLabel ?: "Downloading $label…"
            is OnDemandEngineState.Installing ->
                st.statusLabel ?: "Installing $label…"
            is OnDemandEngineState.Failed ->
                "Download failed: ${st.message}"
            is OnDemandEngineState.Unsupported ->
                st.reason
            is OnDemandEngineState.NotInstalled ->
                notInstalledDescription(controller.estimatedDownloadBytes() / (1024f * 1024f))
        }
    }

    PreferenceItem(
        label = label,
        supportingText = supporting,
        icon = icon,
        onClick = {
            if (companionPlugin == null && state is OnDemandEngineState.Installed) {
                showUninstallDialog = true
            } else {
                showInstallDialog = true
            }
        }
    )

    if (showInstallDialog) {
        installDialogContent {
            showInstallDialog = false
            pluginRefreshTick++
        }
    }

    if (showUninstallDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showUninstallDialog = false },
            title = { androidx.compose.material3.Text(removeDialogTitle) },
            text = { androidx.compose.material3.Text(removeDialogMessage) },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        controller.uninstall(ctx)
                        showUninstallDialog = false
                    }
                ) {
                    androidx.compose.material3.Text("Remove")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showUninstallDialog = false }
                ) {
                    androidx.compose.material3.Text("Cancel")
                }
            }
        )
    }
}
