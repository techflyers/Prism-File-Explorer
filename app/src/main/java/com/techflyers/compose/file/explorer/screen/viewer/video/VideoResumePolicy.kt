package com.techflyers.compose.file.explorer.screen.viewer.video

/**
 * Pure policy helpers for saving, keying, and restoring video playback resume positions
 * consistently across ExoPlayer, in-process LibVLC, and the headless VLC plugin.
 */
object VideoResumePolicy {
    const val MIN_RESUMABLE_DURATION_MS = 10_000L
    const val START_THRESHOLD_MS = 3_000L
    const val MIN_END_BUFFER_MS = 2_000L
    const val MAX_END_BUFFER_MS = 10_000L
    const val PLUGIN_SAVE_INTERVAL_MS = 5_000L

    /**
     * Returns true when [positionMs] within a video of length [durationMs] should be persisted
     * for resume playback (supports clips >= 10s when the user enables Resume video playback).
     */
    fun shouldSavePosition(durationMs: Long, positionMs: Long): Boolean {
        if (durationMs < MIN_RESUMABLE_DURATION_MS || positionMs < START_THRESHOLD_MS) {
            return false
        }
        val endBufferMs = (durationMs / 10L).coerceIn(MIN_END_BUFFER_MS, MAX_END_BUFFER_MS)
        return positionMs <= durationMs - endBufferMs
    }

    /**
     * Produces a canonical SharedPreferences key so `file://` URIs and Prism FileProvider
     * `content://` URIs pointing to the same file share a single saved position.
     */
    fun canonicalKey(rawUriString: String, resolvedFilePath: String?): String =
        if (!resolvedFilePath.isNullOrEmpty()) "file:$resolvedFilePath" else rawUriString

    /**
     * Resolves the position to preserve when switching playback engines.
     * Returns `null` when neither an explicit position nor a positive active playback position
     * is available, so the target engine falls back to `savedPositionFor(...)` instead of `0L`.
     */
    fun resolveSwitchPosition(
        explicitPreserveMs: Long?,
        activePositionMs: Long?
    ): Long? = explicitPreserveMs ?: activePositionMs?.takeIf { it > 0L }
}
