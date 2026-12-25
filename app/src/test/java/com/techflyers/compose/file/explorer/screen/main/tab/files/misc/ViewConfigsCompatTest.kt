package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun legacyJsonDeserializesWithSafeCustomizationDefaults() {
        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
        val legacyJson = """
            {
                "viewType": "GALLERY",
                "columnCount": 3,
                "galleryMode": true,
                "hideMediaNames": true,
                "itemSize": 2,
                "filenameMaxLines": 2
            }
        """.trimIndent()
        val parsed = json.decodeFromString<ViewConfigs>(legacyJson)
        assertEquals(ViewType.GALLERY, parsed.effectiveViewType())
        assertEquals(BadgeContent.EXT_AND_META, parsed.galleryTopLeftBadge)
        assertEquals(BadgeContent.SIZE, parsed.galleryTopRightBadge)
        assertEquals(BadgeContent.NONE, parsed.galleryBottomLeftBadge)
        assertEquals(BadgeContent.NONE, parsed.galleryBottomRightBadge)
        assertEquals(GalleryFilenamePosition.OVERLAY_BOTTOM, parsed.galleryFilenamePosition)
        assertEquals(GalleryNameVisibility.HIDE_MEDIA, parsed.effectiveGalleryNameVisibility())
        assertEquals(TileAspectRatio.SQUARE, parsed.galleryAspectRatio)
        assertTrue(parsed.listShowIcons)
        assertTrue(parsed.detailedShowPreview)
        assertTrue(parsed.detailedShowTextSnippet)
        assertEquals(1, parsed.detailedTextSnippetLines)
        assertEquals(BadgeContent.EXT_AND_META, parsed.detailedRightBadge)
        assertTrue(parsed.gridShowMetadataLine)
        assertTrue(parsed.gridShowSize)
        assertFalse(parsed.gridShowDate)
    }

    @Test
    fun resetCustomizationsForModeOnlyResetsTargetMode() {
        val customized = ViewConfigs.defaults(itemSize = 2, filenameMaxLines = 2).copy(
            galleryTopLeftBadge = BadgeContent.DATE,
            galleryFilenamePosition = GalleryFilenamePosition.BELOW,
            galleryNameVisibility = GalleryNameVisibility.HIDE_ALL,
            galleryShowMediaTypeIndicator = true,
            gridCornerBadgeTopLeft = BadgeContent.EXT_ONLY,
            listShowIcons = false,
            detailedTextSnippetLines = 3
        )
        val afterGalleryReset = customized.resetCustomizationsFor(ViewType.GALLERY)
        assertEquals(BadgeContent.EXT_AND_META, afterGalleryReset.galleryTopLeftBadge)
        assertEquals(GalleryFilenamePosition.OVERLAY_BOTTOM, afterGalleryReset.galleryFilenamePosition)
        assertEquals(GalleryNameVisibility.SHOW_ALL, afterGalleryReset.galleryNameVisibility)
        assertFalse(afterGalleryReset.galleryShowMediaTypeIndicator)
        // Other modes stay untouched
        assertEquals(BadgeContent.EXT_ONLY, afterGalleryReset.gridCornerBadgeTopLeft)
        assertFalse(afterGalleryReset.listShowIcons)
        assertEquals(3, afterGalleryReset.detailedTextSnippetLines)
    }
}
