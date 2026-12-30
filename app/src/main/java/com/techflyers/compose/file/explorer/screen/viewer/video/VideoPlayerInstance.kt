package com.techflyers.compose.file.explorer.screen.viewer.video

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.AudioAttributes as AndroidAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Surface
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.C.TIME_UNSET
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.BuildConfig
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.isNot
import com.techflyers.compose.file.explorer.common.name
import com.techflyers.compose.file.explorer.common.showMsg
import com.techflyers.compose.file.explorer.plugin.VlcPluginClient
import com.techflyers.compose.file.explorer.plugin.VlcPluginLauncher
import com.techflyers.prism.plugin.api.PluginServiceClient
import com.techflyers.prism.plugin.api.PluginVlcContract
import com.techflyers.compose.file.explorer.screen.preferences.constant.VideoDecoderMode
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveMediaQueueManager
import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveMediaSession
import com.techflyers.compose.file.explorer.screen.viewer.media.MediaNotificationHelper
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcEngine
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcMediaSourceHelper
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcPlaybackResources
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcSerialExecutor
import com.techflyers.compose.file.explorer.screen.viewer.video.model.MediaTrackOption
import com.techflyers.compose.file.explorer.screen.viewer.video.model.SubtitleItem
import com.techflyers.compose.file.explorer.screen.viewer.video.model.VideoPlayerState
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.MediaPlayer as VlcMediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.interfaces.IVLCVout
import org.videolan.libvlc.util.VLCVideoLayout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class VideoPlayerInstance(
    override val uri: Uri,
    override val id: String,
    val playlist: List<Uri> = listOf(),
    val archiveSession: ArchiveMediaSession? = null,
    val isFromMediaQueue: Boolean = false,
    val mediaQueueSize: Int = 1
) : ViewerInstance {
    private val initialMode = runCatching {
        VideoDecoderMode.fromOrdinal(globalClass.preferencesManager.videoDecoderMode)
    }.getOrDefault(VideoDecoderMode.AUTO)

    private val _playerState = MutableStateFlow(
        VideoPlayerState(
            decoderMode = initialMode,
            activeDecoderLabel = formatModeDecoderLabel(
                mode = initialMode,
                decoderName = null
            )
        )
    )
    val playerState: StateFlow<VideoPlayerState> = _playerState.asStateFlow()
    private var exoPlayer: ExoPlayer? = null
    @Volatile
    private var libVlc: LibVLC? = null
    @Volatile
    private var vlcPlayer: VlcMediaPlayer? = null
    @Volatile
    private var vlcOpenedMedia: VlcMediaSourceHelper.OpenedMedia? = null
    @Volatile
    private var attachedVlcLayout: VLCVideoLayout? = null
    private var attachedVlcPlayerRef: VlcMediaPlayer? = null
    private var attachedVlcLayoutChangeListener: View.OnLayoutChangeListener? = null
    @Volatile
    private var surfaceReadyDeferred: CompletableDeferred<Boolean>? = null
    private val pluginSurfaceLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var isVlcPluginActive: Boolean = false
    @Volatile
    private var pluginSurface: Surface? = null
    @Volatile
    private var pluginSurfaceWidth: Int = 0
    @Volatile
    private var pluginSurfaceHeight: Int = 0
    private val vlcPluginClient = VlcPluginClient(
        onDisconnected = { reason -> handleVlcPluginDisconnected(reason) }
    )
    private val vlcResources = VlcPlaybackResources(
        wakeLockTag = "Prism:LibVlcVideoWakeLock",
        audioContentType = AndroidAudioAttributes.CONTENT_TYPE_MOVIE
    )
    private val vlcExecutor = VlcSerialExecutor("PrismVlcVideo")
    @Volatile
    private var vlcSessionId: Long = 0L
    private val vlcPlayCmdSeq = AtomicLong(0L)
    private val vlcCompletedPlayCmdSeq = AtomicLong(0L)
    @Volatile
    private var vlcLoadInProgress: Boolean = false
    @Volatile
    private var suppressStaleEndReached: Boolean = false
    @Volatile
    private var vlcPlaylistIndex: Int = 0
    @Volatile
    private var pendingVlcSeekPositionMs: Long = 0L
    @Volatile
    private var lastVlcPositionMs: Long = 0L
    @Volatile
    private var lastVlcDurationMs: Long = 0L
    @Volatile
    private var lastPluginSaveElapsedMs: Long = 0L
    @Volatile
    private var vlcPlayingState: Boolean = false
    @Volatile
    private var vlcVolumeLevel: Float = 1f
    private var appContext: Context? = null
    private var positionTrackingJob: Job? = null
    private var mediaNotificationHelper: MediaNotificationHelper? = null
    private var audioFallbackRetriedForIndex: Int = -1
    private var vlcFallbackRetriedForIndex: Int = -1
    private var hasSyncedInitialPreference: Boolean = false

    // Per-video URI custom or overridden subtitle selection
    private val customSubtitlesByVideoUri = mutableMapOf<Uri, MutableList<SubtitleItem>>()
    private val selectedSubtitleByVideoUri = mutableMapOf<Uri, SubtitleItem?>()

    companion object {
        private const val EXTERNAL_SUBTITLE_ID = "prism-external-subtitle"
        val SUBTITLE_EXTENSIONS = setOf("srt", "vtt", "ass", "ssa", "ttml", "dfxp", "xml")

        fun formatModeDecoderLabel(
            mode: VideoDecoderMode,
            decoderName: String?
        ): String {
            val modePrefix = when (mode) {
                VideoDecoderMode.AUTO -> "Auto • "
                VideoDecoderMode.LIBVLC -> "LibVLC • "
                VideoDecoderMode.HARDWARE -> ""
            }
            if (decoderName.isNullOrBlank()) {
                return if (mode == VideoDecoderMode.LIBVLC) {
                    "LibVLC (SW)"
                } else {
                    "${modePrefix}HW (MediaCodec)"
                }
            }
            val lower = decoderName.lowercase()
            val isSw = lower.contains("dav1d") ||
                lower.startsWith("c2.android.") ||
                lower.startsWith("omx.google.") ||
                lower.contains(".sw.")
            return if (isSw) "${modePrefix}SW ($decoderName)" else "${modePrefix}HW ($decoderName)"
        }

        fun resolveSubtitleMimeType(fileName: String): String {
            return when (fileName.substringAfterLast('.', "").lowercase()) {
                "srt" -> MimeTypes.APPLICATION_SUBRIP
                "vtt" -> MimeTypes.TEXT_VTT
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                "ttml", "dfxp", "xml" -> MimeTypes.APPLICATION_TTML
                else -> MimeTypes.APPLICATION_SUBRIP
            }
        }

        fun resolveVideoMimeTypeHint(uri: Uri): String? {
            val pathOrName = (uri.path ?: uri.lastPathSegment ?: "").lowercase()
            return when (pathOrName.substringAfterLast('.', "")) {
                "mov", "qt" -> "video/quicktime"
                "mp4", "m4v" -> MimeTypes.VIDEO_MP4
                "mkv" -> MimeTypes.VIDEO_MATROSKA
                "webm" -> MimeTypes.VIDEO_WEBM
                "3gp", "3gpp" -> MimeTypes.VIDEO_H263
                "avi", "divx" -> MimeTypes.VIDEO_AVI
                "flv", "f4v" -> MimeTypes.VIDEO_FLV
                "mpeg", "mpg", "m2v", "vob", "mp2v", "mpv" -> MimeTypes.VIDEO_MPEG
                "ts", "m2ts", "mts" -> MimeTypes.VIDEO_MP2T
                "ogv" -> MimeTypes.VIDEO_OGG
                else -> null
            }
        }

        fun describeCodecName(mimeType: String?, codecs: String?): String {
            val c = codecs?.lowercase().orEmpty()
            val m = mimeType?.lowercase().orEmpty()
            return when {
                c.startsWith("apch") || c.startsWith("apcn") || c.startsWith("apcs") ||
                    c.startsWith("apco") || c.startsWith("ap4h") || c.startsWith("ap4x") ||
                    m.contains("prores") || m.contains("apcn") -> "Apple ProRes ($codecs)"
                c.startsWith("hvc1") || c.startsWith("hev1") || m == MimeTypes.VIDEO_H265 ->
                    if (!codecs.isNullOrBlank()) "HEVC / H.265 ($codecs)" else "HEVC / H.265"
                c.startsWith("avc1") || c.startsWith("avc3") || m == MimeTypes.VIDEO_H264 ->
                    if (!codecs.isNullOrBlank()) "AVC / H.264 ($codecs)" else "AVC / H.264"
                c.startsWith("av01") || m == MimeTypes.VIDEO_AV1 ->
                    if (!codecs.isNullOrBlank()) "AV1 ($codecs)" else "AV1"
                c.startsWith("vp09") || c.startsWith("vp9") || m == MimeTypes.VIDEO_VP9 -> "VP9"
                c.startsWith("vp08") || c.startsWith("vp8") || m == MimeTypes.VIDEO_VP8 -> "VP8"
                m == MimeTypes.VIDEO_MP4V -> "MPEG-4 Part 2"
                m == MimeTypes.VIDEO_MPEG2 -> "MPEG-2 Video"
                m == MimeTypes.VIDEO_MPEG -> "MPEG-1/2 Video"
                m == MimeTypes.VIDEO_MJPEG || c == "jpeg" || c == "mjpa" || c == "mjpb" -> "Motion JPEG (MJPEG)"
                m == MimeTypes.VIDEO_DIVX -> "DivX"
                m == MimeTypes.VIDEO_VC1 || m.contains("wmv") -> "VC-1 / WMV"
                m == MimeTypes.AUDIO_AC3 -> "Dolby AC-3"
                m == MimeTypes.AUDIO_E_AC3 || m == MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital Plus (E-AC-3)"
                m == MimeTypes.AUDIO_DTS || m == MimeTypes.AUDIO_DTS_HD -> "DTS Audio"
                m == MimeTypes.AUDIO_TRUEHD -> "Dolby TrueHD"
                m == MimeTypes.AUDIO_ALAC || c == "alac" -> "Apple Lossless (ALAC)"
                m == MimeTypes.AUDIO_RAW || c in setOf("twos", "sowt", "in24", "in32", "fl32", "fl64", "lpcm") ->
                    if (!codecs.isNullOrBlank()) "Linear PCM ($codecs)" else "Raw PCM Audio"
                !mimeType.isNullOrBlank() && !codecs.isNullOrBlank() -> "$mimeType ($codecs)"
                !mimeType.isNullOrBlank() -> mimeType
                !codecs.isNullOrBlank() -> codecs
                else -> "Unknown Codec"
            }
        }

        fun formatTrackFormatDiagnostic(format: Format, isSupported: Boolean): String {
            return buildString {
                append(describeCodecName(format.sampleMimeType ?: format.containerMimeType, format.codecs))
                if (format.width != Format.NO_VALUE && format.height != Format.NO_VALUE) {
                    append(" • ${format.width}×${format.height}")
                }
                if (format.frameRate != Format.NO_VALUE.toFloat() && format.frameRate > 0f) {
                    append(" @ ${String.format("%.2f", format.frameRate)}fps")
                }
                if (format.channelCount != Format.NO_VALUE && format.channelCount > 0) {
                    append(" • ${format.channelCount}ch")
                }
                if (format.sampleRate != Format.NO_VALUE && format.sampleRate > 0) {
                    append(" ${format.sampleRate}Hz")
                }
                if (format.bitrate != Format.NO_VALUE && format.bitrate > 0) {
                    append(" • ${format.bitrate / 1000} kbps")
                }
                append(if (isSupported) " [Supported]" else " [Unsupported by active decoder]")
            }
        }
    }

    private fun discoverSubtitlesForVideo(context: Context, videoUri: Uri): Pair<List<SubtitleItem>, SubtitleItem?> {
        val resolvedPath = VideoPlayerActivity.resolveFilePath(context, videoUri)
            ?: videoUri.path
        val videoFile = resolvedPath?.let { File(it) }?.takeIf { it.exists() }
        val parentDir = videoFile?.parentFile

        val discovered = mutableListOf<SubtitleItem>()
        var autoMatched: SubtitleItem? = null

        if (videoFile != null && parentDir != null && parentDir.exists() && parentDir.isDirectory) {
            val videoBase = videoFile.nameWithoutExtension.lowercase()
            val subFiles = parentDir.listFiles { f ->
                f.isFile && f.extension.lowercase() in SUBTITLE_EXTENSIONS
            }?.sortedBy { it.name.lowercase() } ?: emptyList()

            for (subFile in subFiles) {
                val subBase = subFile.nameWithoutExtension.lowercase()
                val isMatch = subBase == videoBase || subBase.startsWith("$videoBase.")
                val item = SubtitleItem(
                    uri = Uri.fromFile(subFile),
                    name = subFile.name,
                    mimeType = resolveSubtitleMimeType(subFile.name),
                    language = extractLanguageTag(videoBase, subBase),
                    isAutoMatched = isMatch
                )
                discovered.add(item)
                if (isMatch && autoMatched == null) {
                    autoMatched = item
                }
            }
        }

        // Merge any user-picked external subtitles for this video
        customSubtitlesByVideoUri[videoUri]?.forEach { custom ->
            if (discovered.none { it.uri == custom.uri }) {
                discovered.add(custom)
            }
        }

        val effectiveSelected = if (selectedSubtitleByVideoUri.containsKey(videoUri)) {
            selectedSubtitleByVideoUri[videoUri]
        } else {
            autoMatched
        }

        return discovered to effectiveSelected
    }

    private fun extractLanguageTag(videoBase: String, subBase: String): String {
        if (subBase.startsWith("$videoBase.")) {
            val suffix = subBase.removePrefix("$videoBase.").trim()
            if (suffix.length in 2..8) return suffix
        }
        return "en"
    }

    private fun buildMediaItemWithSubtitles(
        context: Context,
        itemUri: Uri,
        overrideSelectedSub: SubtitleItem? = null,
        hasExplicitOverride: Boolean = false
    ): MediaItem {
        val (_, autoMatched) = discoverSubtitlesForVideo(context, itemUri)
        val activeSub = if (hasExplicitOverride) overrideSelectedSub else autoMatched

        val builder = MediaItem.Builder().setUri(itemUri)
        if (activeSub != null) {
            val subConfig = MediaItem.SubtitleConfiguration.Builder(activeSub.uri)
                .setMimeType(activeSub.mimeType)
                .setLanguage(activeSub.language)
                .setLabel(activeSub.name)
                .setId(EXTERNAL_SUBTITLE_ID)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_AUTOSELECT)
                .build()
            builder.setSubtitleConfigurations(listOf(subConfig))
        }
        return builder.build()
    }

    private fun syncSubtitleStateForUri(context: Context, currentUri: Uri) {
        val (available, selected) = discoverSubtitlesForVideo(context, currentUri)
        _playerState.update { state ->
            state.copy(
                availableSubtitles = available,
                selectedSubtitleUri = selected?.uri
            )
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun initializePlayer(
        context: Context,
        uri: Uri,
        preservePlaybackPositionMs: Long? = null,
        preservePlaylistIndex: Int? = null,
        bypassLibVlcPreference: Boolean = false
    ) {
        appContext = context.applicationContext
        if (!hasSyncedInitialPreference) {
            hasSyncedInitialPreference = true
            val prefMode = runCatching {
                VideoDecoderMode.fromOrdinal(globalClass.preferencesManager.videoDecoderMode)
            }.getOrDefault(VideoDecoderMode.AUTO)
            _playerState.update { it.copy(decoderMode = prefMode) }
        }

        val currentMode = _playerState.value.decoderMode
        if (!bypassLibVlcPreference && currentMode == VideoDecoderMode.LIBVLC) {
            if (hasAnyVlc(context)) {
                val uris = playlist.ifEmpty { listOf(uri) }
                _playerState.update { it.copy(playlist = uris) }
                switchToLibVlc(
                    context = context,
                    preservePositionMs = preservePlaybackPositionMs,
                    preserveIndex = preservePlaylistIndex
                )
                return
            } else {
                withContext(Dispatchers.Main) {
                    val uris = playlist.ifEmpty { listOf(uri) }
                    ensureNotificationHelper(context)
                    _playerState.update {
                        it.copy(
                            isLoading = false,
                            playlist = uris,
                            showLibVlcDownloadDialog = true,
                            libVlcHwErrorReason = "LibVLC mode is selected, but the LibVLC engine is not installed yet."
                        )
                    }
                }
                return
            }
        }

        // Stop active LibVLC (plugin or in-process) cleanly off the Main Thread before tearing down views.
        vlcExecutor.stopPolling()
        surfaceReadyDeferred?.complete(false)
        surfaceReadyDeferred = null
        val wasPluginActive = isVlcPluginActive
        isVlcPluginActive = false
        releaseVlcPlaybackResources()
        vlcExecutor.awaitReset(1_500L) {
            if (wasPluginActive) {
                vlcPluginClient.release(context)
            }
            releasePluginSurface()
            releaseActiveNativeVlcOnVlcThread()
            releaseVlcPlaybackResources()
        }

        _playerState.update {
            it.copy(
                isLoading = true,
                isReady = false,
                usePlatformPlayerFallback = false,
                isUsingLibVlc = false,
                isUsingVlcPlugin = false,
                pendingVlcActivityFallback = false,
                showLibVlcDownloadDialog = false,
                libVlcHwErrorReason = null,
                hwDecoderFailed = false,
                activeDecoderLabel = formatModeDecoderLabel(
                    mode = currentMode,
                    decoderName = null
                ),
                playbackErrorTitle = null,
                playbackErrorDetails = null,
                codecDiagnosticLog = null,
                trackWarningMessage = if (preservePlaybackPositionMs != null) it.trackWarningMessage else null,
                playlist = playlist
            )
        }

        withContext(Dispatchers.Main) {
            clearAttachedVlcLayoutRefs()
            exoPlayer?.release()
            exoPlayer = null
            vlcFallbackRetriedForIndex = -1

            val audioAttributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()

            val renderersFactory = DefaultRenderersFactory(context.applicationContext)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
                .setEnableDecoderFallback(true)

            val extractorsFactory = com.techflyers.compose.file.explorer.screen.viewer.media.PrismExtractorsFactory()

            val trackSelector = DefaultTrackSelector(context).apply {
                setParameters(
                    buildUponParameters()
                        .setExceedRendererCapabilitiesIfNecessary(true)
                        .setExceedVideoConstraintsIfNecessary(true)
                        .setExceedAudioConstraintsIfNecessary(true)
                )
            }

            val mediaSourceFactory = DefaultMediaSourceFactory(context, extractorsFactory)

            exoPlayer = ExoPlayer.Builder(context, renderersFactory)
                .setMediaSourceFactory(mediaSourceFactory)
                .setTrackSelector(trackSelector)
                .setAudioAttributes(audioAttributes, true)
                .build().apply {
                val uris = playlist.ifEmpty { listOf(uri) }
                val mediaItems = uris.map { itemUri ->
                    buildMediaItemWithSubtitles(context, itemUri)
                }
                val startIndex = preservePlaylistIndex
                    ?: uris.indexOfFirst { it == uri }.coerceAtLeast(0)
                val initialUri = uris.getOrNull(startIndex) ?: uri
                val (initialSubs, initialSelectedSub) = discoverSubtitlesForVideo(context, initialUri)

                val resumeMs = if (preservePlaybackPositionMs == null) savedPositionFor(initialUri) else 0L
                val startPosMs = (preservePlaybackPositionMs ?: resumeMs).coerceAtLeast(0L)
                setMediaItems(mediaItems, startIndex, startPosMs)
                repeatMode = _playerState.value.repeatMode
                setPlaybackSpeed(_playerState.value.playbackSpeed)
                android.util.Log.d(
                    "VideoPlayerResume",
                    "initExo: enabled=${globalClass.preferencesManager.resumeVideoPlayback} key=${resumeKeyFor(initialUri)} preserve=$preservePlaybackPositionMs resumeMs=$resumeMs startPosMs=$startPosMs"
                )
                if (resumeMs > 0L) globalClass.showMsg("Resuming from ${formatResumeTime(resumeMs)}")
                prepare()
                pauseAtEndOfMediaItems = com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager
                    .shouldPauseAtEndOfQueueItem(
                        isFromMediaQueue = isFromMediaQueue,
                        queueSize = mediaQueueSize,
                        autoplayEnabled = globalClass.preferencesManager.mediaQueueAutoplay
                    )
                playWhenReady = true

                volume = if (_playerState.value.isMuted) 0f else 1.0f

                val initialTitle = if (initialUri.scheme == "file") {
                    initialUri.path?.let { File(it).name } ?: initialUri.name
                } else {
                    initialUri.name
                } ?: globalClass.getString(R.string.unknown)

                _playerState.update { currentState ->
                    currentState.copy(
                        playerInstanceId = currentState.playerInstanceId + 1,
                        title = initialTitle,
                        currentPlaylistIndex = startIndex,
                        availableSubtitles = initialSubs,
                        selectedSubtitleUri = initialSelectedSub?.uri,
                        subtitlesEnabled = true
                    )
                }

                if (preservePlaybackPositionMs == null && initialSelectedSub != null && initialSelectedSub.isAutoMatched) {
                    globalClass.showMsg("Auto-loaded subtitle: ${initialSelectedSub.name}")
                }

                addAnalyticsListener(object : AnalyticsListener {
                    override fun onVideoDecoderInitialized(
                        eventTime: AnalyticsListener.EventTime,
                        decoderName: String,
                        initializedTimestampMs: Long,
                        initializationDurationMs: Long
                    ) {
                        val friendly = formatModeDecoderLabel(
                            mode = _playerState.value.decoderMode,
                            decoderName = decoderName
                        )
                        _playerState.update { it.copy(activeDecoderLabel = friendly) }
                    }
                })

                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (!isPlaying) savePlaybackPosition()
                        _playerState.update { currentState -> currentState.copy(isPlaying = isPlaying) }
                        updateNotification()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        _playerState.update { currentState ->
                            currentState.copy(
                                isLoading = playbackState == Player.STATE_BUFFERING
                            )
                        }

                        if (playbackState == Player.STATE_READY) {
                            _playerState.update { currentState ->
                                currentState.copy(
                                    duration = duration.takeIf { d -> d isNot TIME_UNSET } ?: 0L,
                                    isLoading = false,
                                    isReady = currentState.playbackErrorTitle == null
                                )
                            }
                        } else if (playbackState == Player.STATE_IDLE) {
                            _playerState.update { currentState ->
                                currentState.copy(isLoading = false)
                            }
                        }
                    }

                    override fun onTracksChanged(tracks: Tracks) {
                        inspectTracksSupport(tracks)
                        _playerState.update {
                            it.copy(
                                audioTracks = trackOptions(tracks, C.TRACK_TYPE_AUDIO),
                                embeddedSubtitleTracks = trackOptions(tracks, C.TRACK_TYPE_TEXT)
                            )
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        handlePlaybackException(error)
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        val player = exoPlayer ?: return
                        val currentIndex = player.currentMediaItemIndex
                        audioFallbackRetriedForIndex = -1
                        vlcFallbackRetriedForIndex = -1
                        val currentUri = mediaItem?.localConfiguration?.uri ?: uris.getOrNull(currentIndex) ?: uri
                        val trackTitle = if (currentUri.scheme == "file") {
                            currentUri.path?.let { File(it).name } ?: currentUri.name
                        } else {
                            currentUri.name
                        } ?: globalClass.getString(R.string.unknown)
                        val (subs, selectedSub) = discoverSubtitlesForVideo(context, currentUri)
                        // Track picks and subtitle timing belong to the previous video.
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            .build()
                        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                            savedPositionFor(currentUri).takeIf { it > 0L }?.let { player.seekTo(currentIndex, it) }
                        }

                        _playerState.update { currentState ->
                            currentState.copy(
                                currentPlaylistIndex = currentIndex,
                                title = trackTitle,
                                currentPosition = 0L,
                                duration = player.duration.takeIf { d -> d isNot TIME_UNSET } ?: 0L,
                                availableSubtitles = subs,
                                selectedSubtitleUri = selectedSub?.uri,
                                subtitleDelayMs = 0L,
                                usePlatformPlayerFallback = false,
                                playbackErrorTitle = null,
                                playbackErrorDetails = null,
                                codecDiagnosticLog = null,
                                trackWarningMessage = null
                            )
                        }
                        updateNotification()
                        archiveSession?.let { session ->
                            ArchiveMediaQueueManager.prefetchWindow(session, currentIndex, windowSize = 2)
                        }
                    }
                })
            }
        }

        if (mediaNotificationHelper == null) {
            mediaNotificationHelper = MediaNotificationHelper(
                context = context,
                sessionTag = "PrismVideo",
                notificationId = 1002,
                targetActivityClass = VideoPlayerActivity::class.java,
                initialUri = uri,
                instanceId = id,
                onPlayPause = { playPause() },
                onNext = { playNext() },
                onPrevious = { playPrevious() },
                onSeekTo = { pos -> seekTo(pos) },
                onStop = {
                    exoPlayer?.stop()
                    _playerState.update { it.copy(isPlaying = false) }
                }
            )
        }

        startPositionTracking()
        updateNotification()
    }

    /**
     * Sets a specific [VideoDecoderMode] (`AUTO`, `LIBVLC`, `HARDWARE`), saves it to user preferences,
     * and switches playback cleanly while preserving position and playlist index.
     */
    fun setDecoderMode(context: Context, mode: VideoDecoderMode) {
        val currentPos = if (_playerState.value.isUsingLibVlc) {
            lastVlcPositionMs.coerceAtLeast(0L)
        } else {
            exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        }
        val currentIdx = if (_playerState.value.isUsingLibVlc) {
            vlcPlaylistIndex
        } else {
            exoPlayer?.currentMediaItemIndex ?: _playerState.value.currentPlaylistIndex
        }
        vlcFallbackRetriedForIndex = -1

        runCatching {
            globalClass.preferencesManager.videoDecoderMode = mode.ordinal
        }

        val modeLabel = when (mode) {
            VideoDecoderMode.AUTO -> "Auto (Hardware first, LibVLC fallback)"
            VideoDecoderMode.LIBVLC -> "LibVLC (Software)"
            VideoDecoderMode.HARDWARE -> "Hardware Decoder (MediaCodec)"
        }
        globalClass.showMsg("Decoder mode: $modeLabel")

        if (mode == VideoDecoderMode.LIBVLC) {
            _playerState.update {
                it.copy(
                    decoderMode = mode,
                    hwDecoderFailed = false,
                    trackWarningMessage = null
                )
            }
            if (hasAnyVlc(context)) {
                switchToLibVlc(
                    context = context,
                    preservePositionMs = currentPos,
                    preserveIndex = currentIdx
                )
            } else {
                promptOrSwitchToLibVlc(
                    context = context,
                    hwReason = "LibVLC mode is selected, but the LibVLC engine is not installed yet."
                )
            }
            return
        }

        _playerState.update {
            it.copy(
                decoderMode = mode,
                hwDecoderFailed = false,
                showLibVlcDownloadDialog = false,
                activeDecoderLabel = formatModeDecoderLabel(mode, null),
                trackWarningMessage = null
            )
        }
        CoroutineScope(Dispatchers.Main).launch {
            initializePlayer(
                context = context,
                uri = uri,
                preservePlaybackPositionMs = currentPos,
                preservePlaylistIndex = currentIdx,
                bypassLibVlcPreference = true
            )
        }
    }

    private fun inspectTracksSupport(tracks: Tracks) {
        val groups = tracks.groups
        if (groups.isEmpty()) return

        val videoGroups = groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        val audioGroups = groups.filter { it.type == C.TRACK_TYPE_AUDIO }

        val hasSupportedVideo = videoGroups.isEmpty() || videoGroups.any { it.isSupported }
        val hasSupportedAudio = audioGroups.isEmpty() || audioGroups.any { it.isSupported }

        val diagnosticReport = buildTrackDiagnostics(tracks)

        if (videoGroups.isNotEmpty() && !hasSupportedVideo) {
            val firstFormat = videoGroups.first().getTrackFormat(0)
            val codecLabel = describeCodecName(firstFormat.sampleMimeType, firstFormat.codecs)
            val dims = if (firstFormat.width != Format.NO_VALUE && firstFormat.height != Format.NO_VALUE) {
                " (${firstFormat.width}×${firstFormat.height})"
            } else ""
            val currentIdx = exoPlayer?.currentMediaItemIndex ?: 0
            val ctx = appContext
            if (ctx != null && vlcFallbackRetriedForIndex != currentIdx) {
                val hwReason = "Unsupported video codec $codecLabel$dims"
                val currentPos = exoPlayer?.currentPosition?.takeIf { it > 0L }
                if (handleHwDecoderFailure(ctx, currentIdx, currentPos, hwReason)) {
                    return
                }
            }

            val policy = globalClass.preferencesManager.libVlcFallbackPolicy
            val shouldPromptVlc = ctx != null && !hasAnyVlc(ctx) && policy != 2
            _playerState.update { state ->
                state.copy(
                    isLoading = false,
                    isReady = false,
                    hwDecoderFailed = true,
                    showLibVlcDownloadDialog = shouldPromptVlc,
                    libVlcHwErrorReason = "MediaCodec hardware decoder could not decode $codecLabel$dims.",
                    playbackErrorTitle = "Unsupported Video Codec",
                    playbackErrorDetails = "This video track uses $codecLabel$dims, which is not supported by the device hardware decoder. Try playing with LibVLC.",
                    codecDiagnosticLog = diagnosticReport
                )
            }
            return
        }

        if (audioGroups.isNotEmpty() && !hasSupportedAudio) {
            val firstAudio = audioGroups.first().getTrackFormat(0)
            val audioCodec = describeCodecName(firstAudio.sampleMimeType, firstAudio.codecs)
            val currentIdx = exoPlayer?.currentMediaItemIndex ?: 0
            val ctx = appContext
            if (ctx != null && vlcFallbackRetriedForIndex != currentIdx) {
                val currentPos = exoPlayer?.currentPosition?.takeIf { it > 0L }
                if (handleHwDecoderFailure(ctx, currentIdx, currentPos, "Unsupported audio codec $audioCodec")) {
                    return
                }
            }

            if (videoGroups.isEmpty()) {
                val policy = globalClass.preferencesManager.libVlcFallbackPolicy
                val shouldPromptVlc = ctx != null && !hasAnyVlc(ctx) && policy != 2
                _playerState.update { state ->
                    state.copy(
                        isLoading = false,
                        isReady = false,
                        hwDecoderFailed = true,
                        showLibVlcDownloadDialog = shouldPromptVlc,
                        libVlcHwErrorReason = "Unsupported audio track ($audioCodec).",
                        playbackErrorTitle = "Unsupported Audio Codec",
                        playbackErrorDetails = "This media file uses $audioCodec, which is not supported by the device hardware decoder. Try playing with LibVLC.",
                        codecDiagnosticLog = diagnosticReport
                    )
                }
            } else {
                _playerState.update { state ->
                    state.copy(
                        hwDecoderFailed = true,
                        trackWarningMessage = "Audio track ($audioCodec) is not supported; playing video without sound.",
                        codecDiagnosticLog = diagnosticReport
                    )
                }
            }
        }
    }

    private fun handleHwDecoderFailure(
        ctx: Context,
        currentIdx: Int,
        currentPos: Long?,
        hwReason: String
    ): Boolean {
        val policy = globalClass.preferencesManager.libVlcFallbackPolicy
        val mode = _playerState.value.decoderMode

        val shouldAutoSwitchToLibVlc = hasInlineVlc(ctx) &&
            (policy == 1 || (mode == VideoDecoderMode.AUTO && policy != 2))

        if (shouldAutoSwitchToLibVlc) {
            vlcFallbackRetriedForIndex = currentIdx
            _playerState.update {
                it.copy(
                    hwDecoderFailed = true,
                    libVlcHwErrorReason = hwReason,
                    trackWarningMessage = "Hardware decoder failed; switched to LibVLC."
                )
            }
            switchToLibVlc(ctx, preservePositionMs = currentPos, preserveIndex = currentIdx)
            return true
        }

        if (policy != 2) {
            vlcFallbackRetriedForIndex = currentIdx
            exoPlayer?.pause()
            if (hasAnyVlc(ctx)) {
                _playerState.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = false,
                        hwDecoderFailed = true,
                        libVlcHwErrorReason = hwReason,
                        playbackErrorTitle = "Hardware Decoder Error",
                        playbackErrorDetails = "$hwReason. Switch to LibVLC to play this file.",
                        showLibVlcDownloadDialog = false
                    )
                }
            } else {
                _playerState.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = false,
                        hwDecoderFailed = true,
                        libVlcHwErrorReason = hwReason,
                        showLibVlcDownloadDialog = true,
                        playbackErrorTitle = "Hardware Decoder Error",
                        playbackErrorDetails = "$hwReason. Download and switch to LibVLC to play this file."
                    )
                }
            }
            return true
        }
        return false
    }

    private fun handlePlaybackException(error: PlaybackException) {
        val player = exoPlayer
        val currentIdx = player?.currentMediaItemIndex ?: 0
        val currentPos = player?.currentPosition?.takeIf { it > 0L }
        val ctx = appContext

        val isDecoderFailure = error.errorCode in setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
        )

        // If Hardware decoder failed, route directly to LibVLC fallback / prompt.
        if (isDecoderFailure && ctx != null && vlcFallbackRetriedForIndex != currentIdx) {
            if (handleHwDecoderFailure(ctx, currentIdx, currentPos, error.cause?.message ?: error.errorCodeName)) {
                return
            }
        }

        // If the failure is solely in the audio renderer/decoder while video tracks exist,
        // disable the audio track once and retry so the video can still play.
        val causeMsg = (error.cause?.message ?: error.message ?: "").lowercase()
        val isAudioError = error.errorCode in setOf(
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
        ) || causeMsg.contains("audio") || causeMsg.contains("mediacodecaudiorenderer")

        if (isAudioError && player != null && audioFallbackRetriedForIndex != currentIdx) {
            val hasVideo = player.currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.isSupported }
            if (hasVideo) {
                audioFallbackRetriedForIndex = currentIdx
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .build()
                player.prepare()
                player.play()
                _playerState.update { state ->
                    state.copy(
                        trackWarningMessage = "Audio track decoder failed (${error.errorCodeName}); playing video without audio."
                    )
                }
                return
            }
        }

        val errorTitle = when (error.errorCode) {
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "Unsupported Media Codec"
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "Unsupported or Corrupted Container"
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "File Access Error"
            else -> "Media Playback Error"
        }

        val trackDiagnostics = player?.currentTracks?.let { buildTrackDiagnostics(it) }.orEmpty()
        val causeChain = buildString {
            appendLine("Decoder Mode: ${_playerState.value.activeDecoderLabel}")
            appendLine("Error Code: ${error.errorCodeName} (${error.errorCode})")
            error.message?.let { appendLine("Message: $it") }
            var c = error.cause
            var depth = 1
            while (c != null && depth <= 5) {
                appendLine("Cause [$depth]: ${c.javaClass.simpleName}: ${c.message}")
                c = c.cause
                depth++
            }
            if (trackDiagnostics.isNotBlank()) {
                appendLine()
                append(trackDiagnostics)
            }
        }.trim()

        val humanDetails = when (error.errorCode) {
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED ->
                "The video or audio stream uses a codec or profile that could not be decoded (${error.cause?.message ?: error.errorCodeName})."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
                "The media container format is unsupported or has a non-standard header structure (${error.cause?.message ?: error.errorCodeName})."
            else ->
                error.cause?.message ?: error.message ?: "Unable to play this media file (${error.errorCodeName})."
        }

        val isRecoverableWithVlc = isDecoderFailure ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED

        val policy = globalClass.preferencesManager.libVlcFallbackPolicy
        val mode = _playerState.value.decoderMode
        val shouldAutoSwitchToLibVlc = isRecoverableWithVlc &&
            ctx != null &&
            hasInlineVlc(ctx) &&
            vlcFallbackRetriedForIndex != currentIdx &&
            (policy == 1 || (mode == VideoDecoderMode.AUTO && policy != 2))
        if (shouldAutoSwitchToLibVlc) {
            vlcFallbackRetriedForIndex = currentIdx
            _playerState.update {
                it.copy(
                    hwDecoderFailed = true,
                    trackWarningMessage = "Container/codec unsupported by HW decoder; switched to LibVLC."
                )
            }
            switchToLibVlc(ctx, preservePositionMs = currentPos, preserveIndex = currentIdx)
            return
        }

        val shouldPromptVlc = isRecoverableWithVlc &&
            ctx != null &&
            !hasAnyVlc(ctx) &&
            policy != 2

        _playerState.update { state ->
            state.copy(
                isLoading = false,
                isReady = false,
                isPlaying = false,
                hwDecoderFailed = state.hwDecoderFailed || isDecoderFailure,
                showLibVlcDownloadDialog = shouldPromptVlc,
                libVlcHwErrorReason = if (shouldPromptVlc) {
                    error.cause?.message ?: error.errorCodeName
                } else state.libVlcHwErrorReason,
                playbackErrorTitle = errorTitle,
                playbackErrorDetails = humanDetails,
                codecDiagnosticLog = causeChain
            )
        }
    }

    private fun buildTrackDiagnostics(tracks: Tracks): String {
        val currentUri = _playerState.value.playlist.getOrNull(_playerState.value.currentPlaylistIndex) ?: uri
        return buildString {
            appendLine("File: ${_playerState.value.title.ifEmpty { currentUri.lastPathSegment ?: currentUri.toString() }}")
            appendLine("URI: $currentUri")
            val groups = tracks.groups
            if (groups.isEmpty()) {
                appendLine("Tracks: None detected in container")
            } else {
                groups.forEachIndexed { groupIdx, group ->
                    val typeLabel = when (group.type) {
                        C.TRACK_TYPE_VIDEO -> "Video"
                        C.TRACK_TYPE_AUDIO -> "Audio"
                        C.TRACK_TYPE_TEXT -> "Subtitle"
                        else -> "Track (${group.type})"
                    }
                    for (i in 0 until group.length) {
                        val format = group.getTrackFormat(i)
                        val supported = group.isTrackSupported(i)
                        appendLine("$typeLabel #$groupIdx.$i: ${formatTrackFormatDiagnostic(format, supported)}")
                    }
                }
            }
        }.trim()
    }

    fun switchToPlatformPlayerFallback() {
        exoPlayer?.stop()
        _playerState.update { state ->
            state.copy(
                usePlatformPlayerFallback = true,
                playbackErrorTitle = null,
                playbackErrorDetails = null,
                isLoading = false,
                isReady = true
            )
        }
    }

    fun onPlatformPlayerError(what: Int, extra: Int) {
        val prevLog = _playerState.value.codecDiagnosticLog.orEmpty()
        val updatedLog = buildString {
            if (prevLog.isNotBlank()) {
                appendLine(prevLog)
                appendLine()
            }
            appendLine("Android Platform MediaPlayer Error: what=$what, extra=$extra")
        }.trim()
        _playerState.update { state ->
            state.copy(
                usePlatformPlayerFallback = false,
                isLoading = false,
                isReady = false,
                isPlaying = false,
                playbackErrorTitle = "Unsupported Video Codec / Format",
                playbackErrorDetails = "ExoPlayer and Android's native MediaPlayer failed to decode this file (what=$what, extra=$extra).",
                codecDiagnosticLog = updatedLog
            )
        }
    }

    fun dismissTrackWarning() {
        _playerState.update { it.copy(trackWarningMessage = null) }
    }

    fun selectSubtitle(context: Context, subtitle: SubtitleItem?) {
        if (_playerState.value.isUsingLibVlc) {
            val uris = _playerState.value.playlist.ifEmpty { playlist.ifEmpty { listOf(uri) } }
            val currentUri = uris.getOrNull(vlcPlaylistIndex) ?: uri
            selectedSubtitleByVideoUri[currentUri] = subtitle
            val expectedToken = vlcExecutor.currentGeneration()
            if (subtitle == null) {
                _playerState.update { it.copy(subtitlesEnabled = false, selectedSubtitleUri = null) }
                vlcExecutor.enqueue(expectedToken) {
                    if (isVlcPluginActive) {
                        vlcPluginClient.setSpuTrack(-1)
                    } else {
                        val vlc = vlcPlayer?.takeIf { !it.isReleased } ?: return@enqueue
                        vlc.setSpuTrack(-1)
                        refreshVlcTracksOnVlcThread(expectedToken)
                    }
                }
            } else {
                _playerState.update {
                    it.copy(
                        subtitlesEnabled = true,
                        selectedSubtitleUri = subtitle.uri,
                        subtitleDelayMs = 0L
                    )
                }
                vlcExecutor.enqueue(expectedToken) {
                    if (isVlcPluginActive) {
                        vlcPluginClient.addSubtitle(context, subtitle.uri, subtitle.name, select = true)
                        vlcPluginClient.setSpuDelay(0L)
                    } else {
                        val vlc = vlcPlayer?.takeIf { !it.isReleased } ?: return@enqueue
                        vlc.addSlave(IMedia.Slave.Type.Subtitle, subtitle.uri, true)
                        vlc.setSpuDelay(0L)
                        delay(250)
                        refreshVlcTracksOnVlcThread(expectedToken)
                    }
                }
                globalClass.showMsg("Subtitle loaded: ${subtitle.name}")
            }
            return
        }

        val player = exoPlayer ?: return
        val currentIndex = player.currentMediaItemIndex
        val uris = _playerState.value.playlist.ifEmpty { listOf(uri) }
        val currentUri = uris.getOrNull(currentIndex) ?: uri

        selectedSubtitleByVideoUri[currentUri] = subtitle

        if (subtitle == null) {
            toggleSubtitles(false)
            _playerState.update { it.copy(selectedSubtitleUri = null) }
            return
        }

        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setPreferredTextLanguage(subtitle.language)
            .build()
        reloadSubtitle(context, currentIndex, currentUri, subtitle)

        syncSubtitleStateForUri(context, currentUri)
        _playerState.update {
            it.copy(
                subtitlesEnabled = true,
                selectedSubtitleUri = subtitle.uri,
                subtitleDelayMs = 0L
            )
        }
        globalClass.showMsg("Subtitle loaded: ${subtitle.name}")
    }

    /** Replaces the current item with [subtitle] side-loaded, keeping the playback position. */
    private fun reloadSubtitle(context: Context, index: Int, videoUri: Uri, subtitle: SubtitleItem) {
        val player = exoPlayer ?: return
        val savedPosition = player.currentPosition
        val wasPlaying = player.playWhenReady
        val updatedMediaItem = buildMediaItemWithSubtitles(
            context = context,
            itemUri = videoUri,
            overrideSelectedSub = subtitle,
            hasExplicitOverride = true
        )
        player.replaceMediaItem(index, updatedMediaItem)
        player.seekTo(index, savedPosition)
        player.playWhenReady = wasPlaying
    }

    /**
     * Moves the selected subtitle file's cues by [delayMs] (positive = later) by loading a shifted copy.
     * Embedded subtitle tracks can't be shifted: Media3 has no subtitle offset.
     */
    fun setSubtitleDelay(context: Context, delayMs: Long) {
        if (_playerState.value.isUsingLibVlc) {
            _playerState.update { it.copy(subtitleDelayMs = delayMs) }
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.enqueue(expectedToken) {
                // LibVLC SPU delay is in microseconds.
                if (isVlcPluginActive) {
                    vlcPluginClient.setSpuDelay(delayMs * 1000L)
                } else {
                    vlcPlayer?.takeIf { !it.isReleased }?.setSpuDelay(delayMs * 1000L)
                }
            }
            return
        }

        val player = exoPlayer ?: return
        val state = _playerState.value
        val selected = state.availableSubtitles.firstOrNull { it.uri == state.selectedSubtitleUri } ?: return
        val source = selected.uri.path?.let(::File)?.takeIf { it.isFile } ?: return
        if (source.extension.lowercase() !in SubtitleShift.SUPPORTED_EXTENSIONS) {
            globalClass.showMsg("Timing can't be changed for .${source.extension} subtitles")
            return
        }
        val target = if (delayMs == 0L) selected else runCatching {
            val text = source.readText(Charsets.ISO_8859_1)
            val out = File(context.cacheDir, "subtitle_shift/${source.name}").apply { parentFile?.mkdirs() }
            out.writeText(SubtitleShift.shift(text, source.extension, delayMs), Charsets.ISO_8859_1)
            selected.copy(uri = Uri.fromFile(out))
        }.getOrElse {
            globalClass.showMsg("Couldn't change subtitle timing")
            return
        }
        val uris = state.playlist.ifEmpty { listOf(uri) }
        val index = player.currentMediaItemIndex
        reloadSubtitle(context, index, uris.getOrNull(index) ?: uri, target)
        _playerState.update { it.copy(subtitleDelayMs = delayMs) }
    }

    fun selectAudioTrack(option: MediaTrackOption) {
        if (_playerState.value.isUsingLibVlc) {
            val trackId = option.vlcTrackId ?: option.trackIndex
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.enqueue(expectedToken) {
                if (isVlcPluginActive) {
                    vlcPluginClient.setAudioTrack(trackId)
                } else {
                    vlcPlayer?.takeIf { !it.isReleased }?.setAudioTrack(trackId)
                    refreshVlcTracksOnVlcThread(expectedToken)
                }
            }
            return
        }
        selectTrack(C.TRACK_TYPE_AUDIO, option)
    }

    fun selectEmbeddedSubtitle(option: MediaTrackOption) {
        if (_playerState.value.isUsingLibVlc) {
            val trackId = option.vlcTrackId ?: option.trackIndex
            _playerState.update { it.copy(subtitlesEnabled = true, selectedSubtitleUri = null) }
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.enqueue(expectedToken) {
                if (isVlcPluginActive) {
                    vlcPluginClient.setSpuTrack(trackId)
                } else {
                    vlcPlayer?.takeIf { !it.isReleased }?.setSpuTrack(trackId)
                    refreshVlcTracksOnVlcThread(expectedToken)
                }
            }
            return
        }
        selectTrack(C.TRACK_TYPE_TEXT, option)
        _playerState.update { it.copy(subtitlesEnabled = true, selectedSubtitleUri = null, subtitleDelayMs = 0L) }
    }

    private fun selectTrack(type: Int, option: MediaTrackOption) {
        val player = exoPlayer ?: return
        val group = option.group ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(group, option.trackIndex))
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun trackOptions(tracks: Tracks, type: Int): List<MediaTrackOption> {
        var number = 0
        return tracks.groups.filter { it.type == type }.flatMap { group ->
            (0 until group.length).mapNotNull { i ->
                val format = group.getTrackFormat(i)
                number++
                if (!group.isTrackSupported(i)) return@mapNotNull null
                // The side-loaded subtitle file is already listed by name in the sheet.
                if (type == C.TRACK_TYPE_TEXT && format.id?.contains(EXTERNAL_SUBTITLE_ID) == true) return@mapNotNull null
                MediaTrackOption(group.mediaTrackGroup, i, trackLabel(format, number, type), group.isTrackSelected(i))
            }
        }
    }

    private fun trackLabel(format: Format, number: Int, type: Int): String {
        val language = format.language?.takeIf { it != "und" && it != C.LANGUAGE_UNDETERMINED }
            ?.let { Locale.forLanguageTag(it).displayLanguage.ifBlank { it } }
        val channels = if (type != C.TRACK_TYPE_AUDIO) null else when (format.channelCount) {
            1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> null
        }
        // Subtitles reach the player already converted to Media3's internal cue format, so no codec for them.
        val codec = if (type != C.TRACK_TYPE_AUDIO) null else when (val mime = format.sampleMimeType) {
            MimeTypes.AUDIO_AAC, "audio/mp4a-latm" -> "AAC"
            MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC3"
            MimeTypes.AUDIO_RAW -> "PCM"
            else -> mime?.substringAfter('/')?.removePrefix("x-")?.removePrefix("vnd.")?.uppercase()
        }
        val parts = listOfNotNull(format.label, language, channels, codec).distinct()
        return "Track $number" + if (parts.isEmpty()) "" else " · " + parts.joinToString(" · ")
    }

    private val resumePrefs
        get() = appContext?.getSharedPreferences("video_resume_positions", Context.MODE_PRIVATE)

    private fun currentItemUri(): Uri {
        val index = if (_playerState.value.isUsingLibVlc) {
            vlcPlaylistIndex
        } else {
            exoPlayer?.currentMediaItemIndex ?: 0
        }
        return _playerState.value.playlist.ifEmpty { listOf(uri) }.getOrNull(index) ?: uri
    }

    private fun resumeKeyFor(itemUri: Uri): String {
        val ctx = appContext
        val resolvedPath = if (ctx != null) {
            VideoPlayerActivity.resolveFilePath(ctx, itemUri, null)
        } else {
            itemUri.takeIf { it.scheme == "file" }?.path
        }
        return VideoResumePolicy.canonicalKey(itemUri.toString(), resolvedPath)
    }

    fun persistPlaybackPosition() {
        savePlaybackPosition()
    }

    // shortcut: positions are kept forever per URI; prune old entries if this file ever grows noticeably.
    private fun savePlaybackPosition() {
        if (!globalClass.preferencesManager.resumeVideoPlayback) return
        val prefs = resumePrefs ?: return
        val itemUri = currentItemUri()
        val key = resumeKeyFor(itemUri)
        val rawKey = itemUri.toString()
        val position = if (_playerState.value.isUsingLibVlc) {
            lastVlcPositionMs.coerceAtLeast(0L)
        } else {
            exoPlayer?.currentPosition ?: return
        }
        val duration = if (_playerState.value.isUsingLibVlc) {
            val d = lastVlcDurationMs.coerceAtLeast(0L)
            if (d <= 0L) return
            d
        } else {
            val d = exoPlayer?.duration ?: return
            if (d == TIME_UNSET) return
            d
        }
        if (!VideoResumePolicy.shouldSavePosition(duration, position)) {
            prefs.edit().remove(key).remove(rawKey).apply()
            android.util.Log.d(
                "VideoPlayerResume",
                "clear: key=$key pos=$position dur=$duration"
            )
        } else {
            prefs.edit().putLong(key, position).apply()
            android.util.Log.d(
                "VideoPlayerResume",
                "save: key=$key pos=$position dur=$duration"
            )
        }
    }

    private fun savedPositionFor(itemUri: Uri): Long {
        if (!globalClass.preferencesManager.resumeVideoPlayback) return 0L
        val prefs = resumePrefs ?: return 0L
        val key = resumeKeyFor(itemUri)
        val pos = prefs.getLong(key, 0L)
        if (pos > 0L) return pos
        return prefs.getLong(itemUri.toString(), 0L)
    }

    private fun formatResumeTime(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    fun addAndSelectExternalSubtitle(context: Context, file: File) {
        if (!file.exists() || !file.isFile) return
        val uris = _playerState.value.playlist.ifEmpty { listOf(uri) }
        val currentIndex = if (_playerState.value.isUsingLibVlc) {
            vlcPlaylistIndex
        } else {
            exoPlayer?.currentMediaItemIndex ?: 0
        }
        val currentUri = uris.getOrNull(currentIndex) ?: uri

        val item = SubtitleItem(
            uri = Uri.fromFile(file),
            name = file.name,
            mimeType = resolveSubtitleMimeType(file.name),
            language = "en",
            isAutoMatched = false
        )
        val list = customSubtitlesByVideoUri.getOrPut(currentUri) { mutableListOf() }
        if (list.none { it.uri == item.uri }) {
            list.add(item)
        }
        selectSubtitle(context, item)
    }

    fun toggleSubtitles(enabled: Boolean) {
        if (_playerState.value.isUsingLibVlc) {
            val prevSub = if (enabled) {
                selectedSubtitleByVideoUri[currentItemUri()]
                    ?: _playerState.value.availableSubtitles.firstOrNull { it.uri == _playerState.value.selectedSubtitleUri }
            } else null
            _playerState.update {
                it.copy(
                    subtitlesEnabled = enabled,
                    selectedSubtitleUri = if (enabled) prevSub?.uri ?: it.selectedSubtitleUri else it.selectedSubtitleUri
                )
            }
            val expectedToken = vlcExecutor.currentGeneration()
            val ctx = appContext
            vlcExecutor.enqueue(expectedToken) {
                if (isVlcPluginActive) {
                    if (!enabled) {
                        vlcPluginClient.setSpuTrack(-1)
                    } else if (prevSub != null && ctx != null) {
                        val existingTrack = _playerState.value.embeddedSubtitleTracks.firstOrNull {
                            it.label.equals(prevSub.name, ignoreCase = true) ||
                                it.label.contains(prevSub.name, ignoreCase = true)
                        }
                        if (existingTrack != null) {
                            vlcPluginClient.setSpuTrack(existingTrack.vlcTrackId ?: existingTrack.trackIndex)
                        } else {
                            vlcPluginClient.addSubtitle(ctx, prevSub.uri, prevSub.name, select = true)
                        }
                    } else {
                        val firstSpu = _playerState.value.embeddedSubtitleTracks.firstOrNull()
                        if (firstSpu != null) {
                            vlcPluginClient.setSpuTrack(firstSpu.vlcTrackId ?: firstSpu.trackIndex)
                        }
                    }
                } else {
                    val vlc = vlcPlayer?.takeIf { !it.isReleased } ?: return@enqueue
                    if (!enabled) {
                        vlc.setSpuTrack(-1)
                    } else if (prevSub != null) {
                        vlc.addSlave(IMedia.Slave.Type.Subtitle, prevSub.uri, true)
                    } else {
                        val firstSpu = vlc.spuTracks?.firstOrNull { it.id != -1 }
                        if (firstSpu != null) vlc.setSpuTrack(firstSpu.id)
                    }
                    refreshVlcTracksOnVlcThread(expectedToken)
                }
            }
            return
        }
        exoPlayer?.let { player ->
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !enabled)
                .build()
        }
        _playerState.update { it.copy(subtitlesEnabled = enabled) }
    }

    fun setSubtitleTextSize(sizeSp: Float) {
        _playerState.update { it.copy(subtitleTextSizeSp = sizeSp.coerceIn(12f, 36f)) }
    }

    private fun startPositionTracking() {
        positionTrackingJob?.cancel()
        vlcExecutor.stopPolling()
        if (_playerState.value.isUsingLibVlc) {
            if (!isVlcPluginActive) {
                startVlcPollingOnVlcThread(vlcSessionId)
            }
            return
        }
        positionTrackingJob = CoroutineScope(Dispatchers.Main).launch {
            var ticks = 0
            while (true) {
                if (!_playerState.value.isUsingLibVlc) {
                    if (++ticks % 50 == 0 && exoPlayer?.isPlaying == true) savePlaybackPosition()
                    exoPlayer?.let { player ->
                        if (!_playerState.value.usePlatformPlayerFallback) {
                            _playerState.update { currentState ->
                                currentState.copy(
                                    currentPosition = player.currentPosition,
                                    duration = player.duration.takeIf { it isNot TIME_UNSET } ?: 0L
                                )
                            }
                        }
                    }
                }
                delay(100)
            }
        }
    }

    private fun startVlcPollingOnVlcThread(sessionId: Long) {
        var vlcTicks = 0
        vlcExecutor.startPolling(250L) {
            if (!vlcExecutor.isSessionCurrent(sessionId) || !_playerState.value.isUsingLibVlc) return@startPolling
            if (vlcLoadInProgress) return@startPolling
            val vlc = vlcPlayer?.takeIf { !it.isReleased } ?: return@startPolling
            if (!vlcPlayingState) return@startPolling
            val pos = vlc.time.coerceAtLeast(0L)
            val dur = vlc.length.coerceAtLeast(0L)
            lastVlcPositionMs = pos
            if (dur > 0L) lastVlcDurationMs = dur
            if (++vlcTicks % 20 == 0) {
                savePlaybackPosition()
            }
            _playerState.update { currentState ->
                currentState.copy(
                    currentPosition = pos,
                    duration = if (dur > 0L) dur else currentState.duration
                )
            }
        }
    }

    fun playPause() {
        if (_playerState.value.isUsingLibVlc) {
            val ctx = appContext
            val sessionId = vlcSessionId
            val expectedToken = vlcExecutor.currentGeneration()
            val wantPlay = !vlcPlayingState
            val cmdSeq = vlcPlayCmdSeq.incrementAndGet()
            vlcPlayingState = wantPlay
            _playerState.update { it.copy(isPlaying = wantPlay) }
            updateNotification()
            vlcExecutor.enqueue(expectedToken) {
                if (!vlcExecutor.isSessionCurrent(sessionId)) return@enqueue
                if (isVlcPluginActive) {
                    if (!wantPlay) {
                        vlcPluginClient.pause()
                        vlcCompletedPlayCmdSeq.updateAndGet { prev -> maxOf(prev, cmdSeq) }
                        savePlaybackPosition()
                    } else {
                        ctx?.let { acquireVlcPlaybackResources(it) }
                        vlcPluginClient.play()
                        vlcCompletedPlayCmdSeq.updateAndGet { prev -> maxOf(prev, cmdSeq) }
                    }
                    return@enqueue
                }
                val vlc = vlcPlayer?.takeIf { !it.isReleased } ?: return@enqueue
                if (!wantPlay) {
                    runCatching { vlc.pause() }
                    vlcCompletedPlayCmdSeq.updateAndGet { prev -> maxOf(prev, cmdSeq) }
                    savePlaybackPosition()
                } else {
                    ctx?.let { acquireVlcPlaybackResources(it) }
                    val state = vlc.playerState
                    if (state == IMedia.State.Ended || state == IMedia.State.Stopped || state == IMedia.State.Error) {
                        vlcCompletedPlayCmdSeq.updateAndGet { prev -> maxOf(prev, cmdSeq) }
                        if (ctx != null) {
                            loadVlcTrackOnVlcThread(
                                context = ctx,
                                index = vlcPlaylistIndex,
                                preservePositionMs = 0L,
                                sessionId = sessionId,
                                token = expectedToken
                            )
                        }
                    } else {
                        runCatching { vlc.play() }
                        vlcCompletedPlayCmdSeq.updateAndGet { prev -> maxOf(prev, cmdSeq) }
                    }
                }
            }
            return
        }

        exoPlayer?.let { player ->
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekToDefaultPosition()
                }
                player.play()
            }
        }
    }

    fun seekTo(position: Long) {
        if (_playerState.value.isUsingLibVlc) {
            val clamped = position.coerceAtLeast(0L).let { target ->
                val dur = lastVlcDurationMs.coerceAtLeast(0L)
                if (dur > 0L) target.coerceAtMost(dur) else target
            }
            lastVlcPositionMs = clamped
            _playerState.update { it.copy(currentPosition = clamped) }
            updateNotification()
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.scheduleSeek(expectedToken, clamped) { pos ->
                if (isVlcPluginActive) {
                    vlcPluginClient.seekTo(pos)
                } else {
                    vlcPlayer?.takeIf { !it.isReleased }?.time = pos
                }
            }
            return
        }
        exoPlayer?.seekTo(position)
    }

    fun seekBy(offsetMs: Long) {
        if (_playerState.value.isUsingLibVlc) {
            val dur = lastVlcDurationMs.coerceAtLeast(0L)
            val target = (lastVlcPositionMs.coerceAtLeast(0L) + offsetMs).coerceAtLeast(0L)
            val clamped = if (dur > 0L) target.coerceAtMost(dur) else target
            lastVlcPositionMs = clamped
            _playerState.update { it.copy(currentPosition = clamped) }
            updateNotification()
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.scheduleSeek(expectedToken, clamped) { pos ->
                if (isVlcPluginActive) {
                    vlcPluginClient.seekTo(pos)
                } else {
                    vlcPlayer?.takeIf { !it.isReleased }?.time = pos
                }
            }
            return
        }
        exoPlayer?.let { player ->
            val targetPosition = (player.currentPosition + offsetMs).coerceAtLeast(0L)
            val duration = player.duration
            player.seekTo(
                if (duration != TIME_UNSET && duration >= 0L) {
                    targetPosition.coerceAtMost(duration)
                } else {
                    targetPosition
                }
            )
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        if (_playerState.value.isUsingLibVlc) {
            _playerState.update { it.copy(playbackSpeed = speed) }
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.enqueue(expectedToken) {
                if (isVlcPluginActive) {
                    vlcPluginClient.setRate(speed)
                } else {
                    vlcPlayer?.takeIf { !it.isReleased }?.rate = speed
                }
            }
            return
        }
        exoPlayer?.setPlaybackSpeed(speed)
        _playerState.update { it.copy(playbackSpeed = speed) }
    }

    fun toggleMute() {
        if (_playerState.value.isUsingLibVlc) {
            val nextVol = if (_playerState.value.isMuted) 1f else 0f
            vlcVolumeLevel = nextVol
            _playerState.update { it.copy(isMuted = nextVol == 0f) }
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.enqueue(expectedToken) {
                if (isVlcPluginActive) {
                    vlcPluginClient.setVolume((nextVol * 100f).toInt())
                } else {
                    vlcPlayer?.takeIf { !it.isReleased }?.volume = (nextVol * 100f).toInt()
                }
            }
            return
        }
        exoPlayer?.let { player ->
            val currentVolume = player.volume
            val newVolume = if (currentVolume > 0f) 0f else 1f
            player.volume = newVolume
            _playerState.update { it.copy(isMuted = newVolume == 0f) }
        }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        if (_playerState.value.isUsingLibVlc) {
            vlcVolumeLevel = clamped
            _playerState.update { it.copy(isMuted = clamped == 0f) }
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.enqueue(expectedToken) {
                if (isVlcPluginActive) {
                    vlcPluginClient.setVolume((clamped * 100f).toInt())
                } else {
                    vlcPlayer?.takeIf { !it.isReleased }?.volume = (clamped * 100f).toInt()
                }
            }
            return
        }
        exoPlayer?.let { player ->
            player.volume = clamped
            _playerState.update { it.copy(isMuted = clamped == 0f) }
        }
    }

    fun toggleControls() {
        _playerState.update { currentState ->
            currentState.copy(showControls = !currentState.showControls)
        }
    }

    fun setControlsVisible(visible: Boolean) {
        _playerState.update { currentState ->
            currentState.copy(showControls = visible)
        }
    }

    fun setQueueAutoplay(enabled: Boolean) {
        globalClass.preferencesManager.mediaQueueAutoplay = enabled
        exoPlayer?.pauseAtEndOfMediaItems = com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager
            .shouldPauseAtEndOfQueueItem(
                isFromMediaQueue = isFromMediaQueue,
                queueSize = mediaQueueSize,
                autoplayEnabled = enabled
            )
    }

    fun toggleRepeatMode(): Int {
        val currentMode = _playerState.value.repeatMode
        val uris = _playerState.value.playlist.ifEmpty { playlist.ifEmpty { listOf(uri) } }
        val hasMultiple = uris.size > 1 || (exoPlayer?.mediaItemCount ?: 0) > 1
        val newMode = when (currentMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> if (hasMultiple) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_OFF
        }
        exoPlayer?.repeatMode = newMode
        _playerState.update { it.copy(repeatMode = newMode) }
        return newMode
    }

    fun removePlaylistItem(index: Int): List<Uri> {
        if (_playerState.value.isUsingLibVlc) {
            val list = _playerState.value.playlist.toMutableList()
            if (index !in list.indices) return list
            list.removeAt(index)
            val nextIdx = vlcPlaylistIndex.coerceAtMost((list.size - 1).coerceAtLeast(0))
            vlcPlaylistIndex = nextIdx
            _playerState.update { it.copy(playlist = list, currentPlaylistIndex = nextIdx) }
            return list
        }
        val player = exoPlayer ?: return _playerState.value.playlist
        if (index !in 0 until player.mediaItemCount) return _playerState.value.playlist

        player.removeMediaItem(index)
        val remaining = List(player.mediaItemCount) { itemIndex ->
            player.getMediaItemAt(itemIndex).localConfiguration?.uri ?: uri
        }
        _playerState.update { state ->
            state.copy(
                playlist = remaining,
                currentPlaylistIndex = state.currentPlaylistIndex.coerceAtMost((remaining.size - 1).coerceAtLeast(0))
            )
        }
        return remaining
    }

    fun playPlaylistItem(index: Int) {
        archiveSession?.let { session ->
            ArchiveMediaQueueManager.prefetchWindow(session, index, windowSize = 2)
        }
        if (_playerState.value.isUsingLibVlc) {
            val ctx = appContext ?: return
            val uris = _playerState.value.playlist.ifEmpty { playlist.ifEmpty { listOf(uri) } }
            if (index in uris.indices) {
                enqueueVlcTrackLoad(ctx, index, preservePositionMs = 0L)
            }
            return
        }
        exoPlayer?.let { player ->
            if (index in 0 until player.mediaItemCount) {
                player.seekTo(index, 0)
                player.play()
            }
        }
    }

    fun playNext() {
        if (_playerState.value.isUsingLibVlc) {
            val ctx = appContext ?: return
            val uris = _playerState.value.playlist.ifEmpty { playlist.ifEmpty { listOf(uri) } }
            when {
                vlcPlaylistIndex + 1 < uris.size ->
                    enqueueVlcTrackLoad(ctx, vlcPlaylistIndex + 1, preservePositionMs = 0L)
                _playerState.value.repeatMode == Player.REPEAT_MODE_ALL && uris.isNotEmpty() ->
                    enqueueVlcTrackLoad(ctx, 0, preservePositionMs = 0L)
            }
            return
        }
        exoPlayer?.let { player ->
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.play()
            } else if (_playerState.value.repeatMode == Player.REPEAT_MODE_ALL && player.mediaItemCount > 0) {
                player.seekTo(0, 0)
                player.play()
            }
        }
    }

    fun playPrevious() {
        if (_playerState.value.isUsingLibVlc) {
            val ctx = appContext ?: return
            val uris = _playerState.value.playlist.ifEmpty { playlist.ifEmpty { listOf(uri) } }
            when {
                vlcPlaylistIndex - 1 >= 0 ->
                    enqueueVlcTrackLoad(ctx, vlcPlaylistIndex - 1, preservePositionMs = 0L)
                _playerState.value.repeatMode == Player.REPEAT_MODE_ALL && uris.isNotEmpty() ->
                    enqueueVlcTrackLoad(ctx, uris.lastIndex, preservePositionMs = 0L)
            }
            return
        }
        exoPlayer?.let { player ->
            if (player.hasPreviousMediaItem()) {
                player.seekToPreviousMediaItem()
                player.play()
            } else if (_playerState.value.repeatMode == Player.REPEAT_MODE_ALL && player.mediaItemCount > 0) {
                player.seekTo(player.mediaItemCount - 1, 0)
                player.play()
            }
        }
    }

    fun setPiPMode(isInPiP: Boolean) {
        _playerState.update { it.copy(isInPictureInPicture = isInPiP) }
    }

    fun getPlayer() = exoPlayer

    fun getActiveVideoWidth(): Int =
        if (_playerState.value.isUsingLibVlc) _playerState.value.vlcVideoWidth else (exoPlayer?.videoSize?.width ?: 0)

    fun getActiveVideoHeight(): Int =
        if (_playerState.value.isUsingLibVlc) _playerState.value.vlcVideoHeight else (exoPlayer?.videoSize?.height ?: 0)

    private fun hasInProcessVlc(context: Context): Boolean =
        BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD && VlcEngine.isInstalled(context)

    private fun hasInlineVlc(context: Context): Boolean =
        VlcPluginClient.isHeadlessPluginAvailable(context) || hasInProcessVlc(context)

    private fun hasAnyVlc(context: Context): Boolean =
        hasInlineVlc(context) || VlcPluginLauncher.isTrustedPluginAvailable(context)

    fun consumeVlcActivityFallback() {
        _playerState.update { it.copy(pendingVlcActivityFallback = false) }
    }

    fun restoreAfterVlcActivityFallback(context: Context, positionMs: Long, completed: Boolean) {
        val state = _playerState.value
        val uris = state.playlist.ifEmpty { playlist.ifEmpty { listOf(uri) } }
        val curIdx = state.currentPlaylistIndex.coerceIn(0, uris.lastIndex)
        if (exoPlayer == null && !isVlcPluginActive && !state.isUsingLibVlc) {
            val targetIdx = if (completed && curIdx + 1 < uris.size) curIdx + 1 else curIdx
            val targetPos = if (completed && curIdx + 1 < uris.size) 0L else positionMs.coerceAtLeast(0L)
            CoroutineScope(Dispatchers.Main).launch {
                initializePlayer(
                    context = context,
                    uri = uris[targetIdx],
                    preservePlaybackPositionMs = targetPos,
                    preservePlaylistIndex = targetIdx,
                    bypassLibVlcPreference = true
                )
            }
            return
        }
        if (completed && curIdx + 1 < uris.size) {
            playNext()
        } else if (!completed && positionMs > 0L) {
            seekTo(positionMs)
        }
    }

    fun promptOrSwitchToLibVlc(context: Context, hwReason: String? = null) {
        appContext = context.applicationContext
        if (hasAnyVlc(context)) {
            switchToLibVlc(context)
        } else {
            exoPlayer?.pause()
            _playerState.update {
                it.copy(
                    showLibVlcDownloadDialog = true,
                    libVlcHwErrorReason = hwReason ?: it.libVlcHwErrorReason
                )
            }
        }
    }

    fun dismissLibVlcPrompt() {
        _playerState.update { it.copy(showLibVlcDownloadDialog = false) }
        val ctx = appContext
        if (ctx != null && exoPlayer == null && libVlc == null && !isVlcPluginActive && !_playerState.value.isUsingLibVlc) {
            CoroutineScope(Dispatchers.Main).launch {
                initializePlayer(
                    context = ctx,
                    uri = uri,
                    bypassLibVlcPreference = true
                )
            }
        }
    }

    fun switchToLibVlc(
        context: Context,
        preservePositionMs: Long? = null,
        preserveIndex: Int? = null
    ) {
        val appCtx = context.applicationContext
        appContext = appCtx

        val activePos = exoPlayer?.currentPosition
            ?: (if (_playerState.value.isUsingLibVlc) lastVlcPositionMs else _playerState.value.currentPosition)
        val pos = VideoResumePolicy.resolveSwitchPosition(
            explicitPreserveMs = preservePositionMs,
            activePositionMs = activePos
        )
        val idx = preserveIndex
            ?: exoPlayer?.currentMediaItemIndex
            ?: _playerState.value.currentPlaylistIndex

        // Precedence (even on github): trusted headless plugins/vlc > in-process VlcEngine > Activity fallback.
        if (VlcPluginClient.isHeadlessPluginAvailable(appCtx)) {
            startVlcPluginSwitch(appCtx, pos, idx)
            return
        }
        if (!hasInProcessVlc(appCtx)) {
            if (VlcPluginLauncher.isTrustedPluginAvailable(appCtx)) {
                val uris = playlist.ifEmpty { listOf(uri) }
                val safeIdx = idx.coerceIn(0, uris.lastIndex)
                val fallbackPos = pos ?: savedPositionFor(uris[safeIdx])
                exoPlayer?.pause()
                _playerState.update {
                    it.copy(
                        currentPosition = fallbackPos,
                        isPlaying = false,
                        isLoading = false,
                        pendingVlcActivityFallback = true
                    )
                }
            } else {
                exoPlayer?.pause()
                _playerState.update { it.copy(showLibVlcDownloadDialog = true) }
            }
            return
        }
        startInProcessLibVlcSwitch(appCtx, pos, idx)
    }

    private fun startVlcPluginSwitch(appCtx: Context, pos: Long?, idx: Int) {
        val startSwitch = {
            positionTrackingJob?.cancel()
            exoPlayer?.release()
            exoPlayer = null

            val uris = playlist.ifEmpty { listOf(uri) }
            val safeIdx = idx.coerceIn(0, uris.lastIndex)
            val sessionId = vlcExecutor.beginSession()
            vlcSessionId = sessionId
            vlcPlaylistIndex = safeIdx
            lastVlcPositionMs = pos?.coerceAtLeast(0L) ?: 0L
            lastVlcDurationMs = 0L
            lastPluginSaveElapsedMs = 0L
            vlcPlayingState = true
            vlcLoadInProgress = true
            suppressStaleEndReached = false
            isVlcPluginActive = true
            vlcPlayCmdSeq.set(0L)
            vlcCompletedPlayCmdSeq.set(0L)

            _playerState.update {
                it.copy(
                    isUsingLibVlc = true,
                    isUsingVlcPlugin = true,
                    pendingVlcActivityFallback = false,
                    usePlatformPlayerFallback = false,
                    showLibVlcDownloadDialog = false,
                    playbackErrorTitle = null,
                    playbackErrorDetails = null,
                    codecDiagnosticLog = null,
                    isLoading = true,
                    isReady = false,
                    isPlaying = true,
                    activeDecoderLabel = "LibVLC Plugin (SW)",
                    playlist = uris,
                    currentPlaylistIndex = safeIdx
                )
            }
            ensureNotificationHelper(appCtx)
            vlcExecutor.stopPolling()
            vlcExecutor.launchLatestLoad { loadToken ->
                if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) return@launchLatestLoad
                releaseActiveNativeVlcOnVlcThread()
                vlcPluginClient.release(appCtx)
                if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) return@launchLatestLoad

                val bindResult = vlcPluginClient.connectAndStart(
                    context = appCtx,
                    audioOnly = false,
                    listener = createVlcPluginListener(sessionId)
                )
                if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) {
                    vlcPluginClient.release(appCtx)
                    return@launchLatestLoad
                }
                if (bindResult !is PluginServiceClient.BindResult.Ready) {
                    isVlcPluginActive = false
                    vlcLoadInProgress = false
                    vlcPlayingState = false
                    withContext(Dispatchers.Main) {
                        if (!vlcExecutor.isSessionCurrent(sessionId)) return@withContext
                        if (hasInProcessVlc(appCtx)) {
                            startInProcessLibVlcSwitch(appCtx, pos, safeIdx)
                        } else if (VlcPluginLauncher.isTrustedPluginAvailable(appCtx)) {
                            _playerState.update {
                                it.copy(
                                    isUsingLibVlc = false,
                                    isUsingVlcPlugin = false,
                                    isLoading = false,
                                    isPlaying = false,
                                    pendingVlcActivityFallback = true
                                )
                            }
                        } else {
                            _playerState.update {
                                it.copy(
                                    isUsingLibVlc = false,
                                    isUsingVlcPlugin = false,
                                    isLoading = false,
                                    isPlaying = false,
                                    playbackErrorTitle = "LibVLC Plugin Unavailable",
                                    playbackErrorDetails = "Failed to bind companion LibVLC plugin: $bindResult"
                                )
                            }
                        }
                    }
                    return@launchLatestLoad
                }

                vlcPluginClient.setRate(_playerState.value.playbackSpeed)
                vlcPluginClient.setVolume(if (_playerState.value.isMuted) 0 else (vlcVolumeLevel * 100f).toInt())
                val surf: Surface?
                val surfW: Int
                val surfH: Int
                synchronized(pluginSurfaceLock) {
                    surf = pluginSurface
                    surfW = pluginSurfaceWidth
                    surfH = pluginSurfaceHeight
                }
                if (surf != null && surf.isValid) {
                    vlcPluginClient.attachSurface(surf, surfW, surfH)
                }
                loadVlcPluginTrackOnVlcThread(appCtx, safeIdx, preservePositionMs = pos, sessionId = sessionId, token = loadToken)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            startSwitch()
        } else {
            CoroutineScope(Dispatchers.Main.immediate).launch { startSwitch() }
        }
    }

    private fun startInProcessLibVlcSwitch(
        appCtx: Context,
        pos: Long?,
        idx: Int
    ) {
        val startSwitch = {
            positionTrackingJob?.cancel()
            exoPlayer?.release()
            exoPlayer = null

            val uris = playlist.ifEmpty { listOf(uri) }
            val safeIdx = idx.coerceIn(0, uris.lastIndex)
            val sessionId = vlcExecutor.beginSession()
            vlcSessionId = sessionId
            vlcPlaylistIndex = safeIdx
            lastVlcPositionMs = pos?.coerceAtLeast(0L) ?: 0L
            lastVlcDurationMs = 0L
            vlcPlayingState = true
            vlcLoadInProgress = true
            suppressStaleEndReached = false
            isVlcPluginActive = false
            vlcPlayCmdSeq.set(0L)
            vlcCompletedPlayCmdSeq.set(0L)

            val readySignal = CompletableDeferred<Boolean>()
            surfaceReadyDeferred?.complete(false)
            surfaceReadyDeferred = readySignal

            _playerState.update {
                it.copy(
                    isUsingLibVlc = true,
                    isUsingVlcPlugin = false,
                    pendingVlcActivityFallback = false,
                    usePlatformPlayerFallback = false,
                    showLibVlcDownloadDialog = false,
                    playbackErrorTitle = null,
                    playbackErrorDetails = null,
                    codecDiagnosticLog = null,
                    isLoading = true,
                    isReady = false,
                    isPlaying = true,
                    activeDecoderLabel = "LibVLC (SW)",
                    playlist = uris,
                    currentPlaylistIndex = safeIdx
                )
            }
            ensureNotificationHelper(appCtx)

            val options = arrayListOf(
                "--audio-time-stretch",
                "--avcodec-hw=none"
            )
            vlcExecutor.stopPolling()
            vlcExecutor.launchLatestLoad { loadToken ->
                if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) return@launchLatestLoad
                vlcPluginClient.release(appCtx)
                releasePluginSurface()
                releaseActiveNativeVlcOnVlcThread()
                if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) return@launchLatestLoad

                // Pre-warm persistent fontconfig cache off the Main Thread before LibVLC spins up vout/freetype.
                VlcEngine.awaitFontCacheWarmed(appCtx)
                if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) return@launchLatestLoad

                val createdLib = VlcEngine.createLibVlc(appCtx, options)
                if (createdLib == null) {
                    withContext(Dispatchers.Main) {
                        if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) return@withContext
                        vlcLoadInProgress = false
                        vlcPlayingState = false
                        VlcEngine.refreshState(appCtx)
                        _playerState.update {
                            it.copy(
                                isUsingLibVlc = false,
                                isUsingVlcPlugin = false,
                                isLoading = false,
                                isPlaying = false,
                                showLibVlcDownloadDialog = true,
                                libVlcHwErrorReason = "LibVLC binaries could not be loaded."
                            )
                        }
                    }
                    return@launchLatestLoad
                }
                if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) {
                    runCatching { createdLib.release() }
                    return@launchLatestLoad
                }
                libVlc = createdLib

                val player = VlcMediaPlayer(createdLib).apply {
                    rate = _playerState.value.playbackSpeed
                    volume = if (_playerState.value.isMuted) 0 else (vlcVolumeLevel * 100f).toInt()
                    setEventListener { event -> handleVlcEvent(sessionId, this, event) }
                }
                vlcPlayer = player

                val layout = attachedVlcLayout
                if (layout != null) {
                    withContext(Dispatchers.Main) {
                        if (vlcExecutor.isSessionCurrent(sessionId) && attachedVlcLayout === layout && vlcPlayer === player) {
                            attachLayoutInternal(player, layout, readySignal)
                        }
                    }
                }
                if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) return@launchLatestLoad

                // Wait for VLCVideoLayout's SurfaceHolder to create its video Surface before calling player.play().
                withTimeoutOrNull(1_500L) { readySignal.await() }
                if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) return@launchLatestLoad

                loadVlcTrackOnVlcThread(appCtx, safeIdx, preservePositionMs = pos, sessionId = sessionId, token = loadToken)
                if (vlcExecutor.isSessionCurrent(sessionId)) {
                    startVlcPollingOnVlcThread(sessionId)
                }
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            startSwitch()
        } else {
            CoroutineScope(Dispatchers.Main.immediate).launch {
                startSwitch()
            }
        }
    }

    fun attachVlcPluginTexture(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        val surface = Surface(surfaceTexture)
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val prev = synchronized(pluginSurfaceLock) {
            val old = pluginSurface
            pluginSurface = surface
            pluginSurfaceWidth = w
            pluginSurfaceHeight = h
            old
        }
        runCatching { prev?.release() }
        if (isVlcPluginActive) {
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.enqueue(expectedToken) {
                val activeMatch = synchronized(pluginSurfaceLock) {
                    isVlcPluginActive && pluginSurface === surface && surface.isValid
                }
                if (activeMatch) {
                    vlcPluginClient.attachSurface(surface, w, h)
                }
            }
        }
    }

    fun resizeVlcPluginTexture(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        synchronized(pluginSurfaceLock) {
            pluginSurfaceWidth = width
            pluginSurfaceHeight = height
        }
        if (isVlcPluginActive) {
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.enqueue(expectedToken) {
                if (isVlcPluginActive) {
                    vlcPluginClient.setWindowSize(width, height)
                }
            }
        }
    }

    fun detachVlcPluginTexture() {
        val prev = synchronized(pluginSurfaceLock) {
            val old = pluginSurface
            pluginSurface = null
            pluginSurfaceWidth = 0
            pluginSurfaceHeight = 0
            old
        }
        if (isVlcPluginActive && vlcPluginClient.isSessionActive) {
            val latch = CountDownLatch(1)
            Thread({
                try {
                    vlcPluginClient.detachSurface()
                } finally {
                    latch.countDown()
                }
            }, "prism-vlc-detach").apply { isDaemon = true; start() }
            runCatching { latch.await(1_000L, TimeUnit.MILLISECONDS) }
        }
        runCatching { prev?.release() }
    }

    private fun releasePluginSurface() {
        val prev = synchronized(pluginSurfaceLock) {
            val old = pluginSurface
            pluginSurface = null
            pluginSurfaceWidth = 0
            pluginSurfaceHeight = 0
            old
        }
        runCatching { prev?.release() }
    }

    private fun createVlcPluginListener(expectedSessionId: Long): VlcPluginClient.Listener =
        object : VlcPluginClient.Listener {
            override fun onStateChanged(state: Int, positionMs: Long, durationMs: Long) {
                if (!vlcExecutor.isSessionCurrent(expectedSessionId) || !isVlcPluginActive) return
                if (positionMs >= 0L) lastVlcPositionMs = positionMs
                if (durationMs > 0L) lastVlcDurationMs = durationMs
                when (state) {
                    PluginVlcContract.STATE_OPENING,
                    PluginVlcContract.STATE_BUFFERING -> {
                        _playerState.update { it.copy(isLoading = true) }
                    }
                    PluginVlcContract.STATE_PLAYING -> {
                        val pendingSettled = vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()
                        val effectivePlaying = if (pendingSettled) true else vlcPlayingState
                        if (pendingSettled) vlcPlayingState = true
                        _playerState.update {
                            it.copy(
                                isLoading = false,
                                isReady = true,
                                isPlaying = effectivePlaying,
                                currentPosition = lastVlcPositionMs,
                                duration = if (durationMs > 0L) durationMs else it.duration
                            )
                        }
                        updateNotification()
                    }
                    PluginVlcContract.STATE_PAUSED -> {
                        val pendingSettled = vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()
                        val effectivePlaying = if (pendingSettled) false else vlcPlayingState
                        if (pendingSettled) {
                            vlcPlayingState = false
                            savePlaybackPosition()
                        }
                        _playerState.update {
                            it.copy(isPlaying = effectivePlaying, isLoading = false)
                        }
                        updateNotification()
                    }
                    PluginVlcContract.STATE_STOPPED -> {
                        if (!vlcLoadInProgress && vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()) {
                            vlcPlayingState = false
                            _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                            updateNotification()
                        }
                    }
                    PluginVlcContract.STATE_ENDED -> {
                        _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                    }
                    PluginVlcContract.STATE_ERROR -> {
                        _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                    }
                }
            }

            override fun onPositionChanged(positionMs: Long, durationMs: Long, isPlaying: Boolean) {
                if (!vlcExecutor.isSessionCurrent(expectedSessionId) || !isVlcPluginActive || vlcLoadInProgress) return
                lastVlcPositionMs = positionMs.coerceAtLeast(0L)
                if (durationMs > 0L) lastVlcDurationMs = durationMs
                if (isPlaying) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastPluginSaveElapsedMs >= VideoResumePolicy.PLUGIN_SAVE_INTERVAL_MS) {
                        lastPluginSaveElapsedMs = now
                        savePlaybackPosition()
                    }
                }
                _playerState.update {
                    it.copy(
                        currentPosition = lastVlcPositionMs,
                        duration = if (durationMs > 0L) durationMs else it.duration,
                        isPlaying = if (vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()) isPlaying else it.isPlaying
                    )
                }
            }

            override fun onVideoSizeChanged(width: Int, height: Int) {
                if (!vlcExecutor.isSessionCurrent(expectedSessionId) || !isVlcPluginActive) return
                _playerState.update {
                    it.copy(vlcVideoWidth = width.coerceAtLeast(0), vlcVideoHeight = height.coerceAtLeast(0))
                }
            }

            override fun onTracksChanged(
                audioTracks: List<VlcPluginClient.RemoteTrack>,
                spuTracks: List<VlcPluginClient.RemoteTrack>
            ) {
                if (!vlcExecutor.isSessionCurrent(expectedSessionId) || !isVlcPluginActive) return
                _playerState.update {
                    it.copy(
                        audioTracks = audioTracks.map { t ->
                            MediaTrackOption(null, t.id, t.name, t.selected, vlcTrackId = t.id)
                        },
                        embeddedSubtitleTracks = spuTracks.map { t ->
                            MediaTrackOption(null, t.id, t.name, t.selected, vlcTrackId = t.id)
                        }
                    )
                }
            }

            override fun onError(message: String) {
                if (!vlcExecutor.isSessionCurrent(expectedSessionId) || !isVlcPluginActive) return
                vlcPlayingState = false
                vlcLoadInProgress = false
                releaseVlcPlaybackResources()
                _playerState.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = false,
                        playbackErrorTitle = "LibVLC Plugin Error",
                        playbackErrorDetails = message,
                        codecDiagnosticLog = "Decoder: LibVLC Plugin\nURI: ${currentItemUri()}"
                    )
                }
                updateNotification()
            }

            override fun onEnded() {
                if (!vlcExecutor.isSessionCurrent(expectedSessionId) || !isVlcPluginActive) return
                if (suppressStaleEndReached || vlcLoadInProgress) return
                vlcPlayingState = false
                _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                mainHandler.post {
                    if (!vlcExecutor.isSessionCurrent(expectedSessionId) || !isVlcPluginActive) return@post
                    when (_playerState.value.repeatMode) {
                        Player.REPEAT_MODE_ONE -> {
                            appContext?.let { enqueueVlcTrackLoad(it, vlcPlaylistIndex, preservePositionMs = 0L) }
                        }
                        else -> {
                            val shouldPause = com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager
                                .shouldPauseAtEndOfQueueItem(
                                    isFromMediaQueue = isFromMediaQueue,
                                    queueSize = mediaQueueSize,
                                    autoplayEnabled = globalClass.preferencesManager.mediaQueueAutoplay
                                )
                            val uris = _playerState.value.playlist.ifEmpty { playlist.ifEmpty { listOf(uri) } }
                            if (!shouldPause && (vlcPlaylistIndex + 1 < uris.size || _playerState.value.repeatMode == Player.REPEAT_MODE_ALL)) {
                                playNext()
                            } else {
                                if (!shouldPause) {
                                    releaseVlcPlaybackResources()
                                }
                                updateNotification()
                            }
                        }
                    }
                }
            }
        }

    private fun handleVlcPluginDisconnected(reason: String) {
        if (!isVlcPluginActive) return
        isVlcPluginActive = false
        vlcPlayingState = false
        vlcLoadInProgress = false
        releaseVlcPlaybackResources()
        // Keep pluginSurface alive while TextureView remains mounted so tapping Retry re-attaches it.
        _playerState.update {
            it.copy(
                isPlaying = false,
                isLoading = false,
                isReady = false,
                playbackErrorTitle = "LibVLC Plugin Disconnected",
                playbackErrorDetails = "The companion LibVLC plugin stopped unexpectedly ($reason). Tap Retry to reconnect."
            )
        }
        mainHandler.post { mediaNotificationHelper?.cancelNotification() }
    }

    private suspend fun loadVlcPluginTrackOnVlcThread(
        context: Context,
        index: Int,
        preservePositionMs: Long?,
        sessionId: Long,
        token: Long
    ) {
        if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(token) || !isVlcPluginActive) return
        val uris = _playerState.value.playlist.ifEmpty { playlist.ifEmpty { listOf(uri) } }
        val safeIdx = index.coerceIn(0, uris.lastIndex)
        val itemUri = uris[safeIdx]
        vlcPlaylistIndex = safeIdx
        vlcLoadInProgress = true
        suppressStaleEndReached = true

        val trackTitle = if (itemUri.scheme == "file") {
            itemUri.path?.let { File(it).name } ?: itemUri.name
        } else {
            itemUri.name
        } ?: globalClass.getString(R.string.unknown)

        val (subs, selectedSub) = discoverSubtitlesForVideo(context, itemUri)
        val resumeMs = if (preservePositionMs == null) savedPositionFor(itemUri) else 0L
        val startPos = (preservePositionMs ?: resumeMs).coerceAtLeast(0L)
        if (resumeMs > 0L) {
            mainHandler.post { globalClass.showMsg("Resuming from ${formatResumeTime(resumeMs)}") }
        }
        lastVlcPositionMs = startPos
        lastVlcDurationMs = 0L

        _playerState.update {
            it.copy(
                currentPlaylistIndex = safeIdx,
                title = trackTitle,
                currentPosition = startPos,
                availableSubtitles = subs,
                selectedSubtitleUri = selectedSub?.uri,
                subtitlesEnabled = true,
                subtitleDelayMs = 0L,
                isLoading = true,
                isPlaying = vlcPlayingState,
                playbackErrorTitle = null,
                playbackErrorDetails = null
            )
        }

        val ok = vlcPluginClient.loadMedia(
            context = context,
            mediaUri = itemUri,
            startPositionMs = startPos,
            subtitles = selectedSub?.let { listOf(it.uri to it.name) }.orEmpty(),
            selectedSubtitleName = selectedSub?.name
        )
        if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(token)) return
        suppressStaleEndReached = false
        vlcLoadInProgress = false
        if (!ok) {
            vlcPlayingState = false
            _playerState.update {
                it.copy(
                    isLoading = false,
                    isReady = false,
                    isPlaying = false,
                    playbackErrorTitle = "File Access Error",
                    playbackErrorDetails = "LibVLC plugin could not open this media URI: $itemUri"
                )
            }
            return
        }
        if (vlcPlayingState) {
            acquireVlcPlaybackResources(context)
        } else {
            vlcPluginClient.pause()
        }
        archiveSession?.let { session ->
            ArchiveMediaQueueManager.prefetchWindow(session, safeIdx, windowSize = 2)
        }
        withContext(Dispatchers.Main) { updateNotification() }
    }

    fun attachVlcVideoLayout(layout: VLCVideoLayout) {
        val currentPlayer = vlcPlayer?.takeIf { !it.isReleased }
        if (attachedVlcLayout === layout && attachedVlcPlayerRef === currentPlayer) {
            return
        }
        val prevLayout = attachedVlcLayout
        val prevListener = attachedVlcLayoutChangeListener
        if (prevLayout != null && prevListener != null && prevLayout !== layout) {
            prevLayout.removeOnLayoutChangeListener(prevListener)
            attachedVlcLayoutChangeListener = null
        }
        attachedVlcLayout = layout
        if (currentPlayer != null) {
            attachLayoutInternal(currentPlayer, layout, surfaceReadyDeferred)
        }
    }

    fun detachVlcVideoLayout(layout: VLCVideoLayout) {
        if (attachedVlcLayout === layout) {
            attachedVlcLayoutChangeListener?.let { layout.removeOnLayoutChangeListener(it) }
            attachedVlcLayoutChangeListener = null
            attachedVlcLayout = null
            attachedVlcPlayerRef = null
            surfaceReadyDeferred?.complete(false)
            // Detach views synchronously on Main only when native playback is not active;
            // active playback stops and detaches safely off the Main Thread in releaseActiveNativeVlcOnVlcThread().
            val p = vlcPlayer?.takeIf { !it.isReleased }
            if (p != null) {
                val state = p.playerState
                if (state != IMedia.State.Playing &&
                    state != IMedia.State.Opening &&
                    state != IMedia.State.Paused
                ) {
                    runCatching { p.vlcVout.detachViews() }
                }
            }
        }
    }

    private fun clearAttachedVlcLayoutRefs() {
        val layoutToClear = attachedVlcLayout
        val listenerToClear = attachedVlcLayoutChangeListener
        if (layoutToClear != null && listenerToClear != null) {
            layoutToClear.removeOnLayoutChangeListener(listenerToClear)
        }
        attachedVlcLayoutChangeListener = null
        attachedVlcLayout = null
        attachedVlcPlayerRef = null
    }

    private fun attachLayoutInternal(
        player: VlcMediaPlayer,
        layout: VLCVideoLayout,
        readySignal: CompletableDeferred<Boolean>? = null
    ) {
        if (player.isReleased) return
        if (attachedVlcPlayerRef === player && attachedVlcLayout === layout && player.vlcVout.areViewsAttached()) {
            readySignal?.complete(true)
            return
        }
        runCatching {
            if (player.vlcVout.areViewsAttached()) {
                player.vlcVout.detachViews()
            }
            player.vlcVout.addCallback(object : IVLCVout.Callback {
                override fun onSurfacesCreated(vlcVout: IVLCVout?) {
                    readySignal?.complete(true)
                }

                override fun onSurfacesDestroyed(vlcVout: IVLCVout?) {}
            })
            player.attachViews(layout, null, false, false)
            attachedVlcPlayerRef = player
        }.onFailure {
            readySignal?.complete(false)
        }
        attachedVlcLayoutChangeListener?.let { layout.removeOnLayoutChangeListener(it) }
        // Keep PiP aspect ratio accurate if layout changes
        val listener = View.OnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = right - left
            val h = bottom - top
            val currentPlayer = vlcPlayer
            if (w > 0 && h > 0 && _playerState.value.isUsingLibVlc && currentPlayer != null && !currentPlayer.isReleased) {
                runCatching { currentPlayer.vlcVout.setWindowSize(w, h) }
            }
        }
        attachedVlcLayoutChangeListener = listener
        layout.addOnLayoutChangeListener(listener)
    }

    private fun enqueueVlcTrackLoad(
        context: Context,
        index: Int,
        preservePositionMs: Long?
    ) {
        val uris = _playerState.value.playlist.ifEmpty { playlist.ifEmpty { listOf(uri) } }
        val safeIdx = index.coerceIn(0, uris.lastIndex)
        val sessionId = vlcSessionId
        if (!isVlcPluginActive && (libVlc == null || vlcPlayer == null || !vlcExecutor.isSessionCurrent(sessionId))) {
            switchToLibVlc(context, preservePositionMs = preservePositionMs, preserveIndex = safeIdx)
            return
        }
        if (isVlcPluginActive && (!vlcPluginClient.isSessionActive || !vlcExecutor.isSessionCurrent(sessionId))) {
            switchToLibVlc(context, preservePositionMs = preservePositionMs, preserveIndex = safeIdx)
            return
        }
        vlcPlaylistIndex = safeIdx
        lastVlcPositionMs = preservePositionMs?.coerceAtLeast(0L) ?: 0L
        lastVlcDurationMs = 0L
        vlcPlayingState = true
        vlcLoadInProgress = true
        suppressStaleEndReached = true
        vlcPlayCmdSeq.set(0L)
        vlcCompletedPlayCmdSeq.set(0L)
        _playerState.update {
            it.copy(
                currentPlaylistIndex = safeIdx,
                currentPosition = 0L,
                isLoading = true,
                isPlaying = true,
                playbackErrorTitle = null,
                playbackErrorDetails = null
            )
        }
        val appCtx = context.applicationContext
        vlcExecutor.launchLatestLoad { token ->
            if (isVlcPluginActive) {
                loadVlcPluginTrackOnVlcThread(appCtx, safeIdx, preservePositionMs = preservePositionMs, sessionId = sessionId, token = token)
            } else {
                loadVlcTrackOnVlcThread(appCtx, safeIdx, preservePositionMs = preservePositionMs, sessionId = sessionId, token = token)
            }
        }
    }

    private suspend fun loadVlcTrackOnVlcThread(
        context: Context,
        index: Int,
        preservePositionMs: Long?,
        sessionId: Long,
        token: Long
    ) {
        if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(token)) return
        val lib = libVlc ?: return
        val player = vlcPlayer?.takeIf { !it.isReleased } ?: return
        val uris = _playerState.value.playlist.ifEmpty { playlist.ifEmpty { listOf(uri) } }
        val safeIdx = index.coerceIn(0, uris.lastIndex)
        val itemUri = uris[safeIdx]
        vlcPlaylistIndex = safeIdx
        vlcLoadInProgress = true
        suppressStaleEndReached = true

        val trackTitle = if (itemUri.scheme == "file") {
            itemUri.path?.let { File(it).name } ?: itemUri.name
        } else {
            itemUri.name
        } ?: globalClass.getString(R.string.unknown)

        val (subs, selectedSub) = discoverSubtitlesForVideo(context, itemUri)
        val resumeMs = if (preservePositionMs == null) savedPositionFor(itemUri) else 0L
        val startPos = (preservePositionMs ?: resumeMs).coerceAtLeast(0L)
        if (resumeMs > 0L) {
            mainHandler.post { globalClass.showMsg("Resuming from ${formatResumeTime(resumeMs)}") }
        }
        pendingVlcSeekPositionMs = startPos
        lastVlcPositionMs = startPos
        lastVlcDurationMs = 0L

        runCatching { player.stop() }
        vlcOpenedMedia?.close()
        vlcOpenedMedia = null
        if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(token)) return

        VlcEngine.awaitFontCacheWarmed(context)
        if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(token)) return

        val opened = VlcMediaSourceHelper.openMedia(
            context = context,
            libVLC = lib,
            uri = itemUri,
            forceSoftwareDecoding = true
        )
        if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(token)) {
            runCatching { opened?.close() }
            return
        }
        if (opened == null) {
            vlcLoadInProgress = false
            vlcPlayingState = false
            _playerState.update {
                it.copy(
                    isLoading = false,
                    isReady = false,
                    isPlaying = false,
                    playbackErrorTitle = "File Access Error",
                    playbackErrorDetails = "LibVLC could not open this media URI: $itemUri"
                )
            }
            return
        }
        vlcOpenedMedia = opened
        player.media = opened.media
        if (selectedSub != null) {
            player.addSlave(IMedia.Slave.Type.Subtitle, selectedSub.uri, true)
        }

        val shouldAutoPlay = vlcPlayingState
        _playerState.update {
            it.copy(
                currentPlaylistIndex = safeIdx,
                title = trackTitle,
                currentPosition = startPos,
                availableSubtitles = subs,
                selectedSubtitleUri = selectedSub?.uri,
                subtitlesEnabled = true,
                subtitleDelayMs = 0L,
                isLoading = true,
                isPlaying = shouldAutoPlay,
                playbackErrorTitle = null,
                playbackErrorDetails = null
            )
        }
        suppressStaleEndReached = false
        vlcLoadInProgress = false
        if (shouldAutoPlay) {
            acquireVlcPlaybackResources(context)
            runCatching { player.play() }
        }
        archiveSession?.let { session ->
            ArchiveMediaQueueManager.prefetchWindow(session, safeIdx, windowSize = 2)
        }
        withContext(Dispatchers.Main) {
            updateNotification()
        }
    }

    private fun handleVlcEvent(
        expectedSessionId: Long,
        sourcePlayer: VlcMediaPlayer,
        event: VlcMediaPlayer.Event
    ) {
        if (!vlcExecutor.isSessionCurrent(expectedSessionId) || vlcPlayer !== sourcePlayer || sourcePlayer.isReleased) return
        when (event.type) {
            VlcMediaPlayer.Event.Opening,
            VlcMediaPlayer.Event.Buffering -> {
                _playerState.update { it.copy(isLoading = event.buffering < 100f) }
            }

            VlcMediaPlayer.Event.Playing -> {
                val pendingCommandsSettled = vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()
                val effectivePlaying = if (pendingCommandsSettled) true else vlcPlayingState
                if (pendingCommandsSettled) {
                    vlcPlayingState = true
                }
                _playerState.update { it.copy(isLoading = false, isReady = true, isPlaying = effectivePlaying) }
                updateNotification()
                val currentToken = vlcExecutor.currentGeneration()
                vlcExecutor.enqueue(currentToken) {
                    if (!vlcExecutor.isSessionCurrent(expectedSessionId) || vlcPlayer !== sourcePlayer || sourcePlayer.isReleased) return@enqueue
                    val seekPending = pendingVlcSeekPositionMs
                    if (seekPending > 0L) {
                        pendingVlcSeekPositionMs = 0L
                        lastVlcPositionMs = seekPending
                        sourcePlayer.time = seekPending
                    }
                    sourcePlayer.rate = _playerState.value.playbackSpeed
                    sourcePlayer.currentVideoTrack?.let { vt ->
                        _playerState.update {
                            it.copy(
                                vlcVideoWidth = vt.width.coerceAtLeast(0),
                                vlcVideoHeight = vt.height.coerceAtLeast(0)
                            )
                        }
                    }
                    refreshVlcTracksOnVlcThread(expectedToken = currentToken, expectedSessionId = expectedSessionId)
                }
            }

            VlcMediaPlayer.Event.Paused -> {
                val pendingCommandsSettled = vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()
                val effectivePlaying = if (pendingCommandsSettled) false else vlcPlayingState
                if (pendingCommandsSettled) {
                    vlcPlayingState = false
                    savePlaybackPosition()
                }
                _playerState.update { it.copy(isPlaying = effectivePlaying, isLoading = false) }
                updateNotification()
            }

            VlcMediaPlayer.Event.Stopped -> {
                if (!vlcLoadInProgress && vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()) {
                    vlcPlayingState = false
                    _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                    updateNotification()
                }
            }

            VlcMediaPlayer.Event.EndReached -> {
                if (suppressStaleEndReached || vlcLoadInProgress) return
                vlcPlayingState = false
                _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                when (_playerState.value.repeatMode) {
                    Player.REPEAT_MODE_ONE -> {
                        appContext?.let { enqueueVlcTrackLoad(it, vlcPlaylistIndex, preservePositionMs = 0L) }
                    }
                    else -> {
                        val uris = _playerState.value.playlist.ifEmpty { playlist.ifEmpty { listOf(uri) } }
                        val pauseAtEnd = com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager
                            .shouldPauseAtEndOfQueueItem(
                                isFromMediaQueue = isFromMediaQueue,
                                queueSize = mediaQueueSize,
                                autoplayEnabled = globalClass.preferencesManager.mediaQueueAutoplay
                            )
                        if (!pauseAtEnd && (vlcPlaylistIndex + 1 < uris.size || _playerState.value.repeatMode == Player.REPEAT_MODE_ALL)) {
                            playNext()
                        } else {
                            if (!pauseAtEnd) {
                                releaseVlcPlaybackResources()
                            }
                            updateNotification()
                        }
                    }
                }
            }

            VlcMediaPlayer.Event.EncounteredError -> {
                vlcPlayingState = false
                vlcLoadInProgress = false
                releaseVlcPlaybackResources()
                _playerState.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = false,
                        playbackErrorTitle = "LibVLC Playback Error",
                        playbackErrorDetails = "LibVLC could not play this media stream.",
                        codecDiagnosticLog = "Decoder: LibVLC ${com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcEngineManifest.VERSION}\nURI: ${currentItemUri()}"
                    )
                }
            }

            VlcMediaPlayer.Event.LengthChanged -> {
                val dur = event.lengthChanged.coerceAtLeast(0L)
                if (dur > 0L) lastVlcDurationMs = dur
                _playerState.update { it.copy(duration = dur) }
            }

            VlcMediaPlayer.Event.TimeChanged -> {
                val pos = event.timeChanged.coerceAtLeast(0L)
                lastVlcPositionMs = pos
                _playerState.update { it.copy(currentPosition = pos) }
            }

            VlcMediaPlayer.Event.ESAdded,
            VlcMediaPlayer.Event.ESDeleted,
            VlcMediaPlayer.Event.ESSelected -> {
                val currentToken = vlcExecutor.currentGeneration()
                vlcExecutor.enqueue(currentToken) {
                    refreshVlcTracksOnVlcThread(expectedToken = currentToken, expectedSessionId = expectedSessionId)
                }
            }
        }
    }

    private fun refreshVlcTracksOnVlcThread(
        expectedToken: Long,
        expectedSessionId: Long = vlcSessionId
    ) {
        if (!vlcExecutor.isSessionCurrent(expectedSessionId) || !vlcExecutor.isCurrent(expectedToken)) return
        val player = vlcPlayer?.takeIf { !it.isReleased } ?: return
        val curAudioId = player.audioTrack
        val curSpuId = player.spuTrack
        val audioOpts = player.audioTracks
            ?.filter { it.id != -1 }
            ?.map { desc ->
                MediaTrackOption(
                    group = null,
                    trackIndex = desc.id,
                    label = desc.name ?: "Audio #${desc.id}",
                    isSelected = desc.id == curAudioId,
                    vlcTrackId = desc.id
                )
            } ?: emptyList()

        val spuOpts = player.spuTracks
            ?.filter { it.id != -1 }
            ?.map { desc ->
                MediaTrackOption(
                    group = null,
                    trackIndex = desc.id,
                    label = desc.name ?: "Subtitle #${desc.id}",
                    isSelected = desc.id == curSpuId,
                    vlcTrackId = desc.id
                )
            } ?: emptyList()

        _playerState.update {
            it.copy(
                audioTracks = audioOpts,
                embeddedSubtitleTracks = spuOpts
            )
        }
    }

    private fun acquireVlcPlaybackResources(context: Context) {
        vlcResources.acquire(context)
    }

    private fun releaseVlcPlaybackResources() {
        vlcResources.release(appContext)
    }

    private suspend fun releaseActiveNativeVlcOnVlcThread() {
        val player = vlcPlayer
        val media = vlcOpenedMedia
        val lib = libVlc
        vlcPlayer = null
        vlcOpenedMedia = null
        libVlc = null

        if (player != null) {
            runCatching { player.setEventListener(null) }
            runCatching { player.stop() }
            withTimeoutOrNull(500L) {
                withContext(Dispatchers.Main + NonCancellable) {
                    runCatching { player.detachViews() }
                }
            }
            runCatching { player.release() }
        }
        runCatching { media?.close() }
        if (lib != null) {
            runCatching { lib.release() }
        }
    }

    private fun releaseVlcAsync(shutdownExecutor: Boolean = false) {
        val wasPluginActive = isVlcPluginActive
        isVlcPluginActive = false
        val ctxForRelease = appContext
        releaseVlcPlaybackResources()
        surfaceReadyDeferred?.complete(false)
        surfaceReadyDeferred = null
        if (Looper.myLooper() == Looper.getMainLooper()) {
            clearAttachedVlcLayoutRefs()
        } else {
            Handler(Looper.getMainLooper()).post { clearAttachedVlcLayoutRefs() }
        }
        vlcPlayingState = false
        vlcLoadInProgress = false
        lastVlcDurationMs = 0L

        if (shutdownExecutor) {
            vlcExecutor.shutdownAfterCleanup {
                if (wasPluginActive) {
                    vlcPluginClient.release(ctxForRelease)
                }
                releasePluginSurface()
                releaseActiveNativeVlcOnVlcThread()
                releaseVlcPlaybackResources()
            }
        } else {
            vlcExecutor.enqueueReset {
                if (wasPluginActive) {
                    vlcPluginClient.release(ctxForRelease)
                }
                releasePluginSurface()
                releaseActiveNativeVlcOnVlcThread()
                releaseVlcPlaybackResources()
            }
        }
    }

    private fun ensureNotificationHelper(context: Context) {
        if (mediaNotificationHelper == null) {
            mediaNotificationHelper = MediaNotificationHelper(
                context = context,
                sessionTag = "PrismVideo",
                notificationId = 1002,
                targetActivityClass = VideoPlayerActivity::class.java,
                initialUri = uri,
                instanceId = id,
                onPlayPause = { playPause() },
                onNext = { playNext() },
                onPrevious = { playPrevious() },
                onSeekTo = { pos -> seekTo(pos) },
                onStop = {
                    exoPlayer?.stop()
                    vlcPlayingState = false
                    releaseVlcPlaybackResources()
                    val expectedToken = vlcExecutor.currentGeneration()
                    vlcExecutor.enqueue(expectedToken) {
                        if (isVlcPluginActive) {
                            vlcPluginClient.stop()
                        } else {
                            runCatching { vlcPlayer?.takeIf { !it.isReleased }?.stop() }
                        }
                    }
                    _playerState.update { it.copy(isPlaying = false) }
                }
            )
        }
    }

    private fun updateNotification() {
        val applyUpdate = {
            val state = _playerState.value
            val posDur: Pair<Long, Long>? = if (state.isUsingLibVlc) {
                if (!isVlcPluginActive && vlcPlayer == null) {
                    null
                } else {
                    lastVlcPositionMs.coerceAtLeast(0L) to lastVlcDurationMs.coerceAtLeast(0L)
                }
            } else {
                exoPlayer?.let { player ->
                    player.currentPosition to (player.duration.takeIf { it isNot TIME_UNSET } ?: 0L)
                }
            }
            if (posDur != null) {
                val (posMs, durMs) = posDur
                val title = state.title.ifEmpty {
                    val curUri = playlist.getOrNull(state.currentPlaylistIndex) ?: uri
                    curUri.lastPathSegment ?: globalClass.getString(R.string.unknown)
                }
                val hasPrev = playlist.size > 1 && (state.currentPlaylistIndex > 0 || state.repeatMode != Player.REPEAT_MODE_OFF)
                val hasNext = playlist.size > 1 && (state.currentPlaylistIndex < playlist.lastIndex || state.repeatMode != Player.REPEAT_MODE_OFF)

                mediaNotificationHelper?.update(
                    title = title,
                    artist = globalClass.getString(R.string.video_playback),
                    album = null,
                    albumArt = null,
                    isPlaying = state.isPlaying,
                    hasPrevious = hasPrev,
                    hasNext = hasNext,
                    positionMs = posMs,
                    durationMs = durMs
                )
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyUpdate()
        } else {
            mainHandler.post { applyUpdate() }
        }
    }

    override fun onClose() {
        savePlaybackPosition()
        releaseVlcAsync(shutdownExecutor = true)
        appContext = null
        positionTrackingJob?.cancel()
        mediaNotificationHelper?.release()
        mediaNotificationHelper = null
        exoPlayer?.release()
        exoPlayer = null
    }
}
