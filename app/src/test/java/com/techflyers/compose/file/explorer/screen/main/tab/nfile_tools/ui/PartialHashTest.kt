package com.techflyers.compose.file.explorer.screen.main.tab.nfile_tools.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File

class PartialHashTest {
    private fun tempFile(bytes: ByteArray) = File.createTempFile("phash", ".bin").apply {
        deleteOnExit()
        writeBytes(bytes)
    }

    @Test
    fun sameHeadDifferentLastByteGetDifferentHashes() {
        val data = ByteArray(64 * 1024) { (it % 251).toByte() }
        val other = data.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertNotEquals(computePartialHash(tempFile(data)), computePartialHash(tempFile(other)))
    }

    @Test
    fun identicalFilesGetSameHash() {
        val data = ByteArray(64 * 1024) { (it % 251).toByte() }
        val h = computePartialHash(tempFile(data))
        assertNotEquals("", h)
        assertEquals(h, computePartialHash(tempFile(data.copyOf())))
    }
}
