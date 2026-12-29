package com.techflyers.compose.file.explorer.screen.viewer.image.magick

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.techflyers.compose.file.explorer.BuildConfig
import com.techflyers.compose.file.explorer.engine.OnDemandEngineDownloadDialog
import com.techflyers.compose.file.explorer.engine.OnDemandEngineState
import com.techflyers.compose.file.explorer.plugin.PluginInstallDialog
import com.techflyers.prism.plugin.api.PrismPlugin

/**
 * On-demand ImageMagick (libMagickWand) installer dialog shown when built-in Android/Coil
 * image decoding or encoding fails, or when the user chooses the ImageMagick SW engine.
 */
@Composable
fun MagickDownloadDialog(
    errorSummary: String? = null,
    secondaryFallbackLabel: String? = null,
    onSecondaryFallback: (() -> Unit)? = null,
    onInstalledReady: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) {
        PluginInstallDialog(
            plugin = PrismPlugin.MAGICK,
            icon = Icons.Rounded.AutoFixHigh,
            contextBannerTitle = if (!errorSummary.isNullOrBlank()) "Built-in Image Engine Fallback" else null,
            contextBannerMessage = errorSummary,
            secondaryFallbackLabel = secondaryFallbackLabel,
            onSecondaryFallback = onSecondaryFallback,
            onPluginReady = onInstalledReady,
            onDismiss = onDismiss
        )
        return
    }

    val context = LocalContext.current
    val state by MagickEngine.state.collectAsState()

    LaunchedEffect(Unit) {
        MagickEngine.refreshState(context)
    }

    LaunchedEffect(state) {
        if (state is OnDemandEngineState.Installed) {
            onInstalledReady()
        }
    }

    OnDemandEngineDownloadDialog(
        state = state,
        engineTitle = "Download ImageMagick Engine?",
        engineSubtitle = "ImageMagick (libMagickWand ${MagickEngineManifest.VERSION}) provides software decoding, editing, and format conversion for PSD, XCF, TIFF, TGA, DDS, JP2, QOI, PCX, HDR, PNM, SGI, BMP, GIF, ICO, and fallback recovery without bloating the base app.",
        estimatedDownloadBytes = MagickEngine.estimatedDownloadBytes(),
        icon = Icons.Rounded.AutoFixHigh,
        contextBannerTitle = if (!errorSummary.isNullOrBlank()) "Built-in Image Engine Fallback" else null,
        contextBannerMessage = errorSummary,
        secondaryFallbackLabel = secondaryFallbackLabel,
        onSecondaryFallback = onSecondaryFallback,
        onInstall = { MagickEngine.install(context) },
        onCancelDownload = { MagickEngine.cancel(context) },
        onResetEngine = { MagickEngine.uninstall(context) },
        onDismiss = onDismiss
    )
}
