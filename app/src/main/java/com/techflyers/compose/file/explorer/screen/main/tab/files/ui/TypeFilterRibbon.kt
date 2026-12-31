package com.techflyers.compose.file.explorer.screen.main.tab.files.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.appJson
import com.techflyers.compose.file.explorer.common.fromJson
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.TimeFilterOption
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.VirtualFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.CompactFilterChip
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.CompactFilterCustomizeButton
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FilterConfigManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FilterScope
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.FilterCustomizationDialog

@Composable
fun TypeFilterRibbon(tab: FilesTab) {
    if (tab.activeFolder is VirtualFileHolder) return
    val prefs = globalClass.preferencesManager
    if (!prefs.showDirectoryTypeFilterRibbon) return
    if (tab.isLoading && tab.activeFolderContent.isEmpty()) return

    var showCustomizeDialog by remember { mutableStateOf(false) }
    var showTimeMenu by remember { mutableStateOf(false) }
    var showCustomTimeDialog by remember { mutableStateOf(false) }
    val activeTimeFilter = tab.selectedTimeFilter
    val activeCustomHours = tab.customTimeFilterHours
    val customTimeRanges = remember(prefs.customTimeRangesHoursJson) {
        fromJson<List<Int>>(prefs.customTimeRangesHoursJson)?.distinct()?.sorted() ?: emptyList()
    }
    val configuredFilters = remember(prefs.generalFiltersConfigJson, prefs.filterConfigVersion) {
        FilterConfigManager.getGeneralFilters().filter { it.isEnabled }
    }
    val textFilterEnabled = remember(configuredFilters) {
        configuredFilters.any { it.isTextFilter() }
    }
    LaunchedEffect(textFilterEnabled) {
        if (!textFilterEnabled && (tab.showTextFilterBar || tab.filterQuery.isNotBlank())) {
            tab.showTextFilterBar = false
            if (tab.filterQuery.isNotBlank()) {
                tab.filterQuery = ""
                tab.updateContentSnapshot()
                tab.pruneSelectionToVisible()
                tab.requestHomeToolbarUpdate()
            }
        }
    }

    if (showCustomTimeDialog) {
        var amountText by remember { mutableStateOf("12") }
        var isDays by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showCustomTimeDialog = false },
            title = { Text("Custom time range") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { s -> amountText = s.filter { it.isDigit() }.take(4) },
                        label = { Text(if (isDays) "Last N days" else "Last N hours") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !isDays,
                            onClick = { isDays = false },
                            label = { Text("Hours") }
                        )
                        FilterChip(
                            selected = isDays,
                            onClick = { isDays = true },
                            label = { Text("Days") }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val n = amountText.toIntOrNull()?.coerceAtLeast(1) ?: return@TextButton
                        val hours = if (isDays) n * 24 else n
                        val nextRanges = (customTimeRanges + hours).distinct().sorted()
                        prefs.customTimeRangesHoursJson = appJson.encodeToString(nextRanges)
                        tab.selectedTimeFilter = TimeFilterOption.ALL
                        tab.customTimeFilterHours = hours
                        tab.updateContentSnapshot()
                        tab.pruneSelectionToVisible()
                        tab.requestHomeToolbarUpdate()
                        showCustomTimeDialog = false
                    }
                ) { Text(stringResource(R.string.apply)) }
            },
            dismissButton = {
                TextButton(onClick = { showCustomTimeDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showCustomizeDialog) {
        FilterCustomizationDialog(
            initialScope = FilterScope.GENERAL,
            onDismiss = { showCustomizeDialog = false },
            onUpdated = {
                tab.updateContentSnapshot()
                tab.pruneSelectionToVisible()
                tab.requestHomeToolbarUpdate()
            }
        )
    }

    val selectedFilters = tab.selectedTypeFilters

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item(key = "all") {
            val isAll = selectedFilters.isEmpty() && activeTimeFilter == TimeFilterOption.ALL && activeCustomHours == null && tab.filterQuery.isBlank()
            CompactFilterChip(
                label = stringResource(R.string.all),
                selected = isAll,
                onClick = {
                    tab.selectedTypeFilters = emptySet()
                    tab.selectedTimeFilter = TimeFilterOption.ALL
                    tab.customTimeFilterHours = null
                    tab.filterQuery = ""
                    tab.updateContentSnapshot()
                    tab.pruneSelectionToVisible()
                    tab.requestHomeToolbarUpdate()
                },
                onLongClick = { showCustomizeDialog = true }
            )
        }

        items(configuredFilters, key = { it.id }) { filterItem ->
            if (filterItem.isTextFilter()) {
                val isTextFilterActive = tab.showTextFilterBar || tab.filterQuery.isNotBlank()
                CompactFilterChip(
                    label = if (tab.filterQuery.isNotBlank()) "${filterItem.name}: ${tab.filterQuery}" else filterItem.name,
                    selected = isTextFilterActive,
                    onClick = {
                        tab.showTextFilterBar = !tab.showTextFilterBar
                    },
                    onLongClick = { showCustomizeDialog = true },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Filter by text",
                            modifier = Modifier.size(14.dp),
                            tint = if (isTextFilterActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
            } else if (filterItem.isTimeFilter()) {
                val isTimeActive = activeTimeFilter != TimeFilterOption.ALL || activeCustomHours != null
                val timeLabel = when {
                    activeCustomHours != null -> {
                        val h = activeCustomHours
                        if (h % 24 == 0) "${filterItem.name}: Last ${h / 24}d" else "${filterItem.name}: Last ${h}h"
                    }
                    activeTimeFilter != TimeFilterOption.ALL -> "${filterItem.name}: ${activeTimeFilter.label}"
                    else -> filterItem.name
                }
                Box {
                    CompactFilterChip(
                        label = timeLabel,
                        selected = isTimeActive,
                        onClick = { showTimeMenu = true },
                        onLongClick = { showCustomizeDialog = true },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.AccessTime,
                                contentDescription = "Time filter",
                                modifier = Modifier.size(14.dp),
                                tint = if (isTimeActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDropDown,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (isTimeActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                    DropdownMenu(
                        expanded = showTimeMenu,
                        onDismissRequest = { showTimeMenu = false }
                    ) {
                        TimeFilterOption.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                leadingIcon = {
                                    if (option == activeTimeFilter && activeCustomHours == null) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                },
                                onClick = {
                                    tab.customTimeFilterHours = null
                                    tab.selectedTimeFilter = option
                                    tab.updateContentSnapshot()
                                    tab.pruneSelectionToVisible()
                                    tab.requestHomeToolbarUpdate()
                                    showTimeMenu = false
                                }
                            )
                        }
                        if (customTimeRanges.isNotEmpty()) {
                            HorizontalDivider()
                            customTimeRanges.forEach { hours ->
                                val label = if (hours % 24 == 0) "Last ${hours / 24} days" else "Last $hours hours"
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    leadingIcon = {
                                        if (activeCustomHours == hours) {
                                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        }
                                    },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = {
                                                val updated = customTimeRanges.filter { it != hours }
                                                prefs.customTimeRangesHoursJson = appJson.encodeToString(updated)
                                                if (tab.customTimeFilterHours == hours) {
                                                    tab.customTimeFilterHours = null
                                                    tab.updateContentSnapshot()
                                                }
                                            },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete range", modifier = Modifier.size(14.dp))
                                        }
                                    },
                                    onClick = {
                                        tab.selectedTimeFilter = TimeFilterOption.ALL
                                        tab.customTimeFilterHours = hours
                                        tab.updateContentSnapshot()
                                        tab.pruneSelectionToVisible()
                                        tab.requestHomeToolbarUpdate()
                                        showTimeMenu = false
                                    }
                                )
                            }
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Custom range…") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                showTimeMenu = false
                                showCustomTimeDialog = true
                            }
                        )
                    }
                }
            } else {
                val selected = filterItem.id in selectedFilters
                CompactFilterChip(
                    label = filterItem.name,
                    selected = selected,
                    onClick = {
                        tab.selectedTypeFilters = if (selected) {
                            selectedFilters - filterItem.id
                        } else {
                            selectedFilters + filterItem.id
                        }
                        tab.updateContentSnapshot()
                        tab.pruneSelectionToVisible()
                        tab.requestHomeToolbarUpdate()
                    },
                    onLongClick = { showCustomizeDialog = true }
                )
            }
        }
        item(key = "customize_general_filters") {
            CompactFilterCustomizeButton(
                onClick = { showCustomizeDialog = true }
            )
        }
    }
}
