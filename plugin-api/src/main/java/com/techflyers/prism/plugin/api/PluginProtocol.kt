package com.techflyers.prism.plugin.api

/**
 * Protocol versioning and metadata negotiation shared between the host and plugin services.
 */
object PluginProtocol {
    const val PLATFORM_API_VERSION = 1
    const val VLC_HEADLESS_API_VERSION = 2

    data class PluginMetadata(
        val pluginId: String,
        val protocolVersion: Int,
        val engineVersion: String,
        val remotePid: Int
    )

    sealed interface CompatibilityResult {
        data object Compatible : CompatibilityResult
        data class PluginTooOld(val remoteVersion: Int, val minSupported: Int) : CompatibilityResult
        data class HostTooOld(val remoteVersion: Int, val maxSupported: Int) : CompatibilityResult
    }

    fun checkCompatibility(
        remoteProtocolVersion: Int,
        minSupported: Int,
        maxSupported: Int
    ): CompatibilityResult = when {
        remoteProtocolVersion < minSupported ->
            CompatibilityResult.PluginTooOld(remoteProtocolVersion, minSupported)
        remoteProtocolVersion > maxSupported ->
            CompatibilityResult.HostTooOld(remoteProtocolVersion, maxSupported)
        else -> CompatibilityResult.Compatible
    }
}
