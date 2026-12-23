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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ViewConfigs
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ViewType
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileViewConfigDialog(
    show: Boolean,
    tab: FilesTab,
    onDismissRequest: () -> Unit,
) {
    if (show) {
        val prefs = globalClass.preferencesManager

        var applyToThisPathOnly by remember {
            mutableStateOf(
                prefs.getDefaultViewConfigPrefs() != prefs.getViewConfigPrefsFor(tab.activeFolder)
            )
        }

        var viewType by remember {
            mutableStateOf(tab.viewConfig.effectiveViewType())
        }

        var listColumnCount by remember {
            mutableIntStateOf(tab.viewConfig.listColumnCount.coerceIn(1, 5))
        }

        var detailedColumnCount by remember {
            mutableIntStateOf(tab.viewConfig.detailedColumnCount.coerceIn(1, 3))
        }

        var gridColumnCount by remember {
            mutableIntStateOf(tab.viewConfig.gridColumnCount.coerceIn(1, 8))
        }

        var galleryColumnCount by remember {
            mutableIntStateOf(tab.viewConfig.galleryColumnCount.coerceIn(1, 8))
        }

        var columnCount by remember {
            mutableFloatStateOf(
                when (viewType) {
                    ViewType.GRID -> gridColumnCount.toFloat()
                    ViewType.GALLERY -> galleryColumnCount.toFloat()
                    ViewType.DETAILED -> detailedColumnCount.toFloat()
                    ViewType.LIST -> listColumnCount.toFloat()
                }
            )
        }

        var itemSize by remember {
            mutableIntStateOf(tab.viewConfig.itemSize)
        }

        var cropThumbnails by remember {
            mutableStateOf(tab.viewConfig.cropThumbnails)
        }

        var hideMediaNames by remember {
            mutableStateOf(tab.viewConfig.hideMediaNames)
        }

        var filenameMaxLines by remember {
            mutableIntStateOf(
                if (tab.viewConfig.filenameMaxLines >= 6) Int.MAX_VALUE
                else tab.viewConfig.filenameMaxLines.coerceIn(1, 5)
            )
        }

        fun updateCurrentModeCount(newVal: Int) {
            when (viewType) {
                ViewType.LIST -> listColumnCount = newVal.coerceIn(1, 5)
                ViewType.DETAILED -> detailedColumnCount = newVal.coerceIn(1, 3)
                ViewType.GRID -> gridColumnCount = newVal.coerceIn(1, 8)
                ViewType.GALLERY -> galleryColumnCount = newVal.coerceIn(1, 8)
            }
        }

        fun switchViewType(target: ViewType) {
            updateCurrentModeCount(columnCount.roundToInt())
            viewType = target
            columnCount = when (target) {
                ViewType.GRID -> gridColumnCount.toFloat()
                ViewType.GALLERY -> galleryColumnCount.toFloat()
                ViewType.DETAILED -> detailedColumnCount.toFloat()
                ViewType.LIST -> listColumnCount.toFloat()
            }
        }

        fun saveConfigs() {
            updateCurrentModeCount(columnCount.roundToInt())
            val configs = ViewConfigs(
                viewType = viewType,
                columnCount = when (viewType) {
                    ViewType.GRID -> gridColumnCount
                    ViewType.GALLERY -> galleryColumnCount
                    ViewType.DETAILED -> detailedColumnCount
                    ViewType.LIST -> listColumnCount
                },
                listColumnCount = listColumnCount,
                detailedColumnCount = detailedColumnCount,
                gridColumnCount = gridColumnCount,
                galleryColumnCount = galleryColumnCount,
                cropThumbnails = cropThumbnails,
                galleryMode = viewType == ViewType.GALLERY,
                hideMediaNames = hideMediaNames,
                itemSize = itemSize,
                filenameMaxLines = filenameMaxLines
            )
            if (applyToThisPathOnly) {
                prefs.setViewConfigPrefsFor(tab.activeFolder, configs)
            } else {
                prefs.filenameMaxLines = filenameMaxLines
                prefs.setDefaultViewConfigPrefs(configs)
            }
            tab.viewConfig = configs
        }

        var resetNonce by remember { mutableIntStateOf(0) }
        val scrollState = rememberScrollState()

        fun applyConfigToState(cfg: ViewConfigs) {
            val resolvedType = cfg.effectiveViewType()
            viewType = resolvedType
            listColumnCount = cfg.listColumnCount.coerceIn(1, 5)
            detailedColumnCount = cfg.detailedColumnCount.coerceIn(1, 3)
            gridColumnCount = cfg.gridColumnCount.coerceIn(1, 8)
            galleryColumnCount = cfg.galleryColumnCount.coerceIn(1, 8)
            columnCount = when (resolvedType) {
                ViewType.GRID -> gridColumnCount.toFloat()
                ViewType.GALLERY -> galleryColumnCount.toFloat()
                ViewType.DETAILED -> detailedColumnCount.toFloat()
                ViewType.LIST -> listColumnCount.toFloat()
            }
            itemSize = cfg.itemSize
            cropThumbnails = cfg.cropThumbnails
            hideMediaNames = cfg.hideMediaNames
            filenameMaxLines = if (cfg.filenameMaxLines >= 6) Int.MAX_VALUE else cfg.filenameMaxLines.coerceIn(1, 5)
            resetNonce++
        }

        fun resetToDefaults() {
            if (applyToThisPathOnly) {
                prefs.clearViewConfigPrefsFor(tab.activeFolder)
                val resolved = prefs.getViewConfigPrefsFor(tab.activeFolder)
                applyConfigToState(resolved)
                tab.viewConfig = resolved
            } else {
                val defaultItemSize = com.techflyers.compose.file.explorer.screen.preferences.constant.FileItemSize.MEDIUM.ordinal
                val defaults = ViewConfigs(
                    viewType = ViewType.LIST,
                    columnCount = 1,
                    listColumnCount = 1,
                    detailedColumnCount = 1,
                    gridColumnCount = 4,
                    galleryColumnCount = 3,
                    cropThumbnails = false,
                    galleryMode = false,
                    hideMediaNames = false,
                    itemSize = defaultItemSize,
                    filenameMaxLines = 1
                )
                prefs.filenameMaxLines = 1
                prefs.setDefaultViewConfigPrefs(defaults)
                applyConfigToState(defaults)
                tab.viewConfig = defaults
                runCatching {
                    globalClass.mainActivityManager.state.value.tabs.forEach { openTab ->
                        if (openTab is FilesTab && !prefs.hasCustomViewConfigPrefsFor(openTab.activeFolder)) {
                            openTab.viewConfig = prefs.getViewConfigPrefsFor(openTab.activeFolder)
                        }
                    }
                }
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
                    .padding(bottom = 16.dp)
                    .verticalScroll(scrollState)
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .padding(bottom = 16.dp),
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

                // Scope Selection Card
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

                Space(size = 24.dp)

                // View Type Section
                Text(
                    text = stringResource(R.string.view_type),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup()
                ) {
                    RadioButtonItem(
                        icon = Icons.AutoMirrored.Rounded.ViewList,
                        text = stringResource(R.string.list_view),
                        selected = viewType == ViewType.LIST,
                        onClick = { switchViewType(ViewType.LIST) }
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))

                    RadioButtonItem(
                        icon = Icons.Rounded.GridView,
                        text = stringResource(R.string.grid_view),
                        selected = viewType == ViewType.GRID,
                        onClick = { switchViewType(ViewType.GRID) }
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))

                    RadioButtonItem(
                        icon = Icons.Rounded.Image,
                        text = stringResource(R.string.gallery_mode),
                        selected = viewType == ViewType.GALLERY,
                        onClick = { switchViewType(ViewType.GALLERY) }
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))

                    RadioButtonItem(
                        icon = Icons.Rounded.ViewModule,
                        text = "Detailed View",
                        selected = viewType == ViewType.DETAILED,
                        onClick = { switchViewType(ViewType.DETAILED) }
                    )
                }

                Space(size = 24.dp)

                // Column Count Section
                Text(
                    text = stringResource(R.string.properties),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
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
                                columnCount.roundToInt()
                            ) else stringResource(R.string.column_count, columnCount.roundToInt()),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = minCols.toInt().toString(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Space(8.dp)

                            val columnSliderState = remember(viewType, resetNonce) {
                                SliderState(columnCount.coerceIn(minCols, maxCols), sliderSteps, minCols..maxCols)
                            }
                            Slider(
                                state = columnSliderState,
                                onValueChange = {
                                    columnSliderState.value = it
                                    columnCount = it
                                    updateCurrentModeCount(it.roundToInt())
                                },
                                modifier = Modifier.weight(1f),
                                thumb = {
                                    Box(
                                        modifier = Modifier
                                            .padding(0.dp)
                                            .padding(start = if (it.value == 0f) 8.dp else 0.dp)
                                            .size(16.dp)
                                            .background(
                                                MaterialTheme.colorScheme.primary,
                                                CircleShape
                                            )
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(SliderDefaults.TickSize)
                                                .align(Alignment.Center)
                                                .background(
                                                    color = MaterialTheme.colorScheme.surface,
                                                    shape = CircleShape
                                                )
                                        )
                                    }
                                },
                                track = {
                                    SliderDefaults.Track(
                                        sliderState = it,
                                        thumbTrackGapSize = 0.dp
                                    )
                                }
                            )

                            Space(8.dp)

                            Text(
                                text = maxCols.toInt().toString(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Space(12.dp)

                        Text(
                            text = if (isGridOrGallery && cropThumbnails) stringResource(
                                R.string.font_size
                            )
                            else stringResource(
                                R.string.item_size
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        val itemSizeSliderState = remember(resetNonce) { SliderState(itemSize.toFloat(), 3, 0f..4f) }
                        Slider(
                            state = itemSizeSliderState,
                            onValueChange = { itemSizeSliderState.value = it; itemSize = it.roundToInt() },
                            modifier = Modifier.fillMaxWidth(),
                            thumb = {
                                Box(
                                    modifier = Modifier
                                        .padding(0.dp)
                                        .size(16.dp)
                                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(SliderDefaults.TickSize)
                                            .align(Alignment.Center)
                                            .background(
                                                color = MaterialTheme.colorScheme.surface,
                                                shape = CircleShape
                                            )
                                    )
                                }
                            },
                            track = {
                                SliderDefaults.Track(
                                    sliderState = it,
                                    thumbTrackGapSize = 0.dp
                                )
                            }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.small),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(R.string.large),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Space(size = 24.dp)

                // Display Options Section
                Text(
                    text = stringResource(R.string.display_options),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    SwitchSettingItem(
                        icon = Icons.Rounded.CropFree,
                        title = stringResource(
                            R.string.crop_in_thumbnails
                        ),
                        checked = cropThumbnails,
                        onCheckedChange = { cropThumbnails = it }
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(
                        horizontal = 8.dp,
                        vertical = 4.dp
                    )
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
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
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "1",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Space(8.dp)
                            Slider(
                                value = sliderStep.toFloat(),
                                onValueChange = {
                                    val v = it.roundToInt().coerceIn(1, 6)
                                    filenameMaxLines = if (v == 6) Int.MAX_VALUE else v
                                },
                                valueRange = 1f..6f,
                                steps = 4,
                                modifier = Modifier.weight(1f)
                            )
                            Space(8.dp)
                            Text(
                                text = "∞",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (viewType == ViewType.GALLERY) {
                    HorizontalDivider(
                        modifier = Modifier.padding(
                            horizontal = 8.dp,
                            vertical = 4.dp
                        )
                    )

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        SwitchSettingItem(
                            icon = Icons.Rounded.TextFields,
                            title = stringResource(R.string.hide_media_names),
                            checked = hideMediaNames,
                            onCheckedChange = { hideMediaNames = it }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioButtonItem(
    icon: ImageVector,
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.RadioButton
            ),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )

            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f)
            )

            RadioButton(
                selected = selected,
                onClick = null
            )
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