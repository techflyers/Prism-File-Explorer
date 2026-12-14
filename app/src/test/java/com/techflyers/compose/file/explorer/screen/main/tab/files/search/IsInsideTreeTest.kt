package com.techflyers.compose.file.explorer.screen.main.tab.files.search

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IsInsideTreeTest {
    @Test
    fun insideTree() {
        assertTrue(isInsideTree("/a", "/a"))
        assertTrue(isInsideTree("/a/b/c", "/a"))
        assertTrue(isInsideTree("/a/b", "/a/"))
        assertTrue(isInsideTree("/anything", "/"))
    }

    @Test
    fun outsideTree() {
        assertFalse(isInsideTree("/ab", "/a"))
        assertFalse(isInsideTree("/b", "/a"))
        assertFalse(isInsideTree("/a", null))
    }
}
