package com.techflyers.compose.file.explorer.screen.main

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.base.BaseActivity
import com.techflyers.compose.file.explorer.common.isNot
import com.techflyers.compose.file.explorer.common.showMsg
import com.techflyers.compose.file.explorer.common.toJson
import com.techflyers.compose.file.explorer.common.ui.LocalAdaptiveLayout
import com.techflyers.compose.file.explorer.common.ui.ProvideAdaptiveLayout
import com.techflyers.compose.file.explorer.common.ui.SafeSurface
import com.techflyers.compose.file.explorer.screen.main.tab.Tab
import com.techflyers.compose.file.explorer.screen.main.tab.apps.AppsTab
import com.techflyers.compose.file.explorer.screen.main.ui.LargeScreenMainLayout
import com.techflyers.compose.file.explorer.screen.main.tab.apps.ui.AppsTabContentView
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.FilesTabContentView
import com.techflyers.compose.file.explorer.screen.main.tab.home.HomeTab
import com.techflyers.compose.file.explorer.screen.main.tab.home.ui.HomeTabContentView
import com.techflyers.compose.file.explorer.screen.main.ui.AppInfoDialog
import com.techflyers.compose.file.explorer.screen.main.ui.JumpToPathDialog
import com.techflyers.compose.file.explorer.screen.main.ui.OnboardingScreen
import com.techflyers.compose.file.explorer.screen.main.ui.SaveTextEditorFilesDialog
import com.techflyers.compose.file.explorer.screen.main.ui.StartupTabsSettingsScreen
import com.techflyers.compose.file.explorer.screen.main.ui.TabLayout
import com.techflyers.compose.file.explorer.screen.main.ui.Toolbar
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import com.techflyers.compose.file.explorer.screen.main.ui.NFileDrawerContent
import com.techflyers.compose.file.explorer.screen.main.tab.nfile_tools.*
import com.techflyers.compose.file.explorer.screen.main.tab.nfile_tools.ui.*
import com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager
import com.techflyers.compose.file.explorer.usb.UsbOtgManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange


class MainActivity : BaseActivity() {
    companion object {
        /** Extra used by the Quick Settings tiles to open a tool tab. */
        const val EXTRA_OPEN_TOOL = "open_tool"
        const val TOOL_FTP = "ftp"
        const val TOOL_WEB_SHARE = "web_share"
        /** Extras used by launcher icon shortcuts for viewers. */
        const val EXTRA_OPEN_VIEWERS_HUB = "open_viewers_hub"
        const val EXTRA_OPEN_VIEWER_ID = "open_viewer_id"
    }

