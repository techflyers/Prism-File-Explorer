package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.common.toFormattedSize
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

object GalleryBadgeMetadata {
    private val badgeCache = LruCache<String, String>(512)
    private val textPreviewCache = LruCache<String, String>(512)
    private val metadataSemaphore = Semaphore(2)

    private val extraTextCodeExtensions = setOf(
        "txt", "md", "markdown", "rst", "log", "json", "xml", "yaml", "yml", "toml", "ini", "cfg",
        "conf", "properties", "csv", "tsv", "kt", "kts", "java", "py", "js", "mjs", "cjs", "ts",
        "tsx", "jsx", "c", "h", "cpp", "hpp", "cc", "cs", "go", "rs", "rb", "php", "sh", "bash",
        "zsh", "sql", "html", "htm", "css", "scss", "gradle", "swift", "dart", "lua", "tex"
    )

    fun isTextOrCodeFile(item: ContentHolder): Boolean {
        if (item.isFolder) return false
        val ext = item.extension.lowercase(Locale.ROOT)
        return ext in extraTextCodeExtensions || FileMimeType.editableFileType.contains(ext) ||
            FileMimeType.codeFileType.contains(ext)
    }

    internal const val GALLERY_SPLIT_BADGE_MIN_WIDTH_DP = 92f

    internal fun shouldShowGallerySplitBadges(tileWidthDp: Float): Boolean =
        tileWidthDp >= GALLERY_SPLIT_BADGE_MIN_WIDTH_DP

    internal fun formatGalleryTopLeftBadge(upperExt: String, meta: String?): String? {
        val cleanExt = upperExt.trim().uppercase(Locale.ROOT)
        val cleanMeta = meta?.trim().orEmpty()
        return when {
            cleanExt.isNotEmpty() && cleanMeta.isNotEmpty() && !cleanMeta.equals(cleanExt, ignoreCase = true) ->
                "$cleanExt • $cleanMeta"
            cleanExt.isNotEmpty() -> cleanExt
            cleanMeta.isNotEmpty() -> cleanMeta
            else -> null
        }
    }

    internal fun stripExtensionForGalleryBadge(
        displayName: String,
        extension: String,
        isFolder: Boolean,
        badgeShowsExtension: Boolean
    ): String {
        if (isFolder || !badgeShowsExtension || extension.isBlank()) return displayName
        val suffix = ".$extension"
        return if (displayName.endsWith(suffix, ignoreCase = true) && displayName.length > suffix.length) {
            displayName.dropLast(suffix.length)
        } else {
            displayName
        }
    }

    internal fun formatDocumentCountBadge(count: DocumentPageCount.Count): String {
        val unit = count.unit.lowercase(Locale.ROOT)
        return when {
            unit.startsWith("slide") -> "${count.value} sl"
            unit.startsWith("sheet") -> "${count.value} sh"
            else -> "${count.value}p"
        }
    }

    /**
     * Returns an `EXT • META` badge (without duplicating file size) suitable for Gallery
     * top-left badges and Detailed mode right-end metadata badges. For folders, returns the
     * item count string when enabled.
     */
    suspend fun getMetaBadge(item: ContentHolder): String? {
        val key = "meta:${item.uniquePath}:${item.lastModified}:${item.size}:${globalClass.preferencesManager.showFolderContentCount}"
        badgeCache.get(key)?.let { return it.ifEmpty { null } }

        val badge = withContext(Dispatchers.IO) {
            if (item.isFolder) {
                if (!globalClass.preferencesManager.showFolderContentCount) {
                    ""
                } else {
                    metadataSemaphore.acquire()
                    try {
                        val count = runCatching { item.getContentCount() }.getOrNull()
                        if (count != null && count.folders + count.files > 0) {
                            "${count.folders + count.files}"
                        } else {
                            ""
                        }
                    } finally {
                        metadataSemaphore.release()
                    }
                }
            } else {
                val ext = item.extension.lowercase(Locale.ROOT)
                val upperExt = ext.uppercase(Locale.ROOT)
                val meta: String? = when {
                    FileMimeType.videoFileType.contains(ext) && item is LocalFileHolder -> {
                        extractDurationMs(item.file)?.let { formatDuration(it) }
                    }
                    FileMimeType.audioFileType.contains(ext) && item is LocalFileHolder -> {
                        extractDurationMs(item.file)?.let { formatDuration(it) }
                    }
                    FileMimeType.imageFileType.contains(ext) && item is LocalFileHolder -> {
                        readImageResolutionLabel(item.file)
                    }
                    (ext == "pdf" || ext in FileMimeType.officeFileType || DocumentPageCount.supportsExtension(ext)) &&
                        item is LocalFileHolder -> {
                        val pages = runCatching {
                            metadataSemaphore.acquire()
                            try {
                                DocumentPageCount.get(item.file, item.lastModified, item.size)
                            } finally {
                                metadataSemaphore.release()
                            }
                        }.getOrNull()
                        if (pages != null && pages.value > 0) formatDocumentCountBadge(pages) else null
                    }
                    else -> null
                }
                formatGalleryTopLeftBadge(upperExt, meta).orEmpty()
            }
        }

        badgeCache.put(key, badge)
        return badge.ifEmpty { null }
    }

