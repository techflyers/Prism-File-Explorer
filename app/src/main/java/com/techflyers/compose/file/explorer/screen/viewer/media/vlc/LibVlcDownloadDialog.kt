package com.techflyers.compose.file.explorer.screen.viewer.media.vlc

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VideoSettings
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
 * On-demand LibVLC installer dialog shown when hardware decoding fails or when the user
 * selects LibVLC from player / settings controls.
 */
@Composable
fun LibVlcDownloadDialog(
    hwErrorSummary: String? = null,
    secondaryFallbackLabel: String? = null,
    onSecondaryFallback: (() -> Unit)? = null,
    onInstalledReady: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) {
        PluginInstallDialog(
            plugin = PrismPlugin.VLC,
            icon = Icons.Rounded.VideoSettings,
            contextBannerTitle = if (!hwErrorSummary.isNullOrBlank()) "Hardware Decoder Error" else null,
            contextBannerMessage = hwErrorSummary,
            secondaryFallbackLabel = secondaryFallbackLabel,
            onSecondaryFallback = onSecondaryFallback,
            onPluginReady = onInstalledReady,
            onDismiss = onDismiss
        )
        return
    }

    val context = LocalContext.current
    val state by VlcEngine.state.collectAsState()

    LaunchedEffect(Unit) {
        VlcEngine.refreshState(context)
    }

    LaunchedEffect(state) {
        if (state is OnDemandEngineState.Installed) {
            onInstalledReady()
        }
    }

    OnDemandEngineDownloadDialog(
        state = state,
        engineTitle = "Download LibVLC Engine?",
        engineSubtitle = "LibVLC provides broad software codec & container support (AC-3, DTS, WMV, MKV, AVI, ASF, APE, SSA/ASS) without bloating the base app. Hardware MediaCodec playback remains intact.",
        estimatedDownloadBytes = VlcEngine.estimatedDownloadBytes(),
        icon = Icons.Rounded.VideoSettings,
        contextBannerTitle = if (!hwErrorSummary.isNullOrBlank()) "Hardware Decoder Error" else null,
        contextBannerMessage = hwErrorSummary,
        secondaryFallbackLabel = secondaryFallbackLabel,
        onSecondaryFallback = onSecondaryFallback,
        onInstall = { VlcEngine.install(context) },
        onCancelDownload = { VlcEngine.cancel(context) },
        onResetEngine = { VlcEngine.uninstall(context) },
        onDismiss = onDismiss
    )
}
