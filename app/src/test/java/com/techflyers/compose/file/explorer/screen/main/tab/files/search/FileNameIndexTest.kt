package com.techflyers.compose.file.explorer.screen.main.tab.files.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNameIndexTest {
    @Test
    fun wordsBecomeQuotedPrefixTerms() {
        assertEquals("\"IMG\"* \"2024\"*", toFtsMatch("IMG_2024"))
        assertEquals("\"report\"* \"pdf\"*", toFtsMatch("report.pdf"))
        assertEquals("\"jpg\"*", toFtsMatch(".jpg"))
    }

    @Test
    fun quotesAndOperatorsCannotReachTheExpression() {
        assertEquals("\"a\"* \"OR\"* \"b\"*", toFtsMatch("a OR b"))
        assertEquals("\"x\"* \"y\"*", toFtsMatch("\"x\"* -y:"))
        assertEquals("\"NEAR\"* \"3\"*", toFtsMatch("NEAR/3"))
    }

    @Test
    fun nonAsciiIsKeptLikeTheSimpleTokenizer() {
        assertEquals("\"фото\"* \"día\"*", toFtsMatch("фото día"))
    }

    @Test
    fun nothingSearchableGivesNull() {
        assertNull(toFtsMatch(""))
        assertNull(toFtsMatch("  .-_ "))
    }

    @Test
    fun androidDataAndObbAreSkipped() {
        val root = "/storage/emulated/0"
        assertTrue(skipIndexDir(root, "$root/Android/data"))
        assertTrue(skipIndexDir(root, "$root/android/OBB"))
        assertFalse(skipIndexDir(root, "$root/Android/media"))
        assertFalse(skipIndexDir(root, "$root/Android/data2"))
        assertFalse(skipIndexDir(root, "$root/DCIM/Android/data/x"))
    }
}
