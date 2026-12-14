package com.techflyers.compose.file.explorer.screen.viewer.audio

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioAttributes as AndroidAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.audiofx.AudioEffect
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.C.TIME_UNSET
import com.techflyers.compose.file.explorer.common.findActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp4.Mp4Extractor
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.isNot
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.audio.model.AudioMetadata
import com.techflyers.compose.file.explorer.screen.viewer.audio.model.AudioPlayerColorScheme
import com.techflyers.compose.file.explorer.screen.viewer.audio.model.PlayerState
import com.techflyers.compose.file.explorer.screen.viewer.audio.ui.extractColorsFromBitmap
import com.techflyers.compose.file.explorer.screen.viewer.media.MediaNotificationHelper
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcEngine
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcMediaSourceHelper
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.MediaPlayer as VlcMediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveMediaQueueManager
import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveMediaSession
import java.io.File

class AudioPlayerInstance(
    override val uri: Uri,
    override val id: String,
    var playlist: List<Uri> = listOf(),
    val archiveSession: ArchiveMediaSession? = null
) : ViewerInstance {
    private val _playerState = MutableStateFlow(PlayerState())
    val playerState: StateFlow<PlayerState> = _playerState.asStateFlow()

    private val _metadata = MutableStateFlow(AudioMetadata())
    val metadata: StateFlow<AudioMetadata> = _metadata.asStateFlow()

    private val _isEqualizerVisible = MutableStateFlow(false)
    val isEqualizerVisible: StateFlow<Boolean> = _isEqualizerVisible.asStateFlow()

    /** Bands of the device equalizer on this player's audio session; empty until a session exists. */
    private val _equalizerBands = MutableStateFlow<List<EqualizerBand>>(emptyList())
    val equalizerBands: StateFlow<List<EqualizerBand>> = _equalizerBands.asStateFlow()
    private var equalizer: Equalizer? = null

    private val _isVolumeVisible = MutableStateFlow(false)
    val isVolumeVisible: StateFlow<Boolean> = _isVolumeVisible.asStateFlow()

    private val _colorScheme = MutableStateFlow(AudioPlayerColorScheme())
    val audioPlayerColorScheme: StateFlow<AudioPlayerColorScheme> = _colorScheme.asStateFlow()

    private val _isSleepTimerVisible = MutableStateFlow(false)
    val isSleepTimerVisible: StateFlow<Boolean> = _isSleepTimerVisible.asStateFlow()

    private var defaultColorScheme: AudioPlayerColorScheme = AudioPlayerColorScheme()
    private var exoPlayer: ExoPlayer? = null
    private var libVlc: LibVLC? = null
    private var vlcPlayer: VlcMediaPlayer? = null
    private var vlcOpenedMedia: VlcMediaSourceHelper.OpenedMedia? = null
    private var vlcEqualizer: VlcMediaPlayer.Equalizer? = null
    private var vlcAudioFocusRequest: AudioFocusRequest? = null
    private var vlcWakeLock: PowerManager.WakeLock? = null
    private var vlcTrackIndex: Int = 0
    private var pendingVlcSeekMs: Long = 0L
    private var vlcVolumeLevel: Float = 1f
    private var appContext: Context? = null
    private var activeAudioSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var positionTrackingJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var mediaNotificationHelper: MediaNotificationHelper? = null
    private var softwareFallbackRetriedForIndex: Int = -1
    private var preferSoftwareAudioDecoding: Boolean = false

    fun dismissPlaybackError() {
        _playerState.update {
            it.copy(
                playbackErrorTitle = null,
                playbackErrorDetails = null,
                codecDiagnosticLog = null
            )
        }
    }

    fun retryPlayback(context: Context) {
        val currentIdx = _playerState.value.currentTrackIndex
        val pos = _playerState.value.currentPosition
        dismissPlaybackError()
        CoroutineScope(Dispatchers.Main).launch {
            if (_playerState.value.isUsingLibVlc) {
                switchToLibVlc(context, preservePositionMs = pos, preserveTrackIndex = currentIdx)
            } else {
                initializePlayer(
                    context = context,
                    uri = playlist.getOrNull(currentIdx) ?: uri,
                    preservePositionMs = pos,
                    preserveTrackIndex = currentIdx,
                    forceSoftwareFallback = false
                )
            }
        }
    }

    fun promptOrSwitchToLibVlc(context: Context, hwReason: String? = null) {
        appContext = context.applicationContext
        if (VlcEngine.isInstalled(context)) {
            switchToLibVlc(context)
        } else {
            exoPlayer?.pause()
            _playerState.update {
                it.copy(
                    playbackErrorTitle = null,
                    showLibVlcDownloadDialog = true,
                    libVlcHwErrorReason = hwReason ?: it.libVlcHwErrorReason ?: it.playbackErrorDetails
                )
            }
        }
    }

    fun dismissLibVlcPrompt() {
        _playerState.update { it.copy(showLibVlcDownloadDialog = false) }
    }

    fun switchToMedia3(context: Context) {
        val currentIdx = _playerState.value.currentTrackIndex
        val pos = _playerState.value.currentPosition
        releaseVlc()
        CoroutineScope(Dispatchers.Main).launch {
            initializePlayer(
                context = context,
                uri = playlist.getOrNull(currentIdx) ?: uri,
                preservePositionMs = pos,
                preserveTrackIndex = currentIdx,
                forceSoftwareFallback = false
            )
        }
    }

    fun switchToLibVlc(
        context: Context,
        preservePositionMs: Long? = null,
        preserveTrackIndex: Int? = null
    ) {
        val appCtx = context.applicationContext
        appContext = appCtx
        val idx = preserveTrackIndex
            ?: exoPlayer?.currentMediaItemIndex
            ?: _playerState.value.currentTrackIndex
        val pos = preservePositionMs
            ?: exoPlayer?.currentPosition?.coerceAtLeast(0L)
            ?: _playerState.value.currentPosition

        CoroutineScope(Dispatchers.Main).launch {
            equalizer?.release()
            equalizer = null
            exoPlayer?.release()
            exoPlayer = null
            releaseVlc()

            val options = arrayListOf(
                "--no-video",
                "--aout=opensles",
                "--audio-time-stretch"
            )
            val created = VlcEngine.createLibVlc(appCtx, options)
            if (created == null) {
                VlcEngine.refreshState(appCtx)
                _playerState.update {
                    it.copy(
                        isUsingLibVlc = false,
                        isLoading = false,
                        showLibVlcDownloadDialog = true,
                        libVlcHwErrorReason = "LibVLC binaries could not be loaded."
                    )
                }
                return@launch
            }
            libVlc = created
            val player = VlcMediaPlayer(created).apply {
                rate = _playerState.value.playbackSpeed
                volume = (_playerState.value.volume * 100f).toInt()
                setEventListener { event -> handleVlcEvent(event) }
            }
            vlcPlayer = player
            attachVlcEqualizer(appCtx, player)

            _playerState.update {
                it.copy(
                    isUsingLibVlc = true,
                    activeDecoderLabel = "LibVLC (SW)",
                    showLibVlcDownloadDialog = false,
                    playbackErrorTitle = null,
                    playbackErrorDetails = null,
                    codecDiagnosticLog = null,
                    isLoading = true
                )
            }

            ensureAudioNotificationHelper(appCtx)
            startPositionTracking()
            loadVlcTrack(appCtx, idx, preservePositionMs = pos)
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun initializePlayer(
        context: Context,
        uri: Uri,
        preservePositionMs: Long? = null,
        preserveTrackIndex: Int? = null,
        forceSoftwareFallback: Boolean = false
    ) {
        appContext = context.applicationContext
        val prefMode = runCatching {
            com.techflyers.compose.file.explorer.screen.preferences.constant.VideoDecoderMode.fromOrdinal(
                globalClass.preferencesManager.videoDecoderMode
            )
        }.getOrDefault(com.techflyers.compose.file.explorer.screen.preferences.constant.VideoDecoderMode.AUTO)
        preferSoftwareAudioDecoding = forceSoftwareFallback ||
            prefMode == com.techflyers.compose.file.explorer.screen.preferences.constant.VideoDecoderMode.SOFTWARE

        withContext(Dispatchers.Main) {
            releaseVlc()
            exoPlayer?.release()
            exoPlayer = null
            _playerState.update {
                it.copy(
                    isUsingLibVlc = false,
                    showLibVlcDownloadDialog = false,
                    activeDecoderLabel = if (preferSoftwareAudioDecoding) "Media3 (FFmpeg)" else "Media3 (HW)"
                )
            }

            val audioAttributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()

            val renderersFactory = com.techflyers.compose.file.explorer.screen.viewer.media.SoftwareMediaRenderersFactory.create(
                context = context,
                preferSoftwareDecoding = preferSoftwareAudioDecoding
            )

            val extractorsFactory = com.techflyers.compose.file.explorer.screen.viewer.media.PrismExtractorsFactory()

            val trackSelector = DefaultTrackSelector(context).apply {
                setParameters(
                    buildUponParameters()
                        .setExceedRendererCapabilitiesIfNecessary(true)
                        .setExceedAudioConstraintsIfNecessary(true)
                )
            }

            exoPlayer = ExoPlayer.Builder(context, renderersFactory)
                .setMediaSourceFactory(DefaultMediaSourceFactory(context, extractorsFactory))
                .setTrackSelector(trackSelector)
                .setAudioAttributes(audioAttributes, true)
                // Keep the CPU running with the screen off; the foreground service keeps the process alive.
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .build().apply {
                repeatMode = _playerState.value.repeatMode
                // Add all playlist items (or just the single uri)
                val uris = playlist.ifEmpty { listOf(uri) }
                val mediaItems = uris.map { itemUri ->
                    MediaItem.Builder().setUri(itemUri).build()
                }
                setMediaItems(mediaItems)

                // Start from the item matching the originally-opened URI or preserved index
                val startIndex = preserveTrackIndex
                    ?: uris.indexOfFirst { it == uri }.coerceAtLeast(0)
                seekTo(startIndex, preservePositionMs ?: 0L)

                prepare()
                playWhenReady = true

                addListener(object : Player.Listener {
                    override fun onAudioSessionIdChanged(audioSessionId: Int) {
                        handleAudioSessionIdChanged(context, audioSessionId)
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        _playerState.update {
                            it.copy(isPlaying = isPlaying)
                        }
                        updateNotification()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        _playerState.update {
                            it.copy(
                                isLoading = playbackState == Player.STATE_BUFFERING
                            )
                        }

                        if (playbackState == Player.STATE_READY) {
                            _playerState.update {
                                it.copy(
                                    duration = duration.takeIf { d -> d isNot TIME_UNSET } ?: 0L
                                )
                            }
                        }
                    }

                    override fun onTracksChanged(tracks: Tracks) {
                        val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                        if (audioGroups.isNotEmpty() && audioGroups.none { it.isSupported }) {
                            val curIdx = exoPlayer?.currentMediaItemIndex ?: 0
                            val ctx = appContext
                            if (!preferSoftwareAudioDecoding && ctx != null && softwareFallbackRetriedForIndex != curIdx) {
                                val policy = globalClass.preferencesManager.libVlcFallbackPolicy
                                if (policy == 1 && VlcEngine.isInstalled(ctx)) {
                                    softwareFallbackRetriedForIndex = curIdx
                                    switchToLibVlc(ctx, preservePositionMs = 0L, preserveTrackIndex = curIdx)
                                    return
                                }
                                softwareFallbackRetriedForIndex = curIdx
                                CoroutineScope(Dispatchers.Main).launch {
                                    initializePlayer(
                                        context = ctx,
                                        uri = uri,
                                        preservePositionMs = 0L,
                                        preserveTrackIndex = curIdx,
                                        forceSoftwareFallback = true
                                    )
                                }
                                return
                            }
                            val fmt = audioGroups.first().getTrackFormat(0)
                            val codecDesc = com.techflyers.compose.file.explorer.screen.viewer.video.VideoPlayerInstance.describeCodecName(
                                fmt.sampleMimeType,
                                fmt.codecs
                            )
                            val policy = globalClass.preferencesManager.libVlcFallbackPolicy
                            if (ctx != null && policy == 1 && VlcEngine.isInstalled(ctx)) {
                                switchToLibVlc(ctx, preservePositionMs = 0L, preserveTrackIndex = curIdx)
                                return
                            }
                            _playerState.update {
                                it.copy(
                                    isLoading = false,
                                    hwDecoderFailed = true,
                                    libVlcHwErrorReason = "Unsupported audio codec ($codecDesc)",
                                    playbackErrorTitle = "Unsupported Audio Codec",
                                    playbackErrorDetails = "This audio stream uses $codecDesc, which is not supported by your device's audio decoders.",
                                    codecDiagnosticLog = com.techflyers.compose.file.explorer.screen.viewer.video.VideoPlayerInstance.formatTrackFormatDiagnostic(fmt, false)
                                )
                            }
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        val curIdx = exoPlayer?.currentMediaItemIndex ?: 0
                        val curPos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
                        val ctx = appContext
                        val isDecoderFailure = error.errorCode in setOf(
                            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                            PlaybackException.ERROR_CODE_DECODING_FAILED,
                            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
                        )
                        if (isDecoderFailure && !preferSoftwareAudioDecoding && ctx != null && softwareFallbackRetriedForIndex != curIdx) {
                            val policy = globalClass.preferencesManager.libVlcFallbackPolicy
                            if (policy == 1 && VlcEngine.isInstalled(ctx)) {
                                softwareFallbackRetriedForIndex = curIdx
                                switchToLibVlc(ctx, preservePositionMs = curPos, preserveTrackIndex = curIdx)
                                return
                            }
                            softwareFallbackRetriedForIndex = curIdx
                            CoroutineScope(Dispatchers.Main).launch {
                                initializePlayer(
                                    context = ctx,
                                    uri = uri,
                                    preservePositionMs = curPos,
                                    preserveTrackIndex = curIdx,
                                    forceSoftwareFallback = true
                                )
                            }
                            return
                        }
                        if (isDecoderFailure && ctx != null && globalClass.preferencesManager.libVlcFallbackPolicy == 1 && VlcEngine.isInstalled(ctx)) {
                            switchToLibVlc(ctx, preservePositionMs = curPos, preserveTrackIndex = curIdx)
                            return
                        }
                        _playerState.update {
                            it.copy(
                                isLoading = false,
                                isPlaying = false,
                                hwDecoderFailed = isDecoderFailure,
                                libVlcHwErrorReason = if (isDecoderFailure) {
                                    "${error.errorCodeName}: ${error.cause?.message ?: error.message.orEmpty()}"
                                } else null,
                                playbackErrorTitle = "Audio Playback Error (${error.errorCodeName})",
                                playbackErrorDetails = error.cause?.message ?: error.message ?: "Unable to play this audio file.",
                                codecDiagnosticLog = "Error Code: ${error.errorCodeName} (${error.errorCode})\n${error.cause?.message ?: error.message ?: ""}"
                            )
                        }
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        val player = exoPlayer ?: return
                        val currentIndex = player.currentMediaItemIndex
                        val currentUri = mediaItem?.localConfiguration?.uri ?: uris.getOrNull(currentIndex) ?: uri
                        _playerState.update {
                            it.copy(
                                currentTrackIndex = currentIndex,
                                totalTracks = player.mediaItemCount,
                                currentPosition = 0L,
                                duration = player.duration.takeIf { d -> d isNot TIME_UNSET } ?: 0L,
                                hwDecoderFailed = false,
                                playbackErrorTitle = null,
                                playbackErrorDetails = null,
                                codecDiagnosticLog = null
                            )
                        }
                        updateNotification()
                        CoroutineScope(Dispatchers.IO).launch {
                            extractMetadata(context, currentUri)
                        }
                        archiveSession?.let { session ->
                            ArchiveMediaQueueManager.prefetchWindow(session, currentIndex, windowSize = 2)
                        }
                    }

                    override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) {
                        val title = mediaMetadata.title?.toString()
                        val artist = mediaMetadata.artist?.toString()
                        val album = mediaMetadata.albumTitle?.toString()
                        val artworkData = mediaMetadata.artworkData
                        if (!title.isNullOrBlank()) {
                            val art = artworkData?.let { data ->
                                runCatching { BitmapFactory.decodeByteArray(data, 0, data.size) }.getOrNull()
                            }
                            _metadata.update { current ->
                                current.copy(
                                    title = title,
                                    artist = artist ?: current.artist,
                                    album = album ?: current.album,
                                    albumArt = art ?: current.albumArt
                                )
                            }
                            art?.let { bitmap ->
                                val colorScheme = extractColorsFromBitmap(bitmap, defaultColorScheme)
                                _colorScheme.value = colorScheme
                            }
                            updateNotification()
                        }
                    }
                })
            }

            val initialSessionId = exoPlayer?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET
            if (initialSessionId != C.AUDIO_SESSION_ID_UNSET) {
                handleAudioSessionIdChanged(context, initialSessionId)
            }
        }

        ensureAudioNotificationHelper(context)

        extractMetadata(context, uri)
        startPositionTracking()
        updateNotification()
    }

    private fun ensureAudioNotificationHelper(context: Context) {
        if (mediaNotificationHelper != null) return
        mediaNotificationHelper = MediaNotificationHelper(
            context = context,
            sessionTag = "PrismAudio",
            notificationId = 1001,
            targetActivityClass = AudioPlayerActivity::class.java,
            initialUri = uri,
            instanceId = id,
            onPlayPause = { playPause() },
            onNext = { skipNext() },
            onPrevious = { skipPrevious() },
            onSeekTo = { pos -> seekTo(pos) },
            onStop = {
                exoPlayer?.stop()
                vlcPlayer?.stop()
                _playerState.update { it.copy(isPlaying = false) }
            }
        )
    }

    fun setDefaultColorScheme(colorScheme: AudioPlayerColorScheme) {
        defaultColorScheme = colorScheme
        _colorScheme.value = colorScheme
    }

    private suspend fun extractMetadata(context: Context, uri: Uri) {
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                val filePath = resolveLocalPath(context, uri)
                if (!filePath.isNullOrEmpty() && File(filePath).exists()) {
                    retriever.setDataSource(filePath)
                } else if (uri.scheme == "file") {
                    val p = uri.path
                    if (p != null) retriever.setDataSource(p) else retriever.setDataSource(context, uri)
                } else if (uri.scheme == "content") {
                    try {
                        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                            retriever.setDataSource(pfd.fileDescriptor)
                        } ?: retriever.setDataSource(context, uri)
                    } catch (_: Exception) {
                        retriever.setDataSource(context, uri)
                    }
                } else {
                    retriever.setDataSource(context, uri)
                }

                val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() }
                    ?: getFallbackTitle(uri)
                val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: ""
                val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    ?: ""
                val durationStr =
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                val duration = durationStr?.toLongOrNull() ?: 0L

                // Extract album art
                val albumArtData = retriever.embeddedPicture
                val albumArt = albumArtData?.let { data ->
                    runCatching { BitmapFactory.decodeByteArray(data, 0, data.size) }.getOrNull()
                }

                val metadata = AudioMetadata(
                    title = title,
                    artist = artist,
                    album = album,
                    duration = duration,
                    albumArt = albumArt
                )

                _metadata.value = metadata

                // Extract colors from album art if available, otherwise revert to default
                if (albumArt != null) {
                    val colorScheme = extractColorsFromBitmap(albumArt, defaultColorScheme)
                    _colorScheme.value = colorScheme
                } else {
                    _colorScheme.value = defaultColorScheme
                }
            } catch (e: Exception) {
                logger.logError(e)
                var title = getFallbackTitle(uri)
                var artist = ""
                var album = ""
                var duration = 0L
                if (VlcEngine.isInstalled(context)) {
                    VlcMediaSourceHelper.parseDurationAndMetadata(context, uri) { vTitle, vArtist, vAlbum, vDur ->
                        if (!vTitle.isNullOrBlank()) title = vTitle
                        if (!vArtist.isNullOrBlank()) artist = vArtist
                        if (!vAlbum.isNullOrBlank()) album = vAlbum
                        if (vDur > 0L) duration = vDur
                    }
                }
                _metadata.value = AudioMetadata(
                    title = title,
                    artist = artist,
                    album = album,
                    duration = duration
                )
                _colorScheme.value = defaultColorScheme
            } finally {
                runCatching { retriever.release() }
                withContext(Dispatchers.Main) {
                    updateNotification()
                }
            }
        }
    }

    private fun getFallbackTitle(uri: Uri): String {
        val rawName = if (uri.scheme == "file") {
            uri.path?.let { File(it).name }
        } else {
            uri.lastPathSegment
        }
        val decoded = rawName?.let { Uri.decode(it) } ?: globalClass.getString(R.string.unknown_title)
        return decoded.substringBeforeLast('.').ifBlank { decoded }
    }

    private fun resolveLocalPath(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.path
        }
        if (uri.scheme == "content") {
            try {
                context.contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { cursor ->
                    val pathIndex = cursor.getColumnIndex("_data")
                    if (pathIndex >= 0 && cursor.moveToFirst()) {
                        val path = cursor.getString(pathIndex)
                        if (!path.isNullOrEmpty() && File(path).exists()) {
                            return path
                        }
                    }
                }
            } catch (_: Exception) {}

            val uriPath = uri.path ?: return null
            val externalStorage = android.os.Environment.getExternalStorageDirectory().absolutePath
            val prefixMappings = listOf(
                "/storage_root/" to "",
                "/root_path/" to "",
                "/package_root/" to externalStorage,
                "/external_files_path/" to externalStorage,
                "/external-path/" to externalStorage,
                "/files/" to externalStorage,
                "/storage/" to "/storage"
            )
            for ((prefix, basePath) in prefixMappings) {
                val idx = uriPath.indexOf(prefix)
                if (idx >= 0) {
                    val relativePart = uriPath.substring(idx + prefix.length)
                    val candidate = if (basePath.isEmpty()) {
                        if (relativePart.startsWith("/")) relativePart else "/$relativePart"
                    } else {
                        "$basePath/$relativePart"
                    }
                    if (File(candidate).exists()) {
                        return candidate
                    }
                }
            }
        }
        return null
    }

    private fun startPositionTracking() {
        positionTrackingJob?.cancel()
        positionTrackingJob = CoroutineScope(Dispatchers.Main).launch {
            while (true) {
                if (_playerState.value.isUsingLibVlc) {
                    vlcPlayer?.let { vlc ->
                        _playerState.update {
                            it.copy(
                                currentPosition = vlc.time.coerceAtLeast(0L),
                                duration = vlc.length.coerceAtLeast(0L),
                                isPlaying = vlc.isPlaying
                            )
                        }
                    }
                } else {
                    exoPlayer?.let { player ->
                        _playerState.update {
                            it.copy(
                                currentPosition = player.currentPosition,
                                duration = player.duration.takeIf { d -> d isNot TIME_UNSET } ?: 0L
                            )
                        }
                    }
                }
                delay(100)
            }
        }
    }

    fun playPause() {
        if (_playerState.value.isUsingLibVlc) {
            val vlc = vlcPlayer ?: return
            if (vlc.isPlaying) {
                vlc.pause()
                _playerState.update { it.copy(isPlaying = false) }
            } else {
                appContext?.let { acquireVlcAudioFocusAndWakeLock(it) }
                if (vlc.playerState == IMedia.State.Ended || vlc.playerState == IMedia.State.Stopped) {
                    loadVlcTrack(appContext ?: return, vlcTrackIndex, preservePositionMs = 0L)
                } else {
                    vlc.play()
                }
                _playerState.update { it.copy(isPlaying = true) }
            }
            updateNotification()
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
            vlcPlayer?.let { vlc ->
                vlc.time = position.coerceAtLeast(0L)
                _playerState.update { it.copy(currentPosition = position.coerceAtLeast(0L)) }
                updateNotification()
            }
            return
        }
        exoPlayer?.seekTo(position)
    }

    fun skipNext() {
        if (_playerState.value.isUsingLibVlc) {
            val ctx = appContext ?: return
            val uris = playlist.ifEmpty { listOf(uri) }
            val nextIdx = if (_playerState.value.isShuffleEnabled && uris.size > 1) {
                (uris.indices.filter { it != vlcTrackIndex }.randomOrNull()) ?: 0
            } else if (vlcTrackIndex + 1 < uris.size) {
                vlcTrackIndex + 1
            } else if (_playerState.value.repeatMode == Player.REPEAT_MODE_ALL) {
                0
            } else return
            loadVlcTrack(ctx, nextIdx, preservePositionMs = 0L)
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

    fun skipPrevious() {
        if (_playerState.value.isUsingLibVlc) {
            val ctx = appContext ?: return
            val uris = playlist.ifEmpty { listOf(uri) }
            val prevIdx = if (vlcTrackIndex - 1 >= 0) {
                vlcTrackIndex - 1
            } else if (_playerState.value.repeatMode == Player.REPEAT_MODE_ALL && uris.isNotEmpty()) {
                uris.lastIndex
            } else return
            loadVlcTrack(ctx, prevIdx, preservePositionMs = 0L)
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

    /**
     * Jump directly to a specific track index in the playlist.
     */
    fun seekToTrack(index: Int) {
        archiveSession?.let { session ->
            ArchiveMediaQueueManager.prefetchWindow(session, index, windowSize = 2)
        }
        if (_playerState.value.isUsingLibVlc) {
            appContext?.let { loadVlcTrack(it, index, preservePositionMs = 0L) }
            return
        }
        exoPlayer?.let { player ->
            player.seekTo(index, 0)
            player.play()
        }
    }

    /**
     * Remove an item from the playlist queue and advance playback if necessary.
     */
    fun removePlaylistItem(index: Int): List<Uri> {
        if (_playerState.value.isUsingLibVlc) {
            val remaining = playlist.toMutableList()
            if (index !in remaining.indices) return playlist
            remaining.removeAt(index)
            playlist = remaining
            val newIndex = vlcTrackIndex.coerceAtMost((remaining.size - 1).coerceAtLeast(0))
            vlcTrackIndex = newIndex
            _playerState.update { state ->
                state.copy(
                    currentTrackIndex = newIndex,
                    totalTracks = remaining.size
                )
            }
            return remaining
        }
        val player = exoPlayer ?: return playlist
        if (index !in 0 until player.mediaItemCount) return playlist

        player.removeMediaItem(index)
        val remaining = List(player.mediaItemCount) { itemIndex ->
            player.getMediaItemAt(itemIndex).localConfiguration?.uri ?: uri
        }
        playlist = remaining
        val newIndex = player.currentMediaItemIndex.coerceAtMost((remaining.size - 1).coerceAtLeast(0))
        _playerState.update { state ->
            state.copy(
                currentTrackIndex = newIndex,
                totalTracks = remaining.size
            )
        }
        return remaining
    }

    fun setPlaybackSpeed(speed: Float) {
        if (_playerState.value.isUsingLibVlc) {
            vlcPlayer?.rate = speed
        }
        exoPlayer?.setPlaybackSpeed(speed)
        _playerState.update { it.copy(playbackSpeed = speed) }
    }

    fun toggleRepeatMode() {
        val newMode = when (_playerState.value.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        exoPlayer?.repeatMode = newMode
        _playerState.update { it.copy(repeatMode = newMode) }
    }

    fun setVolume(volume: Float) {
        vlcVolumeLevel = volume.coerceIn(0f, 1f)
        if (_playerState.value.isUsingLibVlc) {
            vlcPlayer?.volume = (vlcVolumeLevel * 100f).toInt()
        }
        exoPlayer?.volume = volume
        _playerState.update { it.copy(volume = volume) }
    }

    fun toggleEqualizer() {
        _isEqualizerVisible.value = !_isEqualizerVisible.value
    }

    fun toggleVolume() {
        _isVolumeVisible.value = !_isVolumeVisible.value
    }

    fun toggleSleepTimerPanel() {
        _isSleepTimerVisible.value = !_isSleepTimerVisible.value
    }

    fun toggleShuffle() {
        val newState = !_playerState.value.isShuffleEnabled
        exoPlayer?.shuffleModeEnabled = newState
        _playerState.update { it.copy(isShuffleEnabled = newState) }
    }

    fun startSleepTimer(durationMs: Long) {
        sleepTimerJob?.cancel()
        _playerState.update { it.copy(sleepTimerRemainingMs = durationMs) }
        sleepTimerJob = CoroutineScope(Dispatchers.Main).launch {
            var remaining = durationMs
            while (remaining > 0) {
                delay(1000L)
                remaining -= 1000L
                _playerState.update { it.copy(sleepTimerRemainingMs = remaining.coerceAtLeast(0L)) }
            }
            // Timer expired — pause playback
            exoPlayer?.pause()
            vlcPlayer?.pause()
            _playerState.update { it.copy(sleepTimerRemainingMs = 0L) }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _playerState.update { it.copy(sleepTimerRemainingMs = 0L) }
    }

    private fun updateNotification() {
        val state = _playerState.value
        val posMs: Long
        val durMs: Long
        if (state.isUsingLibVlc) {
            val vlc = vlcPlayer ?: return
            posMs = vlc.time.coerceAtLeast(0L)
            durMs = vlc.length.coerceAtLeast(0L)
        } else {
            val player = exoPlayer ?: return
            posMs = player.currentPosition
            durMs = player.duration.takeIf { it isNot TIME_UNSET } ?: 0L
        }
        val meta = _metadata.value
        val title = meta.title.ifEmpty {
            val curUri = playlist.getOrNull(state.currentTrackIndex) ?: uri
            curUri.lastPathSegment ?: "Audio Track"
        }
        val hasPrev = playlist.size > 1 && (state.currentTrackIndex > 0 || state.repeatMode != Player.REPEAT_MODE_OFF)
        val hasNext = playlist.size > 1 && (state.currentTrackIndex < playlist.lastIndex || state.repeatMode != Player.REPEAT_MODE_OFF)

        mediaNotificationHelper?.update(
            title = title,
            artist = meta.artist.ifEmpty { null },
            album = meta.album.ifEmpty { null },
            albumArt = meta.albumArt,
            isPlaying = state.isPlaying,
            hasPrevious = hasPrev,
            hasNext = hasNext,
            positionMs = posMs,
            durationMs = durMs
        )
    }

    private fun handleAudioSessionIdChanged(context: Context, newSessionId: Int) {
        if (newSessionId == activeAudioSessionId) return
        if (activeAudioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            notifyAudioSessionClosed(context, activeAudioSessionId)
        }
        activeAudioSessionId = newSessionId
        if (activeAudioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            notifyAudioSessionOpened(context, activeAudioSessionId)
        }
        attachEqualizer(context, newSessionId)
    }

    private fun attachEqualizer(context: Context, sessionId: Int) {
        equalizer?.release()
        equalizer = null
        _equalizerBands.value = emptyList()
        if (sessionId == C.AUDIO_SESSION_ID_UNSET) return
        val eq = try {
            Equalizer(0, sessionId)
        } catch (e: Exception) {
            logger.logError(e) // some devices or outputs don't offer an equalizer effect
            return
        }
        val saved = eqPrefs(context).getString(EQ_LEVELS_KEY, null)?.split(',')?.mapNotNull { it.toIntOrNull() }
        val (min, max) = eq.bandLevelRange.let { it[0].toInt() to it[1].toInt() }
        _equalizerBands.value = (0 until eq.numberOfBands).map { band ->
            val level = saved?.getOrNull(band)?.takeIf { saved.size == eq.numberOfBands.toInt() }?.coerceIn(min, max) ?: 0
            eq.setBandLevel(band.toShort(), level.toShort())
            EqualizerBand(centerHz = eq.getCenterFreq(band.toShort()) / 1000, levelMb = level, minMb = min, maxMb = max)
        }
        eq.enabled = true
        equalizer = eq
    }

    private fun attachVlcEqualizer(context: Context, player: VlcMediaPlayer) {
        val eq = runCatching { VlcMediaPlayer.Equalizer.create() }.getOrNull() ?: return
        vlcEqualizer = eq
        val bandCount = runCatching { VlcMediaPlayer.Equalizer.getBandCount() }.getOrDefault(10)
        val saved = eqPrefs(context).getString(VLC_EQ_LEVELS_KEY, null)?.split(',')?.mapNotNull { it.toIntOrNull() }
        val bands = (0 until bandCount).map { band ->
            val levelMb = saved?.getOrNull(band)?.coerceIn(-2000, 2000) ?: 0
            eq.setAmp(band, levelMb / 100f)
            val freqHz = runCatching { VlcMediaPlayer.Equalizer.getBandFrequency(band).toInt() }.getOrDefault(60)
            EqualizerBand(centerHz = freqHz, levelMb = levelMb, minMb = -2000, maxMb = 2000)
        }
        _equalizerBands.value = bands
        player.setEqualizer(eq)
    }

    private fun loadVlcTrack(context: Context, index: Int, preservePositionMs: Long) {
        val lib = libVlc ?: return
        val player = vlcPlayer ?: return
        val uris = playlist.ifEmpty { listOf(uri) }
        val safeIdx = index.coerceIn(0, uris.lastIndex)
        val trackUri = uris[safeIdx]
        vlcTrackIndex = safeIdx
        pendingVlcSeekMs = preservePositionMs.coerceAtLeast(0L)

        runCatching { player.stop() }
        vlcOpenedMedia?.close()
        vlcOpenedMedia = null

        val opened = VlcMediaSourceHelper.openMedia(context, lib, trackUri, forceSoftwareDecoding = true)
        if (opened == null) {
            _playerState.update {
                it.copy(
                    isLoading = false,
                    isPlaying = false,
                    playbackErrorTitle = "File Access Error",
                    playbackErrorDetails = "LibVLC could not open this audio URI."
                )
            }
            return
        }
        vlcOpenedMedia = opened
        player.media = opened.media

        _playerState.update {
            it.copy(
                currentTrackIndex = safeIdx,
                totalTracks = uris.size,
                currentPosition = 0L,
                isLoading = true,
                playbackErrorTitle = null,
                playbackErrorDetails = null
            )
        }
        acquireVlcAudioFocusAndWakeLock(context)
        player.play()
        CoroutineScope(Dispatchers.IO).launch {
            extractMetadata(context, trackUri)
        }
        archiveSession?.let { session ->
            ArchiveMediaQueueManager.prefetchWindow(session, safeIdx, windowSize = 2)
        }
        updateNotification()
    }

    private fun handleVlcEvent(event: VlcMediaPlayer.Event) {
        when (event.type) {
            VlcMediaPlayer.Event.Opening,
            VlcMediaPlayer.Event.Buffering -> {
                _playerState.update { it.copy(isLoading = event.buffering < 100f) }
            }

            VlcMediaPlayer.Event.Playing -> {
                val pending = pendingVlcSeekMs
                if (pending > 0L) {
                    pendingVlcSeekMs = 0L
                    vlcPlayer?.time = pending
                }
                vlcPlayer?.rate = _playerState.value.playbackSpeed
                _playerState.update { it.copy(isLoading = false, isPlaying = true) }
                updateNotification()
            }

            VlcMediaPlayer.Event.Paused -> {
                _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                updateNotification()
            }

            VlcMediaPlayer.Event.LengthChanged -> {
                _playerState.update { it.copy(duration = event.lengthChanged.coerceAtLeast(0L)) }
                updateNotification()
            }

            VlcMediaPlayer.Event.TimeChanged -> {
                _playerState.update { it.copy(currentPosition = event.timeChanged.coerceAtLeast(0L)) }
            }

            VlcMediaPlayer.Event.EndReached -> {
                _playerState.update { it.copy(isPlaying = false) }
                when (_playerState.value.repeatMode) {
                    Player.REPEAT_MODE_ONE -> {
                        appContext?.let { loadVlcTrack(it, vlcTrackIndex, preservePositionMs = 0L) }
                    }
                    else -> {
                        val uris = playlist.ifEmpty { listOf(uri) }
                        if (vlcTrackIndex + 1 < uris.size || _playerState.value.repeatMode == Player.REPEAT_MODE_ALL) {
                            skipNext()
                        } else {
                            releaseVlcAudioFocusAndWakeLock()
                            updateNotification()
                        }
                    }
                }
            }

            VlcMediaPlayer.Event.EncounteredError -> {
                releaseVlcAudioFocusAndWakeLock()
                _playerState.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = false,
                        playbackErrorTitle = "LibVLC Playback Error",
                        playbackErrorDetails = "LibVLC could not decode this audio stream.",
                        codecDiagnosticLog = "Decoder: LibVLC ${com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcEngineManifest.VERSION}\nURI: ${playlist.getOrNull(vlcTrackIndex) ?: uri}"
                    )
                }
            }
        }
    }

    private fun acquireVlcAudioFocusAndWakeLock(context: Context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && vlcAudioFocusRequest == null) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AndroidAudioAttributes.Builder()
                        .setUsage(AndroidAudioAttributes.USAGE_MEDIA)
                        .setContentType(AndroidAudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .build()
            vlcAudioFocusRequest = req
            am.requestAudioFocus(req)
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null && vlcWakeLock == null) {
            vlcWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Prism:LibVlcAudioWakeLock").apply {
                setReferenceCounted(false)
                acquire(3 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseVlcAudioFocusAndWakeLock() {
        appContext?.let { ctx ->
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vlcAudioFocusRequest?.let { req -> am?.abandonAudioFocusRequest(req) }
            }
            vlcAudioFocusRequest = null
        }
        vlcWakeLock?.let { wl ->
            runCatching { if (wl.isHeld) wl.release() }
        }
        vlcWakeLock = null
    }

    private fun releaseVlc() {
        releaseVlcAudioFocusAndWakeLock()
        vlcEqualizer = null
        vlcPlayer?.let { player ->
            runCatching { player.setEventListener(null) }
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        vlcPlayer = null
        vlcOpenedMedia?.close()
        vlcOpenedMedia = null
        libVlc?.let { runCatching { it.release() } }
        libVlc = null
    }

    fun setEqualizerBand(index: Int, levelMb: Int) {
        val bands = _equalizerBands.value
        val band = bands.getOrNull(index) ?: return
        val level = levelMb.coerceIn(band.minMb, band.maxMb)
        if (_playerState.value.isUsingLibVlc) {
            val vlcEq = vlcEqualizer ?: return
            vlcEq.setAmp(index, level / 100f)
            vlcPlayer?.setEqualizer(vlcEq)
            val updated = bands.mapIndexed { i, b -> if (i == index) b.copy(levelMb = level) else b }
            _equalizerBands.value = updated
            appContext?.let { eqPrefs(it).edit().putString(VLC_EQ_LEVELS_KEY, updated.joinToString(",") { b -> "${b.levelMb}" }).apply() }
            return
        }
        val eq = equalizer ?: return
        runCatching { eq.setBandLevel(index.toShort(), level.toShort()) }.onFailure { logger.logError(it) }
        val updated = bands.mapIndexed { i, b -> if (i == index) b.copy(levelMb = level) else b }
        _equalizerBands.value = updated
        appContext?.let { eqPrefs(it).edit().putString(EQ_LEVELS_KEY, updated.joinToString(",") { b -> "${b.levelMb}" }).apply() }
    }

    fun resetEqualizer() = _equalizerBands.value.indices.forEach { setEqualizerBand(it, 0) }

    private fun eqPrefs(context: Context) = context.getSharedPreferences("audio_equalizer", Context.MODE_PRIVATE)

    private fun notifyAudioSessionOpened(context: Context, sessionId: Int) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET) return
        try {
            val openIntent = Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            }
            context.sendBroadcast(openIntent)
        } catch (e: Exception) {
            logger.logError(e)
        }
    }

    private fun notifyAudioSessionClosed(context: Context, sessionId: Int) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET) return
        try {
            val closeIntent = Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
            }
            context.sendBroadcast(closeIntent)
        } catch (e: Exception) {
            logger.logError(e)
        }
    }

    fun openSystemEqualizer(context: Context) {
        val sessionId = if (activeAudioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            activeAudioSessionId
        } else {
            exoPlayer?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET
        }

        val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
            if (sessionId != C.AUDIO_SESSION_ID_UNSET) {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
            }
            putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
            putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        }

        val activity = context.findActivity()
        val targetContext = activity ?: context
        if (targetContext !is Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        try {
            targetContext.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            try {
                val soundSettingsIntent = Intent(Settings.ACTION_SOUND_SETTINGS).apply {
                    if (targetContext !is Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                targetContext.startActivity(soundSettingsIntent)
                Toast.makeText(
                    targetContext,
                    targetContext.getString(R.string.no_direct_equalizer_opening_sound_settings),
                    Toast.LENGTH_SHORT
                ).show()
            } catch (_: Exception) {
                Toast.makeText(
                    targetContext,
                    targetContext.getString(R.string.no_equalizer_found),
                    Toast.LENGTH_SHORT
                ).show()
            }
        } catch (e: Exception) {
            logger.logError(e)
            Toast.makeText(
                targetContext,
                targetContext.getString(R.string.no_equalizer_found),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun getAudioSessionId(): Int {
        return if (activeAudioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            activeAudioSessionId
        } else {
            exoPlayer?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET
        }
    }

    override fun onClose() {
        releaseVlc()
        if (activeAudioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            appContext?.let { ctx ->
                notifyAudioSessionClosed(ctx, activeAudioSessionId)
            }
            activeAudioSessionId = C.AUDIO_SESSION_ID_UNSET
        }
        equalizer?.release()
        equalizer = null
        appContext = null
        positionTrackingJob?.cancel()
        sleepTimerJob?.cancel()
        mediaNotificationHelper?.release()
        mediaNotificationHelper = null
        exoPlayer?.release()
        exoPlayer = null
    }
}

/** One equalizer band: centre frequency in Hz and gain in millibels (100 mB = 1 dB). */
data class EqualizerBand(val centerHz: Int, val levelMb: Int, val minMb: Int, val maxMb: Int)

private const val EQ_LEVELS_KEY = "band_levels_mb"
private const val VLC_EQ_LEVELS_KEY = "vlc_band_levels_mb"
