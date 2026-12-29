package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import androidx.compose.ui.text.style.TextAlign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewDisplayHelpersTest {

    @Test
    fun shouldShowBadge_respectsRuleAndTileWidth() {
        assertFalse(ViewDisplayHelpers.shouldShowBadge(BadgeVisibilityRule.AUTO, 80f, isFolder = false))
        assertTrue(ViewDisplayHelpers.shouldShowBadge(BadgeVisibilityRule.AUTO, 92f, isFolder = false))
        assertTrue(ViewDisplayHelpers.shouldShowBadge(BadgeVisibilityRule.ALWAYS, 48f, isFolder = true))
        assertTrue(ViewDisplayHelpers.shouldShowBadge(BadgeVisibilityRule.FILES_ONLY, 48f, isFolder = false))
        assertFalse(ViewDisplayHelpers.shouldShowBadge(BadgeVisibilityRule.FILES_ONLY, 140f, isFolder = true))
    }

    @Test
    fun formatBadgeText_handlesAllBadgeModesForFilesAndFolders() {
        val fileData = ItemBadgeData(extAndMeta = "JPG • 4K", extOnly = "JPG", metaOnly = "4K", folderCount = null)
        val folderData = ItemBadgeData(folderCount = "12")

        assertNull(ViewDisplayHelpers.formatBadgeText(BadgeContent.NONE, false, "jpg", fileData, "4.2 MB", "2h ago"))
        assertEquals("JPG • 4K", ViewDisplayHelpers.formatBadgeText(BadgeContent.EXT_AND_META, false, "jpg", fileData, "4.2 MB", "2h ago"))
        assertEquals("JPG", ViewDisplayHelpers.formatBadgeText(BadgeContent.EXT_ONLY, false, "jpg", fileData, "4.2 MB", "2h ago"))
        assertEquals("4K", ViewDisplayHelpers.formatBadgeText(BadgeContent.META_ONLY, false, "jpg", fileData, "4.2 MB", "2h ago"))
        assertEquals("4.2 MB", ViewDisplayHelpers.formatBadgeText(BadgeContent.SIZE, false, "jpg", fileData, "4.2 MB", "2h ago"))
        assertEquals("2h ago", ViewDisplayHelpers.formatBadgeText(BadgeContent.DATE, false, "jpg", fileData, "4.2 MB", "2h ago"))
        assertNull(ViewDisplayHelpers.formatBadgeText(BadgeContent.FOLDER_COUNT, false, "jpg", fileData, "4.2 MB", "2h ago"))

        assertEquals("12", ViewDisplayHelpers.formatBadgeText(BadgeContent.EXT_AND_META, true, "", folderData, null, "2h ago"))
        assertNull(ViewDisplayHelpers.formatBadgeText(BadgeContent.EXT_ONLY, true, "", folderData, null, "2h ago"))
        assertEquals("12", ViewDisplayHelpers.formatBadgeText(BadgeContent.SIZE, true, "", folderData, null, "2h ago"))
        assertNull(ViewDisplayHelpers.formatBadgeText(BadgeContent.FOLDER_COUNT, true, "", folderData, null, "2h ago", showFolderCount = false))
    }

    @Test
    fun formatDisplayName_respectsExtensionModesAndBadgeStripping() {
        assertEquals(
            "photo" to true,
            ViewDisplayHelpers.formatDisplayName("photo.jpg", "jpg", false, ExtensionDisplayMode.AUTO, false, true, true)
        )
        assertEquals(
            "photo.jpg" to false,
            ViewDisplayHelpers.formatDisplayName("photo.jpg", "jpg", false, ExtensionDisplayMode.AUTO, false, false, true)
        )
        assertEquals(
            "photo" to true,
            ViewDisplayHelpers.formatDisplayName("photo.jpg", "jpg", false, ExtensionDisplayMode.SHOW, true, true, true)
        )
        assertEquals(
            "photo.jpg" to false,
            ViewDisplayHelpers.formatDisplayName("photo.jpg", "jpg", false, ExtensionDisplayMode.SHOW, true, false, false)
        )
        assertEquals(
            "photo" to true,
            ViewDisplayHelpers.formatDisplayName("photo.jpg", "jpg", false, ExtensionDisplayMode.HIDE, false, false, false)
        )
        assertEquals(
            "my.folder" to true,
            ViewDisplayHelpers.formatDisplayName("my.folder", "folder", true, ExtensionDisplayMode.HIDE, true, true, true)
        )
    }

    @Test
    fun shouldShowGalleryAndGridNames_coverEveryVisibilityOption() {
        assertFalse(ViewDisplayHelpers.shouldShowGalleryName(GalleryNameVisibility.SHOW_ALL, GalleryFilenamePosition.HIDDEN, false, false))
        assertTrue(ViewDisplayHelpers.shouldShowGalleryName(GalleryNameVisibility.SHOW_ALL, GalleryFilenamePosition.BELOW, false, true))
        assertFalse(ViewDisplayHelpers.shouldShowGalleryName(GalleryNameVisibility.HIDE_MEDIA, GalleryFilenamePosition.OVERLAY_BOTTOM, false, true))
        assertTrue(ViewDisplayHelpers.shouldShowGalleryName(GalleryNameVisibility.HIDE_MEDIA, GalleryFilenamePosition.OVERLAY_BOTTOM, false, false))
        assertFalse(ViewDisplayHelpers.shouldShowGalleryName(GalleryNameVisibility.HIDE_FOLDERS, GalleryFilenamePosition.OVERLAY_BOTTOM, true, false))
        assertTrue(ViewDisplayHelpers.shouldShowGalleryName(GalleryNameVisibility.HIDE_FOLDERS, GalleryFilenamePosition.OVERLAY_BOTTOM, false, true))
        assertFalse(ViewDisplayHelpers.shouldShowGalleryName(GalleryNameVisibility.HIDE_FILES, GalleryFilenamePosition.OVERLAY_BOTTOM, false, false))
        assertTrue(ViewDisplayHelpers.shouldShowGalleryName(GalleryNameVisibility.HIDE_FILES, GalleryFilenamePosition.OVERLAY_BOTTOM, true, false))
        assertFalse(ViewDisplayHelpers.shouldShowGalleryName(GalleryNameVisibility.HIDE_ALL, GalleryFilenamePosition.BELOW, true, false))

        assertTrue(ViewDisplayHelpers.shouldShowGridName(GridNameVisibility.SHOW_ALL, true))
        assertFalse(ViewDisplayHelpers.shouldShowGridName(GridNameVisibility.HIDE_MEDIA, true))
        assertTrue(ViewDisplayHelpers.shouldShowGridName(GridNameVisibility.HIDE_MEDIA, false))
        assertFalse(ViewDisplayHelpers.shouldShowGridName(GridNameVisibility.HIDE_ALL, false))
    }

    @Test
    fun filterFileDetailsLeft_filtersSizeFolderCountAndExtraMetaAccurately() {
        assertEquals(
            "4.2 MB",
            ViewDisplayHelpers.filterFileDetailsLeft("4.2 MB • 12 pages", false, "4.2 MB", showSize = true, showFolderCount = true, showExtraMeta = false)
        )
        assertEquals(
            "12 pages",
            ViewDisplayHelpers.filterFileDetailsLeft("4.2 MB • 12 pages", false, "4.2 MB", showSize = false, showFolderCount = true, showExtraMeta = true)
        )
        assertEquals(
            "MyApp",
            ViewDisplayHelpers.filterFileDetailsLeft("MyApp • 18 MB", false, "18 MB", showSize = false, showFolderCount = true, showExtraMeta = true)
        )
        assertEquals(
            "",
            ViewDisplayHelpers.filterFileDetailsLeft("2 folders • 5 files", true, null, showSize = true, showFolderCount = false, showExtraMeta = true)
        )
        assertEquals(
            "2 folders • 5 files",
            ViewDisplayHelpers.filterFileDetailsLeft("2 folders • 5 files", true, null, showSize = false, showFolderCount = true, showExtraMeta = false)
        )
    }

    @Test
    fun resolverHelpers_matchExpectedDefaultsAndOverrides() {
        assertEquals(TextAlign.Center, ViewDisplayHelpers.resolveTextAlign(FilenameTextAlignment.AUTO, TextAlign.Center))
        assertEquals(TextAlign.Start, ViewDisplayHelpers.resolveTextAlign(FilenameTextAlignment.START, TextAlign.Center))
        assertTrue(ViewDisplayHelpers.resolveDividerVisible(DividerMode.SHOW, false))
        assertFalse(ViewDisplayHelpers.resolveDividerVisible(DividerMode.HIDE, true))
        assertTrue(ViewDisplayHelpers.resolveDividerVisible(DividerMode.AUTO, true))
        assertEquals(
            "rel",
            ViewDisplayHelpers.resolveDateText(1000L, DateDisplayStyle.RELATIVE, modeDefaultRelative = false, formatRelative = { "rel" }, formatFull = { "full" })
        )
        assertEquals(
            "full",
            ViewDisplayHelpers.resolveDateText(1000L, DateDisplayStyle.FULL, modeDefaultRelative = true, formatRelative = { "rel" }, formatFull = { "full" })
        )
        assertEquals(
            "rel",
            ViewDisplayHelpers.resolveDateText(1000L, DateDisplayStyle.MODE_DEFAULT, modeDefaultRelative = true, formatRelative = { "rel" }, formatFull = { "full" })
        )
    }

    @Test
    fun needsGalleryBadgeFetch_skipsAsyncIoWhenNoMetadataBadgeConfigured() {
        val minimal = ViewConfigs.defaults(itemSize = 2).copy(
            galleryTopLeftBadge = BadgeContent.NONE,
            galleryTopRightBadge = BadgeContent.SIZE,
            galleryBottomLeftBadge = BadgeContent.NONE,
            galleryBottomRightBadge = BadgeContent.NONE,
            galleryShowFolderCount = false
        )
        assertFalse(ViewDisplayHelpers.needsGalleryBadgeFetch(minimal, isFolder = false))
        assertFalse(ViewDisplayHelpers.needsGalleryBadgeFetch(minimal, isFolder = true))
        assertTrue(ViewDisplayHelpers.needsGalleryBadgeFetch(minimal.copy(galleryTopLeftBadge = BadgeContent.EXT_AND_META), isFolder = false))
        assertTrue(ViewDisplayHelpers.needsGalleryBadgeFetch(minimal.copy(galleryBottomRightBadge = BadgeContent.VERSION), isFolder = false))
    }

    @Test
    fun formatApkVersion_andBadgeContentVersion_handleAllStyles() {
        val apkData = ItemBadgeData(
            extAndMeta = "APK • v2.8",
            extOnly = "APK",
            metaOnly = "v2.8",
            apkVersionName = "2.8",
            apkVersionCode = "20800"
        )
        assertEquals("v2.8", ViewDisplayHelpers.formatApkVersion("2.8", "20800", ApkVersionStyle.NAME))
        assertEquals("v2.8", ViewDisplayHelpers.formatApkVersion("v2.8", "20800", ApkVersionStyle.NAME))
        assertEquals("#20800", ViewDisplayHelpers.formatApkVersion("2.8", "20800", ApkVersionStyle.CODE))
        assertEquals("v2.8 (20800)", ViewDisplayHelpers.formatApkVersion("2.8", "20800", ApkVersionStyle.BOTH))
        assertEquals("#20800", ViewDisplayHelpers.formatApkVersion("Unknown", "20800", ApkVersionStyle.NAME))
        assertNull(ViewDisplayHelpers.formatApkVersion("", "0", ApkVersionStyle.BOTH))

        assertEquals(
            "APK • v2.8 (20800)",
            ViewDisplayHelpers.formatBadgeText(
                BadgeContent.EXT_AND_META, false, "apk", apkData, "43 MB", "2h ago",
                apkVersionStyle = ApkVersionStyle.BOTH
            )
        )
        assertEquals(
            "v2.8",
            ViewDisplayHelpers.formatBadgeText(
                BadgeContent.VERSION, false, "apk", apkData, "43 MB", "2h ago",
                apkVersionStyle = ApkVersionStyle.NAME
            )
        )
        assertEquals(
            "#20800",
            ViewDisplayHelpers.formatBadgeText(
                BadgeContent.VERSION, false, "apk", apkData, "43 MB", "2h ago",
                apkVersionStyle = ApkVersionStyle.CODE
            )
        )
        assertNull(
            ViewDisplayHelpers.formatBadgeText(
                BadgeContent.VERSION, false, "jpg", ItemBadgeData("JPG • 4K", "JPG", "4K"), "4 MB", "2h ago"
            )
        )
    }
}
