package com.techflyers.compose.file.explorer.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileExplorerLoggerCrashStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writeReadAndRotateCrashReports() {
        val dir = tempFolder.newFolder("crash")
        for (i in 1..7) {
            FileExplorerLogger.writeCrashReportToDir(
                dir = dir,
                report = "crash report $i",
                timestampMs = 1_000L + i,
                maxFiles = FileExplorerLogger.MAX_CRASH_FILES
            )
        }
        val logs = FileExplorerLogger.readSavedCrashLogsFromDir(dir)
        assertEquals(FileExplorerLogger.MAX_CRASH_FILES, logs.size)
        // Newest first (1007 .. 1003)
        assertEquals("crash report 7", logs.first().message)
        assertEquals("crash report 3", logs.last().message)
        assertEquals("crash_crash_1007.log", logs.first().id)
    }

    @Test
    fun appendAndTruncateBreadcrumbs() {
        val dir = tempFolder.newFolder("crash_breadcrumbs")
        for (i in 1..100) {
            FileExplorerLogger.appendBreadcrumbToDir(
                dir = dir,
                line = "[t$i] step $i\n",
                maxBytes = 400L
            )
        }
        val content = FileExplorerLogger.readBreadcrumbsFromDir(dir)
        assertTrue(content.contains("step 100"))
        assertFalse(content.contains("[t1] step 1\n"))
    }

    @Test
    fun clearCrashLogsRemovesCrashAndBreadcrumbFilesOnly() {
        val dir = tempFolder.newFolder("crash_clear")
        FileExplorerLogger.writeCrashReportToDir(dir, "fatal", timestampMs = 42L)
        FileExplorerLogger.appendBreadcrumbToDir(dir, "[t] init\n")
        val unrelated = dir.resolve("keep.txt").apply { writeText("keep") }

        FileExplorerLogger.clearCrashLogsInDir(dir)

        assertTrue(FileExplorerLogger.readSavedCrashLogsFromDir(dir).isEmpty())
        assertEquals("", FileExplorerLogger.readBreadcrumbsFromDir(dir))
        assertTrue(unrelated.exists())
    }
}
