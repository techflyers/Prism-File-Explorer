package com.techflyers.prism.plugin.vlc

import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.view.Surface
import com.techflyers.prism.plugin.api.IVlcPlaybackCallback
import com.techflyers.prism.plugin.api.IVlcPlaybackService
import com.techflyers.prism.plugin.api.PluginCatalog
import com.techflyers.prism.plugin.api.PluginDistribution
import com.techflyers.prism.plugin.api.PluginFdTransfer
import com.techflyers.prism.plugin.api.PluginProtocol
import com.techflyers.prism.plugin.api.PluginServiceKeys
import com.techflyers.prism.plugin.api.PluginTrustVerifier
import com.techflyers.prism.plugin.api.PluginVlcContract
import com.techflyers.prism.plugin.api.PrismPlugin
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.interfaces.IVLCVout
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Isolated headless LibVLC playback service using a single raw [Surface] from the host's
 * `TextureView` (`setVideoSurface(surface, null)` + SW decode `--avcodec-hw=none`, which
 * renders subtitles directly onto the video surface on API 26+ without needing an Activity
 * or `VLCVideoLayout`).
 */
class VlcPlaybackService : Service() {

    private val distribution by lazy { PluginDistribution.fromId(BuildConfig.DISTRIBUTION_FLAVOR) }

    private val hostPolicy by lazy {
        val pinned = BuildConfig.HOST_TRUSTED_CERTS
            .split(',')
            .mapNotNull { PluginTrustVerifier.normalizeSha256Hex(it) }
            .toSet()
        when (distribution) {
            PluginDistribution.FDROID -> PluginTrustVerifier.TrustPolicy.allowlistOrUserConsent(pinned)
            PluginDistribution.PLAY,
            PluginDistribution.GITHUB -> PluginTrustVerifier.TrustPolicy.strict(pinned)
        }
    }

    private lateinit var engineThread: HandlerThread
    private lateinit var engineHandler: Handler

    // Guards LibVLC nativeNew (setenv HOME / FONTCONFIG_FILE + fonts.conf write) across engineThread and parseMetadata.
    private val nativeNewLock = Any()

