package com.techflyers.compose.file.explorer.screen.viewer.media.vlc

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class VlcPlaybackThreadingTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `launchLatestLoad skips stale tokens when rapid track switches arrive`() {
        val executor = VlcSerialExecutor("TestVlc")
        try {
            val firstStarted = CountDownLatch(1)
            val allowFirstExit = CountDownLatch(1)
            val executed = Collections.synchronizedList(mutableListOf<Int>())

            // Hold the single worker thread momentarily while queuing rapid track jumps.
            executor.launchLatestLoad { token ->
                firstStarted.countDown()
                allowFirstExit.await(2, TimeUnit.SECONDS)
                if (executor.isCurrent(token)) executed.add(0)
            }
            assertTrue(firstStarted.await(2, TimeUnit.SECONDS))

            executor.launchLatestLoad { token ->
                if (executor.isCurrent(token)) executed.add(1)
            }
            executor.launchLatestLoad { token ->
                if (executor.isCurrent(token)) executed.add(2)
            }
            val latestDone = CountDownLatch(1)
            executor.launchLatestLoad { token ->
                if (executor.isCurrent(token)) executed.add(3)
                latestDone.countDown()
            }

            allowFirstExit.countDown()
            assertTrue(latestDone.await(2, TimeUnit.SECONDS))
            assertEquals(listOf(3), executed)
        } finally {
            executor.shutdownAfterCleanup {}
        }
    }

    @Test
    fun `scheduleSeek coalesces bursts to latest position and ignores stale generation`() {
        val executor = VlcSerialExecutor("TestVlcSeek")
        try {
            val blockerStarted = CountDownLatch(1)
            val releaseBlocker = CountDownLatch(1)
            executor.enqueue {
                blockerStarted.countDown()
                releaseBlocker.await(2, TimeUnit.SECONDS)
            }
            assertTrue(blockerStarted.await(2, TimeUnit.SECONDS))

            val token1 = executor.currentGeneration()
            val applied = Collections.synchronizedList(mutableListOf<Long>())
            executor.scheduleSeek(token1, 1_000L) { applied.add(it) }
            executor.scheduleSeek(token1, 2_000L) { applied.add(it) }
            executor.scheduleSeek(token1, 3_500L) { applied.add(it) }

            releaseBlocker.countDown()
            val drained = CountDownLatch(1)
            executor.enqueue(token1) { drained.countDown() }
            assertTrue(drained.await(2, TimeUnit.SECONDS))
            assertEquals(listOf(3_500L), applied)

            // Advancing generation drops subsequent seeks bound to older token.
            val newToken = executor.advanceGeneration()
            executor.scheduleSeek(token1, 9_999L) { applied.add(it) }
            val done2 = CountDownLatch(1)
            executor.enqueue(newToken) { done2.countDown() }
            assertTrue(done2.await(2, TimeUnit.SECONDS))
            assertEquals(listOf(3_500L), applied)
        } finally {
            executor.shutdownAfterCleanup {}
        }
    }

    @Test
    fun `shutdownAfterCleanup returns immediately even while native call is blocked`() {
        val executor = VlcSerialExecutor("TestVlcClose")
        val blockerStarted = CountDownLatch(1)
        val allowFinish = CountDownLatch(1)
        val cleanupRan = AtomicBoolean(false)
        val cleanupDone = CountDownLatch(1)
        val callerThreadName = Thread.currentThread().name
        val cleanupThreadMismatch = AtomicBoolean(false)

        executor.launchLatestLoad {
            blockerStarted.countDown()
            allowFinish.await(2, TimeUnit.SECONDS)
        }
        assertTrue(blockerStarted.await(2, TimeUnit.SECONDS))

        val startNs = System.nanoTime()
        executor.shutdownAfterCleanup {
            cleanupThreadMismatch.set(Thread.currentThread().name != callerThreadName)
            cleanupRan.set(true)
            cleanupDone.countDown()
        }
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
        assertTrue("shutdownAfterCleanup blocked caller thread ($elapsedMs ms)", elapsedMs < 250L)

        allowFinish.countDown()
        assertTrue(cleanupDone.await(2, TimeUnit.SECONDS))
        assertTrue(cleanupRan.get())
        assertTrue(cleanupThreadMismatch.get())
    }

    @Test
    fun `enqueueReset keeps executor usable for subsequent loads`() {
        val executor = VlcSerialExecutor("TestVlcReset")
        try {
            val count = AtomicInteger(0)
            val resetLatch = CountDownLatch(1)
            executor.enqueueReset {
                count.incrementAndGet()
                resetLatch.countDown()
            }
            assertTrue(resetLatch.await(2, TimeUnit.SECONDS))

            val postResetLatch = CountDownLatch(1)
            executor.launchLatestLoad { token ->
                if (executor.isCurrent(token)) count.incrementAndGet()
                postResetLatch.countDown()
            }
            assertTrue(postResetLatch.await(2, TimeUnit.SECONDS))
            assertEquals(2, count.get())
        } finally {
            executor.shutdownAfterCleanup {}
        }
    }

    @Test
    fun `font cache validation ignores temp or lock files and rejects stale fingerprint`() {
        val cacheDir = tempFolder.newFolder("fontconfig_cache")
        val marker = File(tempFolder.root, ".fontconfig_warmed")

        // Empty cache or only .TMP / .LCK files must not count as warmed.
        File(cacheDir, "abc123.cache-7.TMP-123").writeText("partial")
        File(cacheDir, "abc123.cache-7.LCK").writeText("lock")
        File(cacheDir, "CACHEDIR.TAG").writeText("Signature: 8a477f597d28d172789f06886806bc55")
        File(cacheDir, "empty.cache-7").createNewFile()
        marker.writeText("v1:3.7.8:fp-1")
        assertFalse(VlcEngine.hasCompletedCacheFiles(cacheDir))
        assertFalse(VlcEngine.hasCompleteFontCache(cacheDir, marker, "v1:3.7.8:fp-1"))

        // Completed binary cache file makes marker valid only for matching signature.
        File(cacheDir, "abc123-le64.cache-7").writeBytes(byteArrayOf(1, 2, 3, 4))
        assertTrue(VlcEngine.hasCompletedCacheFiles(cacheDir))
        assertTrue(VlcEngine.hasCompleteFontCache(cacheDir, marker, "v1:3.7.8:fp-1"))
        assertFalse(VlcEngine.hasCompleteFontCache(cacheDir, marker, "v1:3.7.8:fp-2"))
    }

    @Test
    fun `session remains current across launchLatestLoad track switches until reset or new session`() {
        val executor = VlcSerialExecutor("TestVlcSession")
        try {
            val session1 = executor.beginSession()
            assertTrue(executor.isSessionCurrent(session1))

            var token1 = -1L
            val firstDone = CountDownLatch(1)
            executor.launchLatestLoad { token ->
                token1 = token
                firstDone.countDown()
            }
            assertTrue(firstDone.await(2, TimeUnit.SECONDS))
            assertTrue(executor.isCurrent(token1))

            var token2 = -1L
            val secondDone = CountDownLatch(1)
            executor.launchLatestLoad { token ->
                token2 = token
                secondDone.countDown()
            }
            assertTrue(secondDone.await(2, TimeUnit.SECONDS))

            // Track switch invalidates previous load token, NOT the active LibVLC player session.
            assertFalse(executor.isCurrent(token1))
            assertTrue(executor.isCurrent(token2))
            assertTrue(executor.isSessionCurrent(session1))

            // Starting a new LibVLC session invalidates the prior session cleanly.
            val session2 = executor.beginSession()
            assertFalse(executor.isSessionCurrent(session1))
            assertTrue(executor.isSessionCurrent(session2))
        } finally {
            executor.shutdownAfterCleanup {}
        }
    }

    @Test
    fun `enqueueReset invalidates active session and generation`() {
        val executor = VlcSerialExecutor("TestVlcResetSession")
        try {
            val session1 = executor.beginSession()
            val token1 = executor.currentGeneration()
            assertTrue(executor.isSessionCurrent(session1))
            assertTrue(executor.isCurrent(token1))

            val resetLatch = CountDownLatch(1)
            executor.enqueueReset { resetLatch.countDown() }

            assertFalse(executor.isSessionCurrent(session1))
            assertFalse(executor.isCurrent(token1))
            assertTrue(resetLatch.await(2, TimeUnit.SECONDS))
        } finally {
            executor.shutdownAfterCleanup {}
        }
    }

    @Test
    fun `awaitReset waits for off-thread cleanup and bounds stalled cleanup with timeout`() = runBlocking {
        val executor = VlcSerialExecutor("TestVlcAwaitReset")
        try {
            val callerThread = Thread.currentThread().name
            val ranOnExecutor = AtomicBoolean(false)
            executor.awaitReset(timeoutMs = 1_500L) {
                ranOnExecutor.set(Thread.currentThread().name != callerThread)
            }
            assertTrue(ranOnExecutor.get())

            // Verify stalled cleanup does not hang awaitReset past its timeout budget.
            val allowExit = CountDownLatch(1)
            val startNs = System.nanoTime()
            executor.awaitReset(timeoutMs = 120L) {
                allowExit.await(2, TimeUnit.SECONDS)
            }
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
            assertTrue("awaitReset exceeded bounded wait ($elapsedMs ms)", elapsedMs < 600L)
            allowExit.countDown()
        } finally {
            executor.shutdownAfterCleanup {}
        }
    }
}
