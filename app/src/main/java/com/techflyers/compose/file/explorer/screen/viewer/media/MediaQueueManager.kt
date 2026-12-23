package com.techflyers.compose.file.explorer.screen.viewer.media

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType
import com.techflyers.compose.file.explorer.screen.viewer.audio.AudioPlayerActivity
import com.techflyers.compose.file.explorer.screen.viewer.image.ImageViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.video.VideoPlayerActivity
import java.io.File
import java.util.UUID

enum class MediaKind {
    IMAGE,
    VIDEO,
    AUDIO
}

data class MediaQueueEntry(
    val path: String,
    val uri: Uri,
    val kind: MediaKind,
    val mimeType: String,
    val displayName: String
)

data class MediaQueueSession(
    val id: String,
    val entries: List<MediaQueueEntry>,
    val originLabel: String,
    @Volatile var lastActiveIndex: Int = -1
)

/**
 * Shared in-memory queue for seamless mixed-media swiping across Image, Video, and Audio viewers.
 * Avoids Binder's 1 MB TransactionTooLargeException when browsing Recents with 500+ items.
 */
object MediaQueueManager {
    const val EXTRA_MEDIA_QUEUE_ID = "extra_media_queue_id"
    const val EXTRA_MEDIA_QUEUE_INDEX = "extra_media_queue_index"
    const val EXTRA_OPENED_FROM_QUEUE_VIEWER = "extra_opened_from_queue_viewer"
    const val EXTRA_SUPPRESS_AUTOPLAY_ONCE = "extra_suppress_autoplay_once"

    fun shouldAutoLaunchFromQueue(autoplayEnabled: Boolean, suppressOnce: Boolean): Boolean =
        autoplayEnabled && !suppressOnce

    fun shouldPauseAtEndOfQueueItem(
        isFromMediaQueue: Boolean,
        queueSize: Int,
        autoplayEnabled: Boolean
    ): Boolean = isFromMediaQueue && queueSize > 1 && !autoplayEnabled

    fun shouldReturnToQueueActivity(
        hasQueueSession: Boolean,
        queueSize: Int,
        openedFromQueueViewer: Boolean
    ): Boolean = hasQueueSession && queueSize > 1 && !openedFromQueueViewer

    /**
     * When stepping to an image from Video/Audio that was opened on top of an existing
     * queue viewer (`ImageViewerActivity`), finish back to that viewer instead of stacking
     * a duplicate `ImageViewerActivity`.
     */
    fun shouldFinishToExistingQueueViewer(
        targetKind: MediaKind,
        openedFromQueueViewer: Boolean
    ): Boolean = targetKind == MediaKind.IMAGE && openedFromQueueViewer

    private val sessions = LinkedHashMap<String, MediaQueueSession>()
    private val sessionsLock = Any()
    private val imageExtraExts = setOf("svg", "eps", "epsf", "epsi", "ept")

    fun classifyKind(extension: String): MediaKind? {
        val ext = extension.lowercase()
        return when {
            FileMimeType.imageFileType.contains(ext) || ext in imageExtraExts -> MediaKind.IMAGE
            FileMimeType.videoFileType.contains(ext) -> MediaKind.VIDEO
            FileMimeType.audioFileType.contains(ext) -> MediaKind.AUDIO
            else -> null
        }
    }

    fun buildSessionFromHolders(
        context: Context,
        holders: List<ContentHolder>,
        clickedItem: LocalFileHolder,
        originLabel: String = ""
    ): Pair<MediaQueueSession, Int>? {
        val entries = ArrayList<MediaQueueEntry>()
        var clickedIndex = -1
        for (holder in holders) {
            if (holder !is LocalFileHolder || !holder.isFile()) continue
            val kind = classifyKind(holder.extension) ?: continue
            val uri = try {
                FileProvider.getUriForFile(context, "${context.packageName}.provider", holder.file)
            } catch (_: Exception) {
                Uri.fromFile(holder.file)
            }
            val mime = when (kind) {
                MediaKind.IMAGE -> holder.mimeType.takeIf { it.startsWith("image/") } ?: "image/*"
                MediaKind.VIDEO -> holder.mimeType.takeIf { it.startsWith("video/") } ?: "video/*"
                MediaKind.AUDIO -> holder.mimeType.takeIf { it.startsWith("audio/") } ?: "audio/*"
            }
            if (holder.uniquePath == clickedItem.uniquePath) {
                clickedIndex = entries.size
            }
            entries.add(
                MediaQueueEntry(
                    path = holder.file.absolutePath,
                    uri = uri,
                    kind = kind,
                    mimeType = mime,
                    displayName = holder.displayName
                )
            )
        }
        if (entries.isEmpty()) return null
        if (clickedIndex < 0) {
            val kind = classifyKind(clickedItem.extension) ?: return null
            val uri = try {
                FileProvider.getUriForFile(context, "${context.packageName}.provider", clickedItem.file)
            } catch (_: Exception) {
                Uri.fromFile(clickedItem.file)
            }
            clickedIndex = entries.size
            entries.add(
                MediaQueueEntry(
                    path = clickedItem.file.absolutePath,
                    uri = uri,
                    kind = kind,
                    mimeType = when (kind) {
                        MediaKind.IMAGE -> "image/*"
                        MediaKind.VIDEO -> "video/*"
                        MediaKind.AUDIO -> "audio/*"
                    },
                    displayName = clickedItem.displayName
                )
            )
        }
        val session = createSession(entries, originLabel)
        return session to clickedIndex
    }

