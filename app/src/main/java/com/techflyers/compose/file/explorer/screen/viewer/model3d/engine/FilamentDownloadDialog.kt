package com.techflyers.compose.file.explorer.screen.viewer.model3d.engine

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.techflyers.compose.file.explorer.engine.OnDemandEngineDownloadDialog
import com.techflyers.compose.file.explorer.engine.OnDemandEngineState

/**
 * On-demand installer prompt shown when opening a 3D model while Google Filament
 * binaries have not yet been downloaded for this device's ABI.
 */
@Composable
fun FilamentDownloadDialog(
    canOpenAsText: Boolean = false,
    onOpenAsText: (() -> Unit)? = null,
    onInstalledReady: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val state by FilamentEngine.state.collectAsState()

    LaunchedEffect(Unit) {
        FilamentEngine.refreshState(context)
    }

    LaunchedEffect(state) {
        if (state is OnDemandEngineState.Installed) {
            onInstalledReady()
        }
    }

    OnDemandEngineDownloadDialog(
        state = state,
        engineTitle = "Download Filament 3D Engine?",
        engineSubtitle = "Prism+ 3D Viewer uses Google Filament PBR rendering to preview GLB, glTF, OBJ, STL, PLY, 3MF, and OFF models smoothly offline.",
        estimatedDownloadBytes = FilamentEngine.estimatedDownloadBytes(),
        icon = Icons.Rounded.ViewInAr,
        secondaryFallbackLabel = if (canOpenAsText && onOpenAsText != null) "Open as Text" else null,
        onSecondaryFallback = onOpenAsText,
        onInstall = { FilamentEngine.install(context) },
        onCancelDownload = { FilamentEngine.cancel(context) },
        onResetEngine = { FilamentEngine.uninstall(context) },
        onDismiss = onDismiss
    )
}
