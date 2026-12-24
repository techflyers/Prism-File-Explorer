package com.techflyers.compose.file.explorer.screen.viewer.audio

import android.net.Uri
import androidx.activity.compose.setContent
import androidx.core.content.FileProvider
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType
import com.techflyers.compose.file.explorer.screen.viewer.ViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.audio.ui.MusicPlayerScreen
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme
import java.io.File

import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveMediaQueueManager

class AudioPlayerActivity : ViewerActivity() {
    override fun onCreateNewInstance(
        uri: Uri,
        uid: String
    ): ViewerInstance {
        val mediaQueueSession = com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager.getSession(
            intent.getStringExtra(com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager.EXTRA_MEDIA_QUEUE_ID)
        )
        if (mediaQueueSession != null && mediaQueueSession.entries.isNotEmpty()) {
            val audioEntries = mediaQueueSession.entries.filter {
                it.kind == com.techflyers.compose.file.explorer.screen.viewer.media.MediaKind.AUDIO
            }
            val currentIdx = intent.getIntExtra(
                com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager.EXTRA_MEDIA_QUEUE_INDEX,
                0
            ).coerceIn(0, mediaQueueSession.entries.lastIndex)
            val currentEntry = mediaQueueSession.entries[currentIdx]
            val playlist = if (audioEntries.isNotEmpty()) audioEntries.map { it.uri } else listOf(currentEntry.uri)
            return AudioPlayerInstance(
                uri = currentEntry.uri,
                id = uid,
                playlist = playlist,
                isFromMediaQueue = true,
                mediaQueueSize = mediaQueueSession.entries.size
            )
        }

        val archiveSession = ArchiveMediaQueueManager.getOrCreateSession(intent)
        if (archiveSession != null && archiveSession.items.isNotEmpty()) {
            val playlist = archiveSession.items.map { Uri.fromFile(File(it.destinationPath)) }
            val initialIndex = intent.getIntExtra(
                ArchiveMediaQueueManager.EXTRA_ARCHIVE_INITIAL_INDEX,
                0
            ).coerceIn(0, playlist.lastIndex)
            val initialUri = playlist.getOrElse(initialIndex) { uri }
            ArchiveMediaQueueManager.prefetchWindow(archiveSession, initialIndex, windowSize = 2)
            return AudioPlayerInstance(initialUri, uid, playlist, archiveSession)
        }

        // Scan parent folder for sibling audio files
        val filePath = resolveFilePath(uri)
        android.util.Log.d("AudioPlayerActivity", "onCreateNewInstance: uri=$uri, resolvedPath=$filePath")
        val initialUri = if (filePath != null) Uri.fromFile(File(filePath)) else uri
        val playlist = if (filePath != null) buildFolderPlaylist(filePath) else listOf(initialUri)
        android.util.Log.d("AudioPlayerActivity", "Playlist size: ${playlist.size}")
        return AudioPlayerInstance(initialUri, uid, playlist)
    }

    override fun onReady(instance: ViewerInstance) {
        val exitOrReturnToQueue: () -> Unit = {
            val mq = com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager.getSession(
                intent.getStringExtra(com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager.EXTRA_MEDIA_QUEUE_ID)
            )
            val fallbackIdx = intent.getIntExtra(
                com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager.EXTRA_MEDIA_QUEUE_INDEX,
                0
            )
            val activeIdx = mq?.lastActiveIndex?.takeIf { it >= 0 } ?: fallbackIdx
            if (!com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager.returnToQueueIfNeeded(this, activeIdx)) {
                finish()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                exitOrReturnToQueue()
            }
        })

