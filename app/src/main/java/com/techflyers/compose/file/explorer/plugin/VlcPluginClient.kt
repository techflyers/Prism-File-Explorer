package com.techflyers.compose.file.explorer.plugin

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.Surface
import com.techflyers.prism.plugin.api.IVlcPlaybackCallback
import com.techflyers.prism.plugin.api.IVlcPlaybackService
import com.techflyers.prism.plugin.api.PluginFdTransfer
import com.techflyers.prism.plugin.api.PluginProtocol
import com.techflyers.prism.plugin.api.PluginServiceClient
import com.techflyers.prism.plugin.api.PluginServiceKeys
import com.techflyers.prism.plugin.api.PluginVlcContract
import com.techflyers.prism.plugin.api.PrismPlugin
import java.io.File

/**
 * Host IPC client managing a persistent, certificate-verified Binder session with
 * `plugins/vlc`'s headless [IVlcPlaybackService] on API 26+.
 *
 * Unlike short-lived RPC plugins (`latex`/`magick`), active playback sessions bind
 * directly via [PluginServiceClient.bind] without wrapping playback in the 25s kill timeout.
 */
class VlcPluginClient(
    private val onDisconnected: (reason: String) -> Unit = {}
) {
    data class RemoteTrack(
        val id: Int,
        val name: String,
        val selected: Boolean
    )

    data class RemoteMetadata(
        val title: String?,
        val artist: String?,
        val album: String?,
        val durationMs: Long
    )

    interface Listener {
        fun onStateChanged(state: Int, positionMs: Long, durationMs: Long)
        fun onPositionChanged(positionMs: Long, durationMs: Long, isPlaying: Boolean)
        fun onVideoSizeChanged(width: Int, height: Int)
        fun onTracksChanged(audioTracks: List<RemoteTrack>, spuTracks: List<RemoteTrack>)
        fun onError(message: String)
        fun onEnded()
    }

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var activeService: IVlcPlaybackService? = null

    @Volatile
    private var releaseRequested: Boolean = false

    private val client = PluginServiceClient(
        plugin = PrismPlugin.VLC,
        distribution = HostPluginRegistry.distribution,
        allowDebugSuffix = HostPluginRegistry.allowDebugSuffix,
        trustPolicyProvider = HostPluginRegistry::trustPolicy,
        userApprovedCertsProvider = {
            appContextRef?.let(HostPluginRegistry::loadApprovedCerts).orEmpty()
        },
        metadataReader = { binder ->
            val svc = IVlcPlaybackService.Stub.asInterface(binder)
                ?: throw IllegalStateException("Null IVlcPlaybackService binder")
            PluginProtocol.PluginMetadata(
                pluginId = svc.pluginId.orEmpty(),
                protocolVersion = svc.protocolVersion,
                engineVersion = svc.engineVersion.orEmpty(),
                remotePid = svc.pid
            )
        },
        onDisconnected = { reason ->
            val hadSession = activeService != null
            activeService = null
            if (hadSession && !releaseRequested) {
                onDisconnected(reason)
            }
        }
    )

    val isSessionActive: Boolean
        get() = activeService?.asBinder()?.isBinderAlive == true

    /**
     * Binds and starts a headless session. MUST be called off the main thread.
     */
    fun connectAndStart(
        context: Context,
        audioOnly: Boolean,
        listener: Listener
    ): PluginServiceClient.BindResult {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        releaseRequested = false

        val bindResult = client.bind(appCtx)
        val ready = when (bindResult) {
            is PluginServiceClient.BindResult.Ready -> bindResult
            else -> return bindResult
        }
        val svc = IVlcPlaybackService.Stub.asInterface(ready.binder)
            ?: return PluginServiceClient.BindResult.Unavailable("Null IVlcPlaybackService binder")

        val cb = object : IVlcPlaybackCallback.Stub() {
            override fun onStateChanged(state: Int, positionMs: Long, durationMs: Long) {
                listener.onStateChanged(state, positionMs, durationMs)
            }

            override fun onPositionChanged(positionMs: Long, durationMs: Long, isPlaying: Boolean) {
                listener.onPositionChanged(positionMs, durationMs, isPlaying)
            }

            override fun onVideoSizeChanged(width: Int, height: Int) {
                listener.onVideoSizeChanged(width, height)
            }

            override fun onTracksChanged(tracksBundle: Bundle?) {
                val audio = parseTrackList(tracksBundle, PluginVlcContract.KEY_AUDIO_TRACKS)
                val spu = parseTrackList(tracksBundle, PluginVlcContract.KEY_SPU_TRACKS)
                listener.onTracksChanged(audio, spu)
            }

            override fun onError(message: String?) {
                listener.onError(message ?: "LibVLC plugin playback error")
            }

            override fun onEnded() {
                listener.onEnded()
            }
        }

        val started = runCatching { svc.startSession(audioOnly, cb) }.getOrDefault(false)
        if (!started) {
            client.unbind(appCtx, killRemote = false)
            return PluginServiceClient.BindResult.Unavailable("LibVLC plugin failed to initialize playback session")
        }
        activeService = svc
        if (!svc.asBinder().isBinderAlive) {
            activeService = null
            client.unbind(appCtx, killRemote = false)
            return PluginServiceClient.BindResult.Unavailable("LibVLC plugin died during session startup")
        }
        return ready
    }

    fun loadMedia(
        context: Context,
        mediaUri: Uri,
        startPositionMs: Long,
        subtitles: List<Pair<Uri, String>> = emptyList(),
        selectedSubtitleName: String? = null
    ): Boolean {
        val svc = activeService ?: return false
        val openedFds = ArrayList<ParcelFileDescriptor>()
        return try {
            val mediaFd = openReadOnlyFd(context, mediaUri) ?: return false
            openedFds.add(mediaFd)
            val extHint = resolveExtHint(mediaUri)

            val subFds = Bundle()
            var count = 0
            for ((subUri, subName) in subtitles) {
                if (count >= PluginVlcContract.MAX_SUBTITLE_FILES) break
                val safeName = PluginServiceKeys.sanitizeRelativeFilename(subName) ?: continue
                val subFd = openReadOnlyFd(context, subUri) ?: continue
                val statSize = runCatching { subFd.statSize }.getOrDefault(-1L)
                if (statSize > PluginVlcContract.MAX_SUBTITLE_FILE_BYTES) {
                    runCatching { subFd.close() }
                    continue
                }
                openedFds.add(subFd)
                subFds.putParcelable(safeName, subFd)
                count++
            }
            val subtitleBundle = if (count > 0) {
                Bundle().apply {
                    putBundle(PluginVlcContract.KEY_SUBTITLE_FDS, subFds)
                    selectedSubtitleName?.let {
                        PluginServiceKeys.sanitizeRelativeFilename(it)?.let { safe ->
                            putString(PluginVlcContract.KEY_SUBTITLE_SELECTED_NAME, safe)
                        }
                    }
                }
            } else null

            svc.loadMedia(mediaFd, extHint, startPositionMs.coerceAtLeast(0L), subtitleBundle)
            true
        } catch (_: Throwable) {
            false
        } finally {
            openedFds.forEach { runCatching { it.close() } }
        }
    }

    fun addSubtitle(context: Context, subUri: Uri, nameHint: String, select: Boolean): Boolean {
        val svc = activeService ?: return false
        val safeName = PluginServiceKeys.sanitizeRelativeFilename(nameHint) ?: "subtitle.srt"
        val fd = openReadOnlyFd(context, subUri) ?: return false
        return try {
            val statSize = runCatching { fd.statSize }.getOrDefault(-1L)
            if (statSize > PluginVlcContract.MAX_SUBTITLE_FILE_BYTES) return false
            svc.addSubtitle(fd, safeName, select)
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { fd.close() }
        }
    }

    fun attachSurface(surface: Surface, width: Int, height: Int): Boolean {
        val svc = activeService ?: return false
        return runCatching {
            svc.attachSurface(surface, width.coerceAtLeast(1), height.coerceAtLeast(1))
            true
        }.getOrDefault(false)
    }

    fun setWindowSize(width: Int, height: Int) {
        val svc = activeService ?: return
        if (width <= 0 || height <= 0) return
        runCatching { svc.setWindowSize(width, height) }
    }

    fun detachSurface() {
        val svc = activeService ?: return
        runCatching { svc.detachSurface() }
    }

    fun play() {
        runCatching { activeService?.play() }
    }

    fun pause() {
        runCatching { activeService?.pause() }
    }

    fun stop() {
        runCatching { activeService?.stop() }
    }

    fun seekTo(positionMs: Long) {
        runCatching { activeService?.seekTo(positionMs.coerceAtLeast(0L)) }
    }

    fun setRate(rate: Float) {
        if (!rate.isFinite() || rate <= 0f) return
        runCatching { activeService?.setRate(rate) }
    }

    fun setVolume(volumePercent: Int) {
        runCatching { activeService?.setVolume(volumePercent.coerceIn(0, 200)) }
    }

    fun setAudioTrack(trackId: Int) {
        runCatching { activeService?.setAudioTrack(trackId) }
    }

    fun setSpuTrack(trackId: Int) {
        runCatching { activeService?.setSpuTrack(trackId) }
    }

    fun setSpuDelay(delayUs: Long) {
        runCatching { activeService?.setSpuDelay(delayUs) }
    }

    fun setEqualizerBands(bandLevelsDb: FloatArray) {
        runCatching { activeService?.setEqualizerBands(bandLevelsDb) }
    }

    fun release(context: Context?) {
        releaseRequested = true
        val svc = activeService
        activeService = null
        runCatching { svc?.releaseSession() }
        val ctx = context?.applicationContext ?: appContextRef
        if (ctx != null) {
            client.unbind(ctx, killRemote = false)
        }
    }

    companion object {
        private const val META_TIMEOUT_MS = 10_000L

        @Volatile
        private var metaAppContextRef: Context? = null

        private val metadataClient = PluginServiceClient(
            plugin = PrismPlugin.VLC,
            distribution = HostPluginRegistry.distribution,
            allowDebugSuffix = HostPluginRegistry.allowDebugSuffix,
            trustPolicyProvider = HostPluginRegistry::trustPolicy,
            userApprovedCertsProvider = {
                metaAppContextRef?.let(HostPluginRegistry::loadApprovedCerts).orEmpty()
            },
            metadataReader = { binder ->
                val svc = IVlcPlaybackService.Stub.asInterface(binder)
                    ?: throw IllegalStateException("Null IVlcPlaybackService binder")
                PluginProtocol.PluginMetadata(
                    pluginId = svc.pluginId.orEmpty(),
                    protocolVersion = svc.protocolVersion,
                    engineVersion = svc.engineVersion.orEmpty(),
                    remotePid = svc.pid
                )
            }
        )

        /**
         * Returns true when a trusted `plugins/vlc` APK exposing the headless
         * [PluginVlcContract.ACTION_VLC_PLAYBACK] service is installed (API 26+).
         */
        fun isHeadlessPluginAvailable(context: Context): Boolean {
            val trusted = HostPluginRegistry.inspect(context, PrismPlugin.VLC)
                as? HostPluginRegistry.PluginInstallState.InstalledTrusted
                ?: return false
            val probe = Intent(PluginVlcContract.ACTION_VLC_PLAYBACK).setPackage(trusted.packageName)
            return runCatching { context.packageManager.resolveService(probe, 0) }.getOrNull() != null
        }

        fun parseMetadata(context: Context, uri: Uri, extHint: String? = null): RemoteMetadata? {
            val appCtx = context.applicationContext
            metaAppContextRef = appCtx
            if (!isHeadlessPluginAvailable(appCtx)) return null
            val fd = openReadOnlyFd(appCtx, uri) ?: return null
            val fp = com.techflyers.prism.plugin.api.PluginSessionGuard.ResourceFingerprint(
                id = "meta:${uri.lastPathSegment ?: "media"}",
                length = runCatching { fd.statSize }.getOrDefault(0L).coerceAtLeast(0L),
                lastModified = 0L
            )
            return try {
                val res = metadataClient.callGuarded(appCtx, fp, timeoutMs = META_TIMEOUT_MS) { ready ->
                    val svc = IVlcPlaybackService.Stub.asInterface(ready.binder)
                        ?: throw IllegalStateException("Null IVlcPlaybackService binder")
                    svc.parseMetadata(fd, extHint ?: resolveExtHint(uri))
                }
                val bundle = res.getOrNull() ?: return null
                if (!bundle.getBoolean(PluginServiceKeys.KEY_OK, false)) return null
                RemoteMetadata(
                    title = bundle.getString(PluginVlcContract.KEY_META_TITLE)?.takeIf { it.isNotBlank() },
                    artist = bundle.getString(PluginVlcContract.KEY_META_ARTIST)?.takeIf { it.isNotBlank() },
                    album = bundle.getString(PluginVlcContract.KEY_META_ALBUM)?.takeIf { it.isNotBlank() },
                    durationMs = bundle.getLong(PluginVlcContract.KEY_META_DURATION_MS, 0L).coerceAtLeast(0L)
                )
            } finally {
                runCatching { fd.close() }
                metadataClient.unbind(appCtx, killRemote = false)
            }
        }

        private fun openReadOnlyFd(context: Context, uri: Uri): ParcelFileDescriptor? = when (uri.scheme?.lowercase()) {
            "file", null -> uri.path?.let { path ->
                val f = File(path)
                if (f.isFile) runCatching { PluginFdTransfer.openReadOnly(f) }.getOrNull() else null
            }
            "content" -> runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
            else -> null
        }

        private fun resolveExtHint(uri: Uri): String {
            val raw = uri.lastPathSegment ?: uri.path.orEmpty()
            return PluginServiceKeys.sanitizeExtension(raw)
        }

        private fun parseTrackList(bundle: Bundle?, key: String): List<RemoteTrack> {
            bundle ?: return emptyList()
            val rawList: ArrayList<Bundle>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                bundle.getParcelableArrayList(key, Bundle::class.java)
            } else {
                @Suppress("DEPRECATION")
                bundle.getParcelableArrayList(key)
            }
            return rawList?.mapNotNull { entry ->
                val id = entry.getInt(PluginVlcContract.KEY_TRACK_ID, -1)
                if (id == -1) return@mapNotNull null
                RemoteTrack(
                    id = id,
                    name = entry.getString(PluginVlcContract.KEY_TRACK_NAME).orEmpty().ifBlank { "Track #$id" },
                    selected = entry.getBoolean(PluginVlcContract.KEY_TRACK_SELECTED, false)
                )
            }.orEmpty()
        }
    }
}
