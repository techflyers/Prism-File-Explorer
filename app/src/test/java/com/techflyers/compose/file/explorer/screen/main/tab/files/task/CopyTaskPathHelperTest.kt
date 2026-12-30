package com.techflyers.compose.file.explorer.screen.main.tab.files.task

import org.junit.Assert.assertEquals
import org.junit.Test

class CopyTaskPathHelperTest {

    @Test
    fun buildCopyCandidatePath_splitsOnlyLeafFilename() {
        assertEquals(
            "/dir.with.dot/README (copy)",
            CopyTask.buildCopyCandidatePath("/dir.with.dot/README", 1)
        )
        assertEquals(
            "/dir.with.dot/README (copy 2)",
            CopyTask.buildCopyCandidatePath("/dir.with.dot/README", 2)
        )
        assertEquals(
            "/dir.with.dot/report (copy).pdf",
            CopyTask.buildCopyCandidatePath("/dir.with.dot/report.pdf", 1)
        )
        assertEquals(
            "/dir.with.dot/.hidden (copy 3)",
            CopyTask.buildCopyCandidatePath("/dir.with.dot/.hidden", 3)
        )
        assertEquals(
            "archive.tar (copy).gz",
            CopyTask.buildCopyCandidatePath("archive.tar.gz", 1)
        )
    }

    @Test
    fun sanitizeTempFileName_stripsPathSeparatorsAndHandlesBlank() {
        assertEquals("file.txt", CopyTask.sanitizeTempFileName("sub/dir/file.txt"))
        assertEquals("file.txt", CopyTask.sanitizeTempFileName("sub\\dir\\file.txt"))
        assertEquals("file", CopyTask.sanitizeTempFileName(""))
        assertEquals("file", CopyTask.sanitizeTempFileName("dir/"))
    }
}
