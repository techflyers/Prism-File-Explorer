package com.techflyers.compose.file.explorer.screen.viewer.media.vlc

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Serializes all blocking LibVLC operations onto a dedicated single-threaded dispatcher so
 * native mutex waits, thread joins (`input_Close`), and media opens never run on the Main Thread.
 *
 * Tracks two orthogonal generations:
 * - [sessionId]: identifies a single `LibVLC` + `MediaPlayer` instance lifecycle so player events
 *   remain active across track transitions while old released instances are ignored.
 * - [generation]: monotonically incremented on track loads / resets so superseded pending opens
 *   and seeks exit early without blocking.
 */
internal class VlcSerialExecutor(
    threadNamePrefix: String,
    private val shouldIgnoreDispatcherErrors: Boolean = true
) {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "$threadNamePrefix-${THREAD_SEQ.incrementAndGet()}").apply {
            isDaemon = true
        }
    }
    val dispatcher: CoroutineDispatcher = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val sessionId = AtomicLong(0L)
    private val generation = AtomicLong(0L)
    private val closed = AtomicBoolean(false)

    private val pendingSeekTargetMs = AtomicLong(-1L)
    private val pendingSeekToken = AtomicLong(0L)
    private val seekScheduled = AtomicBoolean(false)

    @Volatile
    private var activeLoadJob: Job? = null

    @Volatile
    private var pollJob: Job? = null

    fun currentSessionId(): Long = sessionId.get()

    fun isSessionCurrent(id: Long): Boolean = !closed.get() && sessionId.get() == id

    fun beginSession(): Long {
        val nextSession = sessionId.incrementAndGet()
        advanceGeneration()
        stopPolling()
        return nextSession
    }

    fun currentGeneration(): Long = generation.get()

    fun isCurrent(token: Long): Boolean = !closed.get() && generation.get() == token

    /**
     * Invalidate all previously issued load/seek tokens and cancel any suspending wait on the
     * active load job without blocking the calling thread.
     */
    fun advanceGeneration(): Long {
        val next = generation.incrementAndGet()
        pendingSeekTargetMs.set(-1L)
        activeLoadJob?.cancel()
        activeLoadJob = null
        return next
    }

    /**
     * Launch the latest Exclusive load/init flow (e.g. `switchToLibVlc` or `loadVlcTrack`),
     * invalidating previous load tokens and suspending work.
     */
    fun launchLatestLoad(block: suspend CoroutineScope.(token: Long) -> Unit): Job? {
        if (closed.get()) return null
        val token = advanceGeneration()
        val job = scope.launch {
            if (!isCurrent(token)) return@launch
            block(token)
        }
        activeLoadJob = job
        return job
    }

    /**
     * Enqueue a sequential native command on the VLC thread without blocking the caller.
     * If [expectedToken] is non-null, skips execution when the token has been superseded.
     */
    fun enqueue(expectedToken: Long? = null, block: suspend CoroutineScope.() -> Unit): Job? {
        if (closed.get()) return null
        return scope.launch {
            if (closed.get()) return@launch
            if (expectedToken != null && !isCurrent(expectedToken)) return@launch
            if (shouldIgnoreDispatcherErrors) {
                runCatching { block() }
            } else {
                block()
            }
        }
    }

    /**
     * Coalesce rapid scrub/seek requests so only the latest seek target is applied on the VLC thread.
     */
    fun scheduleSeek(expectedToken: Long, positionMs: Long, applySeek: (Long) -> Unit) {
        if (closed.get() || !isCurrent(expectedToken)) return
        pendingSeekToken.set(expectedToken)
        pendingSeekTargetMs.set(positionMs.coerceAtLeast(0L))
        if (seekScheduled.compareAndSet(false, true)) {
            scope.launch {
                seekScheduled.set(false)
                val target = pendingSeekTargetMs.getAndSet(-1L)
                val token = pendingSeekToken.get()
                if (target >= 0L && isCurrent(token)) {
                    runCatching { applySeek(target) }
                }
            }
        }
    }

    fun startPolling(intervalMs: Long = 250L, pollTick: () -> Unit) {
        if (closed.get()) return
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive && !closed.get()) {
                runCatching { pollTick() }
                delay(intervalMs)
            }
        }
    }

    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    /**
     * Stop playback/load tokens immediately on the caller thread, then execute native cleanup
     * sequentially on the VLC thread without shutting down this executor (reusable if user
     * switches back to LibVLC later).
     */
    fun enqueueReset(cleanup: suspend () -> Unit) {
        if (closed.get()) return
        sessionId.incrementAndGet()
        advanceGeneration()
        stopPolling()
        scope.launch {
            runCatching { cleanup() }
        }
    }

    /**
     * Same invalidation and off-main cleanup as [enqueueReset], suspending non-blockingly up to
     * [timeoutMs] so callers tearing down Android video surfaces can wait for `player.stop()`.
     */
    suspend fun awaitReset(timeoutMs: Long = 1_000L, cleanup: suspend () -> Unit) {
        if (closed.get()) return
        sessionId.incrementAndGet()
        advanceGeneration()
        stopPolling()
        val done = CompletableDeferred<Unit>()
        scope.launch {
            try {
                runCatching { cleanup() }
            } finally {
                done.complete(Unit)
            }
        }
        withTimeoutOrNull(timeoutMs) {
            done.await()
        }
    }

    /**
     * Permanently invalidate this executor and run final native cleanup off the caller thread
     * before shutting down the underlying single-thread executor.
     */
    fun shutdownAfterCleanup(cleanup: suspend () -> Unit) {
        if (!closed.compareAndSet(false, true)) return
        sessionId.incrementAndGet()
        generation.incrementAndGet()
        pendingSeekTargetMs.set(-1L)
        activeLoadJob?.cancel()
        activeLoadJob = null
        stopPolling()
        scope.launch {
            try {
                runCatching { cleanup() }
            } finally {
                scope.cancel()
                executor.shutdown()
            }
        }
    }

    private companion object {
        val THREAD_SEQ = AtomicInteger(0)
    }
}
