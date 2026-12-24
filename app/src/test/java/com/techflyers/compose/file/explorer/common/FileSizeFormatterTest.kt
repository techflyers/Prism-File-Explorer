package com.techflyers.compose.file.explorer.common

import org.junit.Assert.assertEquals
import org.junit.Test

class FileSizeFormatterTest {

    @Test
    fun decimalFormatting_usesBase1000Units() {
        assertEquals("0 B", formatFileSize(0L, useDecimal = true))
        assertEquals("0 B", formatFileSize(-42L, useDecimal = true))
        assertEquals("999 B", formatFileSize(999L, useDecimal = true))
        assertEquals("1 KB", formatFileSize(1_000L, useDecimal = true))
        assertEquals("1.5 KB", formatFileSize(1_500L, useDecimal = true))
        assertEquals("1 MB", formatFileSize(1_000_000L, useDecimal = true))
        assertEquals("1 GB", formatFileSize(1_000_000_000L, useDecimal = true))
        assertEquals("1 TB", formatFileSize(1_000_000_000_000L, useDecimal = true))
        assertEquals("1 PB", formatFileSize(1_000_000_000_000_000L, useDecimal = true))
    }

    @Test
    fun binaryFormatting_usesBase1024Units() {
        assertEquals("0 B", formatFileSize(0L, useDecimal = false))
        assertEquals("1,023 B", formatFileSize(1_023L, useDecimal = false))
        assertEquals("1 KiB", formatFileSize(1_024L, useDecimal = false))
        assertEquals("1.5 KiB", formatFileSize(1_536L, useDecimal = false))
        assertEquals("1 MiB", formatFileSize(1_024L * 1_024L, useDecimal = false))
        assertEquals("1 GiB", formatFileSize(1_024L * 1_024L * 1_024L, useDecimal = false))
        assertEquals("1 TiB", formatFileSize(1_024L * 1_024L * 1_024L * 1_024L, useDecimal = false))
    }

    @Test
    fun extremeValues_doNotThrowOrOverflowUnitIndex() {
        assertEquals("9,223.4 PB", formatFileSize(Long.MAX_VALUE, useDecimal = true))
        assertEquals("8,192 PiB", formatFileSize(Long.MAX_VALUE, useDecimal = false))
    }
}
