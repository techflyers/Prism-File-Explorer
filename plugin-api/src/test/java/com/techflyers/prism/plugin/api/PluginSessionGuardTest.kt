package com.techflyers.prism.plugin.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeoutException

class PluginSessionGuardTest {

    @Test
    fun marksCrashedFingerprintAndShortCircuitsRetries() {
        val guard = PluginSessionGuard(maxCrashedEntries = 2)
        val fp = PluginSessionGuard.ResourceFingerprint("content://doc/1", 1024L, 500L)
        var calls = 0
        var resetCalls = 0
        var lastKillRemote: Boolean? = null

        val first = guard.executeGuarded(
            fingerprint = fp,
            timeoutMs = 1000L,
            isRemoteDeath = { it is IOException },
            onReset = { kill ->
                resetCalls++
                lastKillRemote = kill
            },
            block = {
                calls++
                throw IOException("remote died")
            }
        )
        assertTrue(first.isFailure)
        assertEquals(1, calls)
        assertEquals(1, resetCalls)
        assertEquals(false, lastKillRemote)
        assertTrue(guard.wasMarkedCrashed(fp))

        val second = guard.executeGuarded(
            fingerprint = fp,
            timeoutMs = 1000L,
            isRemoteDeath = { it is IOException },
            onReset = { resetCalls++ },
            block = {
                calls++
                "unreachable"
            }
        )
        assertTrue(second.exceptionOrNull() is PluginSessionGuard.PluginCrashedPreviouslyException)
        assertEquals(1, calls)
        assertEquals(1, resetCalls)

        guard.clearCrash(fp)
        assertFalse(guard.wasMarkedCrashed(fp))
    }

    @Test
    fun timeoutKillsRemoteAndMarksFingerprint() {
        val guard = PluginSessionGuard()
        val fp = PluginSessionGuard.ResourceFingerprint("content://doc/slow", 10L, 1L)
        var killRemoteFlag = false

        val result = guard.executeGuarded(
            fingerprint = fp,
            timeoutMs = 50L,
            isRemoteDeath = { false },
            onReset = { killRemoteFlag = it },
            block = {
                Thread.sleep(500L)
                "too late"
            }
        )
        assertTrue(result.exceptionOrNull() is TimeoutException)
        assertTrue(killRemoteFlag)
        assertTrue(guard.wasMarkedCrashed(fp))
    }

    @Test
    fun lruEvictsOldestCrashedFingerprint() {
        val guard = PluginSessionGuard(maxCrashedEntries = 2)
        val fp1 = PluginSessionGuard.ResourceFingerprint("1", 1, 1)
        val fp2 = PluginSessionGuard.ResourceFingerprint("2", 2, 2)
        val fp3 = PluginSessionGuard.ResourceFingerprint("3", 3, 3)

        guard.markCrashed(fp1)
        guard.markCrashed(fp2)
        assertTrue(guard.wasMarkedCrashed(fp1))
        guard.markCrashed(fp3)

        assertFalse(guard.wasMarkedCrashed(fp1))
        assertTrue(guard.wasMarkedCrashed(fp2))
        assertTrue(guard.wasMarkedCrashed(fp3))
    }
}
