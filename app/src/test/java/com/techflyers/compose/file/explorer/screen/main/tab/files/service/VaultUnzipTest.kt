package com.techflyers.compose.file.explorer.screen.main.tab.files.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class VaultUnzipTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zos ->
            entries.forEach { (name, text) ->
                zos.putNextEntry(ZipEntry(name)); zos.write(text.toByteArray()); zos.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    @Test
    fun normalEntriesExtract() {
        val dest = tmp.newFolder("out")
        VaultService.unzip(zipOf("a/b.txt" to "hi").inputStream(), dest)
        assertEquals("hi", dest.resolve("a/b.txt").readText())
    }

    @Test
    fun entriesLeavingFolderAreBlocked() {
        val dest = tmp.newFolder("out")
        assertThrows(SecurityException::class.java) {
            VaultService.unzip(zipOf("../evil.txt" to "x").inputStream(), dest)
        }
        assertFalse(tmp.root.resolve("evil.txt").exists())
        // Sibling folder whose name starts with the target folder's name.
        assertThrows(SecurityException::class.java) {
            VaultService.unzip(zipOf("../out2/evil.txt" to "x").inputStream(), dest)
        }
        assertFalse(tmp.root.resolve("out2/evil.txt").exists())
    }
}
