package com.techflyers.compose.file.explorer.screen.main.tab.files.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FtpPathTest {

    private val home = Files.createTempDirectory("ftp_home").toFile().canonicalFile
    private fun resolve(currentDir: String, path: String) = FtpSession.resolveInside(home.path, currentDir, path)

    @Test
    fun pathsInsideHomeResolve() {
        assertEquals(home.path, resolve("/", ""))
        assertEquals(File(home, "a/b.txt").path, resolve("/", "a/b.txt"))
        assertEquals(File(home, "a/b.txt").path, resolve("/a", "b.txt"))
        assertEquals(File(home, "x").path, resolve("/a", "../x"))
    }

    @Test
    fun pathsLeavingHomeAreRefused() {
        assertNull(resolve("/", "../DCIM"))
        assertNull(resolve("/a", "../../etc"))
        assertNull(resolve("/", "/../../"))
        // Sibling folder whose name starts with the home folder's name.
        assertNull(resolve("/", "../${home.name}2/secret"))
    }

    @Test
    fun parseListArgumentsPreservesSpacesAfterFlags() {
        val (hidden1, path1) = FtpSession.parseListArguments("-la My Documents/2026")
        assertTrue(hidden1)
        assertEquals("My Documents/2026", path1)

        val (hidden2, path2) = FtpSession.parseListArguments("-l")
        assertFalse(hidden2)
        assertEquals("", path2)

        val (hidden3, path3) = FtpSession.parseListArguments("Folder With Spaces")
        assertFalse(hidden3)
        assertEquals("Folder With Spaces", path3)
    }

    @Test
    fun normalizeVirtualPathHandlesDotsAndRootClamp() {
        assertEquals("/", FtpSession.normalizeVirtualPath("/", ".."))
        assertEquals("/a/c", FtpSession.normalizeVirtualPath("/a/b", "../c"))
        assertEquals("/a/b", FtpSession.normalizeVirtualPath("/a/b", "."))
        assertEquals("/top", FtpSession.normalizeVirtualPath("/a/b", "/top"))
    }
}