    private val HOME_SCREEN_SHORTCUT_EXTRA_KEY = "filePath"
    private var isRestoringFromSavedState = false
    private val showViewersHubSheet = mutableStateOf(false)
    private val showFavoriteViewersDialog = mutableStateOf(false)
    private val pendingShortcutViewer = mutableStateOf<com.techflyers.compose.file.explorer.screen.viewer.ViewerShortcutItem?>(null)
    private val pendingPickerViewer = mutableStateOf<com.techflyers.compose.file.explorer.screen.viewer.ViewerShortcutItem?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isRestoringFromSavedState = savedInstanceState != null
        globalClass.logger.recordBreadcrumb("MainActivity", "onCreate start restoring=$isRestoringFromSavedState")
        enableEdgeToEdge()
        // Initialize Shizuku access manager (registers binder listeners)
        try {
            ShizukuManager.initialize()
        } catch (t: Throwable) {
            globalClass.logger.logError(t)
            globalClass.logger.recordBreadcrumb("MainActivity", "ShizukuManager.initialize threw ${t::class.java.simpleName}: ${t.message}")
        }
        // Initialize USB OTG Mass Storage & NTFS/exFAT/FAT32 receiver
        try {
            UsbOtgManager.ensureInitialized(this)
        } catch (t: Throwable) {
            globalClass.logger.logError(t)
            globalClass.logger.recordBreadcrumb("MainActivity", "UsbOtgManager.ensureInitialized threw ${t::class.java.simpleName}: ${t.message}")
        }
        checkPermissions()
        globalClass.logger.recordBreadcrumb("MainActivity", "onCreate end")
    }

    override fun onPermissionGranted() {
        globalClass.logger.recordBreadcrumb("MainActivity", "onPermissionGranted")
        setContent {
            FileExplorerTheme {
                SafeSurface {
                    // Show onboarding carousel on first install; never again after that.
                    var onboardingDone by remember {
                        mutableStateOf(globalClass.preferencesManager.hasShownOnboarding)
                    }

                    if (!onboardingDone) {
                        OnboardingScreen(
                            onFinish = {
                                globalClass.logger.recordBreadcrumb("MainActivity", "onboarding finished")
                                globalClass.preferencesManager.hasShownOnboarding = true
                                onboardingDone = true
                            }
                        )
                        return@SafeSurface
                    }

                    var showBatteryPrompt by remember { mutableStateOf(false) }
                    LaunchedEffect(onboardingDone) {
                        // Check the real state every launch: an update or reinstall can turn optimization back on (#130).
                        if (onboardingDone && !globalClass.preferencesManager.batteryOptimizationReminderDeclined) {
                            globalClass.logger.recordBreadcrumb("MainActivity", "checking battery optimization status")
                            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                            val ignoring = try {
                                pm?.isIgnoringBatteryOptimizations(packageName) == true
                            } catch (t: Throwable) {
                                globalClass.logger.recordBreadcrumb("MainActivity", "battery opt check threw ${t::class.java.simpleName}: ${t.message}")
                                true
                            }
                            showBatteryPrompt = !ignoring
                            globalClass.logger.recordBreadcrumb("MainActivity", "showBatteryPrompt=$showBatteryPrompt")
                        }
                    }
                    if (showBatteryPrompt) {
                        AlertDialog(
                            onDismissRequest = { showBatteryPrompt = false },
                            title = { Text("Battery optimization") },
                            text = { Text("For reliable background file operations, you can allow the app to ignore battery optimizations. This is optional.") },
                            confirmButton = {
                                TextButton(onClick = {
                                    showBatteryPrompt = false
                                    try {
                                        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                    } catch (_: Exception) {
                                        try {
                                            startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                                        } catch (_: Exception) {
                                            showMsg("Open system Settings → Battery to review optimization for this app.")
                                        }
                                    }
                                }) { Text("Review settings") }
                            },
                            dismissButton = {
                                TextButton(onClick = {
                                    globalClass.preferencesManager.batteryOptimizationReminderDeclined = true
                                    showBatteryPrompt = false
                                }) { Text("Don't remind again") }
                            }
                        )
                    }

                    val coroutineScope = rememberCoroutineScope()
                    val mainActivityManager = globalClass.mainActivityManager
                    val mainActivityState by mainActivityManager.state.collectAsState()
                    ReportDrawnWhen {
                        val tabs = mainActivityState.tabs
                        if (tabs.isEmpty()) return@ReportDrawnWhen false
                        when (val activeTab = tabs.getOrNull(mainActivityState.selectedTabIndex)) {
                            is com.techflyers.compose.file.explorer.screen.main.tab.home.HomeTab ->
                                mainActivityState.storageDevices.isNotEmpty() && !activeTab.isLoadingRecentFiles
                            is com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab ->
                                activeTab.isCreated && !activeTab.isLoading
                            is com.techflyers.compose.file.explorer.screen.main.tab.apps.AppsTab ->
                                activeTab.isCreated && !activeTab.isLoading
                            else -> true
                        }
                    }
                    var backPressedOnce by remember { mutableStateOf(false) }

                    BackHandler {
                        coroutineScope.launch {
                            if (mainActivityManager.canExit()) {
                                if (!globalClass.preferencesManager.confirmBeforeAppClose || backPressedOnce) {
                                    mainActivityManager.clearTabsForExit()
                                    finish()
                                } else {
                                    backPressedOnce = true
                                    showMsg(R.string.press_back_again)
                                    launch {
                                        delay(2000)
                                        backPressedOnce = false
                                    }
                                }
                            }
                        }
                    }

                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                        mainActivityManager.onResume()
                    }

                    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
                        mainActivityManager.onStop()
                    }

                    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
                        mainActivityManager.saveSession()
                    }

                    val shortcutFilePickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
                    ) { uri ->
                        val targetViewer = pendingPickerViewer.value
                        pendingPickerViewer.value = null
                        if (uri != null && targetViewer != null) {
                            runCatching {
                                contentResolver.takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            }
                            com.techflyers.compose.file.explorer.screen.viewer.LauncherViewerShortcuts
                                .launchViewerWithUri(this@MainActivity, targetViewer, uri)
                        }
                    }

                    val activeShortcutViewer = pendingShortcutViewer.value
                    LaunchedEffect(activeShortcutViewer) {
                        if (activeShortcutViewer != null) {
                            if (activeShortcutViewer.canOpenEmpty) {
                                pendingShortcutViewer.value = null
                                com.techflyers.compose.file.explorer.screen.viewer.LauncherViewerShortcuts
                                    .launchViewerWithUri(this@MainActivity, activeShortcutViewer, null)
                            } else {
                                val lastUri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    com.techflyers.compose.file.explorer.screen.viewer.LauncherViewerShortcuts
                                        .resolveValidLastOpenedUri(this@MainActivity, activeShortcutViewer)
                                }
                                if (pendingShortcutViewer.value == activeShortcutViewer) {
                                    pendingShortcutViewer.value = null
                                }
                                if (lastUri != null) {
                                    com.techflyers.compose.file.explorer.screen.viewer.LauncherViewerShortcuts
                                        .launchViewerWithUri(this@MainActivity, activeShortcutViewer, lastUri)
                                } else {
                                    pendingPickerViewer.value = activeShortcutViewer
                                }
                            }
                        }
                    }

                    val activePickerViewer = pendingPickerViewer.value
                    LaunchedEffect(activePickerViewer) {
                        if (activePickerViewer != null) {
                            shortcutFilePickerLauncher.launch(activePickerViewer.pickerMimeTypes)
                        }
                    }

                    if (showViewersHubSheet.value) {
                        com.techflyers.compose.file.explorer.screen.viewer.ui.ViewersHubSheet(
                            onLaunchViewer = { viewer ->
                                pendingShortcutViewer.value = viewer
                            },
                            onPickFileForViewer = { viewer ->
                                pendingPickerViewer.value = viewer
                            },
                            onCustomizeFavorites = {
                                showFavoriteViewersDialog.value = true
                            },
                            onDismiss = { showViewersHubSheet.value = false }
                        )
                    }

                    if (showFavoriteViewersDialog.value) {
                        com.techflyers.compose.file.explorer.screen.viewer.ui.FavoriteViewerShortcutsDialog(
                            onDismiss = { showFavoriteViewersDialog.value = false }
                        )
                    }

                    LaunchedEffect(Unit) {
                        mainActivityManager.checkForUpdate()
                        if (hasIntent()) {
                            handleIntent()
                            if (!isFinishing && mainActivityManager.state.value.tabs.isEmpty()) {
                                mainActivityManager.loadStartupTabs(restoreFromBackgroundKill = isRestoringFromSavedState)
                            }
                        } else {
                            if (mainActivityState.tabs.isEmpty()) {
                                mainActivityManager.loadStartupTabs(restoreFromBackgroundKill = isRestoringFromSavedState)
                            }
                        }
                    }

                    JumpToPathDialog(
                        show = mainActivityState.showJumpToPathDialog,
                        onDismiss = { mainActivityManager.toggleJumpToPathDialog(false) }
                    )

                    AppInfoDialog(
                        show = mainActivityState.showAppInfoDialog,
                        hasNewUpdate = mainActivityState.hasNewUpdate,
                        onDismiss = { mainActivityManager.toggleAppInfoDialog(false) }
                    )

                    SaveTextEditorFilesDialog(
                        show = mainActivityState.showSaveEditorFilesDialog,
                        isSaving = mainActivityState.isSavingFiles,
                        onDismiss = { mainActivityManager.toggleSaveEditorFilesDialog(false) },
                        onIgnore = {
                            mainActivityManager.ignoreTextEditorFiles()
                            finish()
                        },
                        onSave = { mainActivityManager.saveTextEditorFiles { finish() } }
                    )

                    StartupTabsSettingsScreen(mainActivityState.showStartupTabsDialog) {
                        mainActivityManager.toggleStartupTabsDialog(false)
                        globalClass.preferencesManager.startupTabs = it.toJson()
                    }

                    com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ApkPreviewDialog(
                        show = mainActivityState.apkDialogFile != null,
                        apkFile = mainActivityState.apkDialogFile,
                        onDismissRequest = { mainActivityManager.toggleApkDialog(null) }
                    )

                    ProvideAdaptiveLayout {
                        val adaptive = LocalAdaptiveLayout.current
                        if (adaptive.isLargeScreenLandscape) {
                            LargeScreenMainLayout(
                                state = mainActivityState,
                                mainActivityManager = mainActivityManager,
                                singlePaneContent = {
                                    TabsPager(state = mainActivityState)
                                },
                                tabContent = { tab ->
                                    TabContentView(tab)
                                }
                            )
                        } else {
                    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
                    val drawerScope = rememberCoroutineScope()

                    BackHandler(enabled = drawerState.isOpen) {
                        drawerScope.launch {
                            drawerState.close()
                        }
                    }

                    ModalNavigationDrawer(
                        drawerState = drawerState,
                        gesturesEnabled = drawerState.isOpen,
                        drawerContent = {
                            NFileDrawerContent(
                                drawerState = drawerState,
                                onNavigate = {
                                    drawerScope.launch { drawerState.close() }
                                }
                            )
                        }
                    ) {
                        val density = androidx.compose.ui.platform.LocalDensity.current
                        val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
                        val gestureSensitivity = globalClass.preferencesManager.gestureSensitivityPercent
                        val systemGestureLeftPx = androidx.compose.foundation.layout.WindowInsets.systemGestures
                            .getLeft(density as Density, layoutDirection)
                        val systemGestureLeftDp = with(density as Density) { systemGestureLeftPx.toDp().value }
                        val edgeSwipeThresholdPx = with(density as Density) {
                            com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity
                                .drawerEdgeZoneDp(systemGestureLeftDp).dp.toPx()
                        }
                        val openThresholdPx = with(density as Density) {
                            com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity
                                .scaledDistance(
                                    com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity.BASE_DRAWER_OPEN_DP,
                                    gestureSensitivity
                                ).dp.toPx()
                        }
                        val drawerOpenVelocityPx = com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity
                            .scaledVelocity(
                                with(density as Density) {
                                    com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity.BASE_DRAWER_VELOCITY_DP.dp.toPx()
                                },
                                gestureSensitivity
                            )
                        val viewConfiguration = androidx.compose.ui.platform.LocalViewConfiguration.current
                        val isLandscape = LocalConfiguration.current.orientation ==
                            android.content.res.Configuration.ORIENTATION_LANDSCAPE

                        Column(
                            Modifier
                                .fillMaxSize()
                                .pointerInput(
                                    drawerState.isOpen,
                                    globalClass.preferencesManager.disableNavigationGestures,
                                    gestureSensitivity,
                                    edgeSwipeThresholdPx
                                ) {
                                    if (drawerState.isOpen || globalClass.preferencesManager.disableNavigationGestures) {
                                        return@pointerInput
                                    }
                                    awaitEachGesture {
                                        val down = awaitFirstDown(
                                            requireUnconsumed = false,
                                            pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial
                                        )
                                        if (down.position.x > edgeSwipeThresholdPx) return@awaitEachGesture

                                        val velocityTracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                                        velocityTracker.addPosition(down.uptimeMillis, down.position)
                                        var totalX = 0f
                                        var totalY = 0f
                                        var lockedHorizontal = false
                                        var triggeredOpen = false

                                        while (true) {
                                            val event = awaitPointerEvent(
                                                androidx.compose.ui.input.pointer.PointerEventPass.Initial
                                            )
                                            if (event.changes.count { it.pressed } > 1) {
                                                return@awaitEachGesture
                                            }
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                                ?: event.changes.firstOrNull()
                                                ?: break
                                            if (!change.pressed) {
                                                val velX = velocityTracker.calculateVelocity().x
                                                if (lockedHorizontal && !triggeredOpen && (totalX > openThresholdPx || velX > drawerOpenVelocityPx)) {
                                                    drawerScope.launch { drawerState.open() }
                                                }
                                                break
                                            }
                                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                                            val delta = change.positionChange()
                                            totalX += delta.x
                                            totalY += delta.y

                                            if (!lockedHorizontal) {
                                                val absX = kotlin.math.abs(totalX)
                                                val absY = kotlin.math.abs(totalY)
                                                if (absY > viewConfiguration.touchSlop && absY > absX * 1.1f) {
                                                    // Vertical scroll intent: release cleanly without jerking drawer or list.
                                                    return@awaitEachGesture
                                                }
                                                if (totalX < -viewConfiguration.touchSlop) {
                                                    return@awaitEachGesture
                                                }
                                                if (totalX > viewConfiguration.touchSlop && totalX > absY * 1.25f) {
                                                    lockedHorizontal = true
                                                }
                                            }

                                            if (lockedHorizontal) {
                                                event.changes.forEach { it.consume() }
                                                if (!triggeredOpen && totalX > openThresholdPx) {
                                                    triggeredOpen = true
                                                    drawerScope.launch { drawerState.open() }
                                                }
                                            }
                                        }
                                    }
                                }
                        ) {

                            val moveToolbarToBottom =
                                globalClass.preferencesManager.moveToolbarToBottom
                            val moveTabsToBottom =
                                globalClass.preferencesManager.moveTabsToBottom
                            val autoHideToolbars = if (isLandscape) {
                                globalClass.preferencesManager.autoHideToolbarsLandscape
                            } else {
                                globalClass.preferencesManager.autoHideToolbars
                            }

                            // Track scroll direction for auto-hide
                            var toolbarsVisible by remember { mutableStateOf(true) }
                            val autoHideScrollConnection = remember(autoHideToolbars) {
                                object : NestedScrollConnection {
                                    private var accumulatedDelta = 0f
                                    private val threshold = 8f
                                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                                        if (!autoHideToolbars) return Offset.Zero
                                        accumulatedDelta += available.y
                                        if (accumulatedDelta < -threshold) {
                                            toolbarsVisible = false
                                            accumulatedDelta = 0f
                                        } else if (accumulatedDelta > threshold) {
                                            toolbarsVisible = true
                                            accumulatedDelta = 0f
                                        }
                                        return Offset.Zero
                                    }
                                }
                            }

                            // Animation spec for toolbar hide/show
                            val toolbarEnter = slideInVertically(
                                animationSpec = tween(220, easing = FastOutSlowInEasing),
                                initialOffsetY = { -it }
                            )
                            val toolbarExit = slideOutVertically(
                                animationSpec = tween(220, easing = FastOutSlowInEasing),
                                targetOffsetY = { -it }
                            )
                            val tabEnter = slideInVertically(
                                animationSpec = tween(220, easing = FastOutSlowInEasing),
                                initialOffsetY = { -it }
                            )
                            val tabExit = slideOutVertically(
                                animationSpec = tween(220, easing = FastOutSlowInEasing),
                                targetOffsetY = { -it }
                            )
                            val bottomTabEnter = slideInVertically(
                                animationSpec = tween(220, easing = FastOutSlowInEasing),
                                initialOffsetY = { it }
                            )
                            val bottomTabExit = slideOutVertically(
                                animationSpec = tween(220, easing = FastOutSlowInEasing),
                                targetOffsetY = { it }
                            )

                            if (!moveToolbarToBottom) {
                                AnimatedVisibility(
                                    visible = !autoHideToolbars || toolbarsVisible,
                                    enter = toolbarEnter,
                                    exit = toolbarExit
                                ) {
                                    MainToolbarView(
                                        state = mainActivityState,
                                        drawerScope = drawerScope,
                                        drawerState = drawerState
                                    )
                                }
                            }

                            if (!moveTabsToBottom) {
                                AnimatedVisibility(
                                    visible = !autoHideToolbars || toolbarsVisible,
                                    enter = tabEnter,
                                    exit = tabExit
                                ) {
                                    MainTabsView(
                                        state = mainActivityState,
                                        mainActivityManager = mainActivityManager,
                                        isAtBottom = false
                                    )
                                }
                            }

                            TabsPager(
                                state = mainActivityState,
                                extraNestedScrollConnection = autoHideScrollConnection,
                                onOpenDrawer = {
                                    drawerScope.launch { drawerState.open() }
                                }
                            )

                            if (moveTabsToBottom) {
                                AnimatedVisibility(
                                    visible = !autoHideToolbars || toolbarsVisible,
                                    enter = bottomTabEnter,
                                    exit = bottomTabExit
                                ) {
                                    MainTabsView(
                                        state = mainActivityState,
                                        mainActivityManager = mainActivityManager,
                                        isAtBottom = true
                                    )
                                }
                            }

                            if (moveToolbarToBottom) {
                                AnimatedVisibility(
                                    visible = !autoHideToolbars || toolbarsVisible,
                                    enter = bottomTabEnter,
                                    exit = bottomTabExit
                                ) {
                                    MainToolbarView(
                                        state = mainActivityState,
                                        drawerScope = drawerScope,
                                        drawerState = drawerState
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
    }

    @Composable
    private fun MainToolbarView(
        state: MainActivityState,
        drawerScope: kotlinx.coroutines.CoroutineScope,
        drawerState: androidx.compose.material3.DrawerState
    ) {
        if (!globalClass.preferencesManager.hideToolbar) {
            Toolbar(
                title = state.title,
                subtitle = state.subtitle,
                hasNewUpdate = state.hasNewUpdate,
                onToggleAppInfoDialog = {
                    drawerScope.launch { drawerState.open() }
                }
            )
        }
    }

    @Composable
    private fun MainTabsView(
        state: MainActivityState,
        mainActivityManager: MainActivityManager,
        isAtBottom: Boolean
    ) {
        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (!globalClass.preferencesManager.disableTabBar && !isLandscape) {
            TabLayout(
                tabLayoutState = state.tabLayoutState,
                tabs = state.tabs,
                selectedTabIndex = state.selectedTabIndex,
                onReorder = { from, to -> mainActivityManager.reorderTabs(from, to) },
                onAddNewTab = { mainActivityManager.addDefaultOrOverriddenNewTab() },
                isAtBottom = isAtBottom
            )
        }
    }

    @Composable
    fun ColumnScope.TabsPager(
        state: MainActivityState,
        extraNestedScrollConnection: NestedScrollConnection? = null,
        onOpenDrawer: (() -> Unit)? = null
    ) {
        val manager = globalClass.mainActivityManager

        if (state.tabs.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator()
            }
        } else {
            val pagerState = rememberPagerState(initialPage = state.selectedTabIndex) {
                state.tabs.size
            }
            val activeSlotId = state.tabs.getOrNull(state.selectedTabIndex)?.slotId

            LaunchedEffect(state.selectedTabIndex, activeSlotId) {
                if (pagerState.currentPage isNot state.selectedTabIndex) {
                    pagerState.scrollToPage(state.selectedTabIndex)
                }
                if (!globalClass.preferencesManager.disableTabBar) {
                    // Wait one frame so in-place slot replacements (e.g. Home -> Storage) settle their measured width
                    androidx.compose.runtime.withFrameNanos { }
                    val page = state.selectedTabIndex
                    if (page == 0) {
                        state.tabLayoutState.animateScrollToItem(0, 0)
                    } else {
                        val layoutInfo = state.tabLayoutState.layoutInfo
                        val visibleItem = layoutInfo.visibleItemsInfo.find { it.index == page }
                        if (visibleItem == null) {
                            state.tabLayoutState.animateScrollToItem(page, 0)
                        } else {
                            val viewportStart = layoutInfo.viewportStartOffset
                            val viewportEnd = layoutInfo.viewportEndOffset
                            val itemStart = visibleItem.offset
                            val itemEnd = visibleItem.offset + visibleItem.size
                            if (itemStart < viewportStart) {
                                state.tabLayoutState.animateScrollBy((itemStart - viewportStart).toFloat())
                            } else if (itemEnd > viewportEnd) {
                                val scrollDelta = (itemEnd - viewportEnd).toFloat()
                                state.tabLayoutState.animateScrollBy(scrollDelta)
                            }
                        }
                    }
                }
            }

            LaunchedEffect(pagerState.currentPage) {
                snapshotFlow { pagerState.currentPage }.collect { page ->
                    if (page isNot state.selectedTabIndex) {
                        manager.selectTabAt(page, true)
                    }
                    if (!globalClass.preferencesManager.disableTabBar) {
                        if (page == 0) {
                            state.tabLayoutState.animateScrollToItem(0, 0)
                        } else {
                            val layoutInfo = state.tabLayoutState.layoutInfo
                            val visibleItem = layoutInfo.visibleItemsInfo.find { it.index == page }
                            if (visibleItem == null) {
                                state.tabLayoutState.animateScrollToItem(page, 0)
                            } else {
                                val viewportStart = layoutInfo.viewportStartOffset
                                val viewportEnd = layoutInfo.viewportEndOffset
                                val itemStart = visibleItem.offset
                                val itemEnd = visibleItem.offset + visibleItem.size
                                if (itemStart < viewportStart) {
                                    state.tabLayoutState.animateScrollToItem(page, 0)
                                } else if (itemEnd > viewportEnd) {
                                    val scrollDelta = (itemEnd - viewportEnd).toFloat()
                                    state.tabLayoutState.animateScrollBy(scrollDelta)
                                }
                            }
                        }
                    }
                }
            }

            var overscrollAmount by remember { mutableFloatStateOf(0f) }
            var leftOverscrollAmount by remember { mutableFloatStateOf(0f) }
            val gestureSensitivity = globalClass.preferencesManager.gestureSensitivityPercent
            val overscrollDensity = androidx.compose.ui.platform.LocalDensity.current
            val threshold = with(overscrollDensity) {
                com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity
                    .scaledDistance(
                        com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity.BASE_NEW_TAB_OVERSCROLL_DP,
                        gestureSensitivity
                    ).dp.toPx()
            }
            val drawerPullThresholdPx = with(overscrollDensity) {
                com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity
                    .scaledDistance(
                        com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity.BASE_DRAWER_PULL_OPEN_DP,
                        gestureSensitivity
                    ).dp.toPx()
            }
            val animationScope = rememberCoroutineScope()
            var isAnimatingBack by remember { mutableStateOf(false) }

            // Gate ALL navigation gestures (swipe-to-switch-tab, swipe-to-new-tab, swipe-to-open-drawer)
            val gesturesEnabled = !globalClass.preferencesManager.disableNavigationGestures

            fun applyExponentialTension(current: Float, addition: Float, threshold: Float): Float {
                return if (current < threshold) {
                    current + addition
                } else {
                    val excess = current - threshold
                    val decayFactor = exp(-excess / threshold * 2f)
                    current + (addition * decayFactor)
                }
            }

            val nestedScrollConnection = remember(gesturesEnabled, threshold, drawerPullThresholdPx, onOpenDrawer) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (!gesturesEnabled) return Offset.Zero
                        val isFirstPage = pagerState.currentPage == 0
                        val isLastPage = pagerState.currentPage == pagerState.pageCount - 1
                        if (isFirstPage && onOpenDrawer != null && leftOverscrollAmount > 0 && available.x < 0 && !isAnimatingBack) {
                            val consumeAmount = minOf(abs(available.x), leftOverscrollAmount)
                            leftOverscrollAmount = maxOf(0f, leftOverscrollAmount - consumeAmount)
                            return Offset(-consumeAmount, 0f)
                        }
                        if (isLastPage && overscrollAmount > 0 && available.x > 0 && !isAnimatingBack) {
                            val consumeAmount = minOf(available.x, overscrollAmount)
                            overscrollAmount = maxOf(0f, overscrollAmount - consumeAmount)
                            return Offset(consumeAmount, 0f)
                        }
                        return Offset.Zero
                    }

                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        if (!gesturesEnabled) return Offset.Zero
                        val isFirstPage = pagerState.currentPage == 0
                        val isLastPage = pagerState.currentPage == pagerState.pageCount - 1
                        if (isFirstPage && onOpenDrawer != null && available.x > 0 && source == NestedScrollSource.UserInput && !isAnimatingBack) {
                            leftOverscrollAmount = applyExponentialTension(
                                leftOverscrollAmount, available.x, drawerPullThresholdPx
                            )
                            return Offset(available.x, 0f)
                        }
                        if (isLastPage && available.x < 0 && source == NestedScrollSource.UserInput && !isAnimatingBack) {
                            overscrollAmount = applyExponentialTension(
                                overscrollAmount, abs(available.x), threshold
                            )
                            return Offset(available.x, 0f)
                        }
                        return Offset.Zero
                    }

                    override suspend fun onPreFling(available: Velocity): Velocity {
                        if (!gesturesEnabled) return Velocity.Zero
                        val isFirstPage = pagerState.currentPage == 0
                        val isLastPage = pagerState.currentPage == pagerState.pageCount - 1
                        if (isFirstPage && onOpenDrawer != null && leftOverscrollAmount > 0 && !isAnimatingBack) {
                            val shouldOpen = leftOverscrollAmount >= drawerPullThresholdPx && available.x >= 0f
                            leftOverscrollAmount = 0f
                            if (shouldOpen) onOpenDrawer()
                            return Velocity.Zero
                        }
                        if (isLastPage && overscrollAmount > 0 && !isAnimatingBack) {
                            if (overscrollAmount > threshold) manager.addDefaultOrOverriddenNewTab()
                            isAnimatingBack = true
                            animationScope.launch {
                                animate(
                                    initialValue = overscrollAmount,
                                    targetValue = 0f,
                                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                                ) { value, _ -> overscrollAmount = value }
                                isAnimatingBack = false
                            }
                            return Velocity.Zero
                        }
                        return Velocity.Zero
                    }
                }
            }

            val taskManager = globalClass.taskManager
            val bannerVersion = taskManager.taskAddedBannerVersion
            var showTaskBanner by remember { mutableStateOf(false) }
            LaunchedEffect(bannerVersion) {
                if (bannerVersion > 0 && taskManager.hasUnconsumedTaskBanner) {
                    taskManager.hasUnconsumedTaskBanner = false
                    showTaskBanner = true
                    delay(1800)
                    showTaskBanner = false
                }
            }

            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val pagerSnapThreshold = com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity
                    .pagerSnapThreshold(gestureSensitivity)
                val pagerMinVelOffset = com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity
                    .pagerMinVelocityOffset(gestureSensitivity)
                val defaultPagerFling = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(
                    state = pagerState,
                    snapPositionalThreshold = pagerSnapThreshold
                )
                val reducedSensitivityFling = remember(defaultPagerFling, pagerState, pagerMinVelOffset) {
                    object : androidx.compose.foundation.gestures.TargetedFlingBehavior {
                        override suspend fun androidx.compose.foundation.gestures.ScrollScope.performFling(
                            initialVelocity: Float,
                            onRemainingDistanceUpdated: (Float) -> Unit
                        ): Float {
                            // Require a longer drag before velocity alone flips tabs.
                            val effectiveVelocity =
                                if (kotlin.math.abs(pagerState.currentPageOffsetFraction) < pagerMinVelOffset) 0f
                                else initialVelocity
                            return with(defaultPagerFling) {
                                performFling(effectiveVelocity, onRemainingDistanceUpdated)
                            }
                        }
                    }
                }
                HorizontalPager(
                    state = pagerState,
                    flingBehavior = reducedSensitivityFling,
                    // Disable swipe-to-switch-tab when navigation gestures are off
                    userScrollEnabled = gesturesEnabled && manager.activeDragSourceTab == null,
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(nestedScrollConnection)
                        .then(
                            if (extraNestedScrollConnection != null)
                                Modifier.nestedScroll(extraNestedScrollConnection)
                            else Modifier
                        ),
                    key = { state.tabs[it].id }
                ) { index ->
                    key(index) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationX = -overscrollAmount
                                },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (state.tabs.isNotEmpty()) {
                                TabContentView(state.tabs[index])
                            }
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = showTaskBanner && taskManager.taskAddedBannerMessage.isNotEmpty(),
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(150)),
                    modifier = Modifier
                        .align(
                            if (globalClass.preferencesManager.moveTabsToBottom) {
                                Alignment.TopCenter
                            } else {
                                Alignment.BottomCenter
                            }
                        )
                        .padding(vertical = 72.dp, horizontal = 24.dp)
                ) {
                    androidx.compose.material3.Surface(
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                        color = androidx.compose.material3.MaterialTheme.colorScheme.inverseSurface,
                        contentColor = androidx.compose.material3.MaterialTheme.colorScheme.inverseOnSurface,
                        shadowElevation = 6.dp
                    ) {
                        Text(
                            text = taskManager.taskAddedBannerMessage,
                            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }

    @Composable
    fun ColumnScope.TabContentView(currentTab: Tab) {
        when (currentTab) {
            is FilesTab -> FilesTabContentView(currentTab)
            is HomeTab -> HomeTabContentView(currentTab)
            is AppsTab -> AppsTabContentView(currentTab)
            is VaultTab -> VaultTabContentView(currentTab)
            is FtpServerTab -> FtpServerTabContentView(currentTab)
            is WebSharingTab -> WebSharingTabContentView(currentTab)
            is NetworkConnectionWizardTab -> NetworkConnectionWizardScreen(currentTab)
            is RemoteExplorerTab -> RemoteExplorerScreen(currentTab)
            is StorageAnalysisTab -> StorageAnalysisScreen(currentTab)
            is DuplicateFinderTab -> DuplicateFinderScreen(currentTab)
        }
    }

    override fun onResume() {
        super.onResume()
        com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.NetworkConnectionsService.notifyRootsChanged(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            ShizukuManager.cleanup()
        } catch (t: Throwable) {
            globalClass.logger.logWarning("ShizukuManager.cleanup failed: ${t.message}")
        }
        globalClass.cleanOnExitDir()
    }

    private fun hasIntent(): Boolean {
        val i = intent ?: return false
        return i.hasExtra(HOME_SCREEN_SHORTCUT_EXTRA_KEY) ||
                i.hasExtra(EXTRA_OPEN_TOOL) ||
                i.hasExtra(EXTRA_OPEN_VIEWERS_HUB) ||
                i.hasExtra(EXTRA_OPEN_VIEWER_ID) ||
                i.hasExtra(android.content.pm.PackageInstaller.EXTRA_STATUS) ||
                i.hasExtra(com.techflyers.compose.file.explorer.screen.openwith.OpenWithDispatchActivity.EXTRA_OPEN_ARCHIVE) ||
                i.hasExtra(com.techflyers.compose.file.explorer.screen.openwith.OpenWithDispatchActivity.EXTRA_OPEN_APK) ||
                i.hasExtra(com.techflyers.compose.file.explorer.screen.openwith.OpenWithDispatchActivity.EXTRA_OPEN_PREFS)
    }

    private fun handleIntent() {
        val currentIntent = intent ?: return
        when {
            currentIntent.hasExtra(EXTRA_OPEN_VIEWERS_HUB) -> {
                showViewersHubSheet.value = true
                intent = null
            }
            currentIntent.hasExtra(EXTRA_OPEN_VIEWER_ID) -> {
                val viewerId = currentIntent.getStringExtra(EXTRA_OPEN_VIEWER_ID)
                val viewer = com.techflyers.compose.file.explorer.screen.viewer.ViewerShortcutItem.fromId(viewerId)
                if (viewer != null) {
                    pendingShortcutViewer.value = viewer
                } else {
                    showViewersHubSheet.value = true
                }
                intent = null
            }
            currentIntent.hasExtra(EXTRA_OPEN_TOOL) -> {
                when (currentIntent.getStringExtra(EXTRA_OPEN_TOOL)) {
                    TOOL_FTP -> globalClass.mainActivityManager.openToolInNewTab(FtpServerTab())
                    TOOL_WEB_SHARE -> globalClass.mainActivityManager.openToolInNewTab(WebSharingTab())
                }
                intent = null
            }
            currentIntent.hasExtra(android.content.pm.PackageInstaller.EXTRA_STATUS) -> {
                val status = currentIntent.getIntExtra(
                    android.content.pm.PackageInstaller.EXTRA_STATUS,
                    Int.MIN_VALUE
                )
                if (status == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    val confirmIntent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                        currentIntent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        currentIntent.getParcelableExtra(Intent.EXTRA_INTENT)
                    }
                    confirmIntent?.let {
                        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(it)
                    }
                }
                intent = null
            }
            currentIntent.hasExtra(HOME_SCREEN_SHORTCUT_EXTRA_KEY) -> {
                val path = currentIntent.getStringExtra(HOME_SCREEN_SHORTCUT_EXTRA_KEY)
                if (!path.isNullOrEmpty()) {
                    val file = File(path)
                    val localHolder = LocalFileHolder(file)
                    if (!localHolder.isFolder && localHolder.exists()) {
                        val fileUri = localHolder.createUri()
                        val dispatchIntent = Intent(this, com.techflyers.compose.file.explorer.screen.openwith.OpenWithDispatchActivity::class.java).apply {
                            action = Intent.ACTION_VIEW
                            setDataAndType(fileUri, localHolder.mimeType)
                            putExtra("extra_file_path", localHolder.file.absolutePath)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        }
                        startActivity(dispatchIntent)
                        finish()
                    } else {
                        globalClass.mainActivityManager.jumpToFile(
                            file = localHolder,
                            context = this
                        )
                    }
                }
                intent = null
            }
            currentIntent.hasExtra(com.techflyers.compose.file.explorer.screen.openwith.OpenWithDispatchActivity.EXTRA_OPEN_ARCHIVE) -> {
                val path = currentIntent.getStringExtra(com.techflyers.compose.file.explorer.screen.openwith.OpenWithDispatchActivity.EXTRA_OPEN_ARCHIVE)
                if (!path.isNullOrEmpty()) {
                    val archiveFile = LocalFileHolder(File(path))
                    if (globalClass.mainActivityManager.getActiveTab() == null) {
                        val parentFolder = archiveFile.file.parentFile?.let { LocalFileHolder(it) } ?: LocalFileHolder(Environment.getExternalStorageDirectory())
                        globalClass.mainActivityManager.addTabAndSelect(FilesTab(parentFolder))
                    }
                    globalClass.zipManager.openArchive(archiveFile)
                }
                intent = null
            }
            currentIntent.hasExtra(com.techflyers.compose.file.explorer.screen.openwith.OpenWithDispatchActivity.EXTRA_OPEN_APK) -> {
                val path = currentIntent.getStringExtra(com.techflyers.compose.file.explorer.screen.openwith.OpenWithDispatchActivity.EXTRA_OPEN_APK)
                if (!path.isNullOrEmpty()) {
                    val apkFile = LocalFileHolder(File(path))
                    val parentFolder = apkFile.file.parentFile?.let { LocalFileHolder(it) } ?: LocalFileHolder(Environment.getExternalStorageDirectory())
                    val filesTab = FilesTab(parentFolder)
                    globalClass.mainActivityManager.addTabAndSelect(filesTab)
                    filesTab.toggleApkDialog(apkFile)
                }
                intent = null
            }
            currentIntent.hasExtra(com.techflyers.compose.file.explorer.screen.openwith.OpenWithDispatchActivity.EXTRA_OPEN_PREFS) -> {
                val path = currentIntent.getStringExtra(com.techflyers.compose.file.explorer.screen.openwith.OpenWithDispatchActivity.EXTRA_OPEN_PREFS)
                if (!path.isNullOrEmpty()) {
                    val prefsFile = LocalFileHolder(File(path))
                    val parentFolder = prefsFile.file.parentFile?.let { LocalFileHolder(it) } ?: LocalFileHolder(Environment.getExternalStorageDirectory())
                    val filesTab = FilesTab(parentFolder)
                    globalClass.mainActivityManager.addTabAndSelect(filesTab)
                    filesTab.toggleImportPrefsDialog(prefsFile)
                }
                intent = null
            }
        }
    }
}
