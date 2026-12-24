package com.techflyers.prism.plugin.vlc

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.techflyers.prism.plugin.api.PluginCatalog
import com.techflyers.prism.plugin.api.PluginDistribution
import com.techflyers.prism.plugin.api.PluginFdTransfer
import com.techflyers.prism.plugin.api.PluginServiceKeys
import com.techflyers.prism.plugin.api.PluginTrustVerifier
import com.techflyers.prism.plugin.api.PluginVlcContract
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.Locale

/**
 * Companion LibVLC playback Activity for Prism+.
 *
 * Accepts `content://` URIs granted via `FLAG_GRANT_READ_URI_PERMISSION`, plays them using
 * the bundled `libvlc-all` engine (zero runtime downloads, zero storage permissions), and
 * returns playback position/duration/completion via [setResult].
 */
class VlcPlayerActivity : Activity() {

    private var libVlc: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null
    private var mediaFd: ParcelFileDescriptor? = null
    private var fallbackSubDir: File? = null
    private var videoLayout: VLCVideoLayout? = null

    private lateinit var titleView: TextView
    private lateinit var positionView: TextView
    private lateinit var durationView: TextView
    private lateinit var statusView: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var playPauseButton: Button
    private lateinit var muteButton: Button
    private lateinit var controlsBar: LinearLayout

    private var userSeeking = false
    private var isMuted = false
    private var lastPositionMs = 0L
    private var lastDurationMs = 0L
    private var playbackCompleted = false
    private var pendingStartPositionMs = 0L
    // Store as Any? so API 26-32 ART never sees OnBackInvokedCallback in a field signature.
    private var backInvokedCallback: Any? = null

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

