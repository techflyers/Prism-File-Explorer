package com.techflyers.prism.plugin.api

/**
 * Shared Intent and headless Binder contract for the companion LibVLC player plugin.
 */
object PluginVlcContract {
    const val ACTION_PLAY_MEDIA = "com.techflyers.prism.action.PLAY_MEDIA"
    const val ACTION_VLC_PLAYBACK = "com.techflyers.prism.plugin.action.VLC_PLAYBACK"
    const val EXTRA_TITLE = "com.techflyers.prism.vlc.EXTRA_TITLE"
    const val EXTRA_START_POSITION_MS = "com.techflyers.prism.vlc.EXTRA_START_POSITION_MS"
    const val EXTRA_SUBTITLE_URIS = "com.techflyers.prism.vlc.EXTRA_SUBTITLE_URIS"
    const val EXTRA_MIME_TYPE = "com.techflyers.prism.vlc.EXTRA_MIME_TYPE"

    const val RESULT_EXTRA_POSITION_MS = "com.techflyers.prism.vlc.RESULT_POSITION_MS"
    const val RESULT_EXTRA_DURATION_MS = "com.techflyers.prism.vlc.RESULT_DURATION_MS"
    const val RESULT_EXTRA_COMPLETED = "com.techflyers.prism.vlc.RESULT_COMPLETED"

    const val STATE_IDLE = 0
    const val STATE_OPENING = 1
    const val STATE_PLAYING = 2
    const val STATE_PAUSED = 3
    const val STATE_BUFFERING = 4
    const val STATE_STOPPED = 5
    const val STATE_ENDED = 6
    const val STATE_ERROR = 7

    const val KEY_SUBTITLE_FDS = "subtitleFds"
    const val KEY_SUBTITLE_SELECTED_NAME = "subtitleSelectedName"

    const val KEY_AUDIO_TRACKS = "audioTracks"
    const val KEY_SPU_TRACKS = "spuTracks"
    const val KEY_TRACK_ID = "id"
    const val KEY_TRACK_NAME = "name"
    const val KEY_TRACK_SELECTED = "selected"

    const val KEY_META_TITLE = "title"
    const val KEY_META_ARTIST = "artist"
    const val KEY_META_ALBUM = "album"
    const val KEY_META_DURATION_MS = "durationMs"

    const val MAX_SUBTITLE_FILES = 16
    const val MAX_SUBTITLE_FILE_BYTES = 16L * 1024L * 1024L
    const val MAX_MEDIA_COPY_BYTES = 512L * 1024L * 1024L
}

/**
 * Shared Bundle keys and validation helpers for companion plugin AIDL services.
 */
object PluginServiceKeys {
    const val KEY_OK = "ok"
    const val KEY_ERROR = "error"
    const val KEY_LOG = "log"
    const val KEY_EXIT_CODE = "exitCode"
    const val KEY_BINARY_MISSING = "binaryMissing"
    const val KEY_NEEDS_PASSWORD = "needsPassword"

    const val KEY_WIDTH = "width"
    const val KEY_HEIGHT = "height"
    const val KEY_ORIG_WIDTH = "origWidth"
    const val KEY_ORIG_HEIGHT = "origHeight"
    const val KEY_FRAME_COUNT = "frameCount"
    const val KEY_DEPTH = "depth"
    const val KEY_FORMAT = "format"
    const val KEY_COLORSPACE = "colorspace"

    const val MAX_SIBLING_FILES = 64
    const val MAX_SIBLING_FILE_BYTES = 16L * 1024L * 1024L
    const val MAX_TEX_BYTES = 32L * 1024L * 1024L
    const val MAX_OUTPUT_PDF_BYTES = 128L * 1024L * 1024L
    const val MAX_IMAGE_FILE_BYTES = 128L * 1024L * 1024L
    const val MAX_IPC_RGBA_BYTES = 128L * 1024L * 1024L
    const val MAX_OFFICE_INPUT_BYTES = 128L * 1024L * 1024L
    const val MAX_OFFICE_OUTPUT_BYTES = 128L * 1024L * 1024L

    val ALLOWED_OFFICE_FORMATS = setOf("pdf", "xlsx")

    fun sanitizeRelativeFilename(raw: String): String? {
        if (raw.isBlank() || raw.length > 160) return null
        if (raw.startsWith('/') || raw.startsWith('\\') || raw.contains(':') || raw.contains('\u0000')) {
            return null
        }
        val parts = raw.replace('\\', '/').split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." || it.any { ch -> ch.code < 0x20 } }) {
            return null
        }
        return parts.joinToString("/")
    }

    fun sanitizeExtension(raw: String?): String {
        val leaf = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        val ext = if (leaf.contains('.')) leaf.substringAfterLast('.') else leaf
        return ext.trim().lowercase().filter { it.isLetterOrDigit() }.take(8)
    }

    fun sanitizeJobName(raw: String?): String {
        val leaf = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        val stem = if (leaf.contains('.')) leaf.substringBeforeLast('.') else leaf
        val cleaned = buildString(stem.length) {
            for (ch in stem) {
                if (ch.code >= 0x20 && ch != '/' && ch != '\\' && ch != '\u0000' && ch != ':') {
                    append(ch)
                } else {
                    append('_')
                }
            }
        }.trim().trim('.')
        if (cleaned.isEmpty() || cleaned == "." || cleaned == ".." || cleaned.contains("..")) {
            return "document"
        }
        return cleaned.take(120)
    }

    private val LOOPBACK_TECTONIC_BUNDLE_REGEX =
        Regex("^http://127\\.0\\.0\\.1:(\\d{1,5})/default_bundle_v\\d+\\.tar$")

    fun isAllowedTectonicBundleUrl(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        if (raw.startsWith("https://", ignoreCase = true)) return true
        val match = LOOPBACK_TECTONIC_BUNDLE_REGEX.matchEntire(raw) ?: return false
        val portStr = match.groupValues[1]
        val port = portStr.toIntOrNull() ?: return false
        return port in 1..65535 && portStr == port.toString()
    }

    fun xmlEscapeAttr(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '&' -> append("&amp;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                else -> append(ch)
            }
        }
    }
}
