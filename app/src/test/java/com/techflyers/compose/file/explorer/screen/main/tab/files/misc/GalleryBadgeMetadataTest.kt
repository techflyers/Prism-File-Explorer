package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.formatFolderItemCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryBadgeMetadataTest {

    @Test
    fun shouldShowGallerySplitBadges_respectsDynamicWidthThreshold() {
        assertFalse(GalleryBadgeMetadata.shouldShowGallerySplitBadges(64f))
        assertFalse(GalleryBadgeMetadata.shouldShowGallerySplitBadges(91.9f))
        assertTrue(GalleryBadgeMetadata.shouldShowGallerySplitBadges(92f))
        assertTrue(GalleryBadgeMetadata.shouldShowGallerySplitBadges(140f))
    }

    @Test
    fun formatGalleryTopLeftBadge_combinesExtAndMetaWithoutDuplication() {
        assertEquals("JPG • 4K", GalleryBadgeMetadata.formatGalleryTopLeftBadge("jpg", "4K"))
        assertEquals("PDF • 12p", GalleryBadgeMetadata.formatGalleryTopLeftBadge("PDF", "12p"))
        assertEquals("ZIP", GalleryBadgeMetadata.formatGalleryTopLeftBadge("zip", null))
        assertEquals("ZIP", GalleryBadgeMetadata.formatGalleryTopLeftBadge("ZIP", "zip"))
        assertEquals("12p", GalleryBadgeMetadata.formatGalleryTopLeftBadge("", "12p"))
        assertNull(GalleryBadgeMetadata.formatGalleryTopLeftBadge("", ""))
    }

    @Test
    fun stripExtensionForGalleryBadge_stripsOnlyWhenSafeAndShown() {
        assertEquals(
            "vacation",
            GalleryBadgeMetadata.stripExtensionForGalleryBadge("vacation.JPG", "jpg", isFolder = false, badgeShowsExtension = true)
        )
        assertEquals(
            "archive.tar",
            GalleryBadgeMetadata.stripExtensionForGalleryBadge("archive.tar.gz", "gz", isFolder = false, badgeShowsExtension = true)
        )
        assertEquals(
            "my.folder",
            GalleryBadgeMetadata.stripExtensionForGalleryBadge("my.folder", "folder", isFolder = true, badgeShowsExtension = true)
        )
        assertEquals(
            ".gitignore",
            GalleryBadgeMetadata.stripExtensionForGalleryBadge(".gitignore", "gitignore", isFolder = false, badgeShowsExtension = true)
        )
        assertEquals(
            "report.pdf",
            GalleryBadgeMetadata.stripExtensionForGalleryBadge("report.pdf", "pdf", isFolder = false, badgeShowsExtension = false)
        )
    }

    @Test
    fun documentPageCount_supportsPdfAndOfficeExtensions() {
        assertTrue(DocumentPageCount.supportsExtension("pdf"))
        assertTrue(DocumentPageCount.supportsExtension("PDF"))
        assertTrue(DocumentPageCount.supportsExtension("docx"))
        assertTrue(DocumentPageCount.supportsExtension("docm"))
        assertTrue(DocumentPageCount.supportsExtension("pptx"))
        assertTrue(DocumentPageCount.supportsExtension("pptm"))
        assertTrue(DocumentPageCount.supportsExtension("ppsx"))
        assertTrue(DocumentPageCount.supportsExtension("xlsx"))
        assertTrue(DocumentPageCount.supportsExtension("xlsm"))
        assertFalse(DocumentPageCount.supportsExtension("jpg"))
        assertFalse(DocumentPageCount.supportsExtension("txt"))
    }

    @Test
    fun formatFolderItemCount_singularizesOneItem() {
        assertEquals("Folder", formatFolderItemCount(null))
        assertEquals("Folder", formatFolderItemCount(""))
        assertEquals("1 item", formatFolderItemCount("1"))
        assertEquals("1 item", formatFolderItemCount(" 1 "))
        assertEquals("0 items", formatFolderItemCount("0"))
        assertEquals("2 items", formatFolderItemCount("2"))
        assertEquals("42 items", formatFolderItemCount("42"))
    }

    @Test
    fun formatDocumentCountBadge_usesAccurateUnitsForOfficeTypes() {
        assertEquals("12p", GalleryBadgeMetadata.formatDocumentCountBadge(DocumentPageCount.Count(12, "pages")))
        assertEquals("1p", GalleryBadgeMetadata.formatDocumentCountBadge(DocumentPageCount.Count(1, "page")))
        assertEquals("8 sl", GalleryBadgeMetadata.formatDocumentCountBadge(DocumentPageCount.Count(8, "slides")))
        assertEquals("1 sl", GalleryBadgeMetadata.formatDocumentCountBadge(DocumentPageCount.Count(1, "slide")))
        assertEquals("4 sh", GalleryBadgeMetadata.formatDocumentCountBadge(DocumentPageCount.Count(4, "sheets")))
        assertEquals("1 sh", GalleryBadgeMetadata.formatDocumentCountBadge(DocumentPageCount.Count(1, "sheet")))
    }
}
