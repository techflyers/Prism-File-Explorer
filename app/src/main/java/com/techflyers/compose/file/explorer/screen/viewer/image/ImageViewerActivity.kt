package com.techflyers.compose.file.explorer.screen.viewer.image

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.screen.preferences.constant.ViewerOrientationMode
import com.techflyers.compose.file.explorer.screen.viewer.media.MediaKind
import com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager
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

    private var restoredSavedBrightness: Float? = null
    private var activeImageInstance: ImageViewerInstance? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        restoredSavedBrightness = if (savedInstanceState?.containsKey(KEY_SAVED_BRIGHTNESS) == true) {
            savedInstanceState.getFloat(KEY_SAVED_BRIGHTNESS)
        } else null
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        applyOrientationPreference()
        applySavedBrightness()
        configureImmersiveWindow(showBars = true)
    }

    override fun onResume() {
        super.onResume()
        applySavedBrightness()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applySavedBrightness()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val toSave = activeImageInstance?.savedScreenBrightness ?: restoredSavedBrightness
        if (toSave != null) {
            outState.putFloat(KEY_SAVED_BRIGHTNESS, toSave)
        }
    }

    fun applySavedBrightness(explicitBrightness: Float? = null) {
        if (com.techflyers.compose.file.explorer.screen.viewer.media.BrightnessControlHelper
                .canWriteSystemBrightness(this, globalClass.preferencesManager.useSystemBrightness)
        ) {
            val lp = window.attributes
            if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            }
            return
        }
        val brightness = explicitBrightness ?: activeImageInstance?.savedScreenBrightness ?: restoredSavedBrightness ?: return
        val lp = window.attributes
        if (lp.screenBrightness != brightness) {
            lp.screenBrightness = brightness
            window.attributes = lp
        }
    }

    fun applyOrientationPreference() {
        val mode = ViewerOrientationMode.fromValue(globalClass.preferencesManager.imageViewerOrientationMode)
        requestedOrientation = mode.toRequestedOrientation()
    }

    fun configureImmersiveWindow(showBars: Boolean) {
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (showBars) {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        } else {
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onDestroy() {
        runCatching { configureImmersiveWindow(showBars = true) }
        super.onDestroy()
    }

    companion object {
        /** Ordered absolute paths of images in the current UI context (Recent, Images, folder, …). */
        const val EXTRA_IMAGE_LIST = "extra_image_list"
        private const val KEY_SAVED_BRIGHTNESS = "saved_screen_brightness"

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

        val mediaQueueSession = MediaQueueManager.getSession(
            intent.getStringExtra(MediaQueueManager.EXTRA_MEDIA_QUEUE_ID)
        )
        if (mediaQueueSession != null && mediaQueueSession.entries.isNotEmpty()) {
            val mqIndex = intent.getIntExtra(
                MediaQueueManager.EXTRA_MEDIA_QUEUE_INDEX,
                if (currentPath != null) mediaQueueSession.entries.indexOfFirst { pathsEqual(it.path, currentPath) }.coerceAtLeast(0) else 0
            ).coerceIn(0, mediaQueueSession.entries.lastIndex)
            val allUris = mediaQueueSession.entries.map { it.uri }
            val allPaths = mediaQueueSession.entries.map { it.path }
            val suppressOnce = intent.getBooleanExtra(MediaQueueManager.EXTRA_SUPPRESS_AUTOPLAY_ONCE, false)
            return ImageViewerInstance(
                uri = allUris.getOrElse(mqIndex) { uri },
                id = uid,
                imageList = allUris,
                imagePaths = allPaths,
                initialIndex = mqIndex,
                preferMagick = intent.getBooleanExtra("extra_prefer_magick", false),
                mediaQueueSession = mediaQueueSession,
                mediaQueueInitialIndex = mqIndex
            ).apply {
                savedScreenBrightness = restoredSavedBrightness
                if (suppressOnce) {
                    savedSuppressAutoplayRealPage = mqIndex
                }
            }
        }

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
        ).apply {
            savedScreenBrightness = restoredSavedBrightness
        }
    }

    override fun onReady(instance: ViewerInstance) {
        val imgInstance = instance as ImageViewerInstance
        activeImageInstance = imgInstance
        if (imgInstance.savedScreenBrightness == null && restoredSavedBrightness != null) {
            imgInstance.savedScreenBrightness = restoredSavedBrightness
        }
        applySavedBrightness(imgInstance.savedScreenBrightness)
        setContent {
            FileExplorerTheme {
                ProvideAdaptiveLayout {
                    SafeSurface(
                        enableStatusBarsPadding = false,
                        enableNavigationBarsPadding = false
                    ) {
                        ImageViewerScreen(imgInstance)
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
