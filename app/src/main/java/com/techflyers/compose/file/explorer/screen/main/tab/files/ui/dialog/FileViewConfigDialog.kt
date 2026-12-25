package com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ShortText
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.ui.BottomSheetDialog
import com.techflyers.compose.file.explorer.common.ui.Space
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ApkVersionStyle
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.BadgeContent
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.BadgeSizeStyle
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.BadgeVisibilityRule
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.DateDisplayStyle
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.DividerMode
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ExtensionDisplayMode
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FilenameTextAlignment
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.GalleryBadgeOverlayStyle
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.GalleryFilenameBackdrop
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.GalleryFilenamePosition
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.GalleryNameVisibility
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.GridNameVisibility
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ItemSpacing
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ThumbnailCornerStyle
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.TileAspectRatio
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ViewConfigs
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ViewType
import com.techflyers.compose.file.explorer.screen.preferences.constant.FileItemSize
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileViewConfigDialog(
    show: Boolean,
    tab: FilesTab,
    onDismissRequest: () -> Unit,
) {
    if (!show) return

    val prefs = globalClass.preferencesManager

    var applyToThisPathOnly by remember {
        mutableStateOf(
            prefs.getDefaultViewConfigPrefs() != prefs.getViewConfigPrefsFor(tab.activeFolder)
        )
    }

    var workingConfig by remember {
        val initial = tab.viewConfig
        val normalizedLines = if (initial.filenameMaxLines >= 6) Int.MAX_VALUE else initial.filenameMaxLines.coerceIn(1, 5)
        mutableStateOf(
            initial.copy(
                viewType = initial.effectiveViewType(),
                galleryMode = initial.isGallery(),
                galleryNameVisibility = initial.effectiveGalleryNameVisibility(),
                filenameMaxLines = normalizedLines,
                listColumnCount = initial.listColumnCount.coerceIn(1, 5),
                detailedColumnCount = initial.detailedColumnCount.coerceIn(1, 3),
                gridColumnCount = initial.gridColumnCount.coerceIn(1, 8),
                galleryColumnCount = initial.galleryColumnCount.coerceIn(1, 8),
                columnCount = initial.effectiveColumnCount()
            )
        )
    }

    var columnSliderValue by remember {
        mutableFloatStateOf(workingConfig.effectiveColumnCount().toFloat())
    }
    var resetNonce by remember { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()

    var layoutExpanded by remember { mutableStateOf(true) }
    var modeBadgesExpanded by remember { mutableStateOf(true) }
    var modeNamesExpanded by remember { mutableStateOf(true) }
    var extrasExpanded by remember { mutableStateOf(false) }

    val viewType = workingConfig.effectiveViewType()

    fun updateConfig(transform: (ViewConfigs) -> ViewConfigs) {
        workingConfig = transform(workingConfig)
    }

    fun switchViewType(target: ViewType) {
        val next = workingConfig
            .withColumnCountForCurrentMode(columnSliderValue.roundToInt())
            .withViewType(target)
        workingConfig = next
        columnSliderValue = next.effectiveColumnCount().toFloat()
        modeBadgesExpanded = true
        modeNamesExpanded = true
    }

    fun saveConfigs() {
        val finalized = workingConfig.withColumnCountForCurrentMode(columnSliderValue.roundToInt()).let {
            it.copy(
                galleryMode = it.effectiveViewType() == ViewType.GALLERY,
                hideMediaNames = it.galleryNameVisibility == GalleryNameVisibility.HIDE_MEDIA
            )
        }
        if (applyToThisPathOnly) {
            prefs.setViewConfigPrefsFor(tab.activeFolder, finalized)
        } else {
            prefs.filenameMaxLines = finalized.filenameMaxLines
            prefs.setDefaultViewConfigPrefs(finalized)
            try {
                globalClass.mainActivityManager.state.value.tabs.forEach { openTab ->
                    if (openTab is FilesTab && openTab.id != tab.id && !prefs.hasCustomViewConfigPrefsFor(openTab.activeFolder)) {
                        openTab.viewConfig = prefs.getViewConfigPrefsFor(openTab.activeFolder)
                    }
                }
            } catch (_: Exception) { }
        }
        tab.viewConfig = finalized
    }

    fun applyConfigToState(cfg: ViewConfigs) {
        val resolvedType = cfg.effectiveViewType()
        val normalized = cfg.copy(
            viewType = resolvedType,
            galleryMode = resolvedType == ViewType.GALLERY,
            galleryNameVisibility = cfg.effectiveGalleryNameVisibility(),
            listColumnCount = cfg.listColumnCount.coerceIn(1, 5),
            detailedColumnCount = cfg.detailedColumnCount.coerceIn(1, 3),
            gridColumnCount = cfg.gridColumnCount.coerceIn(1, 8),
            galleryColumnCount = cfg.galleryColumnCount.coerceIn(1, 8),
            columnCount = cfg.effectiveColumnCount(),
            filenameMaxLines = if (cfg.filenameMaxLines >= 6) Int.MAX_VALUE else cfg.filenameMaxLines.coerceIn(1, 5)
        )
        workingConfig = normalized
        columnSliderValue = normalized.effectiveColumnCount().toFloat()
        resetNonce++
    }

    fun resetToDefaults() {
        if (applyToThisPathOnly) {
            prefs.clearViewConfigPrefsFor(tab.activeFolder)
            val resolved = prefs.getViewConfigPrefsFor(tab.activeFolder)
            applyConfigToState(resolved)
            tab.viewConfig = resolved
        } else {
            val defaults = ViewConfigs.defaults(
                itemSize = FileItemSize.MEDIUM.ordinal,
                filenameMaxLines = 1
            )
            prefs.filenameMaxLines = 1
            prefs.setDefaultViewConfigPrefs(defaults)
            applyConfigToState(defaults)
            tab.viewConfig = defaults
            try {
                globalClass.mainActivityManager.state.value.tabs.forEach { openTab ->
                    if (openTab is FilesTab && !prefs.hasCustomViewConfigPrefsFor(openTab.activeFolder)) {
                        openTab.viewConfig = prefs.getViewConfigPrefsFor(openTab.activeFolder)
                    }
                }
            } catch (_: Exception) { }
        }
    }

    BottomSheetDialog(
        swipeDownDismissTopFraction = 0.6f,
        canSwipeDownDismiss = { !scrollState.canScrollBackward },
        onDismissRequest = {
            saveConfigs()
            onDismissRequest()
        }
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ViewModule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Space(8.dp)
                    Text(
                        text = stringResource(R.string.view_configuration),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium
                    )
                }
                TextButton(onClick = { resetToDefaults() }) {
                    Text(text = "Reset")
                }
            }

            // Scope toggle
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                SwitchSettingItem(
                    icon = Icons.Rounded.Folder,
                    title = stringResource(R.string.apply_to_this_folder_only),
                    checked = applyToThisPathOnly,
                    onCheckedChange = { applyToThisPathOnly = it }
                )
            }

            // Compact 2x2 Display Mode selector
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ModeTileButton(
                        icon = Icons.AutoMirrored.Rounded.ViewList,
                        text = stringResource(R.string.list_view),
                        selected = viewType == ViewType.LIST,
                        onClick = { switchViewType(ViewType.LIST) },
                        modifier = Modifier.weight(1f)
                    )
                    ModeTileButton(
                        icon = Icons.Rounded.GridView,
                        text = stringResource(R.string.grid_view),
                        selected = viewType == ViewType.GRID,
                        onClick = { switchViewType(ViewType.GRID) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ModeTileButton(
                        icon = Icons.Rounded.Image,
                        text = stringResource(R.string.gallery_mode),
                        selected = viewType == ViewType.GALLERY,
                        onClick = { switchViewType(ViewType.GALLERY) },
                        modifier = Modifier.weight(1f)
                    )
                    ModeTileButton(
                        icon = Icons.Rounded.ViewModule,
                        text = "Detailed",
                        selected = viewType == ViewType.DETAILED,
                        onClick = { switchViewType(ViewType.DETAILED) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Live mini-preview
            DisplayModeLivePreview(configs = workingConfig)

            // Layout & Sizing
            CollapsibleConfigSection(
                title = "Layout & sizing",
                subtitle = "${columnSliderValue.roundToInt()} cols • ${workingConfig.itemSpacing.label} • ${workingConfig.thumbnailCornerStyle.label} corners",
                expanded = layoutExpanded,
                onToggle = { layoutExpanded = !layoutExpanded }
            ) {
                val isGridOrGallery = viewType == ViewType.GRID || viewType == ViewType.GALLERY
                val minCols = 1f
                val maxCols = when (viewType) {
                    ViewType.GRID, ViewType.GALLERY -> 8f
                    ViewType.DETAILED -> 3f
                    ViewType.LIST -> 5f
                }
                val sliderSteps = (maxCols - minCols).toInt() - 1

                Text(
                    text = if (isGridOrGallery) stringResource(
                        R.string.cell_count,
                        columnSliderValue.roundToInt()
                    ) else stringResource(R.string.column_count, columnSliderValue.roundToInt()),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(minCols.toInt().toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Space(8.dp)
                    val columnSliderState = remember(viewType, resetNonce) {
                        SliderState(columnSliderValue.coerceIn(minCols, maxCols), sliderSteps, minCols..maxCols)
                    }
                    Slider(
                        state = columnSliderState,
                        onValueChange = {
                            columnSliderState.value = it
                            columnSliderValue = it
                            workingConfig = workingConfig.withColumnCountForCurrentMode(it.roundToInt())
                        },
                        modifier = Modifier.weight(1f),
                        thumb = { SliderThumbDot(it) },
                        track = { SliderDefaults.Track(sliderState = it, thumbTrackGapSize = 0.dp) }
                    )
                    Space(8.dp)
                    Text(maxCols.toInt().toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Text(
                    text = if (isGridOrGallery && workingConfig.cropThumbnails) {
                        stringResource(R.string.font_size)
                    } else {
                        stringResource(R.string.item_size)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                val itemSizeSliderState = remember(resetNonce) {
                    SliderState(workingConfig.itemSize.toFloat().coerceIn(0f, 4f), 3, 0f..4f)
                }
                Slider(
                    state = itemSizeSliderState,
                    onValueChange = {
                        itemSizeSliderState.value = it
                        updateConfig { c -> c.copy(itemSize = it.roundToInt()) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    thumb = { SliderThumbDot(it) },
                    track = { SliderDefaults.Track(sliderState = it, thumbTrackGapSize = 0.dp) }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(stringResource(R.string.small), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.large), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                if (isGridOrGallery) {
                    OptionChipRow(
                        label = "Tile shape",
                        options = TileAspectRatio.entries,
                        selected = if (viewType == ViewType.GALLERY) workingConfig.galleryAspectRatio else workingConfig.gridAspectRatio,
                        optionLabel = { it.label },
                        onSelected = { ratio ->
                            updateConfig { c ->
                                if (viewType == ViewType.GALLERY) c.copy(galleryAspectRatio = ratio)
                                else c.copy(gridAspectRatio = ratio)
                            }
                        }
                    )
                }

                OptionChipRow(
                    label = "Spacing",
                    options = ItemSpacing.entries,
                    selected = workingConfig.itemSpacing,
                    optionLabel = { it.label },
                    onSelected = { spacing -> updateConfig { it.copy(itemSpacing = spacing) } }
                )

                OptionChipRow(
                    label = "Thumbnail corners",
                    options = ThumbnailCornerStyle.entries,
                    selected = workingConfig.thumbnailCornerStyle,
                    optionLabel = { it.label },
                    onSelected = { corners -> updateConfig { it.copy(thumbnailCornerStyle = corners) } }
                )

                if (viewType == ViewType.GALLERY) {
                    PercentSliderRow(
                        label = "File & APK icon size",
                        percent = workingConfig.galleryIconSizePercent,
                        minPercent = 28,
                        maxPercent = 75,
                        onChanged = { v -> updateConfig { it.copy(galleryIconSizePercent = v) } }
                    )
                }

                InlineSwitchRow(
                    icon = Icons.Rounded.CropFree,
                    title = stringResource(R.string.crop_in_thumbnails),
                    checked = workingConfig.cropThumbnails,
                    onCheckedChange = { checked -> updateConfig { it.copy(cropThumbnails = checked) } }
                )
            }

            // Mode-specific sections
            when (viewType) {
                ViewType.GALLERY -> {
                    CollapsibleConfigSection(
                        title = "Gallery badges",
                        subtitle = "Top: ${workingConfig.galleryTopLeftBadge.label} / ${workingConfig.galleryTopRightBadge.label}",
                        expanded = modeBadgesExpanded,
                        onToggle = { modeBadgesExpanded = !modeBadgesExpanded }
                    ) {
                        OptionChipRow(
                            label = "Top-left badge",
                            options = BadgeContent.entries,
                            selected = workingConfig.galleryTopLeftBadge,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(galleryTopLeftBadge = v) } }
                        )
                        OptionChipRow(
                            label = "Top-right badge",
                            options = BadgeContent.entries,
                            selected = workingConfig.galleryTopRightBadge,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(galleryTopRightBadge = v) } }
                        )
                        OptionChipRow(
                            label = "Bottom-left badge",
                            options = BadgeContent.entries,
                            selected = workingConfig.galleryBottomLeftBadge,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(galleryBottomLeftBadge = v) } }
                        )
                        OptionChipRow(
                            label = "Bottom-right badge",
                            options = BadgeContent.entries,
                            selected = workingConfig.galleryBottomRightBadge,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(galleryBottomRightBadge = v) } }
                        )
                        OptionChipRow(
                            label = "APK version format",
                            options = ApkVersionStyle.entries,
                            selected = workingConfig.apkVersionStyle,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(apkVersionStyle = v) } }
                        )
                        OptionChipRow(
                            label = "Badge visibility",
                            options = BadgeVisibilityRule.entries,
                            selected = workingConfig.galleryBadgeVisibilityRule,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(galleryBadgeVisibilityRule = v) } }
                        )
                        OptionChipRow(
                            label = "Badge style",
                            options = GalleryBadgeOverlayStyle.entries,
                            selected = workingConfig.galleryBadgeStyle,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(galleryBadgeStyle = v) } }
                        )
                        OptionChipRow(
                            label = "Badge size",
                            options = BadgeSizeStyle.entries,
                            selected = workingConfig.galleryBadgeSize,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(galleryBadgeSize = v) } }
                        )
                        if (workingConfig.galleryBadgeStyle != GalleryBadgeOverlayStyle.TEXT_ONLY) {
                            PercentSliderRow(
                                label = "Badge opacity",
                                percent = workingConfig.galleryBadgeOpacityPercent,
                                minPercent = 20,
                                onChanged = { v -> updateConfig { it.copy(galleryBadgeOpacityPercent = v) } }
                            )
                        }
                        InlineSwitchRow(
                            icon = Icons.Rounded.Straighten,
                            title = "Hide extension in name when shown in badge",
                            checked = workingConfig.galleryStripExtWhenBadged,
                            onCheckedChange = { v -> updateConfig { it.copy(galleryStripExtWhenBadged = v) } }
                        )
                        InlineSwitchRow(
                            icon = Icons.Rounded.PlayCircleOutline,
                            title = "Show play / audio icon on media tiles",
                            checked = workingConfig.galleryShowMediaTypeIndicator,
                            onCheckedChange = { v -> updateConfig { it.copy(galleryShowMediaTypeIndicator = v) } }
                        )
                    }

                    CollapsibleConfigSection(
                        title = "Gallery filenames & info",
                        subtitle = "${workingConfig.galleryNameVisibility.label} • ${workingConfig.galleryFilenamePosition.label}",
                        expanded = modeNamesExpanded,
                        onToggle = { modeNamesExpanded = !modeNamesExpanded }
                    ) {
                        OptionChipRow(
                            label = "Show names",
                            options = GalleryNameVisibility.entries,
                            selected = workingConfig.galleryNameVisibility,
                            optionLabel = { it.label },
                            onSelected = { v ->
                                updateConfig {
                                    it.copy(
                                        galleryNameVisibility = v,
                                        hideMediaNames = v == GalleryNameVisibility.HIDE_MEDIA
                                    )
                                }
                            }
                        )
                        OptionChipRow(
                            label = "Name placement",
                            options = GalleryFilenamePosition.entries,
                            selected = workingConfig.galleryFilenamePosition,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(galleryFilenamePosition = v) } }
                        )
                        if (workingConfig.galleryFilenamePosition == GalleryFilenamePosition.OVERLAY_BOTTOM) {
                            OptionChipRow(
                                label = "Name backdrop",
                                options = GalleryFilenameBackdrop.entries,
                                selected = workingConfig.galleryFilenameBackdrop,
                                optionLabel = { it.label },
                                onSelected = { v -> updateConfig { it.copy(galleryFilenameBackdrop = v) } }
                            )
                            if (workingConfig.galleryFilenameBackdrop != GalleryFilenameBackdrop.NONE) {
                                PercentSliderRow(
                                    label = "Backdrop opacity",
                                    percent = workingConfig.galleryFilenameOpacityPercent,
                                    minPercent = 15,
                                    onChanged = { v -> updateConfig { it.copy(galleryFilenameOpacityPercent = v) } }
                                )
                            }
                        }
                        FilenameWrapSlider(
                            filenameMaxLines = workingConfig.filenameMaxLines,
                            onChanged = { v -> updateConfig { it.copy(filenameMaxLines = v) } }
                        )
                        OptionChipRow(
                            label = "Text alignment",
                            options = FilenameTextAlignment.entries,
                            selected = workingConfig.filenameAlignment,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(filenameAlignment = v) } }
                        )
                        OptionChipRow(
                            label = "File extensions",
                            options = ExtensionDisplayMode.entries,
                            selected = workingConfig.extensionDisplayMode,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(extensionDisplayMode = v) } }
                        )
                        InlineSwitchRow(
                            icon = Icons.Rounded.Tag,
                            title = "Show file size with name",
                            checked = workingConfig.galleryShowSizeWithName,
                            onCheckedChange = { v -> updateConfig { it.copy(galleryShowSizeWithName = v) } }
                        )
                        InlineSwitchRow(
                            icon = Icons.Rounded.Schedule,
                            title = "Show date with name",
                            checked = workingConfig.galleryShowDateWithName,
                            onCheckedChange = { v -> updateConfig { it.copy(galleryShowDateWithName = v) } }
                        )
                        InlineSwitchRow(
                            icon = Icons.Rounded.FolderOpen,
                            title = "Show folder item count",
                            checked = workingConfig.galleryShowFolderCount,
                            onCheckedChange = { v -> updateConfig { it.copy(galleryShowFolderCount = v) } }
                        )
                        InlineSwitchRow(
                            icon = Icons.Rounded.Palette,
                            title = "Show border around selected tiles",
                            checked = workingConfig.galleryShowSelectionRing,
                            onCheckedChange = { v -> updateConfig { it.copy(galleryShowSelectionRing = v) } }
                        )
                        ResetModeOptionsButton("Reset Gallery options") {
                            updateConfig { it.resetCustomizationsFor(ViewType.GALLERY) }
                        }
                    }
                }

                ViewType.GRID -> {
                    CollapsibleConfigSection(
                        title = "Grid badges",
                        subtitle = "Top: ${workingConfig.gridCornerBadgeTopLeft.label} / ${workingConfig.gridCornerBadgeTopRight.label}",
                        expanded = modeBadgesExpanded,
                        onToggle = { modeBadgesExpanded = !modeBadgesExpanded }
                    ) {
                        OptionChipRow(
                            label = "Top-left badge",
                            options = BadgeContent.entries,
                            selected = workingConfig.gridCornerBadgeTopLeft,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(gridCornerBadgeTopLeft = v) } }
                        )
                        OptionChipRow(
                            label = "Top-right badge",
                            options = BadgeContent.entries,
                            selected = workingConfig.gridCornerBadgeTopRight,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(gridCornerBadgeTopRight = v) } }
                        )
                        OptionChipRow(
                            label = "Badge style",
                            options = GalleryBadgeOverlayStyle.entries,
                            selected = workingConfig.gridBadgeStyle,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(gridBadgeStyle = v) } }
                        )
                        OptionChipRow(
                            label = "Badge size",
                            options = BadgeSizeStyle.entries,
                            selected = workingConfig.gridBadgeSize,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(gridBadgeSize = v) } }
                        )
                        if (workingConfig.gridBadgeStyle != GalleryBadgeOverlayStyle.TEXT_ONLY) {
                            PercentSliderRow(
                                label = "Badge opacity",
                                percent = workingConfig.gridBadgeOpacityPercent,
                                minPercent = 20,
                                onChanged = { v -> updateConfig { it.copy(gridBadgeOpacityPercent = v) } }
                            )
                        }
                    }

                    CollapsibleConfigSection(
                        title = "Grid filenames & info",
                        subtitle = workingConfig.gridNameVisibility.label,
                        expanded = modeNamesExpanded,
                        onToggle = { modeNamesExpanded = !modeNamesExpanded }
                    ) {
                        OptionChipRow(
                            label = "Show names",
                            options = GridNameVisibility.entries,
                            selected = workingConfig.gridNameVisibility,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(gridNameVisibility = v) } }
                        )
                        FilenameWrapSlider(
                            filenameMaxLines = workingConfig.filenameMaxLines,
                            onChanged = { v -> updateConfig { it.copy(filenameMaxLines = v) } }
                        )
                        OptionChipRow(
                            label = "Text alignment",
                            options = FilenameTextAlignment.entries,
                            selected = workingConfig.filenameAlignment,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(filenameAlignment = v) } }
                        )
                        OptionChipRow(
                            label = "File extensions",
                            options = ExtensionDisplayMode.entries,
                            selected = workingConfig.extensionDisplayMode,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(extensionDisplayMode = v) } }
                        )
                        InlineSwitchRow(
                            icon = Icons.Rounded.TextFields,
                            title = "Show details line",
                            checked = workingConfig.gridShowMetadataLine,
                            onCheckedChange = { v -> updateConfig { it.copy(gridShowMetadataLine = v) } }
                        )
                        if (workingConfig.gridShowMetadataLine) {
                            InlineSwitchRow(
                                icon = Icons.Rounded.Tag,
                                title = "Show file size",
                                checked = workingConfig.gridShowSize,
                                onCheckedChange = { v -> updateConfig { it.copy(gridShowSize = v) } }
                            )
                            InlineSwitchRow(
                                icon = Icons.Rounded.Schedule,
                                title = "Show date",
                                checked = workingConfig.gridShowDate,
                                onCheckedChange = { v -> updateConfig { it.copy(gridShowDate = v) } }
                            )
                            InlineSwitchRow(
                                icon = Icons.Rounded.FolderOpen,
                                title = "Show folder item count",
                                checked = workingConfig.gridShowFolderCount,
                                onCheckedChange = { v -> updateConfig { it.copy(gridShowFolderCount = v) } }
                            )
                            InlineSwitchRow(
                                icon = Icons.AutoMirrored.Rounded.Label,
                                title = "Show extra info (duration, pages, ratio)",
                                checked = workingConfig.gridShowExtraMeta,
                                onCheckedChange = { v -> updateConfig { it.copy(gridShowExtraMeta = v) } }
                            )
                        }
                        ResetModeOptionsButton("Reset Grid options") {
                            updateConfig { it.resetCustomizationsFor(ViewType.GRID) }
                        }
                    }
                }

                ViewType.LIST -> {
                    CollapsibleConfigSection(
                        title = "List elements & info",
                        subtitle = if (workingConfig.listShowIcons) "Icons on • ${workingConfig.listDividerMode.label} dividers" else "Compact text only",
                        expanded = modeNamesExpanded,
                        onToggle = { modeNamesExpanded = !modeNamesExpanded }
                    ) {
                        InlineSwitchRow(
                            icon = Icons.Rounded.Image,
                            title = "Show icons & thumbnails",
                            checked = workingConfig.listShowIcons,
                            onCheckedChange = { v -> updateConfig { it.copy(listShowIcons = v) } }
                        )
                        OptionChipRow(
                            label = "Right-side badge",
                            options = BadgeContent.entries,
                            selected = workingConfig.listRightBadge,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(listRightBadge = v) } }
                        )
                        if (workingConfig.listRightBadge != BadgeContent.NONE) {
                            OptionChipRow(
                                label = "Badge style",
                                options = GalleryBadgeOverlayStyle.entries.filter { it != GalleryBadgeOverlayStyle.TEXT_ONLY },
                                selected = workingConfig.listBadgeStyle,
                                optionLabel = { it.label },
                                onSelected = { v -> updateConfig { it.copy(listBadgeStyle = v) } }
                            )
                        }
                        OptionChipRow(
                            label = "Row dividers",
                            options = DividerMode.entries,
                            selected = workingConfig.listDividerMode,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(listDividerMode = v) } }
                        )
                        FilenameWrapSlider(
                            filenameMaxLines = workingConfig.filenameMaxLines,
                            onChanged = { v -> updateConfig { it.copy(filenameMaxLines = v) } }
                        )
                        OptionChipRow(
                            label = "File extensions",
                            options = ExtensionDisplayMode.entries,
                            selected = workingConfig.extensionDisplayMode,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(extensionDisplayMode = v) } }
                        )
                        InlineSwitchRow(
                            icon = Icons.Rounded.TextFields,
                            title = "Show details line",
                            checked = workingConfig.listShowMetadataLine,
                            onCheckedChange = { v -> updateConfig { it.copy(listShowMetadataLine = v) } }
                        )
                        if (workingConfig.listShowMetadataLine) {
                            InlineSwitchRow(
                                icon = Icons.Rounded.Tag,
                                title = "Show file size",
                                checked = workingConfig.listShowSize,
                                onCheckedChange = { v -> updateConfig { it.copy(listShowSize = v) } }
                            )
                            InlineSwitchRow(
                                icon = Icons.Rounded.Schedule,
                                title = "Show date",
                                checked = workingConfig.listShowDate,
                                onCheckedChange = { v -> updateConfig { it.copy(listShowDate = v) } }
                            )
                            InlineSwitchRow(
                                icon = Icons.Rounded.FolderOpen,
                                title = "Show folder item count",
                                checked = workingConfig.listShowFolderCount,
                                onCheckedChange = { v -> updateConfig { it.copy(listShowFolderCount = v) } }
                            )
                            InlineSwitchRow(
                                icon = Icons.AutoMirrored.Rounded.Label,
                                title = "Show extra info (duration, pages, ratio)",
                                checked = workingConfig.listShowExtraMeta,
                                onCheckedChange = { v -> updateConfig { it.copy(listShowExtraMeta = v) } }
                            )
                        }
                        ResetModeOptionsButton("Reset List options") {
                            updateConfig { it.resetCustomizationsFor(ViewType.LIST) }
                        }
                    }
                }

                ViewType.DETAILED -> {
                    CollapsibleConfigSection(
                        title = "Detailed elements & info",
                        subtitle = "Badge: ${workingConfig.detailedRightBadge.label} • Snippet: ${if (workingConfig.detailedShowTextSnippet) "${workingConfig.detailedTextSnippetLines}L" else "Off"}",
                        expanded = modeNamesExpanded,
                        onToggle = { modeNamesExpanded = !modeNamesExpanded }
                    ) {
                        InlineSwitchRow(
                            icon = Icons.Rounded.Image,
                            title = "Show preview thumbnail",
                            checked = workingConfig.detailedShowPreview,
                            onCheckedChange = { v -> updateConfig { it.copy(detailedShowPreview = v) } }
                        )
                        InlineSwitchRow(
                            icon = Icons.Rounded.ShortText,
                            title = "Show text/code preview lines",
                            checked = workingConfig.detailedShowTextSnippet,
                            onCheckedChange = { v -> updateConfig { it.copy(detailedShowTextSnippet = v) } }
                        )
                        if (workingConfig.detailedShowTextSnippet) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "Preview lines: ${workingConfig.detailedTextSnippetLines.coerceIn(1, 3)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Slider(
                                    value = workingConfig.detailedTextSnippetLines.coerceIn(1, 3).toFloat(),
                                    onValueChange = { v -> updateConfig { it.copy(detailedTextSnippetLines = v.roundToInt().coerceIn(1, 3)) } },
                                    valueRange = 1f..3f,
                                    steps = 1
                                )
                            }
                        }
                        OptionChipRow(
                            label = "Right-end badge",
                            options = BadgeContent.entries,
                            selected = workingConfig.detailedRightBadge,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(detailedRightBadge = v) } }
                        )
                        if (workingConfig.detailedRightBadge != BadgeContent.NONE) {
                            OptionChipRow(
                                label = "Badge style",
                                options = GalleryBadgeOverlayStyle.entries.filter { it != GalleryBadgeOverlayStyle.TEXT_ONLY },
                                selected = workingConfig.detailedBadgeStyle,
                                optionLabel = { it.label },
                                onSelected = { v -> updateConfig { it.copy(detailedBadgeStyle = v) } }
                            )
                        }
                        OptionChipRow(
                            label = "Row dividers",
                            options = DividerMode.entries,
                            selected = workingConfig.detailedDividerMode,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(detailedDividerMode = v) } }
                        )
                        FilenameWrapSlider(
                            filenameMaxLines = workingConfig.filenameMaxLines,
                            onChanged = { v -> updateConfig { it.copy(filenameMaxLines = v) } }
                        )
                        OptionChipRow(
                            label = "File extensions",
                            options = ExtensionDisplayMode.entries,
                            selected = workingConfig.extensionDisplayMode,
                            optionLabel = { it.label },
                            onSelected = { v -> updateConfig { it.copy(extensionDisplayMode = v) } }
                        )
                        InlineSwitchRow(
                            icon = Icons.Rounded.Tag,
                            title = "Show file size",
                            checked = workingConfig.detailedShowSize,
                            onCheckedChange = { v -> updateConfig { it.copy(detailedShowSize = v) } }
                        )
                        InlineSwitchRow(
                            icon = Icons.Rounded.Schedule,
                            title = "Show date",
                            checked = workingConfig.detailedShowDate,
                            onCheckedChange = { v -> updateConfig { it.copy(detailedShowDate = v) } }
                        )
                        InlineSwitchRow(
                            icon = Icons.Rounded.FolderOpen,
                            title = "Show folder item count",
                            checked = workingConfig.detailedShowFolderCount,
                            onCheckedChange = { v -> updateConfig { it.copy(detailedShowFolderCount = v) } }
                        )
                        InlineSwitchRow(
                            icon = Icons.AutoMirrored.Rounded.Label,
                            title = "Show extra info inline (duration, pages, res)",
                            checked = workingConfig.detailedShowExtraMeta,
                            onCheckedChange = { v -> updateConfig { it.copy(detailedShowExtraMeta = v) } }
                        )
                        ResetModeOptionsButton("Reset Detailed options") {
                            updateConfig { it.resetCustomizationsFor(ViewType.DETAILED) }
                        }
                    }
                }
            }

            // Shared indicators & extras (collapsed by default)
            CollapsibleConfigSection(
                title = "Indicators & extras",
                subtitle = "Dates, pins, hidden icons, source badges & size tint",
                expanded = extrasExpanded,
                onToggle = { extrasExpanded = !extrasExpanded }
            ) {
                OptionChipRow(
                    label = "Date format",
                    options = DateDisplayStyle.entries,
                    selected = workingConfig.dateDisplayStyle,
                    optionLabel = { it.label },
                    onSelected = { v -> updateConfig { it.copy(dateDisplayStyle = v) } }
                )
                InlineSwitchRow(
                    icon = Icons.Rounded.PushPin,
                    title = "Show pinned icon",
                    checked = workingConfig.showPinIndicator,
                    onCheckedChange = { v -> updateConfig { it.copy(showPinIndicator = v) } }
                )
                InlineSwitchRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = "Show manually hidden indicator",
                    checked = workingConfig.showHiddenIndicator,
                    onCheckedChange = { v -> updateConfig { it.copy(showHiddenIndicator = v) } }
                )
                InlineSwitchRow(
                    icon = Icons.Rounded.Lock,
                    title = "Show lock & symlink badges",
                    checked = workingConfig.showLockAndSymlinkBadges,
                    onCheckedChange = { v -> updateConfig { it.copy(showLockAndSymlinkBadges = v) } }
                )
                InlineSwitchRow(
                    icon = Icons.Rounded.Folder,
                    title = "Show source folder badges (Recents/Categories)",
                    checked = workingConfig.showSourceFolderBadges,
                    onCheckedChange = { v -> updateConfig { it.copy(showSourceFolderBadges = v) } }
                )
                InlineSwitchRow(
                    icon = Icons.Rounded.Palette,
                    title = "Show file size tint bar",
                    checked = workingConfig.showSizeTint,
                    onCheckedChange = { v -> updateConfig { it.copy(showSizeTint = v) } }
                )
            }
        }
    }
}

