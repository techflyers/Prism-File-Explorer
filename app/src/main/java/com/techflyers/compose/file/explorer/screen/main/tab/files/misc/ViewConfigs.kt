package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import com.techflyers.compose.file.explorer.App.Companion.globalClass
import kotlinx.serialization.Serializable

@Serializable
data class ViewConfigs(
    val viewType: ViewType = ViewType.LIST,
    val columnCount: Int = 1,
    val listColumnCount: Int = 1,
    val detailedColumnCount: Int = 1,
    val gridColumnCount: Int = 4,
    val galleryColumnCount: Int = 3,
    val cropThumbnails: Boolean = false,
    val galleryMode: Boolean = false,
    val hideMediaNames: Boolean = false,
    val itemSize: Int = globalClass.preferencesManager.itemSize,
    val filenameMaxLines: Int = globalClass.preferencesManager.filenameMaxLines
) {
    fun effectiveViewType(): ViewType =
        if (viewType == ViewType.GRID && galleryMode) ViewType.GALLERY else viewType

    fun effectiveColumnCount(): Int = when (effectiveViewType()) {
        ViewType.LIST -> listColumnCount.coerceIn(1, 5)
        ViewType.DETAILED -> detailedColumnCount.coerceIn(1, 3)
        ViewType.GRID -> gridColumnCount.coerceIn(1, 8)
        ViewType.GALLERY -> galleryColumnCount.coerceIn(1, 8)
    }

    fun isGallery(): Boolean = effectiveViewType() == ViewType.GALLERY

    fun isGridOrGallery(): Boolean = effectiveViewType().let {
        it == ViewType.GRID || it == ViewType.GALLERY
    }

    fun withViewType(newType: ViewType): ViewConfigs {
        val nextCols = when (newType) {
            ViewType.LIST -> listColumnCount.coerceIn(1, 5)
            ViewType.DETAILED -> detailedColumnCount.coerceIn(1, 3)
            ViewType.GRID -> gridColumnCount.coerceIn(1, 8)
            ViewType.GALLERY -> galleryColumnCount.coerceIn(1, 8)
        }
        return copy(
            viewType = newType,
            galleryMode = newType == ViewType.GALLERY,
            columnCount = nextCols
        )
    }

    fun withColumnCountForCurrentMode(newCount: Int): ViewConfigs = when (effectiveViewType()) {
        ViewType.LIST -> newCount.coerceIn(1, 5).let { copy(listColumnCount = it, columnCount = it) }
        ViewType.DETAILED -> newCount.coerceIn(1, 3).let { copy(detailedColumnCount = it, columnCount = it) }
        ViewType.GRID -> newCount.coerceIn(1, 8).let { copy(gridColumnCount = it, columnCount = it) }
        ViewType.GALLERY -> newCount.coerceIn(1, 8).let { copy(galleryColumnCount = it, columnCount = it, galleryMode = true) }
    }
}
