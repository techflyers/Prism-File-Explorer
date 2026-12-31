package com.techflyers.compose.file.explorer.screen.main.tab.files.holder

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import androidx.core.content.FileProvider
import com.anggrayudi.storage.file.getBasePath
import com.anggrayudi.storage.file.mimeType
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.screen.main.tab.files.posix.SELinuxManager
import com.techflyers.compose.file.explorer.common.MimeTypeDetector
import com.techflyers.compose.file.explorer.common.drawableToBitmap
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.fromJson
import com.techflyers.compose.file.explorer.common.hasParent
import com.techflyers.compose.file.explorer.common.isNot
import com.techflyers.compose.file.explorer.common.magika.MagikaFileTypeDetector
import com.techflyers.compose.file.explorer.common.toFormattedDate
import com.techflyers.compose.file.explorer.common.toFormattedSize
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ContentCount
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.DefaultOpeningMethods
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.anyFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.codeFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.editableFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.prismPrefsFileType
import com.techflyers.compose.file.explorer.screen.viewer.audio.AudioPlayerActivity
import com.techflyers.compose.file.explorer.screen.viewer.comic.ComicViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.djvu.DjvuViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.document.DocumentViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.epub.EpubViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.html.HtmlViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.image.ImageViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.latex.LatexViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.markdown.MarkdownViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.pdf.PdfViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.spreadsheet.SpreadsheetViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.video.VideoPlayerActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import java.io.File