@Composable
private fun ModeTileButton(
    icon: ImageVector,
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.RadioButton
            ),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SliderThumbDot(state: SliderState) {
    Box(
        modifier = Modifier
            .padding(start = if (state.value == 0f) 6.dp else 0.dp)
            .size(16.dp)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
    ) {
        Box(
            modifier = Modifier
                .size(SliderDefaults.TickSize)
                .align(Alignment.Center)
                .background(MaterialTheme.colorScheme.surface, CircleShape)
        )
    }
}

@Composable
private fun FilenameWrapSlider(
    filenameMaxLines: Int,
    onChanged: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        val sliderStep = if (filenameMaxLines >= 6) 6 else filenameMaxLines.coerceIn(1, 5)
        Text(
            text = when {
                filenameMaxLines <= 1 ->
                    stringResource(R.string.filename_wrap_lines) + ": " + stringResource(R.string.filename_wrap_lines_off)
                filenameMaxLines >= 6 ->
                    stringResource(R.string.filename_wrap_lines) + ": " + stringResource(R.string.unlimited)
                else ->
                    stringResource(R.string.filename_wrap_lines) + ": " + stringResource(R.string.filename_wrap_lines_n, filenameMaxLines)
            },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("1", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Space(8.dp)
            Slider(
                value = sliderStep.toFloat(),
                onValueChange = {
                    val v = it.roundToInt().coerceIn(1, 6)
                    onChanged(if (v == 6) Int.MAX_VALUE else v)
                },
                valueRange = 1f..6f,
                steps = 4,
                modifier = Modifier.weight(1f)
            )
            Space(8.dp)
            Text("∞", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PercentSliderRow(
    label: String,
    percent: Int,
    minPercent: Int,
    maxPercent: Int = 100,
    onChanged: (Int) -> Unit
) {
    val clamped = percent.coerceIn(minPercent, maxPercent)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text("$clamped%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = clamped.toFloat(),
            onValueChange = { onChanged(it.roundToInt().coerceIn(minPercent, maxPercent)) },
            valueRange = minPercent.toFloat()..maxPercent.toFloat()
        )
    }
}

@Composable
private fun InlineSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun ResetModeOptionsButton(label: String, onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onClick) {
            Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
            Space(4.dp)
            Text(label)
        }
    }
}

@Composable
private fun SwitchSettingItem(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        onClick = { onCheckedChange(!checked) },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurface
            )

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    }
}