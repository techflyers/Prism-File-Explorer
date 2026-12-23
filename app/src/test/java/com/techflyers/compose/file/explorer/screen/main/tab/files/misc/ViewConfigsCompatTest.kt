package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import org.junit.Assert.assertEquals
import org.junit.Test

class ViewConfigsCompatTest {

    @Test
    fun legacyGridWithGalleryModeMapsToGalleryViewType() {
        val legacy = ViewConfigs(
            viewType = ViewType.GRID,
            galleryMode = true,
            gridColumnCount = 5,
            galleryColumnCount = 2,
            listColumnCount = 2,
            itemSize = 2,
            filenameMaxLines = 2
        )
        assertEquals(ViewType.GALLERY, legacy.effectiveViewType())
        assertEquals(2, legacy.effectiveColumnCount())
    }

    @Test
    fun switchingViewTypesPreservesIndependentColumnCounts() {
        val initial = ViewConfigs(
            viewType = ViewType.LIST,
            columnCount = 2,
            listColumnCount = 2,
            gridColumnCount = 6,
            galleryColumnCount = 1,
            itemSize = 2,
            filenameMaxLines = 2
        )
        val grid = initial.withViewType(ViewType.GRID)
        assertEquals(6, grid.effectiveColumnCount())
        val gallery = grid.withViewType(ViewType.GALLERY)
        assertEquals(1, gallery.effectiveColumnCount())
        val backToList = gallery.withViewType(ViewType.LIST)
        assertEquals(2, backToList.effectiveColumnCount())
    }

    @Test
    fun switchingBetweenListAndDetailedDoesNotClobberListColumnCount() {
        val list4 = ViewConfigs(
            viewType = ViewType.LIST,
            columnCount = 4,
            listColumnCount = 4,
            detailedColumnCount = 2,
            gridColumnCount = 5,
            galleryColumnCount = 3,
            itemSize = 2,
            filenameMaxLines = 2
        )
        val detailed = list4.withViewType(ViewType.DETAILED)
        assertEquals(2, detailed.effectiveColumnCount())
        val detailedUpdated = detailed.withColumnCountForCurrentMode(1)
        assertEquals(1, detailedUpdated.effectiveColumnCount())
        val backToList = detailedUpdated.withViewType(ViewType.LIST)
        assertEquals(4, backToList.effectiveColumnCount())
    }
}