class LocalFileHolder(
    file: File,
    private val cachedName: String? = null,
    private val cachedIsDir: Boolean? = null,
    private val cachedSize: Long? = null,
    private val cachedLastModified: Long? = null,
    private val cachedLstat: StructStat? = null
) : ContentHolder() {
    val file: File = if (file.absolutePath.contains("storage_root")) {
        var p = file.absolutePath
        if (p.startsWith("/storage_root")) {
            p = p.removePrefix("/storage_root")
        } else {
            // substringAfterLast keeps only the suffix after the last occurrence;
            // ensure it starts with "/" to form a valid absolute path.
            val suffix = p.substringAfterLast("storage_root")
            p = if (suffix.startsWith("/")) suffix else "/$suffix"
        }
        File(p)
    } else {
        file
    }

    private var folderCount = 0
    private var fileCount = 0
    private var timestamp = cachedLastModified ?: -1L

    override val displayName: String =
        (cachedName ?: file.name).ifEmpty {
            if (file.absolutePath == "/") globalClass.getString(R.string.root_dir) else file.absolutePath
        }

    var details = emptyString

    val lstat: StructStat? by lazy {
        cachedLstat ?: try {
            Os.lstat(file.absolutePath)
        } catch (_: Exception) {
            null
        }
    }

    override val isSymbolicLink: Boolean by lazy {
        lstat?.let { OsConstants.S_ISLNK(it.st_mode) } ?: false
    }

    override val symbolicLinkTarget: String? by lazy {
        if (isSymbolicLink) {
            try {
                Os.readlink(file.absolutePath)
            } catch (_: Exception) {
                null
            }
        } else null
    }

    private fun resolveSandboxLinkStat(startPath: String, sandboxRoot: String): android.system.StructStat? {
        var currentPath = startPath
        val visited = HashSet<String>()
        repeat(16) {
            if (!visited.add(currentPath)) return null
            val st = try {
                Os.lstat(currentPath)
            } catch (_: Exception) {
                return null
            }
            if (!OsConstants.S_ISLNK(st.st_mode)) {
                return st
            }
            val rawTarget = try {
                Os.readlink(currentPath)
            } catch (_: Exception) {
                return null
            }
            currentPath = com.techflyers.compose.file.explorer.screen.main.tab.files.misc.UserlandPathResolver
                .resolveSymlinkTarget(currentPath, rawTarget, sandboxRoot)
        }
        return null
    }

    override val isSymbolicLinkBroken: Boolean by lazy {
        if (isSymbolicLink) {
            val sandboxRoot = if (com.techflyers.compose.file.explorer.App.isInitialized) {
                com.techflyers.compose.file.explorer.screen.main.tab.files.misc.UserlandPathResolver.sandboxRoot(globalClass)
            } else null
            if (!sandboxRoot.isNullOrBlank() &&
                com.techflyers.compose.file.explorer.screen.main.tab.files.misc.UserlandPathResolver
                    .isInsideSandbox(file.absolutePath, sandboxRoot)
            ) {
                resolveSandboxLinkStat(file.absolutePath, sandboxRoot) == null
            } else {
                try {
                    Os.stat(file.absolutePath)
                    false
                } catch (_: Exception) {
                    true
                }
            }
        } else false
    }

    override val isFolder: Boolean by lazy {
        if (cachedIsDir != null) {
            cachedIsDir
        } else if (isSymbolicLink && isSymbolicLinkBroken) {
            false
        } else {
            file.isDirectory || file.absolutePath == "/"
        }
    }

    override fun isFile(): Boolean {
        return if (cachedIsDir != null) {
            !cachedIsDir
        } else {
            file.isFile
        }
    }

    val posixMode: Int? get() = lstat?.st_mode
    val posixUid: Int? get() = lstat?.st_uid
    val posixGid: Int? get() = lstat?.st_gid
    val seLinuxContext: String? by lazy { SELinuxManager.getFileContext(file.absolutePath) }

    override val lastModified: Long
        get() = cachedLastModified ?: file.lastModified().also {
            if (timestamp == -1L) timestamp = it
        }

    override val size: Long
        get() = cachedSize ?: file.length()

    override val uniquePath: String by lazy { file.absolutePath }

    override val extension: String by lazy { file.extension.lowercase() }

    override val canAddNewContent: Boolean = true

    override val canRead: Boolean by lazy { file.canRead() }

    override val canWrite: Boolean
        get() = file.canWrite() ||
            com.techflyers.compose.file.explorer.saf.SafStorageManager.canWrite(file) ||
            com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged

    val mimeType by lazy { file.mimeType ?: anyFileType }

    val basePath by lazy { file.getBasePath(globalClass) }

    companion object {
        private val detailsCache = android.util.LruCache<String, String>(2000)
        private val pdfPageCache = android.util.LruCache<String, Int>(500)
        private val archiveRatioCache = android.util.LruCache<String, String>(500)
        private val contentCountCache = android.util.LruCache<String, ContentCount>(1000)
        // Listings of big folders, reused while the folder's own change time is the same (add, delete and rename change it).
        // a file edited in place keeps its old size/date here until the folder changes or the app restarts.
        private class FolderListing(val changeTime: Long, val items: List<LocalFileHolder>)
        private val bigFolderListingCache = android.util.LruCache<String, FolderListing>(8)

        fun invalidateDirectoryListingCache(dirPath: String) {
            val normalized = dirPath.trimEnd('/')
            bigFolderListingCache.remove(dirPath)
            bigFolderListingCache.remove(normalized)
            val snapshot = contentCountCache.snapshot()
            snapshot.keys.forEach { key ->
                if (key.startsWith("$normalized:") || key.startsWith("$dirPath:")) {
                    contentCountCache.remove(key)
                }
            }
        }

        private fun folderChangeTime(path: String): Long? = try {
            val st = Os.stat(path)
            if (android.os.Build.VERSION.SDK_INT >= 27) st.st_mtim.tv_sec * 1_000_000_000L + st.st_mtim.tv_nsec
            else st.st_mtime * 1_000_000_000L
        } catch (_: Exception) {
            null
        }
        private val videoDurationCache = android.util.LruCache<String, String>(500)
        private val apkLabelCache = android.util.LruCache<String, Pair<String, String>>(500)
        // Throttle heavy native/IO metadata inspectors (PdfRenderer, ZipFile, MediaMetadataRetriever, PackageManager)
        // so opening a Category with hundreds of documents/videos never saturates Dispatchers.IO or locks libpdfium.
        private val heavyMetadataSemaphore = kotlinx.coroutines.sync.Semaphore(2)

        init {
            if (com.techflyers.compose.file.explorer.App.isInitialized) {
                com.techflyers.compose.file.explorer.App.globalClass.registerTrimCallback(::trimMemory)
            }
        }

        fun trimMemory(level: Int) {
            if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
                detailsCache.evictAll()
                pdfPageCache.evictAll()
                archiveRatioCache.evictAll()
                contentCountCache.evictAll()
                bigFolderListingCache.evictAll()
                videoDurationCache.evictAll()
                apkLabelCache.evictAll()
            } else {
                detailsCache.trimToSize((detailsCache.size() / 2).coerceAtLeast(0))
                pdfPageCache.trimToSize((pdfPageCache.size() / 2).coerceAtLeast(0))
                archiveRatioCache.trimToSize((archiveRatioCache.size() / 2).coerceAtLeast(0))
                contentCountCache.trimToSize((contentCountCache.size() / 2).coerceAtLeast(0))
                bigFolderListingCache.trimToSize((bigFolderListingCache.size() / 2).coerceAtLeast(0))
                videoDurationCache.trimToSize((videoDurationCache.size() / 2).coerceAtLeast(0))
                apkLabelCache.trimToSize((apkLabelCache.size() / 2).coerceAtLeast(0))
            }
        }

        fun getCachedDetails(file: File, lastModified: Long, sizeBytes: Long = -1L): String? {
            val resolvedSize = if (sizeBytes >= 0L) sizeBytes else file.length()
            val prefs = globalClass.preferencesManager
            val cacheKey = "${file.absolutePath}:$lastModified:$resolvedSize:${prefs.dateTimeFormat}:${prefs.use12HourFormat}:${prefs.deepEmptyFolderCheck}:${prefs.showVideoDuration}:${prefs.useDecimalFileSizes}:${prefs.hideFileExtensions}"
            return detailsCache.get(cacheKey)
        }
    }

    override suspend fun getDetails(): String {
        val prefs = globalClass.preferencesManager
        val resolvedSize = size
        val cacheKey = "${file.absolutePath}:$lastModified:$resolvedSize:${prefs.dateTimeFormat}:${prefs.use12HourFormat}:${prefs.deepEmptyFolderCheck}:${prefs.showVideoDuration}:${prefs.useDecimalFileSizes}:${prefs.hideFileExtensions}"
        val cached = detailsCache.get(cacheKey)
        if (cached != null) {
            details = cached
            return cached
        }

        // Right side: date formatted according to preferences
        val rightSide = lastModified.toFormattedDate()

        val leftSide = if (isFolder) {
            if (prefs.showFolderContentCount && canRead) {
                val count = getContentCount()
                buildString {
                    if (prefs.deepEmptyFolderCheck && count.folders in 1..20 && count.files == 0 &&
                        com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FolderHierarchyChecker.isFolderEmptyWithin(file)) {
                        append("○")
                    } else if (count.folders == 0 && count.files == 0) {
                        append("Ø")
                    } else {
                        if (count.folders > 0) {
                            append("${count.folders} folders")
                            if (count.files > 0) append(" • ")
                        }
                        if (count.files > 0) {
                            append("${count.files} files")
                        }
                    }
                }
            } else ""
        } else {
            val sizeStr = resolvedSize.toFormattedSize()
            val ext = extension
            // Only show extension in metadata when hide-extensions is ON
            val extLabel = if (prefs.hideFileExtensions && ext.isNotEmpty())
                ext.uppercase() else null

            when {
                // PDF / office: show page count (throttled via heavyMetadataSemaphore)
                ext == "pdf" || ext in FileMimeType.officeFileType ||
                    com.techflyers.compose.file.explorer.screen.main.tab.files.misc.DocumentPageCount.supportsExtension(ext) -> {
                    val pages = heavyMetadataSemaphore.acquireAndRun {
                        com.techflyers.compose.file.explorer.screen.main.tab.files.misc.DocumentPageCount.get(file, lastModified, resolvedSize)
                    }
                    val pagePart = if (pages != null && pages.value > 0) "$sizeStr • ${pages.value} ${pages.unit}" else sizeStr
                    if (pages == null && extLabel != null) "$sizeStr • $extLabel" else pagePart
                }
                (isApk() || isApkBundle()) -> {
                    val label = heavyMetadataSemaphore.acquireAndRun { apkSubtitle() }
                    if (label != null) "$label • $sizeStr" else if (extLabel != null) "$sizeStr • $extLabel" else sizeStr
                }
                // Video: show duration
                ext in FileMimeType.videoFileType && globalClass.preferencesManager.showVideoDuration -> {
                    val duration = heavyMetadataSemaphore.acquireAndRun { getVideoDuration() }
                    if (duration.isNotEmpty()) "$sizeStr • $duration"
                    else if (extLabel != null) "$sizeStr • $extLabel" else sizeStr
                }
                // Archives: show compression ratio
                ext in archiveExtensions -> {
                    val ratio = heavyMetadataSemaphore.acquireAndRun { getArchiveCompressionRatio() }
                    if (ratio != null) "$sizeStr • $ratio"
                    else if (extLabel != null) "$sizeStr • $extLabel" else sizeStr
                }
                // Default
                else -> if (extLabel != null) "$sizeStr • $extLabel" else sizeStr
            }
        }

        return (if (leftSide.isNotEmpty()) "$leftSide\t $rightSide" else "\t$rightSide").also {
            details = it
            detailsCache.put(cacheKey, it)
        }
    }

    private suspend inline fun <T> kotlinx.coroutines.sync.Semaphore.acquireAndRun(block: () -> T): T {
        acquire()
        return try {
            block()
        } finally {
            release()
        }
    }

    private val archiveExtensions by lazy { FileMimeType.archiveFileType }

    private fun getPdfPageCount(): Int {
        val cacheKey = "${file.absolutePath}:$lastModified:${file.length()}"
        val cached = pdfPageCache.get(cacheKey)
        if (cached != null) return cached

        val pages = try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer -> renderer.pageCount }
            }
        } catch (_: Exception) { 0 }
        pdfPageCache.put(cacheKey, pages)
        return pages
    }

    fun getApkPackageInfo(): Pair<String, String>? {
        if (!isApk() && !isApkBundle()) return null
        val cacheKey = "${file.absolutePath}:$lastModified:${file.length()}"
        apkLabelCache.get(cacheKey)?.let { return it }

        if (isApkBundle()) {
            val pair = com.techflyers.compose.file.explorer.coil.apk.ApkBundleHelper.loadBundleLabelAndPackage(file)
            if (pair != null) {
                apkLabelCache.put(cacheKey, pair)
            }
            return pair
        }

        return try {
            val pm = globalClass.packageManager
            val pkg = pm.getPackageArchiveInfo(file.absolutePath, 0)
            pkg?.applicationInfo?.sourceDir = file.absolutePath
            pkg?.applicationInfo?.publicSourceDir = file.absolutePath
            val label = pkg?.applicationInfo?.loadLabel(pm)?.toString()
            val pkgName = pkg?.packageName ?: ""
            if (!label.isNullOrBlank() || pkgName.isNotEmpty()) {
                val pair = Pair(label ?: file.nameWithoutExtension, pkgName)
                apkLabelCache.put(cacheKey, pair)
                pair
            } else null
        } catch (_: Exception) { null }
    }

    private fun apkSubtitle(): String? {
        val info = getApkPackageInfo() ?: return null
        val label = info.first
        return if (label.isNotBlank() && !label.equals(file.nameWithoutExtension, ignoreCase = true)) label else null
    }

    private fun getVideoDuration(): String {
        val cacheKey = "${file.absolutePath}:$lastModified:${file.length()}"
        val cached = videoDurationCache.get(cacheKey)
        if (cached != null) return cached

        val durationStr = try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if (durationMs > 0L) {
                    val totalSeconds = durationMs / 1000
                    val hours = totalSeconds / 3600
                    val minutes = (totalSeconds % 3600) / 60
                    val seconds = totalSeconds % 60
                    if (hours > 0) {
                        String.format("%d:%02d:%02d", hours, minutes, seconds)
                    } else {
                        String.format("%d:%02d", minutes, seconds)
                    }
                } else {
                    ""
                }
            } finally {
                try { retriever.release() } catch (_: Exception) {}
            }
        } catch (_: Exception) { "" }
        videoDurationCache.put(cacheKey, durationStr)
        return durationStr
    }

    private fun getArchiveCompressionRatio(): String? {
        if (!file.exists() || file.extension.lowercase() !in setOf("zip", "jar", "apk", "xapk")) return null
        val cacheKey = "${file.absolutePath}:$lastModified:${file.length()}"
        val cached = archiveRatioCache.get(cacheKey)
        if (cached != null) return cached.ifEmpty { null }

        val ratioStr = try {
            val zip = java.util.zip.ZipFile(file)
            var compressedTotal = 0L
            var uncompressedTotal = 0L
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                compressedTotal += entry.compressedSize.coerceAtLeast(0)
                uncompressedTotal += entry.size.coerceAtLeast(0)
            }
            zip.close()
            if (uncompressedTotal <= 0) ""
            else {
                val ratio = (compressedTotal.toDouble() / uncompressedTotal.toDouble()) * 100.0
                "${ratio.toInt()}% ratio"
            }
        } catch (_: Exception) { "" }
        archiveRatioCache.put(cacheKey, ratioStr)
        return ratioStr.ifEmpty { null }
    }

    override suspend fun isValid(): Boolean {
        if (file.exists() || isSymbolicLink) return true
        if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged) {
            return com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.exists(file.absolutePath)
        }
        return false
    }

    override suspend fun listContent(): ArrayList<out ContentHolder> {
        folderCount = 0
        fileCount = 0

        // Handle Recycle Bin root listing
        if (file.absolutePath == globalClass.recycleBinDir.file.absolutePath) {
            val combinedList = ArrayList<LocalFileHolder>()
            file.listFiles()?.forEach { subDir ->
                if (subDir.isDirectory) {
                    val children = subDir.listFiles() ?: emptyArray()
                    val userFiles = children.filter { it.name != "metadata.json" }
                    if (userFiles.isEmpty()) {
                        subDir.deleteRecursively()
                    } else {
                        userFiles.forEach { child ->
                            combinedList.add(LocalFileHolder(child))
                        }
                    }
                } else if (subDir.isFile && subDir.name != "metadata.json") {
                    combinedList.add(LocalFileHolder(subDir))
                }
            }
            combinedList.forEach {
                if (it.isFolder) folderCount++ else fileCount++
            }
            contentCountCache.put("${file.absolutePath}:$lastModified", ContentCount(fileCount, folderCount))
            return combinedList
        }

        val changeTime = folderChangeTime(file.absolutePath)
        bigFolderListingCache.get(file.absolutePath)?.takeIf { changeTime != null && it.changeTime == changeTime }?.let { cached ->
            cached.items.forEach { if (it.isFolder) folderCount++ else fileCount++ }
            return ArrayList(cached.items)
        }

        if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged &&
            com.techflyers.compose.file.explorer.saf.SafStorageManager.isRestrictedAndroidFolder(file.absolutePath)
        ) {
            val shizukuEntry = com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder.fromPath(file.absolutePath)
            val shizukuList = shizukuEntry.listContent()
            val filtered = shizukuList.filter { !inRecycleBin || it.displayName != "metadata.json" }
            filtered.forEach { if (it.isFolder) folderCount++ else fileCount++ }
            contentCountCache.put("${file.absolutePath}:$lastModified", ContentCount(fileCount, folderCount))
            return ArrayList(filtered)
        }

        // Read names first (one cheap readdir), then lstat each child. On /storage/emulated every
        // lstat is a FUSE round trip and that dominates big folders (DCIM/Camera), so big folders
        // stat in parallel chunks. Every sort mode (folders-first, date, size) needs all stats
        // before the first item can be placed, so this cannot be split into a partial list.
        val children: List<File>? = try {
            java.nio.file.Files.newDirectoryStream(file.toPath()).use { stream -> stream.map { it.toFile() } }
        } catch (_: Throwable) {
            file.listFiles()?.asList()
        }

        if (children != null) {
            val sandboxRoot = if (com.techflyers.compose.file.explorer.App.isInitialized) {
                com.techflyers.compose.file.explorer.screen.main.tab.files.misc.UserlandPathResolver.sandboxRoot(globalClass)
            } else null
            val insideSandbox = !sandboxRoot.isNullOrBlank() &&
                com.techflyers.compose.file.explorer.screen.main.tab.files.misc.UserlandPathResolver
                    .isInsideSandbox(file.absolutePath, sandboxRoot)
            val entries = children.filter { child ->
                val n = child.name
                n != com.techflyers.compose.file.explorer.screen.main.tab.files.service.FolderLockStore.LOCK_META_FILE &&
                    n != ".prism_lock_nomedia" &&
                    (!inRecycleBin || n != "metadata.json") &&
                    (!insideSandbox || !com.techflyers.compose.file.explorer.screen.main.tab.files.misc.UserlandPathResolver.isLink2SymlinkArtifact(n))
            }
            // parallel only above 1,000 entries so nested runBlocking callers can't starve Dispatchers.IO; use a dedicated pool if that ever shows up.
            val result: List<LocalFileHolder> = if (entries.size <= 1000) {
                entries.map { statChild(it) }
            } else {
                coroutineScope {
                    entries.chunked((entries.size + 7) / 8).map { chunk ->
                        async(Dispatchers.IO) { chunk.map { statChild(it) } }
                    }.awaitAll().flatten()
                }
            }
            result.forEach { if (it.isFolder) folderCount++ else fileCount++ }
            contentCountCache.put("${file.absolutePath}:$lastModified", ContentCount(fileCount, folderCount))
            // Change time read before listing, so a change during the listing makes the next open list again.
            if (entries.size > 1000 && changeTime != null) bigFolderListingCache.put(file.absolutePath, FolderListing(changeTime, result))
            return ArrayList(result)
        }

        if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged) {
            val shizukuEntry = com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder.fromPath(file.absolutePath)
            val shizukuList = shizukuEntry.listContent()
            return ArrayList(shizukuList.filter { !inRecycleBin || it.displayName != "metadata.json" })
        }

        return arrayListOf()
    }

    private fun statChild(child: File): LocalFileHolder {
        val stat = try {
            Os.lstat(child.absolutePath)
        } catch (_: Exception) {
            return LocalFileHolder(child, child.name, child.isDirectory, child.length(), child.lastModified(), null)
        }
        var effectiveStat = stat
        val isDir = if (OsConstants.S_ISLNK(stat.st_mode)) {
            val sandboxRoot = if (com.techflyers.compose.file.explorer.App.isInitialized) {
                com.techflyers.compose.file.explorer.screen.main.tab.files.misc.UserlandPathResolver.sandboxRoot(globalClass)
            } else null
            if (!sandboxRoot.isNullOrBlank() &&
                com.techflyers.compose.file.explorer.screen.main.tab.files.misc.UserlandPathResolver
                    .isInsideSandbox(child.absolutePath, sandboxRoot)
            ) {
                val rawTarget = runCatching { Os.readlink(child.absolutePath) }.getOrNull()
                val resolvedStat = resolveSandboxLinkStat(child.absolutePath, sandboxRoot)
                if (resolvedStat != null &&
                    com.techflyers.compose.file.explorer.screen.main.tab.files.misc.UserlandPathResolver
                        .pointsToLink2SymlinkBacking(rawTarget)
                ) {
                    // Simulated PRoot hard link: present the backing file's metadata instead of the link name length.
                    effectiveStat = resolvedStat
                }
                resolvedStat?.let { OsConstants.S_ISDIR(it.st_mode) } ?: false
            } else {
                try {
                    OsConstants.S_ISDIR(Os.stat(child.absolutePath).st_mode)
                } catch (_: Exception) {
                    false
                }
            }
        } else {
            OsConstants.S_ISDIR(stat.st_mode)
        }
        return LocalFileHolder(child, child.name, isDir, effectiveStat.st_size, effectiveStat.st_mtime * 1000L, effectiveStat)
    }

    override suspend fun getParent(): ContentHolder? =
        file.parentFile?.let { LocalFileHolder(it) }

    override fun open(
        context: Context,
        anonymous: Boolean,
        skipSupportedExtensions: Boolean,
        customMimeType: String?
    ) {
        if (customMimeType == null) {
            val defOpeningMethod = globalClass.preferencesManager.getDefaultOpeningMethod(extension)
            if (defOpeningMethod != null) {
                openFileWithPackage(context, defOpeningMethod.packageName, defOpeningMethod.className)
                return
            }
        }

        // Only run the built-in handler routing when no explicit customMimeType is given.
        // When customMimeType is provided (e.g. "Install" or "Browse content" from ApkPreviewDialog),
        // we must skip handleSupportedFiles so the caller-specified mime type is honoured.
        if (customMimeType == null && handleSupportedFiles(skipSupportedExtensions, context)) {
            return
        }

        Intent(Intent.ACTION_VIEW).let { newIntent ->
            val fileUri = createUri()
            newIntent.setDataAndType(
                fileUri,
                customMimeType ?: if (anonymous) anyFileType else file.mimeType
            )
            newIntent.clipData = android.content.ClipData.newRawUri(displayName, fileUri)

            newIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        or Intent.FLAG_ACTIVITY_NEW_DOCUMENT
                        or Intent.FLAG_GRANT_READ_URI_PERMISSION
                        or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )

            try {
                context.startActivity(newIntent)
            } catch (_: ActivityNotFoundException) {
                if (!anonymous) {
                    open(context, anonymous = true, skipSupportedExtensions = true, null)
                } else {
                    globalClass.showMsg(R.string.no_app_can_open_file)
                }
            } catch (e: Exception) {
                with(globalClass) {
                    logger.logError(e)
                    showMsg(getString(R.string.failed_to_open_this_file))
                }
            }
        }
    }

    override suspend fun getContentCount(): ContentCount {
        val cacheKey = "${file.absolutePath}:$lastModified"
        val cached = contentCountCache.get(cacheKey)
        if (cached != null) return cached

        if (file.absolutePath == globalClass.recycleBinDir.file.absolutePath) {
            var files = 0
            var folders = 0
            file.listFiles()?.forEach { subDir ->
                if (subDir.isDirectory) {
                    subDir.listFiles()?.forEach { child ->
                        if (child.name != "metadata.json") {
                            if (child.isDirectory) folders++ else files++
                        }
                    }
                }
            }
            fileCount = files
            folderCount = folders
            val count = ContentCount(fileCount, folderCount)
            contentCountCache.put(cacheKey, count)
            return count
        }

        if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged &&
            com.techflyers.compose.file.explorer.saf.SafStorageManager.isRestrictedAndroidFolder(file.absolutePath)
        ) {
            val count = com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder
                .fromPath(file.absolutePath)
                .getContentCount()
            fileCount = count.files
            folderCount = count.folders
            contentCountCache.put(cacheKey, count)
            return count
        }

        var files = 0
        var folders = 0
        val names = file.list()
        if (names != null) {
            for (name in names) {
                if (!inRecycleBin || name != "metadata.json") {
                    try {
                        val stat = Os.lstat(File(file, name).absolutePath)
                        if (OsConstants.S_ISDIR(stat.st_mode)) folders++ else files++
                    } catch (_: Exception) {
                        if (File(file, name).isDirectory) folders++ else files++
                    }
                }
            }
            fileCount = files
            folderCount = folders
            val count = ContentCount(fileCount, folderCount)
            contentCountCache.put(cacheKey, count)
            return count
        }

        val count = ContentCount(fileCount, folderCount)
        contentCountCache.put(cacheKey, count)
        return count
    }

    suspend fun getContentCount(showHidden: Boolean): ContentCount = getContentCount()

    override suspend fun createSubFile(name: String, onCreated: (ContentHolder?) -> Unit) {
        lastCreationError = null
        val newFile = File(file, name)
        var caughtError: Throwable? = null
        if (!com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(newFile)) {
            try {
                java.nio.file.Files.createFile(newFile.toPath())
                com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(newFile)
                onCreated(LocalFileHolder(newFile))
                return
            } catch (e: Throwable) {
                caughtError = e
            }
            try {
                if (newFile.createNewFile()) {
                    com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(newFile)
                    onCreated(LocalFileHolder(newFile))
                    return
                }
            } catch (e: Throwable) {
                if (caughtError == null) caughtError = e
            }
        }
        if (com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(newFile)) {
            if (com.techflyers.compose.file.explorer.saf.SafStorageManager.ensureSafGrant(newFile) &&
                com.techflyers.compose.file.explorer.saf.SafStorageManager.createFile(newFile, promptIfNeeded = false)
            ) {
                com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(newFile)
                onCreated(LocalFileHolder(newFile))
                return
            }
        }
        if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged) {
            if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.createFile(newFile.absolutePath)) {
                com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(newFile)
                onCreated(LocalFileHolder(newFile))
                return
            }
        }
        lastCreationError = com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
            targetFile = newFile,
            isFolder = false,
            throwable = caughtError
        )
        onCreated(null)
    }

    override suspend fun createSubFolder(name: String, onCreated: (ContentHolder?) -> Unit) {
        lastCreationError = null
        val newFolder = File(file, name)
        if (newFolder.exists() && newFolder.isDirectory) {
            onCreated(LocalFileHolder(newFolder))
            return
        }
        var caughtError: Throwable? = null
        if (!com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(newFolder)) {
            try {
                java.nio.file.Files.createDirectories(newFolder.toPath())
                onCreated(LocalFileHolder(newFolder))
                return
            } catch (e: Throwable) {
                caughtError = e
            }
            try {
                if (newFolder.mkdirs()) {
                    onCreated(LocalFileHolder(newFolder))
                    return
                }
            } catch (e: Throwable) {
                if (caughtError == null) caughtError = e
            }
        }
        if (com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(newFolder)) {
            if (com.techflyers.compose.file.explorer.saf.SafStorageManager.ensureSafGrant(newFolder) &&
                com.techflyers.compose.file.explorer.saf.SafStorageManager.mkdirs(newFolder, promptIfNeeded = false)
            ) {
                onCreated(LocalFileHolder(newFolder))
                return
            }
        }
        if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged) {
            if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.createDirectory(newFolder.absolutePath)) {
                onCreated(LocalFileHolder(newFolder))
                return
            }
        }
        lastCreationError = com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
            targetFile = newFolder,
            isFolder = true,
            throwable = caughtError
        )
        onCreated(null)
    }

    override suspend fun findFile(name: String): LocalFileHolder? {
        File(file, name).let {
            if (it.exists()) {
                return LocalFileHolder(it)
            }
        }
        return null
    }

    fun exists() = runBlocking { isValid() }

    fun hasSourceChanged(): Boolean {
        val current = file.lastModified()
        return timestamp != -1L && current != timestamp
    }

    fun resetCachedTimestamp() {
        timestamp = file.lastModified()
    }

    fun getAppsHandlingFile(mimeType: String = emptyString): List<OpenWithActivityHolder> {
        val packageManager: PackageManager = globalClass.packageManager
        val effectiveMime = mimeType.ifEmpty { this@LocalFileHolder.mimeType }

        val fileUri = createUri()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri, effectiveMime)
            clipData = android.content.ClipData.newRawUri(displayName, fileUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        }

        val appsList = ArrayList<OpenWithActivityHolder>()
        val seenActivities = HashSet<String>()

        packageManager.queryIntentActivities(
            intent,
            PackageManager.MATCH_ALL
        ).onEach {
            val key = "${it.activityInfo.packageName}/${it.activityInfo.name}"
            if (!seenActivities.add(key)) return@onEach
            globalClass.grantUriPermission(
                it.activityInfo.packageName,
                createUri(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            appsList.add(
                OpenWithActivityHolder(
                    label = it.activityInfo.loadLabel(packageManager).toString(),
                    name = it.activityInfo.name,
                    packageName = it.activityInfo.packageName,
                    icon = it.activityInfo.loadIcon(packageManager).drawableToBitmap(),
                )
            )
        }

        val archiveComponent = android.content.ComponentName(
            globalClass.packageName,
            com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveViewerActivity::class.java.name
        )
        val archiveKey = "${archiveComponent.packageName}/${archiveComponent.className}"
        val shouldIncludeArchiveViewer = effectiveMime == anyFileType ||
            effectiveMime == "application/octet-stream" ||
            effectiveMime.contains("zip", ignoreCase = true) ||
            effectiveMime.contains("archive", ignoreCase = true) ||
            effectiveMime.contains("tar", ignoreCase = true) ||
            effectiveMime.contains("rar", ignoreCase = true) ||
            effectiveMime.contains("7z", ignoreCase = true) ||
            effectiveMime.contains("gzip", ignoreCase = true) ||
            com.techflyers.compose.file.explorer.screen.main.tab.files.zip.ArchiveManager.isSupportedArchiveFile(file) ||
            isTarCompressed() ||
            isApk() ||
            isApkBundle()

        if (shouldIncludeArchiveViewer && seenActivities.add(archiveKey)) {
            runCatching {
                val info = packageManager.getActivityInfo(archiveComponent, 0)
                appsList.add(
                    OpenWithActivityHolder(
                        label = info.loadLabel(packageManager).toString(),
                        name = info.name,
                        packageName = info.packageName,
                        icon = info.loadIcon(packageManager).drawableToBitmap()
                    )
                )
            }
        }

        val imageComponent = android.content.ComponentName(
            globalClass.packageName,
            ImageViewerActivity::class.java.name
        )
        val imageKey = "${imageComponent.packageName}/${imageComponent.className}"
        if (!file.isDirectory && seenActivities.add(imageKey)) {
            runCatching {
                val info = packageManager.getActivityInfo(imageComponent, 0)
                appsList.add(
                    OpenWithActivityHolder(
                        label = info.loadLabel(packageManager).toString(),
                        name = info.name,
                        packageName = info.packageName,
                        icon = info.loadIcon(packageManager).drawableToBitmap()
                    )
                )
            }
        }

        return appsList
    }

    fun openFileWithPackage(context: Context, packageName: String, className: String) {
        val uri = createUri()
        val effectiveMime = if (mimeType == anyFileType || mimeType == "application/octet-stream" || mimeType.isBlank()) {
            when {
                className == ImageViewerActivity::class.java.name -> "image/*"
                FileMimeType.videoFileType.contains(extension) ->
                    com.techflyers.compose.file.explorer.screen.viewer.video.VideoPlayerInstance.resolveVideoMimeTypeHint(uri) ?: "video/*"
                FileMimeType.audioFileType.contains(extension) -> "audio/*"
                FileMimeType.imageFileType.contains(extension) ||
                    extension in setOf("svg", "eps", "epsf", "epsi", "ept") -> "image/*"
                else -> mimeType
            }
        } else {
            mimeType
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, effectiveMime)
            clipData = android.content.ClipData.newRawUri(displayName, uri)
            addFlags(
                // No MULTIPLE_TASK: reopening the same file switches to its open viewer instead of stacking copies (#123).
                Intent.FLAG_ACTIVITY_NEW_TASK
                        or Intent.FLAG_ACTIVITY_NEW_DOCUMENT
                        or Intent.FLAG_GRANT_READ_URI_PERMISSION
                        or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            setClassName(packageName, className)
            // Pass the real file path so viewers can resolve the parent folder (e.g. audio queue)
            putExtra("extra_file_path", file.absolutePath)
            if (packageName == context.packageName && className == LatexViewerActivity::class.java.name) {
                putExtra(
                    LatexViewerActivity.EXTRA_INTERNAL_LAUNCH_TOKEN,
                    LatexViewerActivity.createInternalLaunchToken()
                )
            }
        }

        if (packageName == context.packageName || intent.resolveActivity(globalClass.packageManager) != null) {
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                globalClass.showMsg("No app found to open this file.")
            }
        } else {
            globalClass.showMsg("No app found to open this file.")
        }
    }

    fun writeText(text: String) {
        var written = false
        var caughtException: Exception? = null
        if (!com.techflyers.compose.file.explorer.saf.SafStorageManager.requiresSafForWrite(file)) {
            try {
                file.writeText(text)
                written = true
            } catch (e: Exception) {
                caughtException = e
            }
        }
        if (!written && com.techflyers.compose.file.explorer.saf.SafStorageManager.isOnRemovableVolume(file)) {
            if (com.techflyers.compose.file.explorer.saf.SafStorageManager.writeText(file, text, promptIfNeeded = true)) {
                written = true
            }
        }
        if (!written && com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged) {
            if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.writeText(file.absolutePath, text)) {
                written = true
            }
        }
        if (!written) {
            throw (caughtException ?: java.io.IOException("Unable to write to ${file.absolutePath}"))
        }
        details = emptyString
        resetCachedTimestamp()
        com.techflyers.compose.file.explorer.screen.main.tab.files.service.VaultService.syncTempFileIfNeeded(globalClass, file)
        com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(file)
    }

    fun readText(): String {
        return try {
            file.readText()
        } catch (e: Exception) {
            if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged) {
                com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.readText(file.absolutePath) ?: throw e
            } else {
                throw e
            }
        }
    }

    private fun handleSupportedFiles(skipSupportedExtensions: Boolean, context: Context): Boolean {
        if (prismPrefsFileType == extension) {
            val activeTab = globalClass.mainActivityManager.getActiveTab()
            if (activeTab is FilesTab) {
                activeTab.toggleImportPrefsDialog(this)
                return true
            }
        }

        if (isApk() || isApkBundle()) {
            val activeTab = globalClass.mainActivityManager.getActiveTab()
            if (activeTab is FilesTab && !activeTab.isHomeSearchTab) {
                activeTab.toggleApkDialog(this)
            } else {
                globalClass.mainActivityManager.toggleApkDialog(this)
            }
            return true
        }

        // 3D models (GLB, glTF, OBJ, STL, PLY, 3MF, OFF) -> dedicated 3D viewer
        if (FileMimeType.model3dFileType.contains(extension)) {
            openFileWithPackage(
                context,
                context.packageName,
                com.techflyers.compose.file.explorer.screen.viewer.model3d.ModelViewerActivity::class.java.name
            )
            return true
        }

        // Comic book archives (CBZ, CBR, CB7, CBT) -> dedicated comic viewer
        if (FileMimeType.comicFileType.contains(extension)) {
            openFileWithPackage(
                context,
                context.packageName,
                ComicViewerActivity::class.java.name
            )
            return true
        }

        // EPUB & reflowable e-books (MOBI, AZW, AZW3, PRC, RTF, ODT, FB2) -> dedicated viewer
        if (FileMimeType.ebookFileType.contains(extension) || file.name.lowercase().endsWith(".fb2.zip")) {
            openFileWithPackage(
                context,
                context.packageName,
                EpubViewerActivity::class.java.name
            )
            return true
        }

        // DJVU documents -> dedicated DJVU viewer
        if (FileMimeType.djvuFileTypes.contains(extension)) {
            openFileWithPackage(
                context,
                context.packageName,
                DjvuViewerActivity::class.java.name
            )
            return true
        }

        if (FileMimeType.supportedArchiveFileType.contains(extension) ||
            isTarCompressed() ||
            com.techflyers.compose.file.explorer.screen.main.tab.files.zip.ArchiveManager.isSupportedArchiveFile(file)
        ) {
            if (isApk() && skipSupportedExtensions) return false
            if (isApkBundle()) {
                // Skip opening as zip
            } else {
                globalClass.zipManager.openArchive(this)
                return true
            }
        }

        if (skipSupportedExtensions) return false

        // Do not let Magika ONNX override known video/audio/APK files (e.g. .mov files with trailing XMP/plist metadata or APK bundles)
        val isKnownMediaExtension = FileMimeType.videoFileType.contains(extension) ||
            FileMimeType.audioFileType.contains(extension) ||
            isApk() || isApkBundle()
        val magika = if (isKnownMediaExtension) null else MagikaFileTypeDetector.detect(file)
        val skipMagikaOverride = isKnownMediaExtension || (extension.isNotEmpty() &&
            globalClass.preferencesManager.disableMagikaExtOverride)
        if (!skipMagikaOverride && magika != null && magika.probability >= 0.55f) {
            val detectedExt = magika.suggestedExtension.lowercase()
            val extensionMissingOrWrong = extension.isEmpty() ||
                (detectedExt.isNotEmpty() && extension !in magika.extensions &&
                    !extensionsEquivalent(extension, detectedExt))
            if (extensionMissingOrWrong && openByDetectedType(magika, context)) {
                return true
            }
        }

        // LaTeX files → dedicated LaTeX viewer with tectonic compilation
        if (FileMimeType.latexFileType.contains(extension)) {
            openFileWithPackage(
                context,
                context.packageName,
                LatexViewerActivity::class.java.name
            )
            return true
        }

        // Markdown → dedicated Markdown viewer
        if (extension == "md" || extension == "markdown") {
            openFileWithPackage(
                context,
                context.packageName,
                MarkdownViewerActivity::class.java.name
            )
            return true
        }

        // HTML → dedicated HTML viewer
        if (FileMimeType.htmlFileType.contains(extension)) {
            openFileWithPackage(
                context,
                context.packageName,
                HtmlViewerActivity::class.java.name
            )
            return true
        }

        // Spreadsheet documents → dedicated spreadsheet viewer
        if (FileMimeType.excelFileType.contains(extension)) {
            openFileWithPackage(
                context,
                context.packageName,
                SpreadsheetViewerActivity::class.java.name
            )
            return true
        }

        // Office documents → dedicated document viewer
        if (FileMimeType.officeFileType.contains(extension)) {
            openFileWithPackage(
                context,
                context.packageName,
                DocumentViewerActivity::class.java.name
            )
            return true
        }

        if (codeFileType.contains(extension) || editableFileType.contains(extension)) {
            globalClass.textEditorManager.openTextEditor(
                this,
                context
            )
            return true
        }

        if (FileMimeType.videoFileType.contains(extension)) {
            openFileWithPackage(
                context,
                context.packageName,
                VideoPlayerActivity::class.java.name
            )
            return true
        }

        if (FileMimeType.audioFileType.contains(extension)) {
            openFileWithPackage(
                context,
                context.packageName,
                AudioPlayerActivity::class.java.name
            )
            return true
        }

        if (FileMimeType.pdfFileType.contains(extension)) {
            openFileWithPackage(
                context,
                context.packageName,
                PdfViewerActivity::class.java.name
            )
            return true
        }

        if (FileMimeType.imageFileType.contains(extension) ||
            extension in setOf("eps", "epsf", "epsi", "ept", "svg", "ai")
        ) {
            if (extension == "ai" && isPdfSignature(file)) {
                openFileWithPackage(
                    context,
                    context.packageName,
                    PdfViewerActivity::class.java.name
                )
            } else {
                openFileWithPackage(
                    context,
                    context.packageName,
                    ImageViewerActivity::class.java.name
                )
            }
            return true
        }

        // MIME / Magika fallback for missing/rare/wrong extensions
        if (extension.isEmpty() || !hasKnownExtension()) {
            val detected = MagikaFileTypeDetector.detect(file)
            if (detected != null && openByDetectedType(detected, context)) {
                return true
            }
            val magicDetected = com.techflyers.compose.file.explorer.common.MimeTypeDetector.detect(file)
            if (magicDetected != null && (
                    magicDetected.mimeType.startsWith("image/") ||
                        magicDetected.mimeType in setOf("application/postscript", "application/eps", "application/x-eps")
                    )
            ) {
                openFileWithPackage(context, context.packageName, ImageViewerActivity::class.java.name)
                return true
            }
        }

        return false
    }

    private fun openByDetectedType(
        detected: MagikaFileTypeDetector.Result,
        context: Context
    ): Boolean {
        val mime = detected.mimeType
        val label = detected.label
        when {
            label in setOf("glb", "gltf", "obj", "stl", "ply", "3mf", "off") ||
                mime.startsWith("model/") || mime == "application/sla" -> {
                openFileWithPackage(
                    context,
                    context.packageName,
                    com.techflyers.compose.file.explorer.screen.viewer.model3d.ModelViewerActivity::class.java.name
                )
                return true
            }
            label == "html" || mime == "text/html" -> {
                openFileWithPackage(context, context.packageName, HtmlViewerActivity::class.java.name)
                return true
            }
            label == "markdown" || mime == "text/markdown" -> {
                openFileWithPackage(context, context.packageName, MarkdownViewerActivity::class.java.name)
                return true
            }
            label == "latex" || mime in FileMimeType.latexMimeTypes -> {
                openFileWithPackage(context, context.packageName, LatexViewerActivity::class.java.name)
                return true
            }
            label == "epub" || mime == "application/epub+zip" || label in setOf("mobi", "azw", "azw3", "rtf", "odt", "fb2") -> {
                openFileWithPackage(context, context.packageName, EpubViewerActivity::class.java.name)
                return true
            }
            label in setOf("djvu") || mime in setOf("image/vnd.djvu", "image/djvu", "image/x-djvu") -> {
                openFileWithPackage(context, context.packageName, DjvuViewerActivity::class.java.name)
                return true
            }
            label in setOf("cbz", "cbr", "cb7", "cbt") || mime in setOf(
                "application/vnd.comicbook+zip", "application/vnd.comicbook-rar",
                "application/x-cbz", "application/x-cbr", "application/x-cb7", "application/x-cbt"
            ) -> {
                openFileWithPackage(context, context.packageName, ComicViewerActivity::class.java.name)
                return true
            }
            label in setOf("pdf") || mime == "application/pdf" -> {
                openFileWithPackage(context, context.packageName, PdfViewerActivity::class.java.name)
                return true
            }
            mime.startsWith("image/") ||
                mime in setOf("application/postscript", "application/eps", "application/x-eps") ||
                label in setOf(
                    "png", "jpeg", "gif", "webp", "bmp", "tiff", "svg", "ico", "avif", "jxl",
                    "heic", "heif", "psd", "tga", "xcf", "jp2", "j2k", "j2c", "jpf", "jpx",
                    "jpm", "dds", "hdr", "exr", "pcx", "qoi", "eps", "ps", "postscript",
                    "ppm", "pgm", "pbm", "pnm", "pam", "sgi", "dpx", "fits", "wbmp", "xbm", "xpm"
                ) -> {
                openFileWithPackage(context, context.packageName, ImageViewerActivity::class.java.name)
                return true
            }
            mime.startsWith("video/") || label in setOf("mp4", "qt", "mov", "mkv", "webm", "flv", "3gp", "avi", "wmv", "asf", "mpeg", "mpg", "vob", "ts", "m2ts", "ogv") -> {
                openFileWithPackage(context, context.packageName, VideoPlayerActivity::class.java.name)
                return true
            }
            mime.startsWith("audio/") || label in setOf("mp3", "m4a", "m4b", "aac", "wav", "ogg", "oga", "opus", "flac", "wma", "aiff", "amr", "ac3", "midi") -> {
                openFileWithPackage(context, context.packageName, AudioPlayerActivity::class.java.name)
                return true
            }
            label in setOf("xls", "xlsx", "xlsm", "xlt", "xltx", "csv", "tsv", "ods") ||
                mime in setOf(
                    "application/vnd.ms-excel",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "application/vnd.ms-excel.sheet.macroEnabled.12",
                    "text/csv",
                    "text/tab-separated-values",
                    "application/vnd.oasis.opendocument.spreadsheet"
                ) -> {
                openFileWithPackage(context, context.packageName, SpreadsheetViewerActivity::class.java.name)
                return true
            }
            label in setOf("doc", "docx", "ppt", "pptx", "odt", "odp") -> {
                openFileWithPackage(context, context.packageName, DocumentViewerActivity::class.java.name)
                return true
            }
            mime.contains("zip") || mime.contains("archive") || mime.contains("7z") ||
                mime.contains("rar") || mime.contains("tar") || mime.contains("gzip") ||
                mime.contains("bzip") || mime.contains("xz") || mime.contains("iso") ||
                mime.contains("zstd") || mime.contains("lz4") ||
                label in setOf("zip", "jar", "apk", "gzip", "bzip", "sevenzip", "rar", "tar", "xz", "iso", "dmg", "cab", "zst", "zstd", "lz4") -> {
                globalClass.zipManager.openArchive(this)
                return true
            }
            detected.isText || MimeTypeDetector.isTextMimeType(mime) -> {
                globalClass.textEditorManager.openTextEditor(this, context)
                return true
            }
        }
        return false
    }

    private fun extensionsEquivalent(actual: String, detected: String): Boolean {
        if (actual == detected) return true
        val aliases = mapOf(
            "jpg" to "jpeg", "jpeg" to "jpg",
            "htm" to "html", "html" to "htm",
            "yml" to "yaml", "yaml" to "yml",
            "py" to "python",
            "mov" to "mp4", "mp4" to "mov",
            "qt" to "mov", "mov" to "qt",
            "m4v" to "mp4", "mp4" to "m4v"
        )
        return aliases[actual] == detected
    }

    /**
     * Returns true if this file is a TAR wrapped in a compression format (.tar.gz, .tar.bz2, .tar.xz).
     * These are detected by checking the second-to-last extension.
     */
    fun isTarCompressed(): Boolean {
        val name = file.name.lowercase()
        return name.endsWith(".tar.gz") || name.endsWith(".tar.bz2") ||
               name.endsWith(".tar.bzip2") || name.endsWith(".tar.xz") ||
               name.endsWith(".tar.zst") || name.endsWith(".tar.zstd") ||
               name.endsWith(".tar.lz4") || name.endsWith(".tar.lz") ||
               name.endsWith(".tgz") || name.endsWith(".tbz2") ||
               name.endsWith(".tbz") || name.endsWith(".txz") ||
               name.endsWith(".tzst") || name.endsWith(".tpz")
    }

    /**
     * Check if the file has a well-known extension that Prism recognizes.
     */
    private fun isPdfSignature(file: File): Boolean = runCatching {
        java.io.FileInputStream(file).use { fis ->
            val buf = ByteArray(5)
            val read = fis.read(buf)
            read == 5 && buf[0] == 0x25.toByte() && buf[1] == 0x50.toByte() &&
                buf[2] == 0x44.toByte() && buf[3] == 0x46.toByte() && buf[4] == 0x2D.toByte()
        }
    }.getOrDefault(false)

    private fun hasKnownExtension(): Boolean {
        if (extension.isEmpty()) return false
        return codeFileType.contains(extension) ||
                editableFileType.contains(extension) ||
                FileMimeType.videoFileType.contains(extension) ||
                FileMimeType.audioFileType.contains(extension) ||
                FileMimeType.imageFileType.contains(extension) ||
                FileMimeType.vectorFileType.contains(extension) ||
                FileMimeType.model3dFileType.contains(extension) ||
                FileMimeType.archiveFileType.contains(extension) ||
                FileMimeType.supportedArchiveFileType.contains(extension) ||
                FileMimeType.latexFileType.contains(extension) ||
                FileMimeType.officeFileType.contains(extension) ||
                FileMimeType.htmlFileType.contains(extension) ||
                FileMimeType.apkBundleFileType.contains(extension) ||
                extension == "pdf" || extension == "apk" ||
                extension == "md" || extension == "markdown" ||
                isTarCompressed() ||
                com.techflyers.compose.file.explorer.screen.main.tab.files.zip.ArchiveManager.isSplitArchivePart(file.name)
    }

    internal fun createUri() = FileProvider.getUriForFile(
        globalClass,
        globalClass.packageName + ".provider",
        file
    )

    fun hasParent(parent: LocalFileHolder): Boolean =
        file.absolutePath.hasParent(parent.file.absolutePath)

    // metadata.json is recycle-bin bookkeeping; elsewhere it is a normal user file
    private val inRecycleBin by lazy { hasParent(globalClass.recycleBinDir) }

    suspend fun getFormattedFileCount(): String {
        val contentCount = getContentCount()

        return getFormattedFileCount(
            contentCount.files,
            contentCount.folders
        )
    }
}