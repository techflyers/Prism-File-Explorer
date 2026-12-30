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
import android.os.Looper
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
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.BuildConfig
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.isNot
import com.techflyers.compose.file.explorer.plugin.VlcPluginClient
import com.techflyers.compose.file.explorer.plugin.VlcPluginLauncher
import com.techflyers.prism.plugin.api.PluginServiceClient
import com.techflyers.prism.plugin.api.PluginVlcContract
import com.techflyers.compose.file.explorer.screen.preferences.constant.VideoDecoderMode
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.audio.model.AudioMetadata
import com.techflyers.compose.file.explorer.screen.viewer.audio.model.AudioPlayerColorScheme
import com.techflyers.compose.file.explorer.screen.viewer.audio.model.PlayerState
import com.techflyers.compose.file.explorer.screen.viewer.audio.ui.extractColorsFromBitmap
import com.techflyers.compose.file.explorer.screen.viewer.media.MediaNotificationHelper
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcEngine
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcMediaSourceHelper
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcPlaybackResources
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcSerialExecutor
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
import java.util.concurrent.atomic.AtomicLong

import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveMediaQueueManager
import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveMediaSession
import java.io.File

class AudioPlayerInstance(
    override val uri: Uri,
    override val id: String,
    var playlist: List<Uri> = listOf(),
    val archiveSession: ArchiveMediaSession? = null,
    val isFromMediaQueue: Boolean = false,
    val mediaQueueSize: Int = 1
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
    @Volatile
    private var libVlc: LibVLC? = null
    @Volatile
    private var vlcPlayer: VlcMediaPlayer? = null
    @Volatile
    private var vlcOpenedMedia: VlcMediaSourceHelper.OpenedMedia? = null
    @Volatile
    private var vlcEqualizer: VlcMediaPlayer.Equalizer? = null
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile
    private var isVlcPluginActive: Boolean = false
    private val vlcPluginClient = VlcPluginClient(
        onDisconnected = { reason -> handleVlcPluginDisconnected(reason) }
    )
    private val vlcResources = VlcPlaybackResources(
        wakeLockTag = "Prism:LibVlcAudioWakeLock",
        audioContentType = AndroidAudioAttributes.CONTENT_TYPE_MUSIC
    )
    private val vlcExecutor = VlcSerialExecutor("PrismVlcAudio")
    @Volatile
    private var vlcSessionId: Long = 0L
    @Volatile
    private var vlcLoadInProgress: Boolean = false
    @Volatile
    private var suppressStaleEndReached: Boolean = false
    private val vlcPlayCmdSeq = AtomicLong(0L)
    private val vlcCompletedPlayCmdSeq = AtomicLong(0L)
    @Volatile
    private var vlcTrackIndex: Int = 0
    @Volatile
    private var pendingVlcSeekMs: Long = 0L
    @Volatile
    private var lastVlcPositionMs: Long = 0L
    @Volatile
    private var lastVlcDurationMs: Long = 0L
    @Volatile
    private var vlcPlayingState: Boolean = false
    @Volatile
    private var vlcVolumeLevel: Float = 1f
    private var appContext: Context? = null
    private var activeAudioSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var positionTrackingJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var mediaNotificationHelper: MediaNotificationHelper? = null
    private var vlcFallbackRetriedForIndex: Int = -1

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
                    preserveTrackIndex = currentIdx
                )
            }
        }
    }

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
        val uris = playlist.ifEmpty { listOf(uri) }
        val curIdx = state.currentTrackIndex.coerceIn(0, uris.lastIndex)
        if (exoPlayer == null && !isVlcPluginActive && !state.isUsingLibVlc) {
            val targetIdx = if (completed && curIdx + 1 < uris.size) curIdx + 1 else curIdx
            val targetPos = if (completed && curIdx + 1 < uris.size) 0L else positionMs.coerceAtLeast(0L)
            CoroutineScope(Dispatchers.Main).launch {
                initializePlayer(
                    context = context,
                    uri = uris[targetIdx],
                    preservePositionMs = targetPos,
                    preserveTrackIndex = targetIdx,
                    bypassLibVlcPreference = true
                )
            }
            return
        }
        if (completed && curIdx + 1 < uris.size) {
            skipNext()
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
                    playbackErrorTitle = null,
                    showLibVlcDownloadDialog = true,
                    libVlcHwErrorReason = hwReason ?: it.libVlcHwErrorReason ?: it.playbackErrorDetails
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

    fun switchToMedia3(context: Context) {
        val currentIdx = _playerState.value.currentTrackIndex
        val pos = if (_playerState.value.isUsingLibVlc) lastVlcPositionMs else _playerState.value.currentPosition
        releaseVlcAsync(shutdownExecutor = false)
        CoroutineScope(Dispatchers.Main).launch {
            initializePlayer(
                context = context,
                uri = playlist.getOrNull(currentIdx) ?: uri,
                preservePositionMs = pos,
                preserveTrackIndex = currentIdx,
                bypassLibVlcPreference = true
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
            ?: if (_playerState.value.isUsingLibVlc) lastVlcPositionMs else _playerState.value.currentPosition

        // Precedence (even on github): trusted headless plugins/vlc > in-process VlcEngine > Activity fallback.
        if (VlcPluginClient.isHeadlessPluginAvailable(appCtx)) {
            startVlcPluginSwitch(appCtx, pos, idx)
            return
        }
        if (!hasInProcessVlc(appCtx)) {
            if (VlcPluginLauncher.isTrustedPluginAvailable(appCtx)) {
                exoPlayer?.pause()
                _playerState.update {
                    it.copy(
                        isPlaying = false,
                        isLoading = false,
                        playbackErrorTitle = null,
                        pendingVlcActivityFallback = true
                    )
                }
            } else {
                exoPlayer?.pause()
                _playerState.update {
                    it.copy(
                        playbackErrorTitle = null,
                        showLibVlcDownloadDialog = true
                    )
                }
            }
            return
        }
        startInProcessLibVlcSwitch(appCtx, pos, idx)
    }

    private fun startVlcPluginSwitch(appCtx: Context, pos: Long, idx: Int) {
        val startSwitch = {
            positionTrackingJob?.cancel()
            equalizer?.release()
            equalizer = null
            exoPlayer?.release()
            exoPlayer = null

            val uris = playlist.ifEmpty { listOf(uri) }
            val safeIdx = idx.coerceIn(0, uris.lastIndex)
            vlcTrackIndex = safeIdx
            lastVlcPositionMs = pos.coerceAtLeast(0L)
            lastVlcDurationMs = 0L
            vlcPlayingState = true
            suppressStaleEndReached = false
            isVlcPluginActive = true
            vlcPlayCmdSeq.set(0L)
            vlcCompletedPlayCmdSeq.set(0L)

            val sessionId = vlcExecutor.beginSession()
            vlcSessionId = sessionId

            _playerState.update {
                it.copy(
                    isUsingLibVlc = true,
                    isUsingVlcPlugin = true,
                    pendingVlcActivityFallback = false,
                    activeDecoderLabel = "LibVLC Plugin (SW)",
                    showLibVlcDownloadDialog = false,
                    playbackErrorTitle = null,
                    playbackErrorDetails = null,
                    codecDiagnosticLog = null,
                    isLoading = true,
                    isPlaying = true,
                    currentTrackIndex = safeIdx,
                    totalTracks = uris.size
                )
            }
            ensureAudioNotificationHelper(appCtx)

            vlcExecutor.stopPolling()
            vlcExecutor.launchLatestLoad { loadToken ->
                releaseActiveNativeVlcOnVlcThread()
                vlcPluginClient.release(appCtx)
                if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) {
                    return@launchLatestLoad
                }
                val bindResult = vlcPluginClient.connectAndStart(
                    context = appCtx,
                    audioOnly = true,
                    listener = createVlcPluginListener(sessionId)
                )
                if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) {
                    vlcPluginClient.release(appCtx)
                    return@launchLatestLoad
                }
                if (bindResult !is PluginServiceClient.BindResult.Ready) {
                    isVlcPluginActive = false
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
                vlcPluginClient.setVolume((vlcVolumeLevel * 100f).toInt())
                attachPluginEqualizer(appCtx)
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
        pos: Long,
        idx: Int
    ) {
        val startSwitch = {
            positionTrackingJob?.cancel()
            equalizer?.release()
            equalizer = null
            exoPlayer?.release()
            exoPlayer = null

            val uris = playlist.ifEmpty { listOf(uri) }
            val safeIdx = idx.coerceIn(0, uris.lastIndex)
            vlcTrackIndex = safeIdx
            lastVlcPositionMs = pos.coerceAtLeast(0L)
            lastVlcDurationMs = 0L
            vlcPlayingState = true
            suppressStaleEndReached = false
            isVlcPluginActive = false
            vlcPlayCmdSeq.set(0L)
            vlcCompletedPlayCmdSeq.set(0L)

            val sessionId = vlcExecutor.beginSession()
            vlcSessionId = sessionId

            _playerState.update {
                it.copy(
                    isUsingLibVlc = true,
                    isUsingVlcPlugin = false,
                    pendingVlcActivityFallback = false,
                    activeDecoderLabel = "LibVLC (SW)",
                    showLibVlcDownloadDialog = false,
                    playbackErrorTitle = null,
                    playbackErrorDetails = null,
                    codecDiagnosticLog = null,
                    isLoading = true,
                    isPlaying = true,
                    currentTrackIndex = safeIdx,
                    totalTracks = uris.size
                )
            }
            ensureAudioNotificationHelper(appCtx)

            val options = arrayListOf(
                "--no-video",
                "--audio-time-stretch"
            )
            vlcExecutor.launchLatestLoad { loadToken ->
                vlcPluginClient.release(appCtx)
                releaseActiveNativeVlcOnVlcThread()
                if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(loadToken)) {
                    return@launchLatestLoad
                }

                val created = VlcEngine.createLibVlc(appCtx, options)
                if (created == null) {
                    withContext(Dispatchers.Main) {
                        if (!vlcExecutor.isSessionCurrent(sessionId)) return@withContext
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
                    runCatching { created.release() }
                    return@launchLatestLoad
                }
                libVlc = created

                val player = VlcMediaPlayer(created).apply {
                    rate = _playerState.value.playbackSpeed
                    volume = (vlcVolumeLevel * 100f).toInt()
                    setEventListener { event -> handleVlcEvent(sessionId, this, event) }
                }
                vlcPlayer = player
                attachVlcEqualizer(appCtx, player)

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

    private fun createVlcPluginListener(expectedSessionId: Long): VlcPluginClient.Listener =
        object : VlcPluginClient.Listener {
            override fun onStateChanged(state: Int, positionMs: Long, durationMs: Long) {
                if (!vlcExecutor.isSessionCurrent(expectedSessionId) || !isVlcPluginActive) return
                if (positionMs >= 0L) lastVlcPositionMs = positionMs
                if (durationMs > 0L) lastVlcDurationMs = durationMs
                when (state) {
                    PluginVlcContract.STATE_OPENING,
                    PluginVlcContract.STATE_BUFFERING -> {
                        if (vlcPlayingState) {
                            _playerState.update { it.copy(isLoading = true) }
                        }
                    }
                    PluginVlcContract.STATE_PLAYING -> {
                        suppressStaleEndReached = false
                        if (vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()) {
                            vlcPlayingState = true
                            _playerState.update {
                                it.copy(
                                    isLoading = false,
                                    isPlaying = true,
                                    currentPosition = lastVlcPositionMs,
                                    duration = if (durationMs > 0L) durationMs else it.duration
                                )
                            }
                        } else {
                            _playerState.update { it.copy(isLoading = false) }
                        }
                        updateNotification()
                    }
                    PluginVlcContract.STATE_PAUSED -> {
                        if (vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()) {
                            vlcPlayingState = false
                            _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                        } else {
                            _playerState.update { it.copy(isLoading = false) }
                        }
                        updateNotification()
                    }
                    PluginVlcContract.STATE_STOPPED -> {
                        if (!suppressStaleEndReached && !vlcLoadInProgress && vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()) {
                            vlcPlayingState = false
                            _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                            updateNotification()
                        }
                    }
                    PluginVlcContract.STATE_ENDED,
                    PluginVlcContract.STATE_ERROR -> {
                        _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                    }
                }
            }

            override fun onPositionChanged(positionMs: Long, durationMs: Long, isPlaying: Boolean) {
                if (!vlcExecutor.isSessionCurrent(expectedSessionId) || !isVlcPluginActive || vlcLoadInProgress) return
                lastVlcPositionMs = positionMs.coerceAtLeast(0L)
                if (durationMs > 0L) lastVlcDurationMs = durationMs
                _playerState.update {
                    it.copy(
                        currentPosition = lastVlcPositionMs,
                        duration = if (durationMs > 0L) durationMs else it.duration,
                        isPlaying = if (vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()) isPlaying else it.isPlaying
                    )
                }
            }

            override fun onVideoSizeChanged(width: Int, height: Int) = Unit

            override fun onTracksChanged(
                audioTracks: List<VlcPluginClient.RemoteTrack>,
                spuTracks: List<VlcPluginClient.RemoteTrack>
            ) = Unit

            override fun onError(message: String) {
                if (!vlcExecutor.isSessionCurrent(expectedSessionId) || !isVlcPluginActive) return
                if (suppressStaleEndReached || vlcLoadInProgress) return
                vlcPlayingState = false
                releaseVlcAudioFocusAndWakeLock()
                _playerState.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = false,
                        playbackErrorTitle = "LibVLC Plugin Error",
                        playbackErrorDetails = message,
                        codecDiagnosticLog = "Decoder: LibVLC Plugin\nURI: ${playlist.getOrNull(vlcTrackIndex) ?: uri}"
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
                            appContext?.let { enqueueVlcTrackLoad(it, vlcTrackIndex, preservePositionMs = 0L) }
                        }
                        else -> {
                            val shouldPause = com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager
                                .shouldPauseAtEndOfQueueItem(
                                    isFromMediaQueue = isFromMediaQueue,
                                    queueSize = mediaQueueSize,
                                    autoplayEnabled = globalClass.preferencesManager.mediaQueueAutoplay
                                )
                            val uris = playlist.ifEmpty { listOf(uri) }
                            if (!shouldPause && (vlcTrackIndex + 1 < uris.size || _playerState.value.repeatMode == Player.REPEAT_MODE_ALL)) {
                                skipNext()
                            } else {
                                if (!shouldPause) {
                                    releaseVlcAudioFocusAndWakeLock()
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
        releaseVlcAudioFocusAndWakeLock()
        _playerState.update {
            it.copy(
                isPlaying = false,
                isLoading = false,
                playbackErrorTitle = "LibVLC Plugin Disconnected",
                playbackErrorDetails = "The companion LibVLC plugin stopped unexpectedly ($reason). Tap Retry to reconnect."
            )
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            mediaNotificationHelper?.cancelNotification()
        }
    }

    private fun attachPluginEqualizer(context: Context) {
        val saved = eqPrefs(context).getString(VLC_EQ_LEVELS_KEY, null)?.split(',')?.mapNotNull { it.toIntOrNull() }
        val bands = VLC_DEFAULT_EQ_FREQS_HZ.mapIndexed { idx, freqHz ->
            val levelMb = saved?.getOrNull(idx)?.coerceIn(-2000, 2000) ?: 0
            EqualizerBand(centerHz = freqHz, levelMb = levelMb, minMb = -2000, maxMb = 2000)
        }
        _equalizerBands.value = bands
        val dbLevels = FloatArray(bands.size) { bands[it].levelMb / 100f }
        vlcPluginClient.setEqualizerBands(dbLevels)
    }

    private suspend fun loadVlcPluginTrackOnVlcThread(
        context: Context,
        index: Int,
        preservePositionMs: Long,
        sessionId: Long,
        token: Long
    ) {
        if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(token) || !isVlcPluginActive) return
        val uris = playlist.ifEmpty { listOf(uri) }
        val safeIdx = index.coerceIn(0, uris.lastIndex)
        val trackUri = uris[safeIdx]
        vlcLoadInProgress = true
        try {
            vlcTrackIndex = safeIdx
            lastVlcPositionMs = preservePositionMs.coerceAtLeast(0L)
            lastVlcDurationMs = 0L
            _playerState.update {
                it.copy(
                    currentTrackIndex = safeIdx,
                    totalTracks = uris.size,
                    currentPosition = lastVlcPositionMs,
                    isLoading = true,
                    playbackErrorTitle = null,
                    playbackErrorDetails = null
                )
            }
            val ok = vlcPluginClient.loadMedia(
                context = context,
                mediaUri = trackUri,
                startPositionMs = lastVlcPositionMs
            )
            if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(token)) return
            suppressStaleEndReached = false
            if (!ok) {
                vlcPlayingState = false
                _playerState.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = false,
                        playbackErrorTitle = "File Access Error",
                        playbackErrorDetails = "LibVLC plugin could not open this audio URI."
                    )
                }
                return
            }
            if (vlcPlayingState) {
                acquireVlcAudioFocusAndWakeLock(context)
            } else {
                vlcPluginClient.pause()
                _playerState.update { it.copy(isLoading = false, isPlaying = false) }
            }
            CoroutineScope(Dispatchers.IO).launch {
                extractMetadata(context, trackUri)
            }
            archiveSession?.let { session ->
                ArchiveMediaQueueManager.prefetchWindow(session, safeIdx, windowSize = 2)
            }
            withContext(Dispatchers.Main) { updateNotification() }
        } finally {
            vlcLoadInProgress = false
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun initializePlayer(
        context: Context,
        uri: Uri,
        preservePositionMs: Long? = null,
        preserveTrackIndex: Int? = null,
        bypassLibVlcPreference: Boolean = false
    ) {
        appContext = context.applicationContext
        val prefMode = runCatching {
            VideoDecoderMode.fromOrdinal(globalClass.preferencesManager.videoDecoderMode)
        }.getOrDefault(VideoDecoderMode.AUTO)

        if (!bypassLibVlcPreference && prefMode == VideoDecoderMode.LIBVLC) {
            if (hasAnyVlc(context)) {
                withContext(Dispatchers.Main) {
                    ensureAudioNotificationHelper(context)
                    extractMetadata(context, uri)
                }
                switchToLibVlc(context, preservePositionMs = preservePositionMs, preserveTrackIndex = preserveTrackIndex)
                return
            } else {
                withContext(Dispatchers.Main) {
                    ensureAudioNotificationHelper(context)
                    _playerState.update {
                        it.copy(
                            showLibVlcDownloadDialog = true,
                            libVlcHwErrorReason = "LibVLC mode is selected, but the LibVLC engine is not installed yet."
                        )
                    }
                }
                return
            }
        }

        withContext(Dispatchers.Main) {
            releaseVlcAsync(shutdownExecutor = false)
            exoPlayer?.release()
            exoPlayer = null
            vlcFallbackRetriedForIndex = -1
            _playerState.update {
                it.copy(
                    isUsingLibVlc = false,
                    isUsingVlcPlugin = false,
                    pendingVlcActivityFallback = false,
                    showLibVlcDownloadDialog = false,
                    activeDecoderLabel = "Media3 (HW)"
                )
            }

            val audioAttributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()

            val renderersFactory = DefaultRenderersFactory(context.applicationContext)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
                .setEnableDecoderFallback(true)
                .setEnableAudioTrackPlaybackParams(true)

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
                pauseAtEndOfMediaItems = com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager
                    .shouldPauseAtEndOfQueueItem(
                        isFromMediaQueue = isFromMediaQueue,
                        queueSize = mediaQueueSize,
                        autoplayEnabled = globalClass.preferencesManager.mediaQueueAutoplay
                    )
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
                            val fmt = audioGroups.first().getTrackFormat(0)
                            val codecDesc = com.techflyers.compose.file.explorer.screen.viewer.video.VideoPlayerInstance.describeCodecName(
                                fmt.sampleMimeType,
                                fmt.codecs
                            )
                            val reason = "Unsupported audio codec ($codecDesc)"
                            val policy = globalClass.preferencesManager.libVlcFallbackPolicy
                            if (ctx != null && vlcFallbackRetriedForIndex != curIdx) {
                                if (policy == 1 || (prefMode == VideoDecoderMode.AUTO && policy != 2)) {
                                    if (hasInlineVlc(ctx)) {
                                        vlcFallbackRetriedForIndex = curIdx
                                        switchToLibVlc(ctx, preservePositionMs = 0L, preserveTrackIndex = curIdx)
                                        return
                                    } else if (policy == 0 && !hasAnyVlc(ctx)) {
                                        vlcFallbackRetriedForIndex = curIdx
                                        exoPlayer?.pause()
                                        _playerState.update {
                                            it.copy(
                                                isLoading = false,
                                                hwDecoderFailed = true,
                                                showLibVlcDownloadDialog = true,
                                                libVlcHwErrorReason = reason
                                            )
                                        }
                                        return
                                    }
                                }
                            }
                            _playerState.update {
                                it.copy(
                                    isLoading = false,
                                    hwDecoderFailed = true,
                                    libVlcHwErrorReason = reason,
                                    playbackErrorTitle = "Unsupported Audio Codec",
                                    playbackErrorDetails = "This audio stream uses $codecDesc, which is not supported by your device's hardware audio decoders.",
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
                            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
                        )
                        val reason = "${error.errorCodeName}: ${error.cause?.message ?: error.message.orEmpty()}"
                        val policy = globalClass.preferencesManager.libVlcFallbackPolicy
                        if (isDecoderFailure && ctx != null && vlcFallbackRetriedForIndex != curIdx) {
                            if (policy == 1 || (prefMode == VideoDecoderMode.AUTO && policy != 2)) {
                                if (hasInlineVlc(ctx)) {
                                    vlcFallbackRetriedForIndex = curIdx
                                    switchToLibVlc(ctx, preservePositionMs = curPos, preserveTrackIndex = curIdx)
                                    return
                                } else if (policy == 0 && !hasAnyVlc(ctx)) {
                                    vlcFallbackRetriedForIndex = curIdx
                                    exoPlayer?.pause()
                                    _playerState.update {
                                        it.copy(
                                            isLoading = false,
                                            isPlaying = false,
                                            hwDecoderFailed = true,
                                            showLibVlcDownloadDialog = true,
                                            libVlcHwErrorReason = reason
                                        )
                                    }
                                    return
                                }
                            }
                        }
                        _playerState.update {
                            it.copy(
                                isLoading = false,
                                isPlaying = false,
                                hwDecoderFailed = isDecoderFailure,
                                libVlcHwErrorReason = if (isDecoderFailure) reason else null,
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
                vlcPlayingState = false
                releaseVlcAudioFocusAndWakeLock()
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
                if (!_playerState.value.isUsingLibVlc) {
                    val pluginMeta = if (VlcPluginClient.isHeadlessPluginAvailable(context)) {
                        VlcPluginClient.parseMetadata(context, uri)
                    } else null
                    if (pluginMeta != null) {
                        pluginMeta.title?.let { title = it }
                        pluginMeta.artist?.let { artist = it }
                        pluginMeta.album?.let { album = it }
                        if (pluginMeta.durationMs > 0L) duration = pluginMeta.durationMs
                    } else if (hasInProcessVlc(context)) {
                        VlcMediaSourceHelper.parseDurationAndMetadata(context, uri) { vTitle, vArtist, vAlbum, vDur ->
                            if (!vTitle.isNullOrBlank()) title = vTitle
                            if (!vArtist.isNullOrBlank()) artist = vArtist
                            if (!vAlbum.isNullOrBlank()) album = vAlbum
                            if (vDur > 0L) duration = vDur
                        }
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
        vlcExecutor.stopPolling()
        if (_playerState.value.isUsingLibVlc) {
            if (!isVlcPluginActive) {
                startVlcPollingOnVlcThread(vlcSessionId)
            }
            return
        }
        positionTrackingJob = CoroutineScope(Dispatchers.Main).launch {
            while (true) {
                if (!_playerState.value.isUsingLibVlc) {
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

    private fun startVlcPollingOnVlcThread(sessionId: Long) {
        vlcExecutor.startPolling(250L) {
            if (!vlcExecutor.isSessionCurrent(sessionId) || !_playerState.value.isUsingLibVlc || vlcLoadInProgress) {
                return@startPolling
            }
            val vlc = vlcPlayer?.takeIf { !it.isReleased } ?: return@startPolling
            if (!vlcPlayingState && lastVlcDurationMs > 0L) return@startPolling
            val pos = vlc.time.coerceAtLeast(0L)
            val dur = vlc.length.coerceAtLeast(0L)
            lastVlcPositionMs = pos
            if (dur > 0L) lastVlcDurationMs = dur
            _playerState.update {
                it.copy(
                    currentPosition = pos,
                    duration = if (dur > 0L) dur else it.duration
                )
            }
        }
    }

    fun playPause() {
        if (_playerState.value.isUsingLibVlc) {
            val ctx = appContext
            val sessionId = vlcSessionId
            val targetPlaying = !vlcPlayingState
            val cmdSeq = vlcPlayCmdSeq.incrementAndGet()
            vlcPlayingState = targetPlaying
            _playerState.update {
                it.copy(
                    isPlaying = targetPlaying,
                    isLoading = if (targetPlaying) {
                        if (isVlcPluginActive) vlcLoadInProgress else (vlcPlayer == null || vlcLoadInProgress)
                    } else false
                )
            }
            updateNotification()
            vlcExecutor.enqueue {
                try {
                    if (!vlcExecutor.isSessionCurrent(sessionId)) return@enqueue
                    if (isVlcPluginActive) {
                        if (!targetPlaying) {
                            vlcPluginClient.pause()
                        } else {
                            ctx?.let { acquireVlcAudioFocusAndWakeLock(it) }
                            vlcPluginClient.play()
                        }
                        return@enqueue
                    }
                    val vlc = vlcPlayer?.takeIf { !it.isReleased } ?: return@enqueue
                    if (!targetPlaying) {
                        runCatching { vlc.pause() }
                    } else {
                        ctx?.let { acquireVlcAudioFocusAndWakeLock(it) }
                        val state = vlc.playerState
                        if (state == IMedia.State.Ended || state == IMedia.State.Stopped || state == IMedia.State.Error || !vlc.hasMedia()) {
                            if (ctx != null) {
                                val reloadToken = vlcExecutor.advanceGeneration()
                                loadVlcTrackOnVlcThread(ctx, vlcTrackIndex, preservePositionMs = 0L, sessionId = sessionId, token = reloadToken)
                            }
                        } else {
                            runCatching { vlc.play() }
                        }
                    }
                } finally {
                    vlcCompletedPlayCmdSeq.updateAndGet { prev -> maxOf(prev, cmdSeq) }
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

    /**
     * Seeks relative to the current playback position, clamping to `[0, duration]`
     * when duration is known. Returns `(previousPositionMs, targetPositionMs)`.
     */
    fun seekBy(offsetMs: Long): Pair<Long, Long> {
        if (_playerState.value.isUsingLibVlc) {
            val (prev, clamped) = computeSeekTargetMs(
                currentPositionMs = lastVlcPositionMs,
                offsetMs = offsetMs,
                durationMs = lastVlcDurationMs.takeIf { it > 0L } ?: C.TIME_UNSET
            )
            seekTo(clamped)
            return prev to clamped
        }
        val player = exoPlayer ?: return 0L to 0L
        val (prev, clamped) = computeSeekTargetMs(
            currentPositionMs = player.currentPosition,
            offsetMs = offsetMs,
            durationMs = player.duration
        )
        player.seekTo(clamped)
        _playerState.update { it.copy(currentPosition = clamped) }
        return prev to clamped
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
            enqueueVlcTrackLoad(ctx, nextIdx, preservePositionMs = 0L)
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
            enqueueVlcTrackLoad(ctx, prevIdx, preservePositionMs = 0L)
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
            appContext?.let { enqueueVlcTrackLoad(it, index, preservePositionMs = 0L) }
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
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.enqueue(expectedToken) {
                if (isVlcPluginActive) {
                    vlcPluginClient.setRate(speed)
                } else {
                    vlcPlayer?.takeIf { !it.isReleased }?.rate = speed
                }
            }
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
            val targetVol = (vlcVolumeLevel * 100f).toInt()
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.enqueue(expectedToken) {
                if (isVlcPluginActive) {
                    vlcPluginClient.setVolume(targetVol)
                } else {
                    vlcPlayer?.takeIf { !it.isReleased }?.volume = targetVol
                }
            }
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
            vlcPlayingState = false
            val expectedToken = vlcExecutor.currentGeneration()
            vlcExecutor.enqueue(expectedToken) {
                if (isVlcPluginActive) {
                    vlcPluginClient.pause()
                } else {
                    vlcPlayer?.takeIf { !it.isReleased }?.pause()
                }
            }
            _playerState.update { it.copy(sleepTimerRemainingMs = 0L, isPlaying = false) }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _playerState.update { it.copy(sleepTimerRemainingMs = 0L) }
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
        }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            applyUpdate()
        } else {
            mainHandler.post { applyUpdate() }
        }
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

    private fun enqueueVlcTrackLoad(context: Context, index: Int, preservePositionMs: Long) {
        val uris = playlist.ifEmpty { listOf(uri) }
        val safeIdx = index.coerceIn(0, uris.lastIndex)
        if (!isVlcPluginActive && (libVlc == null || vlcPlayer == null)) {
            switchToLibVlc(context, preservePositionMs = preservePositionMs, preserveTrackIndex = safeIdx)
            return
        }
        if (isVlcPluginActive && !vlcPluginClient.isSessionActive) {
            switchToLibVlc(context, preservePositionMs = preservePositionMs, preserveTrackIndex = safeIdx)
            return
        }
        val sessionId = vlcSessionId
        vlcTrackIndex = safeIdx
        lastVlcPositionMs = preservePositionMs.coerceAtLeast(0L)
        lastVlcDurationMs = 0L
        suppressStaleEndReached = true
        vlcPlayingState = true
        val cmdSeq = vlcPlayCmdSeq.incrementAndGet()
        _playerState.update {
            it.copy(
                currentTrackIndex = safeIdx,
                totalTracks = uris.size,
                currentPosition = 0L,
                isLoading = true,
                isPlaying = true,
                playbackErrorTitle = null,
                playbackErrorDetails = null
            )
        }
        val appCtx = context.applicationContext
        vlcExecutor.launchLatestLoad { loadToken ->
            try {
                if (isVlcPluginActive) {
                    loadVlcPluginTrackOnVlcThread(appCtx, safeIdx, preservePositionMs = preservePositionMs, sessionId = sessionId, token = loadToken)
                } else {
                    loadVlcTrackOnVlcThread(appCtx, safeIdx, preservePositionMs = preservePositionMs, sessionId = sessionId, token = loadToken)
                }
            } finally {
                vlcCompletedPlayCmdSeq.updateAndGet { prev -> maxOf(prev, cmdSeq) }
            }
        }
    }

    private suspend fun loadVlcTrackOnVlcThread(
        context: Context,
        index: Int,
        preservePositionMs: Long,
        sessionId: Long,
        token: Long
    ) {
        if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(token)) return
        val lib = libVlc ?: return
        val player = vlcPlayer?.takeIf { !it.isReleased } ?: return
        val uris = playlist.ifEmpty { listOf(uri) }
        val safeIdx = index.coerceIn(0, uris.lastIndex)
        val trackUri = uris[safeIdx]
        vlcLoadInProgress = true
        try {
            vlcTrackIndex = safeIdx
            pendingVlcSeekMs = preservePositionMs.coerceAtLeast(0L)
            lastVlcPositionMs = pendingVlcSeekMs
            lastVlcDurationMs = 0L

            runCatching { player.stop() }
            vlcOpenedMedia?.close()
            vlcOpenedMedia = null
            if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(token)) return

            val opened = VlcMediaSourceHelper.openMedia(context, lib, trackUri, forceSoftwareDecoding = true)
            if (!vlcExecutor.isSessionCurrent(sessionId) || !vlcExecutor.isCurrent(token)) {
                runCatching { opened?.close() }
                return
            }
            if (opened == null) {
                suppressStaleEndReached = false
                vlcPlayingState = false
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
            suppressStaleEndReached = false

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
            if (vlcPlayingState) {
                acquireVlcAudioFocusAndWakeLock(context)
                player.play()
            } else {
                _playerState.update { it.copy(isLoading = false, isPlaying = false) }
            }
            CoroutineScope(Dispatchers.IO).launch {
                extractMetadata(context, trackUri)
            }
            archiveSession?.let { session ->
                ArchiveMediaQueueManager.prefetchWindow(session, safeIdx, windowSize = 2)
            }
            withContext(Dispatchers.Main) {
                updateNotification()
            }
        } finally {
            vlcLoadInProgress = false
        }
    }

    private fun handleVlcEvent(expectedSessionId: Long, sourcePlayer: VlcMediaPlayer, event: VlcMediaPlayer.Event) {
        if (!vlcExecutor.isSessionCurrent(expectedSessionId) || vlcPlayer !== sourcePlayer || sourcePlayer.isReleased) {
            return
        }
        when (event.type) {
            VlcMediaPlayer.Event.Opening -> {
                if (vlcPlayingState) {
                    _playerState.update { it.copy(isLoading = true) }
                }
            }

            VlcMediaPlayer.Event.Buffering -> {
                if (event.buffering >= 100f || !vlcPlayingState) {
                    _playerState.update { it.copy(isLoading = false) }
                } else {
                    _playerState.update { it.copy(isLoading = true) }
                }
            }

            VlcMediaPlayer.Event.Playing -> {
                suppressStaleEndReached = false
                if (vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()) {
                    vlcPlayingState = true
                    _playerState.update { it.copy(isLoading = false, isPlaying = true) }
                } else {
                    _playerState.update { it.copy(isLoading = false) }
                }
                updateNotification()
                val seekPending = pendingVlcSeekMs
                val targetRate = _playerState.value.playbackSpeed
                vlcExecutor.enqueue {
                    if (!vlcExecutor.isSessionCurrent(expectedSessionId)) return@enqueue
                    val vlc = vlcPlayer?.takeIf { !it.isReleased && it === sourcePlayer } ?: return@enqueue
                    if (seekPending > 0L) {
                        pendingVlcSeekMs = 0L
                        lastVlcPositionMs = seekPending
                        vlc.time = seekPending
                    }
                    vlc.rate = targetRate
                }
            }

            VlcMediaPlayer.Event.Paused -> {
                if (vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()) {
                    vlcPlayingState = false
                    _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                } else {
                    _playerState.update { it.copy(isLoading = false) }
                }
                updateNotification()
            }

            VlcMediaPlayer.Event.Stopped -> {
                if (!suppressStaleEndReached && !vlcLoadInProgress && vlcCompletedPlayCmdSeq.get() >= vlcPlayCmdSeq.get()) {
                    vlcPlayingState = false
                    _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                    updateNotification()
                }
            }

            VlcMediaPlayer.Event.LengthChanged -> {
                val dur = event.lengthChanged.coerceAtLeast(0L)
                if (dur > 0L) lastVlcDurationMs = dur
                _playerState.update { it.copy(duration = dur) }
                updateNotification()
            }

            VlcMediaPlayer.Event.TimeChanged -> {
                val pos = event.timeChanged.coerceAtLeast(0L)
                lastVlcPositionMs = pos
                _playerState.update { it.copy(currentPosition = pos) }
            }

            VlcMediaPlayer.Event.EndReached -> {
                if (suppressStaleEndReached || vlcLoadInProgress) return
                vlcPlayingState = false
                _playerState.update { it.copy(isPlaying = false, isLoading = false) }
                when (_playerState.value.repeatMode) {
                    Player.REPEAT_MODE_ONE -> {
                        appContext?.let { enqueueVlcTrackLoad(it, vlcTrackIndex, preservePositionMs = 0L) }
                    }
                    else -> {
                        val uris = playlist.ifEmpty { listOf(uri) }
                        val pauseAtEnd = com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager
                            .shouldPauseAtEndOfQueueItem(
                                isFromMediaQueue = isFromMediaQueue,
                                queueSize = mediaQueueSize,
                                autoplayEnabled = globalClass.preferencesManager.mediaQueueAutoplay
                            )
                        if (!pauseAtEnd && (vlcTrackIndex + 1 < uris.size || _playerState.value.repeatMode == Player.REPEAT_MODE_ALL)) {
                            skipNext()
                        } else {
                            releaseVlcAudioFocusAndWakeLock()
                            updateNotification()
                        }
                    }
                }
            }

            VlcMediaPlayer.Event.EncounteredError -> {
                if (suppressStaleEndReached || vlcLoadInProgress) return
                vlcPlayingState = false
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
                updateNotification()
            }
        }
    }

    private fun acquireVlcAudioFocusAndWakeLock(context: Context) {
        vlcResources.acquire(context)
    }

    private fun releaseVlcAudioFocusAndWakeLock() {
        vlcResources.release(appContext)
    }

    private fun releaseActiveNativeVlcOnVlcThread() {
        val eq = vlcEqualizer
        val player = vlcPlayer
        val media = vlcOpenedMedia
        val lib = libVlc
        vlcEqualizer = null
        vlcPlayer = null
        vlcOpenedMedia = null
        libVlc = null

        if (player != null) {
            runCatching { player.setEventListener(null) }
            runCatching { player.stop() }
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
        releaseVlcAudioFocusAndWakeLock()
        vlcPlayingState = false
        lastVlcDurationMs = 0L
        if (shutdownExecutor) {
            vlcExecutor.shutdownAfterCleanup {
                if (wasPluginActive) {
                    vlcPluginClient.release(ctxForRelease)
                }
                releaseActiveNativeVlcOnVlcThread()
                releaseVlcAudioFocusAndWakeLock()
            }
        } else {
            vlcExecutor.enqueueReset {
                if (wasPluginActive) {
                    vlcPluginClient.release(ctxForRelease)
                }
                releaseActiveNativeVlcOnVlcThread()
                releaseVlcAudioFocusAndWakeLock()
            }
        }
    }

    fun setEqualizerBand(index: Int, levelMb: Int) {
        val bands = _equalizerBands.value
        val band = bands.getOrNull(index) ?: return
        val level = levelMb.coerceIn(band.minMb, band.maxMb)
        if (_playerState.value.isUsingLibVlc) {
            val updated = bands.mapIndexed { i, b -> if (i == index) b.copy(levelMb = level) else b }
            _equalizerBands.value = updated
            appContext?.let { eqPrefs(it).edit().putString(VLC_EQ_LEVELS_KEY, updated.joinToString(",") { b -> "${b.levelMb}" }).apply() }
            val expectedToken = vlcExecutor.currentGeneration()
            if (isVlcPluginActive) {
                val dbLevels = FloatArray(updated.size) { updated[it].levelMb / 100f }
                vlcExecutor.enqueue(expectedToken) {
                    vlcPluginClient.setEqualizerBands(dbLevels)
                }
            } else {
                vlcExecutor.enqueue(expectedToken) {
                    val vlcEq = vlcEqualizer ?: return@enqueue
                    vlcEq.setAmp(index, level / 100f)
                    vlcPlayer?.takeIf { !it.isReleased }?.setEqualizer(vlcEq)
                }
            }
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
        releaseVlcAsync(shutdownExecutor = true)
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

    companion object {
        /**
         * Clamps a relative seek target to `[0, durationMs]` (or `[0, Long.MAX_VALUE]` when
         * duration is unknown / negative / [C.TIME_UNSET]), guarding against signed overflow.
         * Returns `(clampedPreviousMs, clampedTargetMs)`.
         */
        internal fun computeSeekTargetMs(
            currentPositionMs: Long,
            offsetMs: Long,
            durationMs: Long
        ): Pair<Long, Long> {
            val prev = currentPositionMs.coerceAtLeast(0L)
            val rawTarget = when {
                offsetMs > 0L && prev > Long.MAX_VALUE - offsetMs -> Long.MAX_VALUE
                offsetMs < 0L && prev < -offsetMs -> 0L
                else -> (prev + offsetMs).coerceAtLeast(0L)
            }
            val clamped = if (durationMs != C.TIME_UNSET && durationMs >= 0L) {
                rawTarget.coerceAtMost(durationMs)
            } else {
                rawTarget
            }
            return prev to clamped
        }
    }
}

/** One equalizer band: centre frequency in Hz and gain in millibels (100 mB = 1 dB). */
data class EqualizerBand(val centerHz: Int, val levelMb: Int, val minMb: Int, val maxMb: Int)

private const val EQ_LEVELS_KEY = "band_levels_mb"
private const val VLC_EQ_LEVELS_KEY = "vlc_band_levels_mb"
private val VLC_DEFAULT_EQ_FREQS_HZ = listOf(60, 170, 310, 600, 1000, 3000, 6000, 12000, 14000, 16000)