    // Dedicated single thread for one-time fontconfig cache warming so startSession/engineHandler never block.
    private val fontWarmLock = Any()
    private val fontWarmExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "vlc-font-warm").apply { isDaemon = true }
    }
    private val loadGeneration = AtomicLong(0L)

    // All mutable fields below are accessed strictly on engineThread unless marked @Volatile.
    private var libVlc: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null
    private var equalizer: MediaPlayer.Equalizer? = null
    private var activeMediaFd: ParcelFileDescriptor? = null
    private var activeMediaTempFile: File? = null
    private var sessionSubDir: File? = null
    private var pendingWarmSubDir: File? = null
    private var activeWarmSubDir: File? = null
    private val pendingWarmSubtitles = ArrayList<Pair<File, Boolean>>()
    private var fontWarmInProgress: Boolean = false
    private var pendingDesiredPlay: Boolean = true
    private var pendingSeekOverrideMs: Long? = null
    private var activeSurface: Surface? = null
    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0
    private var isAudioOnly: Boolean = false
    private var pendingStartPositionMs: Long = 0L
    private var pendingRate: Float = 1.0f
    private var pendingVolume: Int = 100
    private var pendingEqBands: FloatArray? = null
    @Volatile
    private var lastEmittedState: Int = -1
    @Volatile
    private var currentVideoWidth: Int = 0
    @Volatile
    private var currentVideoHeight: Int = 0
    @Volatile
    private var loadInProgress: Boolean = false

    @Volatile
    private var activeCallback: IVlcPlaybackCallback? = null

    @Volatile
    private var callbackDeathRecipient: IBinder.DeathRecipient? = null

    @Volatile
    private var activeSessionUid: Int = -1

    private val videoLayoutListener = IVLCVout.OnNewVideoLayoutListener { _, width, height, _, _, _, _ ->
        if (width > 0 && height > 0) {
            currentVideoWidth = width
            currentVideoHeight = height
            runCatching { activeCallback?.onVideoSizeChanged(width, height) }
        }
    }

    private val positionTicker = object : Runnable {
        override fun run() {
            val mp = mediaPlayer
            val cb = activeCallback
            if (mp != null && !mp.isReleased && cb != null && !loadInProgress) {
                val playing = runCatching { mp.isPlaying }.getOrDefault(false)
                val pos = runCatching { mp.time.coerceAtLeast(0L) }.getOrDefault(0L)
                val dur = runCatching { mp.length.coerceAtLeast(0L) }.getOrDefault(0L)
                runCatching { cb.onPositionChanged(pos, dur, playing) }
                if (playing) {
                    engineHandler.postDelayed(this, POSITION_TICK_MS)
                }
            }
        }
    }

    private val delayedTracksRefresh = Runnable {
        pushTracksSnapshot()
    }

    override fun onCreate() {
        super.onCreate()
        engineThread = HandlerThread("vlc-plugin-engine").apply { start() }
        engineHandler = Handler(engineThread.looper)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        runOnEngineBlocking(RELEASE_TIMEOUT_MS) { releaseSessionLocked() }
        return false
    }

    override fun onDestroy() {
        runOnEngineBlocking(RELEASE_TIMEOUT_MS) { releaseSessionLocked() }
        fontWarmExecutor.shutdownNow()
        engineThread.quitSafely()
        super.onDestroy()
    }

    private fun verifyCaller(): Int {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return uid
        val expectedHosts = PluginCatalog.expectedHostPackages(distribution, allowDebugSuffix = BuildConfig.DEBUG)
        val result = PluginTrustVerifier.android(this).verifyCallingUid(
            callingUid = uid,
            expectedHostPackages = expectedHosts,
            policy = hostPolicy
        )
        if (result !is PluginTrustVerifier.TrustResult.Trusted) {
            throw SecurityException("Caller UID $uid not trusted: $result")
        }
        return uid
    }

    private fun verifySessionOwner(uid: Int): Boolean {
        val owner = activeSessionUid
        return owner == -1 || owner == uid
    }

    private fun runOnEngineBlocking(timeoutMs: Long, block: () -> Unit): Boolean {
        if (Thread.currentThread() === engineThread) {
            block()
            return true
        }
        val latch = CountDownLatch(1)
        val posted = engineHandler.post {
            try {
                block()
            } finally {
                latch.countDown()
            }
        }
        if (!posted) return false
        return runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
    }

    private fun vlcHomeDir(): File = getDir("vlc", MODE_PRIVATE)

    private fun currentFontCacheSignature(): String =
        "v1:${BuildConfig.ENGINE_VERSION}:${Build.FINGERPRINT}"

    private fun hasCompletedFontCacheFiles(cacheDir: File): Boolean {
        if (!cacheDir.isDirectory) return false
        val entries = cacheDir.listFiles() ?: return false
        return entries.any { file ->
            file.isFile &&
                file.length() > 0L &&
                file.name.contains(".cache-") &&
                !file.name.contains(".TMP-") &&
                !file.name.endsWith(".LCK")
        }
    }

    private fun isFontCacheWarmed(): Boolean {
        val home = vlcHomeDir()
        val fontCacheDir = File(home, ".cache/fontconfig")
        val marker = File(home, FONT_CACHE_MARKER_NAME)
        val expected = currentFontCacheSignature()
        val saved = if (marker.isFile) runCatching { marker.readText().trim() }.getOrNull() else null
        return saved == expected && hasCompletedFontCacheFiles(fontCacheDir)
    }

    private fun warmFontCacheIfNeeded() {
        synchronized(fontWarmLock) {
            if (isFontCacheWarmed()) return
            val home = vlcHomeDir()
            val fontCacheDir = File(home, ".cache/fontconfig")
            val marker = File(home, FONT_CACHE_MARKER_NAME)
            val expected = currentFontCacheSignature()

            val tempVlc = runCatching {
                synchronized(nativeNewLock) {
                    LibVLC(this, arrayListOf("--no-video", "--quiet"))
                }
            }.getOrNull() ?: return
            try {
                val built = runCatching { tempVlc.buildFontCache() }.getOrDefault(false)
                if (built || hasCompletedFontCacheFiles(fontCacheDir)) {
                    runCatching { marker.writeText(expected) }
                }
            } finally {
                runCatching { tempVlc.release() }
            }
        }
    }

    private fun isSeekableFd(pfd: ParcelFileDescriptor): Boolean = runCatching {
        Os.lseek(pfd.fileDescriptor, 0L, OsConstants.SEEK_CUR)
        true
    }.getOrDefault(false)

    private fun ensureSessionSubDir(): File {
        val existing = sessionSubDir
        if (existing != null && existing.isDirectory) return existing
        return File(cacheDir, "subs_${System.nanoTime()}").apply { mkdirs() }.also {
            sessionSubDir = it
        }
    }

    private fun ensurePendingWarmSubDir(): File {
        val existing = pendingWarmSubDir
        if (existing != null && existing.isDirectory) return existing
        return File(cacheDir, "subs_warm_${System.nanoTime()}").apply { mkdirs() }.also {
            pendingWarmSubDir = it
        }
    }

    private fun closeBundleFds(bundle: Bundle?) {
        bundle ?: return
        for (key in bundle.keySet()) {
            @Suppress("DEPRECATION")
            runCatching { bundle.getParcelable<ParcelFileDescriptor>(key)?.close() }
        }
    }

    private fun attachSurfaceOnEngine(surface: Surface, width: Int, height: Int) {
        val prevSurface = activeSurface
        val mp = mediaPlayer?.takeIf { !it.isReleased }
        if (mp != null) {
            runCatching {
                if (mp.vlcVout.areViewsAttached()) {
                    mp.vlcVout.detachViews()
                }
            }
        }
        if (prevSurface != null && prevSurface !== surface) {
            runCatching { prevSurface.release() }
        }
        activeSurface = surface
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)

        if (!isAudioOnly && mp != null && surface.isValid) {
            runCatching {
                val vout = mp.vlcVout
                // Single raw Surface only — never call setSubtitlesSurface(s, null) (crashes libvlc 3.7.8 AWindow).
                vout.setVideoSurface(surface, null)
                vout.setWindowSize(surfaceWidth, surfaceHeight)
                vout.attachViews(videoLayoutListener)
                mp.setVideoTrackEnabled(true)
            }.onFailure { err ->
                runCatching { activeCallback?.onError("Failed to attach video surface: ${err.message}") }
            }
        }
    }

    private fun detachSurfaceOnEngine() {
        val mp = mediaPlayer?.takeIf { !it.isReleased }
        if (mp != null) {
            runCatching {
                if (mp.vlcVout.areViewsAttached()) {
                    mp.vlcVout.detachViews()
                }
            }
        }
        val old = activeSurface
        activeSurface = null
        surfaceWidth = 0
        surfaceHeight = 0
        if (old != null) {
            runCatching { old.release() }
        }
    }

    private fun clearActiveMediaOnEngine() {
        runCatching { activeMediaFd?.close() }
        activeMediaFd = null
        activeMediaTempFile?.delete()
        activeMediaTempFile = null
        sessionSubDir?.deleteRecursively()
        sessionSubDir = null
        activeWarmSubDir?.deleteRecursively()
        activeWarmSubDir = null
    }

    private fun unlinkCallbackDeath() {
        val cb = activeCallback
        val death = callbackDeathRecipient
        if (cb != null && death != null) {
            runCatching { cb.asBinder().unlinkToDeath(death, 0) }
        }
        callbackDeathRecipient = null
        activeCallback = null
    }

    private fun releaseSessionLocked() {
        loadGeneration.incrementAndGet()
        engineHandler.removeCallbacks(positionTicker)
        engineHandler.removeCallbacks(delayedTracksRefresh)
        loadInProgress = false
        val mp = mediaPlayer
        mediaPlayer = null
        if (mp != null) {
            runCatching { mp.setEventListener(null) }
            runCatching { mp.stop() }
            runCatching {
                if (mp.vlcVout.areViewsAttached()) {
                    mp.vlcVout.detachViews()
                }
            }
            runCatching { mp.release() }
        }
        val surface = activeSurface
        activeSurface = null
        surfaceWidth = 0
        surfaceHeight = 0
        if (surface != null) {
            runCatching { surface.release() }
        }
        equalizer = null
        val vlc = libVlc
        libVlc = null
        if (vlc != null) {
            runCatching { vlc.release() }
        }
        clearActiveMediaOnEngine()
        pendingWarmSubtitles.clear()
        pendingWarmSubDir?.deleteRecursively()
        pendingWarmSubDir = null
        fontWarmInProgress = false
        pendingDesiredPlay = true
        pendingSeekOverrideMs = null
        unlinkCallbackDeath()
        activeSessionUid = -1
        pendingStartPositionMs = 0L
        pendingRate = 1.0f
        pendingVolume = 100
        pendingEqBands = null
        lastEmittedState = -1
        currentVideoWidth = 0
        currentVideoHeight = 0
        isAudioOnly = false
    }

    private fun applyEqualizerOnEngine(levelsDb: FloatArray?) {
        val mp = mediaPlayer?.takeIf { !it.isReleased } ?: return
        if (levelsDb == null || levelsDb.isEmpty()) {
            equalizer = null
            runCatching { mp.setEqualizer(null) }
            return
        }
        val eq = equalizer ?: runCatching { MediaPlayer.Equalizer.create() }.getOrNull() ?: return
        equalizer = eq
        val bandCount = runCatching { MediaPlayer.Equalizer.getBandCount() }.getOrDefault(10)
        for (i in 0 until minOf(bandCount, levelsDb.size)) {
            val level = levelsDb[i]
            if (level.isFinite()) {
                eq.setAmp(i, level.coerceIn(-20f, 20f))
            }
        }
        runCatching { mp.setEqualizer(eq) }
    }

    private fun pushTracksSnapshot() {
        val mp = mediaPlayer?.takeIf { !it.isReleased } ?: return
        val cb = activeCallback ?: return
        val curAudioId = runCatching { mp.audioTrack }.getOrDefault(-1)
        val curSpuId = runCatching { mp.spuTrack }.getOrDefault(-1)

        val audioList = ArrayList<Bundle>()
        runCatching { mp.audioTracks }.getOrNull()?.forEach { desc ->
            if (desc.id != -1) {
                audioList.add(Bundle().apply {
                    putInt(PluginVlcContract.KEY_TRACK_ID, desc.id)
                    putString(PluginVlcContract.KEY_TRACK_NAME, desc.name ?: "Audio #${desc.id}")
                    putBoolean(PluginVlcContract.KEY_TRACK_SELECTED, desc.id == curAudioId)
                })
            }
        }

        val spuList = ArrayList<Bundle>()
        runCatching { mp.spuTracks }.getOrNull()?.forEach { desc ->
            if (desc.id != -1) {
                spuList.add(Bundle().apply {
                    putInt(PluginVlcContract.KEY_TRACK_ID, desc.id)
                    putString(PluginVlcContract.KEY_TRACK_NAME, desc.name ?: "Subtitle #${desc.id}")
                    putBoolean(PluginVlcContract.KEY_TRACK_SELECTED, desc.id == curSpuId)
                })
            }
        }

        val bundle = Bundle().apply {
            putParcelableArrayList(PluginVlcContract.KEY_AUDIO_TRACKS, audioList)
            putParcelableArrayList(PluginVlcContract.KEY_SPU_TRACKS, spuList)
        }
        runCatching { cb.onTracksChanged(bundle) }
    }

    private fun emitStateIfChanged(cb: IVlcPlaybackCallback, state: Int, pos: Long, dur: Long) {
        if (state == lastEmittedState) return
        lastEmittedState = state
        runCatching { cb.onStateChanged(state, pos, dur) }
    }

    private fun handlePlayerEvent(sourcePlayer: MediaPlayer, event: MediaPlayer.Event) {
        val eventType = event.type
        val bufferingPct = if (eventType == MediaPlayer.Event.Buffering) event.buffering else 100f
        val lengthChangedMs = if (eventType == MediaPlayer.Event.LengthChanged) event.lengthChanged.coerceAtLeast(0L) else 0L
        engineHandler.post {
            if (mediaPlayer !== sourcePlayer || sourcePlayer.isReleased) return@post
            val cb = activeCallback ?: return@post
            when (eventType) {
                MediaPlayer.Event.Opening -> {
                    emitStateIfChanged(cb, PluginVlcContract.STATE_OPENING, 0L, 0L)
                }
                MediaPlayer.Event.Buffering -> {
                    val pos = runCatching { sourcePlayer.time.coerceAtLeast(0L) }.getOrDefault(0L)
                    val dur = runCatching { sourcePlayer.length.coerceAtLeast(0L) }.getOrDefault(0L)
                    if (bufferingPct < 100f) {
                        emitStateIfChanged(cb, PluginVlcContract.STATE_BUFFERING, pos, dur)
                    } else {
                        when (runCatching { sourcePlayer.playerState }.getOrDefault(IMedia.State.NothingSpecial)) {
                            IMedia.State.Playing ->
                                emitStateIfChanged(cb, PluginVlcContract.STATE_PLAYING, pos, dur)
                            IMedia.State.Paused ->
                                emitStateIfChanged(cb, PluginVlcContract.STATE_PAUSED, pos, dur)
                            else -> Unit
                        }
                    }
                }
                MediaPlayer.Event.Playing -> {
                    val seekTarget = pendingStartPositionMs
                    if (seekTarget > 0L) {
                        pendingStartPositionMs = 0L
                        runCatching { sourcePlayer.time = seekTarget }
                    }
                    runCatching { sourcePlayer.rate = pendingRate }
                    runCatching { sourcePlayer.volume = pendingVolume }
                    val vt = runCatching { sourcePlayer.currentVideoTrack }.getOrNull()
                    if (vt != null && vt.width > 0 && vt.height > 0) {
                        currentVideoWidth = vt.width
                        currentVideoHeight = vt.height
                        runCatching { cb.onVideoSizeChanged(vt.width, vt.height) }
                    }
                    val pos = runCatching { sourcePlayer.time.coerceAtLeast(0L) }.getOrDefault(0L)
                    val dur = runCatching { sourcePlayer.length.coerceAtLeast(0L) }.getOrDefault(0L)
                    emitStateIfChanged(cb, PluginVlcContract.STATE_PLAYING, pos, dur)
                    runCatching { cb.onPositionChanged(pos, dur, true) }
                    pushTracksSnapshot()
                    engineHandler.removeCallbacks(positionTicker)
                    engineHandler.postDelayed(positionTicker, POSITION_TICK_MS)
                }
                MediaPlayer.Event.Paused -> {
                    engineHandler.removeCallbacks(positionTicker)
                    val pos = runCatching { sourcePlayer.time.coerceAtLeast(0L) }.getOrDefault(0L)
                    val dur = runCatching { sourcePlayer.length.coerceAtLeast(0L) }.getOrDefault(0L)
                    emitStateIfChanged(cb, PluginVlcContract.STATE_PAUSED, pos, dur)
                }
                MediaPlayer.Event.Stopped -> {
                    engineHandler.removeCallbacks(positionTicker)
                    if (!loadInProgress) {
                        emitStateIfChanged(cb, PluginVlcContract.STATE_STOPPED, 0L, 0L)
                    }
                }
                MediaPlayer.Event.EndReached -> {
                    engineHandler.removeCallbacks(positionTicker)
                    if (!loadInProgress) {
                        val dur = runCatching { sourcePlayer.length.coerceAtLeast(0L) }.getOrDefault(0L)
                        emitStateIfChanged(cb, PluginVlcContract.STATE_ENDED, dur, dur)
                        runCatching { cb.onEnded() }
                    }
                }
                MediaPlayer.Event.EncounteredError -> {
                    engineHandler.removeCallbacks(positionTicker)
                    if (!loadInProgress) {
                        emitStateIfChanged(cb, PluginVlcContract.STATE_ERROR, 0L, 0L)
                        runCatching { cb.onError("LibVLC encountered a playback error for this stream.") }
                    }
                }
                MediaPlayer.Event.LengthChanged -> {
                    val pos = runCatching { sourcePlayer.time.coerceAtLeast(0L) }.getOrDefault(0L)
                    val playing = runCatching { sourcePlayer.isPlaying }.getOrDefault(false)
                    runCatching { cb.onPositionChanged(pos, lengthChangedMs, playing) }
                }
                MediaPlayer.Event.ESAdded,
                MediaPlayer.Event.ESDeleted,
                MediaPlayer.Event.ESSelected -> {
                    engineHandler.removeCallbacks(delayedTracksRefresh)
                    engineHandler.postDelayed(delayedTracksRefresh, 100L)
                }
            }
        }
    }

    private fun stageSubtitleFd(pfd: ParcelFileDescriptor, rawName: String?, dir: File = ensureSessionSubDir()): File? {
        val fallbackExt = PluginServiceKeys.sanitizeExtension(rawName).ifEmpty { "srt" }
        val safeName = PluginServiceKeys.sanitizeRelativeFilename(rawName.orEmpty())
            ?: "subtitle_${System.nanoTime()}.$fallbackExt"
        val dest = File(dir, safeName)
        return try {
            val rootCanon = dir.canonicalPath + File.separator
            if (!dest.canonicalPath.startsWith(rootCanon)) {
                runCatching { pfd.close() }
                return null
            }
            dest.parentFile?.mkdirs()
            PluginFdTransfer.copyFdToFile(pfd, dest, maxBytes = PluginVlcContract.MAX_SUBTITLE_FILE_BYTES)
            dest.takeIf { it.isFile && it.length() > 0L }
        } catch (_: Throwable) {
            runCatching { pfd.close() }
            dest.delete()
            null
        }
    }

    private val binder = object : IVlcPlaybackService.Stub() {
        override fun getProtocolVersion(): Int {
            verifyCaller()
            return PluginProtocol.VLC_HEADLESS_API_VERSION
        }

        override fun getEngineVersion(): String {
            verifyCaller()
            return BuildConfig.ENGINE_VERSION
        }

        override fun getPluginId(): String {
            verifyCaller()
            return PrismPlugin.VLC.slug
        }

        override fun getPid(): Int {
            verifyCaller()
            return Process.myPid()
        }

        override fun startSession(audioOnly: Boolean, callback: IVlcPlaybackCallback?): Boolean {
            val uid = verifyCaller()
            if (callback == null) return false
            val started = AtomicBoolean(false)
            val startCancelled = AtomicBoolean(false)
            val completed = runOnEngineBlocking(INIT_TIMEOUT_MS) {
                releaseSessionLocked()
                if (startCancelled.get()) return@runOnEngineBlocking
                isAudioOnly = audioOnly
                activeSessionUid = uid
                activeCallback = callback
                val death = IBinder.DeathRecipient {
                    engineHandler.post { releaseSessionLocked() }
                }
                callbackDeathRecipient = death
                runCatching { callback.asBinder().linkToDeath(death, 0) }

                if (startCancelled.get()) {
                    releaseSessionLocked()
                    return@runOnEngineBlocking
                }
                val options = arrayListOf(
                    "--audio-time-stretch",
                    "--avcodec-hw=none"
                ).apply {
                    if (audioOnly) add("--no-video")
                }
                val createdVlc = runCatching {
                    synchronized(nativeNewLock) {
                        LibVLC(this@VlcPlaybackService, options)
                    }
                }.getOrNull()
                if (createdVlc == null || startCancelled.get()) {
                    runCatching { createdVlc?.release() }
                    releaseSessionLocked()
                    return@runOnEngineBlocking
                }
                val createdPlayer = runCatching { MediaPlayer(createdVlc) }.getOrNull()
                if (createdPlayer == null || startCancelled.get()) {
                    runCatching { createdPlayer?.release() }
                    runCatching { createdVlc.release() }
                    releaseSessionLocked()
                    return@runOnEngineBlocking
                }
                libVlc = createdVlc
                mediaPlayer = createdPlayer
                createdPlayer.rate = pendingRate
                createdPlayer.volume = pendingVolume
                createdPlayer.setEventListener { event -> handlePlayerEvent(createdPlayer, event) }
                pendingEqBands?.let { applyEqualizerOnEngine(it) }
                started.set(true)
            }
            if (!completed) {
                startCancelled.set(true)
                return false
            }
            return started.get()
        }

        override fun loadMedia(
            mediaFd: ParcelFileDescriptor?,
            extHint: String?,
            startPositionMs: Long,
            subtitleBundle: Bundle?
        ) {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid)) {
                runCatching { mediaFd?.close() }
                closeBundleFds(subtitleBundle?.getBundle(PluginVlcContract.KEY_SUBTITLE_FDS))
                return
            }
            if (mediaFd == null) {
                closeBundleFds(subtitleBundle?.getBundle(PluginVlcContract.KEY_SUBTITLE_FDS))
                runCatching { activeCallback?.onError("Missing media file descriptor") }
                return
            }
            val myLoadGen = loadGeneration.incrementAndGet()
            val posted = engineHandler.post {
                if (myLoadGen != loadGeneration.get()) {
                    runCatching { mediaFd.close() }
                    closeBundleFds(subtitleBundle?.getBundle(PluginVlcContract.KEY_SUBTITLE_FDS))
                    return@post
                }
                val vlc = libVlc
                val mp = mediaPlayer?.takeIf { !it.isReleased }
                if (vlc == null || mp == null) {
                    runCatching { mediaFd.close() }
                    closeBundleFds(subtitleBundle?.getBundle(PluginVlcContract.KEY_SUBTITLE_FDS))
                    runCatching { activeCallback?.onError("VLC playback session is not initialized") }
                    return@post
                }
                if (!isAudioOnly && !isFontCacheWarmed()) {
                    fontWarmInProgress = true
                    pendingDesiredPlay = true
                    pendingSeekOverrideMs = null
                    pendingWarmSubtitles.clear()
                    pendingWarmSubDir?.deleteRecursively()
                    pendingWarmSubDir = null
                    runCatching {
                        activeCallback?.onStateChanged(
                            PluginVlcContract.STATE_OPENING,
                            startPositionMs.coerceAtLeast(0L),
                            0L
                        )
                    }
                    try {
                        fontWarmExecutor.execute {
                            warmFontCacheIfNeeded()
                            val reposted = engineHandler.post {
                                if (myLoadGen != loadGeneration.get()) {
                                    runCatching { mediaFd.close() }
                                    closeBundleFds(subtitleBundle?.getBundle(PluginVlcContract.KEY_SUBTITLE_FDS))
                                    return@post
                                }
                                startMediaOnEngine(mediaFd, extHint, startPositionMs, subtitleBundle)
                            }
                            if (!reposted) {
                                runCatching { mediaFd.close() }
                                closeBundleFds(subtitleBundle?.getBundle(PluginVlcContract.KEY_SUBTITLE_FDS))
                            }
                        }
                    } catch (_: Throwable) {
                        runCatching { mediaFd.close() }
                        closeBundleFds(subtitleBundle?.getBundle(PluginVlcContract.KEY_SUBTITLE_FDS))
                    }
                    return@post
                }
                startMediaOnEngine(mediaFd, extHint, startPositionMs, subtitleBundle)
            }
            if (!posted) {
                runCatching { mediaFd.close() }
                closeBundleFds(subtitleBundle?.getBundle(PluginVlcContract.KEY_SUBTITLE_FDS))
            }
        }

        private fun startMediaOnEngine(
            mediaFd: ParcelFileDescriptor,
            extHint: String?,
            startPositionMs: Long,
            subtitleBundle: Bundle?
        ) {
            val vlc = libVlc
            val mp = mediaPlayer?.takeIf { !it.isReleased }
            if (vlc == null || mp == null) {
                runCatching { mediaFd.close() }
                closeBundleFds(subtitleBundle?.getBundle(PluginVlcContract.KEY_SUBTITLE_FDS))
                runCatching { activeCallback?.onError("VLC playback session is not initialized") }
                return
            }

            val desiredPlay = if (fontWarmInProgress) pendingDesiredPlay else true
            val seekOverride = if (fontWarmInProgress) pendingSeekOverrideMs else null
            val warmSubs = if (fontWarmInProgress) pendingWarmSubtitles.toList() else emptyList()
            val warmDir = if (fontWarmInProgress) pendingWarmSubDir else null
            fontWarmInProgress = false
            pendingDesiredPlay = true
            pendingSeekOverrideMs = null
            pendingWarmSubtitles.clear()
            pendingWarmSubDir = null

            loadInProgress = true
            engineHandler.removeCallbacks(positionTicker)
            engineHandler.removeCallbacks(delayedTracksRefresh)
            runCatching { mp.stop() }
            clearActiveMediaOnEngine()
            activeWarmSubDir = warmDir

            val media: Media = try {
                if (isSeekableFd(mediaFd)) {
                    activeMediaFd = mediaFd
                    Media(vlc, mediaFd.fileDescriptor)
                } else {
                    val ext = PluginServiceKeys.sanitizeExtension(extHint).ifEmpty { "bin" }
                    val tempFile = File(cacheDir, "media_${System.nanoTime()}.$ext")
                    PluginFdTransfer.copyFdToFile(
                        mediaFd,
                        tempFile,
                        maxBytes = PluginVlcContract.MAX_MEDIA_COPY_BYTES
                    )
                    activeMediaTempFile = tempFile
                    Media(vlc, tempFile.absolutePath)
                }
            } catch (t: Throwable) {
                loadInProgress = false
                runCatching { mediaFd.close() }
                clearActiveMediaOnEngine()
                closeBundleFds(subtitleBundle?.getBundle(PluginVlcContract.KEY_SUBTITLE_FDS))
                runCatching { activeCallback?.onError("Unable to open media stream: ${t.message}") }
                return
            }

            media.setHWDecoderEnabled(false, false)
            media.addOption(":avcodec-hw=none")

            val stagedSubs = ArrayList<Pair<File, Boolean>>()
            val subFds = subtitleBundle?.getBundle(PluginVlcContract.KEY_SUBTITLE_FDS)
            val selectedSubName = subtitleBundle?.getString(PluginVlcContract.KEY_SUBTITLE_SELECTED_NAME)
            if (subFds != null) {
                val keys = subFds.keySet().toList()
                for ((idx, key) in keys.withIndex()) {
                    @Suppress("DEPRECATION")
                    val pfd = subFds.getParcelable<ParcelFileDescriptor>(key) ?: continue
                    if (idx >= PluginVlcContract.MAX_SUBTITLE_FILES) {
                        runCatching { pfd.close() }
                        continue
                    }
                    val staged = stageSubtitleFd(pfd, key)
                    if (staged != null) {
                        val isSelected = selectedSubName != null &&
                            (key == selectedSubName || staged.name == selectedSubName)
                        stagedSubs.add(staged to isSelected)
                    }
                }
            }

            val hasWarmSelected = warmSubs.any { it.second }
            if (hasWarmSelected) {
                for (i in stagedSubs.indices) {
                    if (stagedSubs[i].second) {
                        stagedSubs[i] = stagedSubs[i].first to false
                    }
                }
            }
            stagedSubs.addAll(warmSubs)

            pendingStartPositionMs = (seekOverride ?: startPositionMs).coerceAtLeast(0L)
            mp.media = media
            media.release()

            stagedSubs.forEach { (file, isSelected) ->
                runCatching {
                    mp.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(file), isSelected)
                }
            }

            if (!isAudioOnly) {
                val surface = activeSurface
                if (surface != null && surface.isValid && !mp.vlcVout.areViewsAttached()) {
                    attachSurfaceOnEngine(surface, surfaceWidth, surfaceHeight)
                }
            }

            loadInProgress = false
            if (desiredPlay) {
                runCatching { mp.play() }.onFailure { t ->
                    runCatching { activeCallback?.onError("Playback failed to start: ${t.message}") }
                }
            } else {
                runCatching {
                    activeCallback?.onStateChanged(PluginVlcContract.STATE_PAUSED, pendingStartPositionMs, 0L)
                }
            }
        }

        override fun addSubtitle(subFd: ParcelFileDescriptor?, nameHint: String?, select: Boolean) {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid) || subFd == null) {
                runCatching { subFd?.close() }
                return
            }
            val posted = engineHandler.post {
                val mp = mediaPlayer?.takeIf { !it.isReleased }
                if (mp == null) {
                    runCatching { subFd.close() }
                    return@post
                }
                if (fontWarmInProgress) {
                    if (pendingWarmSubtitles.size >= PluginVlcContract.MAX_SUBTITLE_FILES) {
                        runCatching { subFd.close() }
                        return@post
                    }
                    val staged = stageSubtitleFd(subFd, nameHint, ensurePendingWarmSubDir()) ?: return@post
                    if (select) {
                        for (i in pendingWarmSubtitles.indices) {
                            if (pendingWarmSubtitles[i].second) {
                                pendingWarmSubtitles[i] = pendingWarmSubtitles[i].first to false
                            }
                        }
                    }
                    pendingWarmSubtitles.add(staged to select)
                    return@post
                }
                val staged = stageSubtitleFd(subFd, nameHint) ?: return@post
                runCatching {
                    mp.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(staged), select)
                }
                engineHandler.removeCallbacks(delayedTracksRefresh)
                engineHandler.postDelayed(delayedTracksRefresh, 250L)
            }
            if (!posted) {
                runCatching { subFd.close() }
            }
        }

        override fun attachSurface(surface: Surface?, width: Int, height: Int) {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid) || surface == null) {
                runCatching { surface?.release() }
                return
            }
            val done = runOnEngineBlocking(SURFACE_TIMEOUT_MS) {
                attachSurfaceOnEngine(surface, width, height)
            }
            if (!done) {
                runCatching { surface.release() }
            }
        }

        override fun setWindowSize(width: Int, height: Int) {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid) || width <= 0 || height <= 0) return
            engineHandler.post {
                surfaceWidth = width
                surfaceHeight = height
                val mp = mediaPlayer?.takeIf { !it.isReleased } ?: return@post
                runCatching { mp.vlcVout.setWindowSize(width, height) }
            }
        }

        override fun detachSurface() {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid)) return
            runOnEngineBlocking(SURFACE_TIMEOUT_MS) {
                detachSurfaceOnEngine()
            }
        }

        override fun play() {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid)) return
            engineHandler.post {
                if (fontWarmInProgress) {
                    pendingDesiredPlay = true
                    return@post
                }
                mediaPlayer?.takeIf { !it.isReleased }?.let { mp ->
                    runCatching { mp.play() }
                }
            }
        }

        override fun pause() {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid)) return
            engineHandler.post {
                if (fontWarmInProgress) {
                    pendingDesiredPlay = false
                    return@post
                }
                mediaPlayer?.takeIf { !it.isReleased }?.let { mp ->
                    runCatching { mp.pause() }
                }
            }
        }

        override fun stop() {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid)) return
            engineHandler.post {
                if (fontWarmInProgress) {
                    pendingDesiredPlay = false
                    return@post
                }
                engineHandler.removeCallbacks(positionTicker)
                mediaPlayer?.takeIf { !it.isReleased }?.let { mp ->
                    runCatching { mp.stop() }
                }
            }
        }

        override fun seekTo(positionMs: Long) {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid)) return
            engineHandler.post {
                val mp = mediaPlayer?.takeIf { !it.isReleased } ?: return@post
                val target = positionMs.coerceAtLeast(0L)
                if (fontWarmInProgress) {
                    pendingSeekOverrideMs = target
                    return@post
                }
                val dur = runCatching { mp.length.coerceAtLeast(0L) }.getOrDefault(0L)
                val clamped = if (dur > 0L) target.coerceAtMost(dur) else target
                val state = runCatching { mp.playerState }.getOrDefault(IMedia.State.NothingSpecial)
                if (loadInProgress || state == IMedia.State.NothingSpecial || state == IMedia.State.Opening) {
                    pendingStartPositionMs = clamped
                }
                runCatching { mp.time = clamped }
            }
        }

        override fun setRate(rate: Float) {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid) || !rate.isFinite() || rate <= 0f) return
            val clamped = rate.coerceIn(0.25f, 4.0f)
            engineHandler.post {
                pendingRate = clamped
                mediaPlayer?.takeIf { !it.isReleased }?.let { mp ->
                    runCatching { mp.rate = clamped }
                }
            }
        }

        override fun setVolume(volumePercent: Int) {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid)) return
            val clamped = volumePercent.coerceIn(0, 200)
            engineHandler.post {
                pendingVolume = clamped
                mediaPlayer?.takeIf { !it.isReleased }?.let { mp ->
                    runCatching { mp.volume = clamped }
                }
            }
        }

        override fun setAudioTrack(trackId: Int) {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid)) return
            engineHandler.post {
                mediaPlayer?.takeIf { !it.isReleased }?.let { mp ->
                    runCatching { mp.setAudioTrack(trackId) }
                    pushTracksSnapshot()
                }
            }
        }

        override fun setSpuTrack(trackId: Int) {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid)) return
            engineHandler.post {
                mediaPlayer?.takeIf { !it.isReleased }?.let { mp ->
                    runCatching { mp.setSpuTrack(trackId) }
                    pushTracksSnapshot()
                }
            }
        }

        override fun setSpuDelay(delayUs: Long) {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid)) return
            engineHandler.post {
                mediaPlayer?.takeIf { !it.isReleased }?.let { mp ->
                    runCatching { mp.setSpuDelay(delayUs) }
                }
            }
        }

        override fun setEqualizerBands(bandLevelsDb: FloatArray?) {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid)) return
            val copy = bandLevelsDb?.copyOf()
            engineHandler.post {
                pendingEqBands = copy
                applyEqualizerOnEngine(copy)
            }
        }

        override fun parseMetadata(mediaFd: ParcelFileDescriptor?, extHint: String?): Bundle {
            verifyCaller()
            val out = Bundle()
            if (mediaFd == null) {
                return out.apply { putBoolean(PluginServiceKeys.KEY_OK, false) }
            }
            var tempVlc: LibVLC? = null
            var media: Media? = null
            var tempFile: File? = null
            return try {
                tempVlc = synchronized(nativeNewLock) {
                    LibVLC(this@VlcPlaybackService, arrayListOf("--no-video", "--no-audio", "--quiet"))
                }
                media = if (isSeekableFd(mediaFd)) {
                    Media(tempVlc, mediaFd.fileDescriptor)
                } else {
                    val ext = PluginServiceKeys.sanitizeExtension(extHint).ifEmpty { "bin" }
                    val dest = File(cacheDir, "meta_${System.nanoTime()}.$ext")
                    tempFile = dest
                    PluginFdTransfer.copyFdToFile(
                        mediaFd,
                        dest,
                        maxBytes = PluginVlcContract.MAX_MEDIA_COPY_BYTES
                    )
                    Media(tempVlc, dest.absolutePath)
                }
                media.parse(IMedia.Parse.ParseLocal)
                out.apply {
                    putBoolean(PluginServiceKeys.KEY_OK, true)
                    putString(PluginVlcContract.KEY_META_TITLE, media.getMeta(IMedia.Meta.Title).orEmpty())
                    putString(PluginVlcContract.KEY_META_ARTIST, media.getMeta(IMedia.Meta.Artist).orEmpty())
                    putString(PluginVlcContract.KEY_META_ALBUM, media.getMeta(IMedia.Meta.Album).orEmpty())
                    putLong(PluginVlcContract.KEY_META_DURATION_MS, media.duration.takeIf { it > 0L } ?: 0L)
                }
            } catch (t: Throwable) {
                out.apply {
                    putBoolean(PluginServiceKeys.KEY_OK, false)
                    putString(PluginServiceKeys.KEY_ERROR, t.message ?: t.javaClass.simpleName)
                }
            } finally {
                runCatching { media?.release() }
                runCatching { tempVlc?.release() }
                runCatching { mediaFd.close() }
                tempFile?.delete()
            }
        }

        override fun releaseSession() {
            val uid = verifyCaller()
            if (!verifySessionOwner(uid)) return
            runOnEngineBlocking(RELEASE_TIMEOUT_MS) {
                releaseSessionLocked()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    companion object {
        private const val FONT_CACHE_MARKER_NAME = ".fontconfig_warmed"
        private const val POSITION_TICK_MS = 500L
        private const val INIT_TIMEOUT_MS = 20_000L
        private const val SURFACE_TIMEOUT_MS = 1_500L
        private const val RELEASE_TIMEOUT_MS = 2_000L
    }
}
