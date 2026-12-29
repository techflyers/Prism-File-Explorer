package com.techflyers.prism.plugin.api

/**
 * Distribution channel matching host and plugin `applicationIdSuffix` values.
 *
 * Store-specific suffixes prevent signing-key collisions between GitHub Releases,
 * Google Play App Signing, and F-Droid per-app signing keys.
 */
enum class PluginDistribution(
    val id: String,
    val packageSuffix: String,
    val storeDisplayName: String
) {
    GITHUB("github", "", "GitHub Releases"),
    PLAY("play", ".play", "Google Play"),
    FDROID("fdroid", ".fdroid", "F-Droid");

    companion object {
        fun fromIdOrNull(id: String): PluginDistribution? =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) }

        fun fromId(id: String): PluginDistribution =
            fromIdOrNull(id) ?: throw IllegalArgumentException("Unknown distribution flavor: $id")
    }
}

/**
 * Catalog of Prism+ companion plugins and their IPC contracts.
 */
enum class PrismPlugin(
    val slug: String,
    val basePackage: String,
    val displayName: String,
    val shortDescription: String,
    val serviceAction: String,
    val isActivityPlugin: Boolean,
    val minProtocolVersion: Int = 1,
    val targetProtocolVersion: Int = 1
) {
    LATEX(
        slug = "latex",
        basePackage = "com.techflyers.prism.plugin.latex",
        displayName = "Prism LaTeX Plugin",
        shortDescription = "Offline Tectonic LaTeX-to-PDF compiler running in an isolated companion app.",
        serviceAction = "com.techflyers.prism.plugin.action.TECTONIC",
        isActivityPlugin = false
    ),
    MAGICK(
        slug = "magick",
        basePackage = "com.techflyers.prism.plugin.magick",
        displayName = "Prism ImageMagick Plugin",
        shortDescription = "Sandboxed ImageMagick decoder, editor, and converter for PSD, XCF, TIFF, TGA, DDS, JP2, QOI, PCX, and HDR.",
        serviceAction = "com.techflyers.prism.plugin.action.MAGICK",
        isActivityPlugin = false
    ),
    VLC(
        slug = "vlc",
        basePackage = "com.techflyers.prism.plugin.vlc",
        displayName = "Prism LibVLC Plugin",
        shortDescription = "Companion LibVLC media player for software codecs and containers unsupported by MediaCodec.",
        serviceAction = "com.techflyers.prism.plugin.action.VLC_PLAYBACK",
        isActivityPlugin = false,
        minProtocolVersion = PluginProtocol.VLC_HEADLESS_API_VERSION,
        targetProtocolVersion = PluginProtocol.VLC_HEADLESS_API_VERSION
    ),
    OFFICE(
        slug = "office",
        basePackage = "com.techflyers.prism.plugin.office",
        displayName = "Prism Office Plugin",
        shortDescription = "Isolated LibreOffice-Lite converter for high-fidelity Office document rendering.",
        serviceAction = "com.techflyers.prism.plugin.action.OFFICE",
        isActivityPlugin = false
    )
}

/**
 * Package naming, discovery, and store listing helpers shared by the host app and plugins.
 */
object PluginCatalog {
    const val HOST_BASE_PACKAGE = "com.techflyers.compose.file.explorer"
    const val GITHUB_RELEASES_URL = "https://github.com/techflyers/Prism-File-Explorer/releases"

    fun hostPackageFor(distribution: PluginDistribution, isDebug: Boolean = false): String =
        HOST_BASE_PACKAGE + distribution.packageSuffix + if (isDebug) ".debug" else ""

    fun expectedHostPackages(distribution: PluginDistribution, allowDebugSuffix: Boolean): Set<String> =
        if (allowDebugSuffix) {
            setOf(
                hostPackageFor(distribution, isDebug = false),
                hostPackageFor(distribution, isDebug = true)
            )
        } else {
            setOf(hostPackageFor(distribution, isDebug = false))
        }

    fun pluginPackageFor(
        plugin: PrismPlugin,
        distribution: PluginDistribution,
        isDebug: Boolean = false
    ): String = plugin.basePackage + distribution.packageSuffix + if (isDebug) ".debug" else ""

    fun expectedPluginPackages(
        plugin: PrismPlugin,
        distribution: PluginDistribution,
        allowDebugSuffix: Boolean
    ): Set<String> = if (allowDebugSuffix) {
        setOf(
            pluginPackageFor(plugin, distribution, isDebug = false),
            pluginPackageFor(plugin, distribution, isDebug = true)
        )
    } else {
        setOf(pluginPackageFor(plugin, distribution, isDebug = false))
    }

    /**
     * Resolves an installed plugin package matching the exact [distribution] suffix.
     * Never falls back across store flavors (e.g. `.play` host never binds `.fdroid` plugin).
     */
    fun resolveInstalledPackage(
        plugin: PrismPlugin,
        distribution: PluginDistribution,
        allowDebugSuffix: Boolean,
        isInstalled: (String) -> Boolean
    ): String? {
        val releasePkg = pluginPackageFor(plugin, distribution, isDebug = false)
        if (isInstalled(releasePkg)) return releasePkg
        if (allowDebugSuffix) {
            val debugPkg = pluginPackageFor(plugin, distribution, isDebug = true)
            if (isInstalled(debugPkg)) return debugPkg
        }
        return null
    }

    fun storeInstallUri(plugin: PrismPlugin, distribution: PluginDistribution): String {
        val pkg = pluginPackageFor(plugin, distribution)
        return when (distribution) {
            PluginDistribution.PLAY -> "market://details?id=$pkg"
            PluginDistribution.FDROID -> "https://f-droid.org/packages/$pkg/"
            PluginDistribution.GITHUB -> GITHUB_RELEASES_URL
        }
    }

    fun storeWebFallbackUri(plugin: PrismPlugin, distribution: PluginDistribution): String {
        val pkg = pluginPackageFor(plugin, distribution)
        return when (distribution) {
            PluginDistribution.PLAY -> "https://play.google.com/store/apps/details?id=$pkg"
            PluginDistribution.FDROID -> "https://f-droid.org/packages/$pkg/"
            PluginDistribution.GITHUB -> GITHUB_RELEASES_URL
        }
    }
}
