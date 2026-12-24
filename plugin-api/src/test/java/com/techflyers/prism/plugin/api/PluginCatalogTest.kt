package com.techflyers.prism.plugin.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginCatalogTest {

    @Test
    fun packageNamesUseStoreSpecificSuffixes() {
        assertEquals("com.techflyers.prism.plugin.latex", PluginCatalog.pluginPackageFor(PrismPlugin.LATEX, PluginDistribution.GITHUB))
        assertEquals("com.techflyers.prism.plugin.latex.play", PluginCatalog.pluginPackageFor(PrismPlugin.LATEX, PluginDistribution.PLAY))
        assertEquals("com.techflyers.prism.plugin.latex.fdroid", PluginCatalog.pluginPackageFor(PrismPlugin.LATEX, PluginDistribution.FDROID))
        assertEquals("com.techflyers.prism.plugin.magick.play.debug", PluginCatalog.pluginPackageFor(PrismPlugin.MAGICK, PluginDistribution.PLAY, isDebug = true))

        assertEquals("com.techflyers.compose.file.explorer", PluginCatalog.hostPackageFor(PluginDistribution.GITHUB))
        assertEquals("com.techflyers.compose.file.explorer.play", PluginCatalog.hostPackageFor(PluginDistribution.PLAY))
        assertEquals("com.techflyers.compose.file.explorer.fdroid.debug", PluginCatalog.hostPackageFor(PluginDistribution.FDROID, isDebug = true))
    }

    @Test
    fun resolveInstalledPackageNeverCrossesFlavorBoundary() {
        val installed = setOf("com.techflyers.prism.plugin.magick.fdroid")
        assertNull(
            PluginCatalog.resolveInstalledPackage(
                plugin = PrismPlugin.MAGICK,
                distribution = PluginDistribution.PLAY,
                allowDebugSuffix = true,
                isInstalled = { it in installed }
            )
        )
        assertEquals(
            "com.techflyers.prism.plugin.magick.fdroid",
            PluginCatalog.resolveInstalledPackage(
                plugin = PrismPlugin.MAGICK,
                distribution = PluginDistribution.FDROID,
                allowDebugSuffix = false,
                isInstalled = { it in installed }
            )
        )
    }

    @Test
    fun storeInstallUrisMatchDistribution() {
        assertEquals(
            "market://details?id=com.techflyers.prism.plugin.vlc.play",
            PluginCatalog.storeInstallUri(PrismPlugin.VLC, PluginDistribution.PLAY)
        )
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.techflyers.prism.plugin.vlc.play",
            PluginCatalog.storeWebFallbackUri(PrismPlugin.VLC, PluginDistribution.PLAY)
        )
        assertEquals(
            "https://f-droid.org/packages/com.techflyers.prism.plugin.office.fdroid/",
            PluginCatalog.storeInstallUri(PrismPlugin.OFFICE, PluginDistribution.FDROID)
        )
        assertTrue(PluginCatalog.storeInstallUri(PrismPlugin.LATEX, PluginDistribution.GITHUB).startsWith("https://github.com/techflyers/"))
    }

    @Test
    fun vlcUsesHeadlessPlaybackServiceContract() {
        assertEquals("com.techflyers.prism.plugin.action.VLC_PLAYBACK", PrismPlugin.VLC.serviceAction)
        assertTrue(!PrismPlugin.VLC.isActivityPlugin)
        assertEquals(PluginProtocol.VLC_HEADLESS_API_VERSION, PrismPlugin.VLC.minProtocolVersion)
        assertEquals(PluginProtocol.VLC_HEADLESS_API_VERSION, PrismPlugin.VLC.targetProtocolVersion)
        assertEquals(2, PluginProtocol.VLC_HEADLESS_API_VERSION)
    }

    @Test
    fun fromIdRejectsUnknownFlavor() {
        assertEquals(PluginDistribution.FDROID, PluginDistribution.fromId("FDROID"))
        assertThrows(IllegalArgumentException::class.java) {
            PluginDistribution.fromId("amazon")
        }
    }
}
