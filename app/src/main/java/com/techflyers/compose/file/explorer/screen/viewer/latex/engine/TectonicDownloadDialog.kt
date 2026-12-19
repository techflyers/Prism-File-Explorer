package com.techflyers.compose.file.explorer.screen.viewer.latex.engine

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.techflyers.compose.file.explorer.engine.OnDemandEngineDownloadDialog
import com.techflyers.compose.file.explorer.engine.OnDemandEngineState

/**
 * On-demand installer prompt shown when opening/compiling a LaTeX file while Tectonic
 * has not yet been downloaded for this device's ABI, or from Settings.
 */
@Composable
fun TectonicDownloadDialog(
    secondaryFallbackLabel: String? = null,
    onSecondaryFallback: (() -> Unit)? = null,
    onInstalledReady: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val state by TectonicEngine.state.collectAsState()

    LaunchedEffect(Unit) {
        TectonicEngine.refreshState(context)
    }

    LaunchedEffect(state) {
        if (state is OnDemandEngineState.Installed) {
            onInstalledReady()
        }
    }

    OnDemandEngineDownloadDialog(
        state = state,
        engineTitle = "Download Tectonic LaTeX Engine?",
        engineSubtitle = "Tectonic ${TectonicEngineManifest.VERSION} compiles .tex documents to PDF offline without bloating the base app. Missing LaTeX packages are fetched automatically on first use and cached locally.",
        estimatedDownloadBytes = TectonicEngine.estimatedDownloadBytes(),
        icon = Icons.Rounded.Functions,
        secondaryFallbackLabel = secondaryFallbackLabel,
        onSecondaryFallback = onSecondaryFallback,
        onInstall = { TectonicEngine.install(context) },
        onCancelDownload = { TectonicEngine.cancel(context) },
        onResetEngine = { TectonicEngine.uninstall(context) },
        onDismiss = onDismiss
    )
}
