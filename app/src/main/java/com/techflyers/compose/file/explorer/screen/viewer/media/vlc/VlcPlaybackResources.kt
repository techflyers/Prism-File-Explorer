package com.techflyers.compose.file.explorer.screen.viewer.media.vlc

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager

/**
 * Thread-safe manager for LibVLC audio focus and partial wake lock acquisition/release.
 * Stores an application [Context] when acquired so teardown can always abandon audio focus
 * even after the viewer clears its own context reference.
 */
internal class VlcPlaybackResources(
    private val wakeLockTag: String,
    private val audioContentType: Int,
    private val wakeLockTimeoutMs: Long = 3 * 60 * 60 * 1000L
) {
    private val lock = Any()
    private var appContext: Context? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null

    fun acquire(context: Context) {
        val ctx = context.applicationContext
        synchronized(lock) {
            appContext = ctx
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioFocusRequest == null) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(audioContentType)
                            .build()
                    )
                    .build()
                audioFocusRequest = req
                am.requestAudioFocus(req)
            }
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null && wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, wakeLockTag).apply {
                    setReferenceCounted(false)
                    acquire(wakeLockTimeoutMs)
                }
            }
        }
    }

    fun release(fallbackContext: Context? = null) {
        synchronized(lock) {
            val ctx = appContext ?: fallbackContext?.applicationContext
            ctx?.let { safeCtx ->
                val am = safeCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    audioFocusRequest?.let { req ->
                        runCatching { am?.abandonAudioFocusRequest(req) }
                    }
                }
                audioFocusRequest = null
            }
            wakeLock?.let { wl ->
                runCatching { if (wl.isHeld) wl.release() }
            }
            wakeLock = null
        }
    }
}
