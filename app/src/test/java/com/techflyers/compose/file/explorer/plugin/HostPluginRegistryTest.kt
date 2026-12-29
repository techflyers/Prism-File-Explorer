package com.techflyers.compose.file.explorer.plugin

import com.techflyers.compose.file.explorer.BuildConfig
import com.techflyers.prism.plugin.api.PluginCatalog
import com.techflyers.prism.plugin.api.PluginDistribution
import com.techflyers.prism.plugin.api.PrismPlugin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostPluginRegistryTest {

    @Test
    fun distributionAndTrustPolicyMatchBuildFlavor() {
        val dist = HostPluginRegistry.distribution
        assertEquals(BuildConfig.DISTRIBUTION_FLAVOR, dist.id)

        val policy = HostPluginRegistry.trustPolicy()
        when (dist) {
            PluginDistribution.FDROID -> {
                assertFalse(BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD)
                assertTrue(policy.allowUserConsentForUnknownCert)
                assertFalse(policy.requireStrictAllowlist)
            }
            PluginDistribution.PLAY -> {
                assertFalse(BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD)
                assertFalse(policy.allowUserConsentForUnknownCert)
                assertTrue(policy.requireStrictAllowlist)
            }
            PluginDistribution.GITHUB -> {
                assertTrue(BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD)
                assertFalse(policy.allowUserConsentForUnknownCert)
                assertTrue(policy.requireStrictAllowlist)
            }
        }

        val expectedHostPkg = PluginCatalog.hostPackageFor(dist, isDebug = BuildConfig.DEBUG)
        assertEquals(expectedHostPkg, BuildConfig.APPLICATION_ID)
        for (plugin in PrismPlugin.entries) {
            assertTrue(
                PluginCatalog.pluginPackageFor(plugin, dist).endsWith(dist.packageSuffix)
            )
        }
    }
}
