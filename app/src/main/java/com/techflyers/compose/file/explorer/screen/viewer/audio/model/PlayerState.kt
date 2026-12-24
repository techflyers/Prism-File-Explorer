package com.techflyers.compose.file.explorer.screen.viewer.audio.model

import androidx.media3.common.Player

data class PlayerState(
    val isPlaying: Boolean = false,
    val currentPosition: Long = 0L,
    val duration: Long = 0L,
    val isLoading: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val volume: Float = 1.0f,
    val currentTrackIndex: Int = 0,
    val totalTracks: Int = 1,
    val isShuffleEnabled: Boolean = false,
    val sleepTimerRemainingMs: Long = 0L,
    val playbackErrorTitle: String? = null,
    val playbackErrorDetails: String? = null,
    val codecDiagnosticLog: String? = null,
    val hwDecoderFailed: Boolean = false,
    val isUsingLibVlc: Boolean = false,
    val isUsingVlcPlugin: Boolean = false,
    val pendingVlcActivityFallback: Boolean = false,
    val showLibVlcDownloadDialog: Boolean = false,
    val libVlcHwErrorReason: String? = null,
    val activeDecoderLabel: String = "Media3"
)
