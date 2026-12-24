package com.techflyers.prism.plugin.api

import java.io.IOException
import java.util.Collections
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Reusable timeout and crash-isolation guard for cross-process plugin calls.
 *
 * Lifted from Prism's proven `MagickSandboxClient` pattern: tracks resource fingerprints
 * `(id, length, lastModified)` that crashed or timed out a remote plugin process during the
 * current session so repeated opens fail fast instead of crash-looping the plugin.
 */
class PluginSessionGuard(
    private val maxCrashedEntries: Int = 32,
    private val executor: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "PrismPluginIpc").apply { isDaemon = true }
    }
) {
    data class ResourceFingerprint(
        val id: String,
        val length: Long,
        val lastModified: Long
    )

    class PluginCrashedPreviouslyException(val fingerprint: ResourceFingerprint) :
        IOException("Plugin stopped unexpectedly while processing this file earlier in this session.")

    private val crashedFingerprints: MutableSet<ResourceFingerprint> = Collections.synchronizedSet(
        Collections.newSetFromMap(
            object : LinkedHashMap<ResourceFingerprint, Boolean>(maxCrashedEntries, 0.75f, true) {
                override fun removeEldestEntry(
                    eldest: MutableMap.MutableEntry<ResourceFingerprint, Boolean>?
                ): Boolean = size > maxCrashedEntries
            }
        )
    )

    fun wasMarkedCrashed(fingerprint: ResourceFingerprint): Boolean =
        fingerprint in crashedFingerprints

    fun markCrashed(fingerprint: ResourceFingerprint) {
        crashedFingerprints.add(fingerprint)
    }

    fun clearCrash(fingerprint: ResourceFingerprint) {
        crashedFingerprints.remove(fingerprint)
    }

    fun clearAll() {
        crashedFingerprints.clear()
    }

    fun <T> runWithTimeout(timeoutMs: Long, block: () -> T): T {
        val future = executor.submit<T>(block)
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            future.cancel(true)
            throw e
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    fun <T> executeGuarded(
        fingerprint: ResourceFingerprint,
        timeoutMs: Long,
        isRemoteDeath: (Throwable) -> Boolean,
        onReset: (killRemote: Boolean) -> Unit,
        block: () -> T
    ): Result<T> {
        if (wasMarkedCrashed(fingerprint)) {
            return Result.failure(PluginCrashedPreviouslyException(fingerprint))
        }
        return try {
            Result.success(runWithTimeout(timeoutMs, block))
        } catch (t: Throwable) {
            val isTimeout = t is TimeoutException
            if (isTimeout || isRemoteDeath(t)) {
                markCrashed(fingerprint)
            }
            onReset(isTimeout)
            Result.failure(t)
        }
    }
}
