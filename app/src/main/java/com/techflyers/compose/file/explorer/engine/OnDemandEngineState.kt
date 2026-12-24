package com.techflyers.compose.file.explorer.engine

/**
 * Shared lifecycle states for downloadable native engines (LibVLC, ImageMagick, Tectonic, etc.).
 */
sealed interface OnDemandEngineState {
    data class Unsupported(val abi: String, val reason: String) : OnDemandEngineState
    data object NotInstalled : OnDemandEngineState
    data class Downloading(
        val progress: Float?,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val statusLabel: String? = null
    ) : OnDemandEngineState

    data class Installing(val statusLabel: String? = null) : OnDemandEngineState
    data class Installed(
        val version: String,
        val abi: String,
        val sizeBytes: Long
    ) : OnDemandEngineState

    data class Failed(
        val title: String,
        val message: String,
        val retryable: Boolean = true
    ) : OnDemandEngineState
}
