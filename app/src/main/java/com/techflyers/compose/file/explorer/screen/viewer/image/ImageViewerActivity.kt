package com.techflyers.compose.file.explorer.screen.viewer.image

import android.content.Context
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.core.content.FileProvider
import com.techflyers.compose.file.explorer.common.ui.ProvideAdaptiveLayout
import com.techflyers.compose.file.explorer.common.ui.SafeSurface
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType
import com.techflyers.compose.file.explorer.screen.viewer.ViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.image.ui.ImageViewerScreen
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme
import java.io.File

import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveMediaQueueManager

class ImageViewerActivity : ViewerActivity() {

    companion object {
        /** Ordered absolute paths of images in the current UI context (Recent, Images, folder, …). */
        const val EXTRA_IMAGE_LIST = "extra_image_list"

        fun resolveFilePath(context: Context, uri: Uri, extraPath: String? = null): String? {
            if (!extraPath.isNullOrEmpty() && File(extraPath).isFile) {
                return extraPath
            }

            if (uri.scheme == "file") {
                val path = uri.path
                if (!path.isNullOrEmpty() && File(path).isFile) return path
            }

            if (uri.scheme == "content") {
                try {
                    context.contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { cursor ->
                        val pathIndex = cursor.getColumnIndex("_data")
                        if (pathIndex >= 0 && cursor.moveToFirst()) {
                            val path = cursor.getString(pathIndex)
                            if (!path.isNullOrEmpty() && File(path).isFile) return path
                        }
                    }
                } catch (_: Exception) {
                }

                val uriPath = uri.path ?: return null
                val externalStorage = android.os.Environment.getExternalStorageDirectory().absolutePath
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
                        val candidate =
                            if (basePath.isEmpty()) "/$relativePart" else "$basePath/$relativePart"
                        if (File(candidate).isFile) return candidate
                    }
                }
            }
            return null
        }
    }

    override fun onCreateNewInstance(uri: Uri, uid: String): ViewerInstance {
        val currentPath = resolveFilePath(this, uri, intent.getStringExtra("extra_file_path"))
        val contextPaths = intent.getStringArrayListExtra(EXTRA_IMAGE_LIST)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && File(it).isFile }
            ?.distinct()

        val archiveSession = ArchiveMediaQueueManager.getOrCreateSession(intent)
        val (paths, uris, initialIndex) = if (archiveSession != null && archiveSession.items.isNotEmpty()) {
            val list = archiveSession.items.map { it.destinationPath }
            val initIdx = intent.getIntExtra(
                ArchiveMediaQueueManager.EXTRA_ARCHIVE_INITIAL_INDEX,
                if (currentPath != null) list.indexOfFirst { pathsEqual(it, currentPath) }.coerceAtLeast(0) else 0
            ).coerceIn(0, list.lastIndex)
            Triple(list, list.map { pathToUri(it) }, initIdx)
        } else {
            val (pList, uList) = when {
                !contextPaths.isNullOrEmpty() -> {
                    // Prefer the list the user is actually browsing
                    val list = ensureContains(contextPaths, currentPath)
                    list to list.map { pathToUri(it) }
                }
                currentPath != null -> {
                    val list = buildFolderImagePaths(currentPath)
                    list to list.map { pathToUri(it) }
                }
                else -> {
                    emptyList<String>() to listOf(uri)
                }
            }
            val initIdx = when {
                pList.isNotEmpty() && currentPath != null ->
                    pList.indexOfFirst { pathsEqual(it, currentPath) }.coerceAtLeast(0)
                else -> 0
            }
            Triple(pList, uList, initIdx)
        }

        val finalUris = if (uris.isEmpty()) listOf(uri) else uris
        return ImageViewerInstance(
            uri = finalUris.getOrElse(initialIndex) { uri },
            id = uid,
            imageList = finalUris,
            imagePaths = paths,
            initialIndex = initialIndex.coerceIn(0, finalUris.lastIndex),
            preferMagick = intent.getBooleanExtra("extra_prefer_magick", false)
        )
    }

    override fun onReady(instance: ViewerInstance) {
        setContent {
            FileExplorerTheme {
                ProvideAdaptiveLayout {
                    SafeSurface(enableStatusBarsPadding = false) {
                        ImageViewerScreen(instance as ImageViewerInstance)
                    }
                }
            }
        }
    }

    private fun ensureContains(paths: List<String>, current: String?): List<String> {
        if (current.isNullOrEmpty()) return paths
        if (paths.any { pathsEqual(it, current) }) return paths
        // Newly downloaded / not yet in context list — append so user can still open it
        return paths + current
    }

    private fun pathsEqual(a: String, b: String): Boolean {
        return try {
            File(a).canonicalPath == File(b).canonicalPath
        } catch (_: Exception) {
            a == b
        }
    }

    private fun pathToUri(path: String): Uri {
        val file = File(path)
        return try {
            FileProvider.getUriForFile(this, "${packageName}.provider", file)
        } catch (_: Exception) {
            Uri.fromFile(file)
        }
    }

    private fun buildFolderImagePaths(filePath: String): List<String> {
        return try {
            val currentFile = File(filePath)
            val parentDir = currentFile.parentFile ?: return listOf(filePath)
            if (!parentDir.exists() || !parentDir.isDirectory) return listOf(filePath)

            val imageExtensions = FileMimeType.imageFileType
            val files = parentDir.listFiles()
                ?.filter { it.isFile && imageExtensions.contains(it.extension.lowercase()) }
                ?.sortedBy { it.name.lowercase() }
                ?.map { it.absolutePath }
                ?: return listOf(filePath)

            if (files.isEmpty()) listOf(filePath) else ensureContains(files, filePath)
        } catch (_: Exception) {
            listOf(filePath)
        }
    }
}
