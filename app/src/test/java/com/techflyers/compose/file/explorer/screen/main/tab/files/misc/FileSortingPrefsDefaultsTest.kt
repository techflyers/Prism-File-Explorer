package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class FileSortingPrefsDefaultsTest {

    @Test
    fun defaultApplyForThisFileOnlyIsFalse() {
        val defaults = FileSortingPrefs()
        assertFalse(defaults.applyForThisFileOnly)
    }

    @Test
    fun galleryBadgeDurationFormatting() {
        assertEquals("00:05", GalleryBadgeMetadata.formatDuration(5_000L))
        assertEquals("02:15", GalleryBadgeMetadata.formatDuration(135_000L))
        assertEquals("1:02:03", GalleryBadgeMetadata.formatDuration(3_723_000L))
    }
}
