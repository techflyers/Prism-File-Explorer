package com.techflyers.compose.file.explorer.screen.main.tab.files.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.limitLength
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.SourceFolderResolver
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesRow(tab: FilesTab) {
    val currentSelectedIndex = tab.selectedCategory?.let { tab.categories.indexOf(it) + 1 } ?: 0
    var selectedIndex by remember(currentSelectedIndex) {
        mutableIntStateOf(currentSelectedIndex)
    }

    var dragAccum by remember { mutableIntStateOf(0) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gestureSensitivity = globalClass.preferencesManager.gestureSensitivityPercent
    val categorySwipeThresholdPx = with(density) {
        com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity
            .scaledDistance(
                com.techflyers.compose.file.explorer.screen.main.misc.GestureSensitivity.BASE_CATEGORIES_SWIPE_DP,
                gestureSensitivity
            ).dp.toPx()
    }
    PrimaryScrollableTabRow(
        selectedTabIndex = selectedIndex,
        edgePadding = 0.dp,
        divider = {},
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.pointerInput(tab.categories.size, selectedIndex, categorySwipeThresholdPx) {
            if (globalClass.preferencesManager.disableNavigationGestures) return@pointerInput
            detectHorizontalDragGestures(
                onDragEnd = {
                    val threshold = categorySwipeThresholdPx
                    when {
                        dragAccum < -threshold && selectedIndex < tab.categories.size -> {
                            val next = selectedIndex + 1
                            selectedIndex = next
                            tab.switchSubCategoryToIndex(next, direction = 1)
                        }
                        dragAccum > threshold && selectedIndex > 0 -> {
                            val prev = selectedIndex - 1
                            selectedIndex = prev
                            tab.switchSubCategoryToIndex(prev, direction = -1)
                        }
                    }
                    dragAccum = 0
                },
                onHorizontalDrag = { _, dragAmount ->
                    dragAccum += dragAmount.toInt()
                }
            )
        }
    ) {
        Tab(
            selected = selectedIndex == 0,
            onClick = {
                if (selectedIndex != 0) {
                    val dir = -1
                    selectedIndex = 0
                    tab.switchSubCategoryToIndex(0, direction = dir)
                }
            },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (selectedIndex == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(text = stringResource(R.string.all))
                }
            }
        )
        tab.categories.forEachIndexed { idx, it ->
            val catIdx = idx + 1
            val sourceInfo = remember(it.data) {
                (it.data as? File)?.let { file -> SourceFolderResolver.resolve(file) }
            }
            Tab(
                selected = selectedIndex == catIdx,
                onClick = {
                    if (selectedIndex != catIdx) {
                        val dir = if (catIdx > selectedIndex) 1 else -1
                        selectedIndex = catIdx
                        tab.switchSubCategoryToIndex(catIdx, direction = dir)
                    }
                },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (sourceInfo != null) {
                            SourceFolderIcon(sourceInfo = sourceInfo, size = 16.dp)
                        }
                        Text(text = it.name.limitLength(18))
                    }
                }
            )
        }
    }
}