    suspend fun getBadge(item: ContentHolder): String? {
        val key = "${item.uniquePath}:${item.lastModified}:${item.size}:${globalClass.preferencesManager.useDecimalFileSizes}"
        badgeCache.get(key)?.let { return it.ifEmpty { null } }

        val badge = withContext(Dispatchers.IO) {
            if (item.isFolder) {
                if (!globalClass.preferencesManager.showFolderContentCount) {
                    ""
                } else {
                    metadataSemaphore.acquire()
                    try {
                        val count = runCatching { item.getContentCount() }.getOrNull()
                        if (count != null && count.folders + count.files > 0) {
                            "${count.folders + count.files}"
                        } else {
                            ""
                        }
                    } finally {
                        metadataSemaphore.release()
                    }
                }
            } else {
                val ext = item.extension.lowercase(Locale.ROOT)
                val upperExt = ext.uppercase(Locale.ROOT)
                when {
                    FileMimeType.videoFileType.contains(ext) && item is LocalFileHolder -> {
                        val dur = extractDurationMs(item.file)?.let { formatDuration(it) }
                        dur ?: listOf(upperExt, item.size.toFormattedSize()).filter { it.isNotEmpty() }.joinToString(" • ")
                    }
                    FileMimeType.audioFileType.contains(ext) && item is LocalFileHolder -> {
                        val dur = extractDurationMs(item.file)?.let { formatDuration(it) }
                        dur ?: upperExt.ifEmpty { item.size.toFormattedSize() }
                    }
                    FileMimeType.imageFileType.contains(ext) && item is LocalFileHolder -> {
                        val dim = readImageResolutionLabel(item.file)
                        when {
                            ext in setOf("gif", "svg", "webp", "raw", "dng", "cr2", "nef", "arw", "heic", "avif", "jxl") ->
                                if (dim != null) "$upperExt • $dim" else upperExt
                            dim != null -> dim
                            else -> upperExt.ifEmpty { item.size.toFormattedSize() }
                        }
                    }
                    (ext == "pdf" || ext in FileMimeType.officeFileType || DocumentPageCount.supportsExtension(ext)) &&
                        item is LocalFileHolder -> {
                        val pages = runCatching {
                            metadataSemaphore.acquire()
                            try {
                                DocumentPageCount.get(item.file, item.lastModified, item.size)
                            } finally {
                                metadataSemaphore.release()
                            }
                        }.getOrNull()
                        if (pages != null && pages.value > 0) formatDocumentCountBadge(pages) else upperExt
                    }
                    FileMimeType.archiveFileType.contains(ext) ->
                        if (upperExt.isNotEmpty()) "$upperExt • ${item.size.toFormattedSize()}" else item.size.toFormattedSize()
                    ext == "apk" || ext == "apks" || ext == "xapk" ->
                        "APK • ${item.size.toFormattedSize()}"
                    else ->
                        if (upperExt.isNotEmpty()) "$upperExt • ${item.size.toFormattedSize()}" else item.size.toFormattedSize()
                }
            }
        }

        badgeCache.put(key, badge)
        return badge.ifEmpty { null }
    }

    suspend fun getTextFirstLine(item: ContentHolder): String? {
        if (!isTextOrCodeFile(item) || item !is LocalFileHolder || !item.canRead || item.size <= 0L) {
            return null
        }
        val key = "${item.uniquePath}:${item.lastModified}:${item.size}"
        textPreviewCache.get(key)?.let { return it.ifEmpty { null } }

        val line = withContext(Dispatchers.IO) {
            runCatching {
                item.file.inputStream().use { input ->
                    val buf = ByteArray(2048)
                    val read = input.read(buf)
                    if (read <= 0) return@runCatching ""
                    val raw = String(buf, 0, read, Charsets.UTF_8)
                    if (raw.indexOf('\u0000') >= 0) return@runCatching ""
                    raw.lineSequence()
                        .map { it.trim() }
                        .firstOrNull { it.isNotEmpty() }
                        ?.take(120)
                        ?: ""
                }
            }.getOrDefault("")
        }

        textPreviewCache.put(key, line)
        return line.ifEmpty { null }
    }

    private suspend fun extractDurationMs(file: File): Long? {
        metadataSemaphore.acquire()
        return try {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(file.absolutePath)
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    ?.takeIf { it > 0L }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { mmr.release() }
            }
        } finally {
            metadataSemaphore.release()
        }
    }

    private fun readImageResolutionLabel(file: File): String? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            val w = opts.outWidth
            val h = opts.outHeight
            if (w <= 0 || h <= 0) return@runCatching null
            val longSide = maxOf(w, h)
            when {
                longSide >= 7680 -> "8K"
                longSide >= 3840 -> "4K"
                longSide >= 2560 -> "2K"
                else -> "${w}×${h}"
            }
        }.getOrNull()
    }

    fun formatDuration(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