    private val uiHandler = Handler(Looper.getMainLooper())
    private val progressTicker = object : Runnable {
        override fun run() {
            val mp = mediaPlayer
            if (mp != null && !userSeeking) {
                val dur = mp.length.coerceAtLeast(0L)
                val pos = mp.time.coerceAtLeast(0L)
                if (dur > 0L) {
                    lastDurationMs = dur
                    durationView.text = formatDuration(dur)
                    seekBar.max = dur.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    seekBar.progress = pos.coerceAtMost(seekBar.max.toLong()).toInt()
                }
                lastPositionMs = pos
                positionView.text = formatDuration(pos)
                playPauseButton.text = if (mp.isPlaying) "Pause" else "Play"
            }
            uiHandler.postDelayed(this, 500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildPlayerView())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val cb = OnBackInvokedCallback { finishWithPlaybackResult() }
            backInvokedCallback = cb
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                cb
            )
        }
        handlePlaybackIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        releasePlayer()
        lastPositionMs = 0L
        lastDurationMs = 0L
        playbackCompleted = false
        userSeeking = false
        isMuted = false
        muteButton.text = "Mute"
        playPauseButton.text = "Pause"
        seekBar.max = 0
        seekBar.progress = 0
        positionView.text = "00:00"
        durationView.text = "00:00"
        handlePlaybackIntent(intent)
    }

    private fun buildPlayerView(): View {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        val vlcView = VLCVideoLayout(this)
        videoLayout = vlcView
        root.addView(
            vlcView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x99000000.toInt())
            setPadding(24, 40, 24, 20)
            addView(Button(this@VlcPlayerActivity).apply {
                text = "Back"
                setOnClickListener { finishWithPlaybackResult() }
            })
            titleView = TextView(this@VlcPlayerActivity).apply {
                text = "Prism LibVLC Plugin"
                setTextColor(Color.WHITE)
                textSize = 16f
                setPadding(24, 0, 12, 0)
            }
            addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(
            topBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        statusView = TextView(this).apply {
            text = ""
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(48, 24, 48, 24)
            visibility = View.GONE
        }
        root.addView(
            statusView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        controlsBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xAA000000.toInt())
            setPadding(24, 16, 24, 36)

            val seekRow = LinearLayout(this@VlcPlayerActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                positionView = TextView(this@VlcPlayerActivity).apply {
                    text = "00:00"
                    setTextColor(Color.WHITE)
                    textSize = 12f
                }
                seekBar = SeekBar(this@VlcPlayerActivity).apply {
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                            if (fromUser) positionView.text = formatDuration(progress.toLong())
                        }
                        override fun onStartTrackingTouch(sb: SeekBar?) {
                            userSeeking = true
                        }
                        override fun onStopTrackingTouch(sb: SeekBar?) {
                            userSeeking = false
                            mediaPlayer?.time = (sb?.progress ?: 0).toLong()
                        }
                    })
                }
                durationView = TextView(this@VlcPlayerActivity).apply {
                    text = "00:00"
                    setTextColor(Color.WHITE)
                    textSize = 12f
                }
                addView(positionView)
                addView(seekBar, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(durationView)
            }
            addView(seekRow)

            val btnRow = LinearLayout(this@VlcPlayerActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                addView(Button(this@VlcPlayerActivity).apply {
                    text = "-10s"
                    setOnClickListener { seekBy(-10_000L) }
                })
                playPauseButton = Button(this@VlcPlayerActivity).apply {
                    text = "Pause"
                    setOnClickListener {
                        val mp = mediaPlayer ?: return@setOnClickListener
                        if (mp.isPlaying) mp.pause() else mp.play()
                        text = if (mp.isPlaying) "Pause" else "Play"
                    }
                }
                addView(playPauseButton)
                addView(Button(this@VlcPlayerActivity).apply {
                    text = "+10s"
                    setOnClickListener { seekBy(10_000L) }
                })
                muteButton = Button(this@VlcPlayerActivity).apply {
                    text = "Mute"
                    setOnClickListener {
                        val mp = mediaPlayer ?: return@setOnClickListener
                        isMuted = !isMuted
                        mp.volume = if (isMuted) 0 else 100
                        text = if (isMuted) "Unmute" else "Mute"
                    }
                }
                addView(muteButton)
            }
            addView(btnRow)
        }
        root.addView(
            controlsBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )

        vlcView.setOnClickListener {
            val show = controlsBar.visibility != View.VISIBLE
            controlsBar.visibility = if (show) View.VISIBLE else View.GONE
            topBar.visibility = if (show) View.VISIBLE else View.GONE
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            topBar.setPadding(24 + bars.left, 20 + bars.top, 24 + bars.right, 20)
            controlsBar.setPadding(24 + bars.left, 16, 24 + bars.right, 20 + bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
        return root
    }

    private fun isTrustedHostCaller(): Boolean {
        val callerPkg = callingPackage?.takeIf { it.isNotBlank() } ?: return false
        val callerUid = runCatching { packageManager.getPackageUid(callerPkg, 0) }.getOrNull() ?: return false
        val expectedHosts = PluginCatalog.expectedHostPackages(distribution, allowDebugSuffix = BuildConfig.DEBUG)
        val result = PluginTrustVerifier.android(this).verifyCallingUid(
            callingUid = callerUid,
            expectedHostPackages = expectedHosts,
            policy = hostPolicy
        )
        return result is PluginTrustVerifier.TrustResult.Trusted
    }

    private fun handlePlaybackIntent(intent: Intent?) {
        if (intent?.action != PluginVlcContract.ACTION_PLAY_MEDIA || !isTrustedHostCaller()) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        val uri: Uri? = intent.data
        if (uri == null || uri.scheme != "content") {
            controlsBar.visibility = View.GONE
            statusView.visibility = View.VISIBLE
            statusView.text =
                "Prism LibVLC Plugin (${BuildConfig.ENGINE_VERSION})\n" +
                    "Flavor: ${BuildConfig.DISTRIBUTION_FLAVOR}\n\n" +
                    "Open a video or audio file in Prism+ and choose LibVLC."
            return
        }

        statusView.visibility = View.GONE
        controlsBar.visibility = View.VISIBLE
        titleView.text = intent.getStringExtra(PluginVlcContract.EXTRA_TITLE)
            ?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment
            ?: "Media"
        pendingStartPositionMs = intent.getLongExtra(PluginVlcContract.EXTRA_START_POSITION_MS, 0L)
            .coerceAtLeast(0L)
        lastPositionMs = 0L
        lastDurationMs = 0L
        playbackCompleted = false

        val pfd = try {
            contentResolver.openFileDescriptor(uri, "r")
        } catch (t: Throwable) {
            showError("Cannot open media URI: ${t.message}")
            return
        }
        if (pfd == null) {
            showError("Media URI returned no file descriptor.")
            return
        }
        mediaFd = pfd

        try {
            val vlc = LibVLC(this, arrayListOf("--audio-time-stretch", "--avcodec-hw=none"))
            val mp = MediaPlayer(vlc)
            libVlc = vlc
            mediaPlayer = mp

            val layout = videoLayout
            if (layout != null) {
                mp.attachViews(layout, null, true, false)
            }

            val media = Media(vlc, pfd.fileDescriptor)
            media.setHWDecoderEnabled(false, false)
            media.addOption(":avcodec-hw=none")
            @Suppress("DEPRECATION")
            val subtitles: ArrayList<Uri>? = intent.getParcelableArrayListExtra(PluginVlcContract.EXTRA_SUBTITLE_URIS)
            val stagedSubs = stageSubtitleUris(subtitles)
            mp.media = media
            media.release()
            stagedSubs.forEachIndexed { idx, file ->
                runCatching {
                    mp.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(file), idx == 0)
                }
            }

            mp.setEventListener { event ->
                when (event.type) {
                    MediaPlayer.Event.Playing -> {
                        val seekTarget = pendingStartPositionMs
                        if (seekTarget > 0L) {
                            pendingStartPositionMs = 0L
                            uiHandler.post {
                                mediaPlayer?.takeIf { !it.isReleased }?.time = seekTarget
                            }
                        }
                    }
                    MediaPlayer.Event.EndReached -> {
                        playbackCompleted = true
                        uiHandler.post { finishWithPlaybackResult() }
                    }
                    MediaPlayer.Event.EncounteredError -> {
                        showError("LibVLC encountered a playback error for this file.")
                    }
                }
            }
            mp.play()
            uiHandler.removeCallbacks(progressTicker)
            uiHandler.post(progressTicker)
        } catch (t: Throwable) {
            releasePlayer()
            showError("Failed to initialize LibVLC: ${t.message}")
        }
    }

    private fun seekBy(deltaMs: Long) {
        val mp = mediaPlayer ?: return
        val target = (mp.time + deltaMs).coerceAtLeast(0L)
        mp.time = if (lastDurationMs > 0L) target.coerceAtMost(lastDurationMs) else target
    }

    private fun showError(msg: String) {
        uiHandler.post {
            statusView.text = msg
            statusView.visibility = View.VISIBLE
        }
    }

    private fun finishWithPlaybackResult() {
        val result = Intent().apply {
            putExtra(PluginVlcContract.RESULT_EXTRA_POSITION_MS, lastPositionMs)
            putExtra(PluginVlcContract.RESULT_EXTRA_DURATION_MS, lastDurationMs)
            putExtra(PluginVlcContract.RESULT_EXTRA_COMPLETED, playbackCompleted)
        }
        setResult(RESULT_OK, result)
        finish()
    }

    // API 33+ uses OnBackInvokedCallback registered in onCreate; keep onBackPressed for API 26-32.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        finishWithPlaybackResult()
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(progressTicker)
        mediaPlayer?.let {
            lastPositionMs = it.time.coerceAtLeast(0L)
            lastDurationMs = it.length.coerceAtLeast(0L)
            if (it.isPlaying) it.pause()
        }
    }

    override fun onResume() {
        super.onResume()
        if (mediaPlayer != null) {
            uiHandler.removeCallbacks(progressTicker)
            uiHandler.post(progressTicker)
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (backInvokedCallback as? OnBackInvokedCallback)?.let {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
            }
            backInvokedCallback = null
        }
        uiHandler.removeCallbacks(progressTicker)
        releasePlayer()
        super.onDestroy()
    }

    private fun stageSubtitleUris(subtitles: List<Uri>?): List<File> {
        if (subtitles.isNullOrEmpty()) return emptyList()
        val dir = File(cacheDir, "fallback_subs_${System.nanoTime()}").apply { mkdirs() }
        fallbackSubDir = dir
        val rootCanon = runCatching { dir.canonicalPath + File.separator }.getOrNull() ?: return emptyList()
        val staged = ArrayList<File>()
        for (subUri in subtitles) {
            if (staged.size >= PluginVlcContract.MAX_SUBTITLE_FILES) break
            if (subUri.scheme != "content") continue
            val pfd = runCatching { contentResolver.openFileDescriptor(subUri, "r") }.getOrNull() ?: continue
            val statSize = runCatching { pfd.statSize }.getOrDefault(-1L)
            if (statSize > PluginVlcContract.MAX_SUBTITLE_FILE_BYTES) {
                runCatching { pfd.close() }
                continue
            }
            val displayName = runCatching {
                contentResolver.query(subUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: subUri.lastPathSegment.orEmpty()
            val fallbackExt = PluginServiceKeys.sanitizeExtension(displayName).ifEmpty { "srt" }
            val safeName = PluginServiceKeys.sanitizeRelativeFilename(displayName)
                ?: "subtitle_${System.nanoTime()}.$fallbackExt"
            val dest = File(dir, safeName)
            val ok = runCatching {
                if (!dest.canonicalPath.startsWith(rootCanon)) {
                    runCatching { pfd.close() }
                    return@runCatching false
                }
                dest.parentFile?.mkdirs()
                PluginFdTransfer.copyFdToFile(pfd, dest, maxBytes = PluginVlcContract.MAX_SUBTITLE_FILE_BYTES)
                dest.isFile && dest.length() > 0L
            }.getOrElse {
                runCatching { pfd.close() }
                dest.delete()
                false
            }
            if (ok) staged.add(dest)
        }
        return staged
    }

    private fun releasePlayer() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.detachViews()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        runCatching { libVlc?.release() }
        libVlc = null
        runCatching { mediaFd?.close() }
        mediaFd = null
        fallbackSubDir?.deleteRecursively()
        fallbackSubDir = null
    }

    private fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hrs > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }
}
