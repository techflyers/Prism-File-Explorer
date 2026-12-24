package com.techflyers.compose.file.explorer.screen.viewer.media.vlc

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.interfaces.IMedia
import java.io.File
import java.io.FileOutputStream

/**
 * Safely opens local file paths, FileProvider URIs, or external SAF `content://` URIs
 * as a LibVLC [Media] instance while retaining any [ParcelFileDescriptor] until release.
 */
object VlcMediaSourceHelper {

    data class OpenedMedia(
        val media: Media,
        private val pfd: ParcelFileDescriptor? = null,
        private val tempFile: File? = null
    ) : AutoCloseable {
        override fun close() {
            runCatching { media.release() }
            runCatching { pfd?.close() }
            runCatching { tempFile?.delete() }
        }
    }

    fun openMedia(
        context: Context,
        libVLC: LibVLC,
        uri: Uri,
        forceSoftwareDecoding: Boolean = true
    ): OpenedMedia? {
        val opened = when (uri.scheme?.lowercase()) {
            "file", null -> {
                val path = uri.path ?: return null
                OpenedMedia(Media(libVLC, path))
            }

            "content" -> {
                val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
                if (pfd != null) {
                    OpenedMedia(Media(libVLC, pfd.fileDescriptor), pfd = pfd)
                } else {
                    val temp = copyContentToTempCache(context, uri) ?: return null
                    OpenedMedia(Media(libVLC, temp.absolutePath), tempFile = temp)
                }
            }

            else -> {
                OpenedMedia(Media(libVLC, uri))
            }
        }

        opened.media.apply {
            if (forceSoftwareDecoding) {
                setHWDecoderEnabled(false, false)
                addOption(":avcodec-hw=none")
            } else {
                setHWDecoderEnabled(true, true)
            }
        }
        return opened
    }

    fun parseDurationAndMetadata(
        context: Context,
        uri: Uri,
        onParsed: (title: String?, artist: String?, album: String?, durationMs: Long) -> Unit
    ) {
        if (uri.scheme == "file") {
            val file = uri.path?.let(::File)
            if (file == null || !file.isFile || file.length() < 64L || file.extension.equals("bin", ignoreCase = true)) {
                return
            }
        }
        val libVlc = VlcEngine.createLibVlc(context, arrayListOf("--no-video", "--no-audio", "--quiet")) ?: return
        var opened: OpenedMedia? = null
        try {
            opened = openMedia(context, libVlc, uri, forceSoftwareDecoding = true) ?: return
            val media = opened.media
            media.parse(IMedia.Parse.ParseLocal)
            val title = media.getMeta(IMedia.Meta.Title)?.takeIf { it.isNotBlank() }
            val artist = media.getMeta(IMedia.Meta.Artist)?.takeIf { it.isNotBlank() }
            val album = media.getMeta(IMedia.Meta.Album)?.takeIf { it.isNotBlank() }
            val durationMs = media.duration.takeIf { it > 0L } ?: 0L
            onParsed(title, artist, album, durationMs)
        } catch (_: Throwable) {
        } finally {
            opened?.close()
            runCatching { libVlc.release() }
        }
    }

    private fun copyContentToTempCache(context: Context, uri: Uri): File? {
        val dir = File(context.cacheDir, "vlc_stream_cache").apply { mkdirs() }
        val ext = uri.lastPathSegment?.substringAfterLast('.', "")?.takeIf { it.length in 1..6 } ?: "bin"
        val outFile = File(dir, "${System.currentTimeMillis()}.$ext")
        return try {
            val stream = context.contentResolver.openInputStream(uri)
            if (stream == null) {
                outFile.delete()
                return null
            }
            stream.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
            if (outFile.isFile && outFile.length() > 0L) {
                outFile
            } else {
                outFile.delete()
                null
            }
        } catch (_: Throwable) {
            outFile.delete()
            null
        }
    }
}
