package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentFilesExclusionMatcherTest {

    @Test
    fun pathPrefixRules_matchExactAndChildPathsOnly() {
        val rules = listOf("/storage/emulated/0/WhatsApp")
        assertTrue(
            RecentFilesExclusionMatcher.isExcluded(
                "/storage/emulated/0/WhatsApp/Media/img.jpg",
                "img.jpg",
                rules
            )
        )
        assertFalse(
            RecentFilesExclusionMatcher.isExcluded(
                "/storage/emulated/0/DCIM/img.jpg",
                "img.jpg",
                rules
            )
        )
    }

    @Test
    fun regexRules_matchFilenameAndExtensionCaseInsensitively() {
        val rules = listOf(
            "regex:\\.(log|tmp)$",
            "regex:^IMG_2020.*\\.jpe?g$"
        )
        assertTrue(
            RecentFilesExclusionMatcher.isExcluded(
                "/storage/emulated/0/Download/debug.LOG",
                "debug.LOG",
                rules
            )
        )
        assertTrue(
            RecentFilesExclusionMatcher.isExcluded(
                "/storage/emulated/0/DCIM/IMG_20200101_001.jpg",
                "IMG_20200101_001.jpg",
                rules
            )
        )
        assertFalse(
            RecentFilesExclusionMatcher.isExcluded(
                "/storage/emulated/0/DCIM/IMG_20260101_001.jpg",
                "IMG_20260101_001.jpg",
                rules
            )
        )
        // Folder name containing ".log" must not falsely exclude unrelated file when regex has no '/'
        assertFalse(
            RecentFilesExclusionMatcher.isExcluded(
                "/storage/emulated/0/backup.log/report.pdf",
                "report.pdf",
                rules
            )
        )
    }

    @Test
    fun regexRuleWithSlash_matchesFullPath() {
        val rules = listOf("regex:/cache/.+\\.bin$")
        assertTrue(
            RecentFilesExclusionMatcher.isExcluded(
                "/storage/emulated/0/App/cache/data.bin",
                "data.bin",
                rules
            )
        )
        assertFalse(
            RecentFilesExclusionMatcher.isExcluded(
                "/storage/emulated/0/App/data.bin",
                "data.bin",
                rules
            )
        )
    }

    @Test
    fun validateAndInvalidCompiledRules_failSafely() {
        assertNotNull(RecentFilesExclusionMatcher.validateRegexPattern(""))
        assertNotNull(RecentFilesExclusionMatcher.validateRegexPattern("[unclosed"))
        assertNull(RecentFilesExclusionMatcher.validateRegexPattern("\\.(bak|tmp)$"))

        val rules = listOf("regex:[unclosed", "regex:^secret")
        val compiled = RecentFilesExclusionMatcher.compile(rules)
        assertEquals(1, compiled.regexes.size)
        assertTrue(RecentFilesExclusionMatcher.isExcluded("/a/secret.txt", "secret.txt", compiled))
        assertFalse(RecentFilesExclusionMatcher.isExcluded("/a/public.txt", "public.txt", compiled))
    }

    @Test
    fun mixedRulesAndHelpers_workAsExpected() {
        val rule = RecentFilesExclusionMatcher.formatRegexRule("  ^thumb_  ")
        assertEquals("regex:^thumb_", rule)
        assertTrue(RecentFilesExclusionMatcher.isRegexRule(rule))
        assertEquals("^thumb_", RecentFilesExclusionMatcher.rawRegexPattern(rule))

        val compiled = RecentFilesExclusionMatcher.compile(
            listOf("/storage/emulated/0/Private", rule)
        )
        assertTrue(RecentFilesExclusionMatcher.isExcluded("/storage/emulated/0/Private/a.png", "a.png", compiled))
        assertTrue(RecentFilesExclusionMatcher.isExcluded("/storage/emulated/0/DCIM/thumb_1.png", "thumb_1.png", compiled))
        assertFalse(RecentFilesExclusionMatcher.isExcluded("/storage/emulated/0/DCIM/photo_1.png", "photo_1.png", compiled))
    }

    @Test
    fun computeMediaStoreQueryLimit_oversamplesWhenRegexPresent() {
        val prefixOnly = RecentFilesExclusionMatcher.compile(listOf("/storage/emulated/0/Cache"))
        assertEquals(20, RecentFilesExclusionMatcher.computeMediaStoreQueryLimit(20, prefixOnly))
        assertEquals(100, RecentFilesExclusionMatcher.computeMediaStoreQueryLimit(100, prefixOnly))
        assertEquals(1, RecentFilesExclusionMatcher.computeMediaStoreQueryLimit(0, prefixOnly))

        val withRegex = RecentFilesExclusionMatcher.compile(listOf("regex:\\.png$"))
        assertEquals(500, RecentFilesExclusionMatcher.computeMediaStoreQueryLimit(20, withRegex))
        assertEquals(500, RecentFilesExclusionMatcher.computeMediaStoreQueryLimit(100, withRegex))
        assertEquals(1000, RecentFilesExclusionMatcher.computeMediaStoreQueryLimit(200, withRegex))
        assertEquals(2000, RecentFilesExclusionMatcher.computeMediaStoreQueryLimit(600, withRegex))
    }
}