    fun createSession(entries: List<MediaQueueEntry>, originLabel: String = ""): MediaQueueSession {
        val id = UUID.randomUUID().toString()
        val session = MediaQueueSession(id = id, entries = entries, originLabel = originLabel)
        synchronized(sessionsLock) {
            // Keep session cache bounded in insertion order so newest active sessions are never evicted.
            while (sessions.size >= 16) {
                val oldestKey = sessions.entries.firstOrNull()?.key ?: break
                sessions.remove(oldestKey)
            }
            sessions[id] = session
        }
        return session
    }

    fun getSession(id: String?): MediaQueueSession? =
        if (id.isNullOrEmpty()) null else synchronized(sessionsLock) { sessions[id] }

    fun removeSession(id: String?) {
        if (!id.isNullOrEmpty()) {
            synchronized(sessionsLock) { sessions.remove(id) }
        }
    }

    fun openEntry(
        context: Context,
        session: MediaQueueSession,
        rawIndex: Int,
        replaceCurrent: Boolean = false,
        openedFromQueueViewer: Boolean = false,
        suppressAutoplayOnce: Boolean = false
    ) {
        if (session.entries.isEmpty()) return
        val index = ((rawIndex % session.entries.size) + session.entries.size) % session.entries.size
        session.lastActiveIndex = index
        val entry = session.entries[index]
        val targetClass = when (entry.kind) {
            MediaKind.IMAGE -> ImageViewerActivity::class.java
            MediaKind.VIDEO -> VideoPlayerActivity::class.java
            MediaKind.AUDIO -> AudioPlayerActivity::class.java
        }
        val intent = Intent(context, targetClass).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(entry.uri, entry.mimeType)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    (if (context !is Activity) Intent.FLAG_ACTIVITY_NEW_TASK else 0)
            )
            putExtra("extra_file_path", entry.path)
            putExtra(EXTRA_MEDIA_QUEUE_ID, session.id)
            putExtra(EXTRA_MEDIA_QUEUE_INDEX, index)
            putExtra(EXTRA_OPENED_FROM_QUEUE_VIEWER, openedFromQueueViewer)
            putExtra(EXTRA_SUPPRESS_AUTOPLAY_ONCE, suppressAutoplayOnce)
        }
        context.startActivity(intent)
        if (replaceCurrent && context is Activity) {
            context.finish()
            @Suppress("DEPRECATION")
            context.overridePendingTransition(0, 0)
        }
    }

    /**
     * When exiting a Video or Audio player opened from a multi-item media queue, returns
     * to the queue viewer (ImageViewerActivity) at [currentIndex] with autoplay suppressed
     * for that item so pressing Back does not immediately re-launch the player.
     *
     * Returns `true` if this call launched the queue viewer and finished [activity];
     * `false` if the caller should proceed with a normal `finish()` (e.g. queue viewer is
     * already underneath on the back stack, or this was a standalone/single-item launch).
     */
    fun returnToQueueIfNeeded(activity: Activity, currentIndex: Int): Boolean {
        val sessionId = activity.intent?.getStringExtra(EXTRA_MEDIA_QUEUE_ID)
        val session = getSession(sessionId)
        val openedFromQueue = activity.intent?.getBooleanExtra(EXTRA_OPENED_FROM_QUEUE_VIEWER, false) == true
        val safeIdx = if (session != null && session.entries.isNotEmpty()) {
            currentIndex.coerceIn(0, session.entries.lastIndex)
        } else 0
        if (session != null && session.entries.isNotEmpty()) {
            session.lastActiveIndex = safeIdx
        }
        if (!shouldReturnToQueueActivity(session != null, session?.entries?.size ?: 0, openedFromQueue)) {
            return false
        }
        val entry = session!!.entries[safeIdx]
        val intent = Intent(activity, ImageViewerActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(entry.uri, if (entry.kind == MediaKind.IMAGE) entry.mimeType else "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            putExtra("extra_file_path", entry.path)
            putExtra(EXTRA_MEDIA_QUEUE_ID, session.id)
            putExtra(EXTRA_MEDIA_QUEUE_INDEX, safeIdx)
            putExtra(EXTRA_SUPPRESS_AUTOPLAY_ONCE, true)
        }
        activity.startActivity(intent)
        activity.finish()
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(0, 0)
        return true
    }

    fun pathToUri(context: Context, path: String): Uri {
        val file = File(path)
        return try {
            FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        } catch (_: Exception) {
            Uri.fromFile(file)
        }
    }
}