        setContent {
            FileExplorerTheme {
                com.techflyers.compose.file.explorer.common.ui.ProvideAdaptiveLayout {
                    MusicPlayerScreen(
                        audioPlayerInstance = instance as AudioPlayerInstance,
                        onClosed = exitOrReturnToQueue,
                        onDelete = { uri ->
                            val path = resolveFilePath(this, uri, intent.getStringExtra("extra_file_path"))
                            val deleted = if (path != null) {
                                File(path).delete()
                            } else {
                                runCatching { contentResolver.delete(uri, null, null) }.getOrDefault(0) > 0
                            }
                            if (deleted) onFileDeleted(path)
                            deleted
                        }
                    )
                }
            }
        }
    }

    /**
     * Scans the parent directory of the resolved file path for audio files,
     * creating a sorted playlist of file URIs for reliable internal playback.
     */
    private fun buildFolderPlaylist(filePath: String): List<Uri> {
        return try {
            val currentFile = File(filePath)
            val parentDir = currentFile.parentFile ?: return listOf(Uri.fromFile(currentFile))

            if (!parentDir.exists() || !parentDir.isDirectory) {
                android.util.Log.w("AudioPlayerActivity", "Parent dir not accessible: ${parentDir.absolutePath}")
                return listOf(Uri.fromFile(currentFile))
            }

            val audioExtensions = FileMimeType.audioFileType.toSet()
            val audioFiles = parentDir.listFiles()
                ?.filter { it.isFile && audioExtensions.contains(it.extension.lowercase()) }
                ?.sortedBy { it.name.lowercase() }
                ?: run {
                    android.util.Log.w("AudioPlayerActivity", "listFiles returned null for: ${parentDir.absolutePath}")
                    return listOf(Uri.fromFile(currentFile))
                }

            android.util.Log.d("AudioPlayerActivity", "Found ${audioFiles.size} audio files in ${parentDir.absolutePath}")

            if (audioFiles.isEmpty()) return listOf(Uri.fromFile(currentFile))

            audioFiles.map { Uri.fromFile(it) }
        } catch (e: Exception) {
            android.util.Log.e("AudioPlayerActivity", "buildFolderPlaylist failed: ${e.message}")
            listOf(Uri.fromFile(File(filePath)))
        }
    }

    /**
     * Attempts to resolve a file:// or content:// URI to an absolute file path.
     * Tries multiple strategies in order of reliability.
     */
    private fun resolveFilePath(uri: Uri): String? {
        return resolveFilePath(this, uri, intent.getStringExtra("extra_file_path"))
    }

    companion object {
        fun resolveFilePath(context: android.content.Context, uri: Uri, extraPath: String? = null): String? {
            // 1. Check if the caller provided the real path directly (via "extra_file_path" Intent extra)
            if (!extraPath.isNullOrEmpty() && File(extraPath).exists()) {
                android.util.Log.d("AudioPlayerActivity", "Path resolved from Intent extra: $extraPath")
                return extraPath
            }

            // 2. file:// scheme — path is directly in the URI
            if (uri.scheme == "file") {
                val path = uri.path
                android.util.Log.d("AudioPlayerActivity", "Path resolved from file URI: $path")
                return path
            }

            // 3. content:// scheme — try MediaStore _data column
            if (uri.scheme == "content") {
                try {
                    context.contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { cursor ->
                        val pathIndex = cursor.getColumnIndex("_data")
                        if (pathIndex >= 0 && cursor.moveToFirst()) {
                            val path = cursor.getString(pathIndex)
                            if (!path.isNullOrEmpty() && File(path).exists()) {
                                android.util.Log.d("AudioPlayerActivity", "Path resolved from MediaStore: $path")
                                return path
                            }
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.w("AudioPlayerActivity", "MediaStore query failed: ${e.message}")
                }

                // 4. FileProvider URI — parse the path segment
                val uriPath = uri.path ?: return null
                val externalStorage = android.os.Environment.getExternalStorageDirectory().absolutePath

                // FileProvider paths configured in provider_paths.xml:
                // <root-path path="." name="storage_root" />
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
                            android.util.Log.d("AudioPlayerActivity", "Path resolved from FileProvider heuristic: $candidate")
                            return candidate
                        }
                    }
                }

                android.util.Log.w("AudioPlayerActivity", "Could not resolve path for URI: $uri")
            }

            return null
        }
    }
}