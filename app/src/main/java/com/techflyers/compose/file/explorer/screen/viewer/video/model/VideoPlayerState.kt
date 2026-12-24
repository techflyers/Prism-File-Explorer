package com.techflyers.compose.file.explorer.screen.viewer.video.model

import android.net.Uri
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import com.techflyers.compose.file.explorer.screen.preferences.constant.VideoDecoderMode

data class SubtitleItem(
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val language: String = "en",
    val isAutoMatched: Boolean = false
)

/** One selectable audio or embedded subtitle track; [group] and [trackIndex] address it in the player. */
data class MediaTrackOption(
    val group: TrackGroup? = null,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean,
    val vlcTrackId: Int? = null
)

data class VideoPlayerState(
    val isReady: Boolean = false,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = true,
    val playerInstanceId: Int = 0,
    val currentPosition: Long = 0L,
    val duration: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val isMuted: Boolean = false,
    val showControls: Boolean = true,
    val title: String = "",
    val playlist: List<Uri> = emptyList(),
    val currentPlaylistIndex: Int = 0,
    val isInPictureInPicture: Boolean = false,
    val subtitlesEnabled: Boolean = true,
    val availableSubtitles: List<SubtitleItem> = emptyList(),
    val selectedSubtitleUri: Uri? = null,
    val subtitleTextSizeSp: Float = 20f,
    val audioTracks: List<MediaTrackOption> = emptyList(),
    val embeddedSubtitleTracks: List<MediaTrackOption> = emptyList(),
    /** Positive shows subtitles later. Applies only to subtitle files, not embedded tracks. */
    val subtitleDelayMs: Long = 0L,
    val decoderMode: VideoDecoderMode = VideoDecoderMode.AUTO,
    val activeDecoderLabel: String = "Auto • HW (MediaCodec)",
    val usePlatformPlayerFallback: Boolean = false,
    val isUsingLibVlc: Boolean = false,
    val isUsingVlcPlugin: Boolean = false,
    val pendingVlcActivityFallback: Boolean = false,
    val hwDecoderFailed: Boolean = false,
    val showLibVlcDownloadDialog: Boolean = false,
    val libVlcHwErrorReason: String? = null,
    val vlcVideoWidth: Int = 0,
    val vlcVideoHeight: Int = 0,
    val playbackErrorTitle: String? = null,
    val playbackErrorDetails: String? = null,
    val codecDiagnosticLog: String? = null,
    val trackWarningMessage: String? = null
)
