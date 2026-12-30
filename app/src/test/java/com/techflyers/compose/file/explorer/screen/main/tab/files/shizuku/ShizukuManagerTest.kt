package com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class ShizukuManagerTest {

    @Test
    fun parseStatOutput_handlesPipeAndSpacesAndSymlinks() {
        val sep = "::PRISM_SEP::"
        val sample = listOf(
            "regular file${sep}4096${sep}1700000000${sep}/storage/emulated/0/Android/data/a|b c.txt${sep}'/storage/emulated/0/Android/data/a|b c.txt'",
            "directory${sep}3488${sep}1700000001${sep}/storage/emulated/0/Android/data/com.example${sep}'/storage/emulated/0/Android/data/com.example'",
            "symbolic link${sep}12${sep}1700000002${sep}/data/local/tmp/link${sep}'/data/local/tmp/link' -> '/etc/hosts'",
            "malformed line"
        ).joinToString("\n")

        val entries = ShizukuManager.parseStatOutput(sample, sep)
        assertEquals(3, entries.size)

        assertEquals("a|b c.txt", entries[0].name)
        assertFalse(entries[0].isDirectory)
        assertEquals(4096L, entries[0].size)
        assertEquals(1700000000_000L, entries[0].lastModified)
        assertFalse(entries[0].isSymbolicLink)
        assertNull(entries[0].symbolicLinkTarget)

        assertEquals("com.example", entries[1].name)
        assertTrue(entries[1].isDirectory)

        assertEquals("link", entries[2].name)
        assertTrue(entries[2].isSymbolicLink)
        assertEquals("/etc/hosts", entries[2].symbolicLinkTarget)
    }

    @Test
    fun parseStatOutput_fallsBackToLegacyPipeDelimiter() {
        val sample = "regular file|123|1700000000|/storage/emulated/0/test.txt"
        val entries = ShizukuManager.parseStatOutput(sample)
        assertEquals(1, entries.size)
        assertEquals("test.txt", entries[0].name)
        assertEquals(123L, entries[0].size)
    }

    @Test
    fun shizukuFileHolder_getParent_navigatesUpToRoot() = runBlocking {
        assertNull(ShizukuFileHolder.fromPath("/").getParent())
        assertEquals("/", ShizukuFileHolder.fromPath("/Android").getParent()?.uniquePath)
        assertEquals("/Android", ShizukuFileHolder.fromPath("/Android/data").getParent()?.uniquePath)
        assertEquals("/Android", ShizukuFileHolder.fromPath("/Android/data/").getParent()?.uniquePath)
    }

    @Test
    fun shizukuFileHolder_lowercasesFileExtensionAndClearsForDirs() {
        val fileHolder = ShizukuFileHolder(
            ShizukuFileEntry("photo.JPG", "/Android/data/photo.JPG", isDirectory = false, size = 10L, lastModified = 0L)
        )
        val dirHolder = ShizukuFileHolder(
            ShizukuFileEntry("com.example.app", "/Android/data/com.example.app", isDirectory = true, size = 0L, lastModified = 0L)
        )
        assertEquals("jpg", fileHolder.extension)
        assertEquals("", dirHolder.extension)
    }

    @Test
    fun runProcessWithStdin_capturesOutputAndWritesStdin() {
        val process = FakeProcess(stdout = "ok\n", stderr = "", exitCode = 0)
        val result = ShizukuManager.runProcessWithStdin(
            process = process,
            stdinBytes = "hello".toByteArray(Charsets.UTF_8),
            command = "cat > /tmp/x",
            label = "Test"
        )
        assertNotNull(result)
        assertEquals(0, result!!.exitCode)
        assertTrue(result.isSuccess)
        assertEquals("ok\n", result.stdout)
        assertEquals("hello", process.writtenBytes.toString(Charsets.UTF_8))
        assertFalse(process.destroyed.get())
    }

    @Test
    fun runProcessWithStdin_returnsNonZeroResultWithStderr() {
        val process = FakeProcess(stdout = "", stderr = "permission denied", exitCode = 1)
        val result = ShizukuManager.runProcessWithStdin(
            process = process,
            stdinBytes = "data".toByteArray(Charsets.UTF_8),
            command = "cat > /system/x",
            label = "Test"
        )
        assertNotNull(result)
        assertFalse(result!!.isSuccess)
        assertEquals(1, result.exitCode)
        assertEquals("permission denied", result.stderr)
    }

    @Test
    fun runProcessWithStdin_failsCleanlyAndForceDestroysOnStdinWriteError() {
        val process = FakeProcess(
            stdout = "",
            stderr = "broken pipe",
            exitCode = 0,
            writeFailure = IOException("Broken pipe"),
            hangOnWait = true,
            terminateOnDestroy = false
        )
        val result = ShizukuManager.runProcessWithStdin(
            process = process,
            stdinBytes = "payload".toByteArray(Charsets.UTF_8),
            command = "cat > /readonly",
            label = "Test"
        )
        assertNull(result)
        assertTrue(process.destroyed.get())
        assertTrue(process.forciblyDestroyed.get())
    }

    @Test
    fun runProcessWithStdin_timesOutWhenStdinWriteBlocks() {
        val releaseStreams = CountDownLatch(1)
        try {
            val process = FakeProcess(
                stdoutStreamOverride = BlockingInputStream(releaseStreams),
                stderrStreamOverride = BlockingInputStream(releaseStreams),
                stdinStreamOverride = BlockingOutputStream(releaseStreams),
                hangOnWait = true,
                terminateOnDestroy = false
            )
            val startMs = System.currentTimeMillis()
            val result = ShizukuManager.runProcessWithStdin(
                process = process,
                stdinBytes = "payload".toByteArray(Charsets.UTF_8),
                command = "hang-ignoring-stdin",
                label = "Test",
                timeout = 100L,
                timeUnit = TimeUnit.MILLISECONDS,
                joinTimeoutMs = 100L
            )
            val elapsedMs = System.currentTimeMillis() - startMs
            assertNull(result)
            assertTrue(process.destroyed.get())
            assertTrue(process.forciblyDestroyed.get())
            assertTrue("Expected bounded stdin-write timeout, took ${elapsedMs}ms", elapsedMs < 5_000L)
        } finally {
            releaseStreams.countDown()
        }
    }

    @Test
    fun runProcessWithStdin_realProcessLargePayloadTimesOutWhenStdinIgnored() {
        val process = ProcessBuilder("sh", "-c", "exec sleep 30").start()
        try {
            val startMs = System.currentTimeMillis()
            val result = ShizukuManager.runProcessWithStdin(
                process = process,
                stdinBytes = ByteArray(256 * 1024) { 'a'.code.toByte() },
                command = "sleep 30",
                label = "Test",
                timeout = 200L,
                timeUnit = TimeUnit.MILLISECONDS,
                joinTimeoutMs = 500L
            )
            val elapsedMs = System.currentTimeMillis() - startMs
            assertNull(result)
            assertFalse("Expected hung child process to be terminated", process.isAlive)
            assertTrue("Expected bounded timeout for large ignored stdin, took ${elapsedMs}ms", elapsedMs < 5_000L)
        } finally {
            process.destroyForcibly()
        }
    }

    @Test
    fun runProcessWithStdin_zeroJoinTimeoutDoesNotHang() {
        val releaseStreams = CountDownLatch(1)
        try {
            val process = FakeProcess(
                stdoutStreamOverride = BlockingInputStream(releaseStreams),
                stderrStreamOverride = BlockingInputStream(releaseStreams),
                exitCode = 0
            )
            val startMs = System.currentTimeMillis()
            val result = ShizukuManager.runProcessWithStdin(
                process = process,
                stdinBytes = "ok".toByteArray(Charsets.UTF_8),
                command = "cat",
                label = "Test",
                timeout = 500L,
                timeUnit = TimeUnit.MILLISECONDS,
                joinTimeoutMs = 0L
            )
            val elapsedMs = System.currentTimeMillis() - startMs
            assertNotNull(result)
            assertEquals(0, result!!.exitCode)
            assertTrue("Expected zero joinTimeoutMs not to block, took ${elapsedMs}ms", elapsedMs < 2_000L)
        } finally {
            releaseStreams.countDown()
        }
    }

    @Test
    fun runProcessWithStdin_timesOutDestroysProcessAndBoundsReaderJoins() {
        val releaseStreams = CountDownLatch(1)
        try {
            val process = FakeProcess(
                stdoutStreamOverride = BlockingInputStream(releaseStreams),
                stderrStreamOverride = BlockingInputStream(releaseStreams),
                hangOnWait = true,
                terminateOnDestroy = false
            )
            val startMs = System.currentTimeMillis()
            val result = ShizukuManager.runProcessWithStdin(
                process = process,
                stdinBytes = "payload".toByteArray(Charsets.UTF_8),
                command = "sleep 999",
                label = "Test",
                timeout = 100L,
                timeUnit = TimeUnit.MILLISECONDS,
                joinTimeoutMs = 100L
            )
            val elapsedMs = System.currentTimeMillis() - startMs
            assertNull(result)
            assertTrue(process.destroyed.get())
            assertTrue(process.forciblyDestroyed.get())
            assertTrue("Expected bounded timeout, took ${elapsedMs}ms", elapsedMs < 5_000L)
        } finally {
            releaseStreams.countDown()
        }
    }

    @Test
    fun runProcessWithStdin_realCatHandlesEmptyAndNonEmptyBytes() {
        val emptyProcess = ProcessBuilder("sh", "-c", "cat").start()
        val emptyResult = ShizukuManager.runProcessWithStdin(
            process = emptyProcess,
            stdinBytes = ByteArray(0),
            command = "cat",
            label = "Test"
        )
        assertNotNull(emptyResult)
        assertTrue(emptyResult!!.isSuccess)
        assertEquals("", emptyResult.stdout)

        val dataProcess = ProcessBuilder("sh", "-c", "cat").start()
        val dataResult = ShizukuManager.runProcessWithStdin(
            process = dataProcess,
            stdinBytes = "prism-stdin-test".toByteArray(Charsets.UTF_8),
            command = "cat",
            label = "Test"
        )
        assertNotNull(dataResult)
        assertTrue(dataResult!!.isSuccess)
        assertEquals("prism-stdin-test", dataResult.stdout)
    }

    private class BlockingInputStream(private val release: CountDownLatch) : InputStream() {
        override fun read(): Int {
            try {
                release.await()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            return -1
        }
    }

    private class BlockingOutputStream(private val release: CountDownLatch) : OutputStream() {
        override fun write(b: Int) {
            try {
                release.await()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            try {
                release.await()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private class FakeProcess(
        stdout: String = "",
        stderr: String = "",
        private val exitCode: Int = 0,
        private val writeFailure: IOException? = null,
        private val hangOnWait: Boolean = false,
        private val terminateOnDestroy: Boolean = true,
        stdoutStreamOverride: InputStream? = null,
        stderrStreamOverride: InputStream? = null,
        stdinStreamOverride: OutputStream? = null
    ) : Process() {
        val writtenBytes = ByteArrayOutputStream()
        val destroyed = AtomicBoolean(false)
        val forciblyDestroyed = AtomicBoolean(false)

        private val stdoutStream = stdoutStreamOverride ?: ByteArrayInputStream(stdout.toByteArray(Charsets.UTF_8))
        private val stderrStream = stderrStreamOverride ?: ByteArrayInputStream(stderr.toByteArray(Charsets.UTF_8))
        private val stdinStream = stdinStreamOverride ?: object : OutputStream() {
            override fun write(b: Int) {
                writeFailure?.let { throw it }
                writtenBytes.write(b)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                writeFailure?.let { throw it }
                writtenBytes.write(b, off, len)
            }
        }

        override fun getOutputStream(): OutputStream = stdinStream
        override fun getInputStream(): InputStream = stdoutStream
        override fun getErrorStream(): InputStream = stderrStream

        override fun waitFor(): Int = exitCode

        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
            if (!hangOnWait) return true
            if (forciblyDestroyed.get() || (terminateOnDestroy && destroyed.get())) return true
            return false
        }

        override fun exitValue(): Int = exitCode

        override fun destroy() {
            destroyed.set(true)
        }

        override fun destroyForcibly(): Process {
            forciblyDestroyed.set(true)
            return this
        }
    }
}
