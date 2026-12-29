package com.techflyers.prism.plugin.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginServiceClientMetadataTest {

    @Test
    fun protocolCompatibilityRejectsOlderAndNewerPlugin() {
        val compat = PluginProtocol.checkCompatibility(
            remoteProtocolVersion = PluginProtocol.PLATFORM_API_VERSION,
            minSupported = PrismPlugin.LATEX.minProtocolVersion,
            maxSupported = PrismPlugin.LATEX.targetProtocolVersion
        )
        assertEquals(PluginProtocol.CompatibilityResult.Compatible, compat)

        val tooOld = PluginProtocol.checkCompatibility(
            remoteProtocolVersion = 0,
            minSupported = 1,
            maxSupported = 1
        )
        assertTrue(tooOld is PluginProtocol.CompatibilityResult.PluginTooOld)

        val hostTooOld = PluginProtocol.checkCompatibility(
            remoteProtocolVersion = 2,
            minSupported = 1,
            maxSupported = 1
        )
        assertTrue(hostTooOld is PluginProtocol.CompatibilityResult.HostTooOld)
    }

    @Test
    fun pluginServiceClientAcceptsTypedMetadataReaderAndReusesGuard() {
        val guard = PluginSessionGuard(maxCrashedEntries = 8)
        val fp = PluginSessionGuard.ResourceFingerprint("doc.tex", 100L, 1L)
        val client = PluginServiceClient(
            plugin = PrismPlugin.LATEX,
            distribution = PluginDistribution.PLAY,
            allowDebugSuffix = true,
            trustPolicyProvider = { PluginTrustVerifier.TrustPolicy.strict(emptySet()) },
            metadataReader = {
                PluginProtocol.PluginMetadata(
                    pluginId = "latex",
                    protocolVersion = 1,
                    engineVersion = "0.16.9",
                    remotePid = 1234
                )
            },
            sessionGuard = guard
        )
        guard.markCrashed(fp)
        assertTrue(client.sessionGuard === guard)
        assertTrue(client.sessionGuard.wasMarkedCrashed(fp))
    }

    @Test
    fun vlcProtocolRejectsLegacyV1PluginAndAcceptsV2() {
        val oldCompat = PluginProtocol.checkCompatibility(
            remoteProtocolVersion = 1,
            minSupported = PrismPlugin.VLC.minProtocolVersion,
            maxSupported = PrismPlugin.VLC.targetProtocolVersion
        )
        assertTrue(oldCompat is PluginProtocol.CompatibilityResult.PluginTooOld)

        val v2Compat = PluginProtocol.checkCompatibility(
            remoteProtocolVersion = PluginProtocol.VLC_HEADLESS_API_VERSION,
            minSupported = PrismPlugin.VLC.minProtocolVersion,
            maxSupported = PrismPlugin.VLC.targetProtocolVersion
        )
        assertEquals(PluginProtocol.CompatibilityResult.Compatible, v2Compat)
    }

    @Test
    fun pluginServiceClientInvokesOnDisconnectedOncePerActiveDetach() {
        val reasons = mutableListOf<String>()
        val client = PluginServiceClient(
            plugin = PrismPlugin.VLC,
            distribution = PluginDistribution.PLAY,
            allowDebugSuffix = true,
            trustPolicyProvider = { PluginTrustVerifier.TrustPolicy.strict(emptySet()) },
            onDisconnected = { reasons.add(it) }
        )

        val latch1 = java.util.concurrent.CountDownLatch(1)
        val conn1 = client.createServiceConnection("com.techflyers.prism.plugin.vlc.play", "aa", false, latch1)
        val connField = PluginServiceClient::class.java.getDeclaredField("cachedConn").apply { isAccessible = true }
        val appCtxField = PluginServiceClient::class.java.getDeclaredField("cachedAppContext").apply { isAccessible = true }
        val binderField = PluginServiceClient::class.java.getDeclaredField("cachedBinder").apply { isAccessible = true }

        // Stale connection should not fire callback
        conn1.onServiceDisconnected(null)
        assertTrue(reasons.isEmpty())

        // Active connection fires onServiceDisconnected once
        connField.set(client, conn1)
        conn1.onServiceDisconnected(null)
        assertEquals(listOf("onServiceDisconnected"), reasons)
        assertEquals(null, appCtxField.get(client))
        conn1.onServiceDisconnected(null)
        assertEquals(listOf("onServiceDisconnected"), reasons)

        // Active connection fires onBindingDied once
        val latch2 = java.util.concurrent.CountDownLatch(1)
        val conn2 = client.createServiceConnection("com.techflyers.prism.plugin.vlc.play", "aa", false, latch2)
        connField.set(client, conn2)
        conn2.onBindingDied(null)
        assertEquals(listOf("onServiceDisconnected", "onBindingDied"), reasons)

        // Verify onBindingDied clears cachedBinder and calls unlinkToDeath on the active binder
        var unlinked = false
        val fakeBinder = java.lang.reflect.Proxy.newProxyInstance(
            android.os.IBinder::class.java.classLoader,
            arrayOf(android.os.IBinder::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "unlinkToDeath" -> {
                    unlinked = true
                    true
                }
                "isBinderAlive", "pingBinder" -> true
                else -> null
            }
        } as android.os.IBinder
        val deathField = PluginServiceClient::class.java.getDeclaredField("cachedDeathRecipient").apply { isAccessible = true }
        val conn3 = client.createServiceConnection("com.techflyers.prism.plugin.vlc.play", "aa", false, java.util.concurrent.CountDownLatch(1))
        connField.set(client, conn3)
        binderField.set(client, fakeBinder)
        deathField.set(client, android.os.IBinder.DeathRecipient {})
        conn3.onBindingDied(null)
        assertTrue(unlinked)
        assertEquals(null, binderField.get(client))
        assertEquals(listOf("onServiceDisconnected", "onBindingDied", "onBindingDied"), reasons)
    }
}
