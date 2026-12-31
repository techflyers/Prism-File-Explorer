package com.techflyers.compose.file.explorer.screen.viewer.model3d

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.common.resolveUriToPath
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType
import com.techflyers.compose.file.explorer.screen.viewer.ViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveMediaQueueManager
import com.techflyers.compose.file.explorer.screen.viewer.model3d.ui.ModelViewerScreen
import com.techflyers.compose.file.explorer.screen.viewer.text.TextViewerActivity
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme
import java.io.File
import java.io.FileOutputStream

class ModelViewerActivity : ViewerActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
    }

    fun configureSystemBars(showChrome: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (showChrome) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onCreateNewInstance(uri: Uri, uid: String): ViewerInstance {
        val archiveSession = ArchiveMediaQueueManager.getOrCreateSession(intent)
        if (archiveSession != null && archiveSession.items.isNotEmpty()) {
            val playlist = archiveSession.items.map { Uri.fromFile(File(it.destinationPath)) }
            val initialIndex = intent.getIntExtra(
                ArchiveMediaQueueManager.EXTRA_ARCHIVE_INITIAL_INDEX,
                0
            ).coerceIn(0, playlist.lastIndex)
            val initialUri = playlist.getOrElse(initialIndex) { uri }
            ArchiveMediaQueueManager.prefetchWindow(archiveSession, initialIndex, windowSize = 1)
            return ModelViewerInstance(initialUri, uid, playlist, initialIndex, archiveSession)
        }

        val initialUri = if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            Uri.fromFile(File(uri.path!!))
        } else {
            uri
        }
        return ModelViewerInstance(initialUri, uid, listOf(initialUri), 0).also { instance ->
            instance.resolveSiblingPlaylistAsync(
                context = this,
                extraFilePath = intent.getStringExtra("extra_file_path"),
                resolver = { file -> buildFolderPlaylist(file.absolutePath) }
            )
        }
    }

    override fun onReady(instance: ViewerInstance) {
        val modelInstance = instance as ModelViewerInstance
        setContent {
            FileExplorerTheme {
                ModelViewerScreen(
                    instance = modelInstance,
                    onBackPressed = { finish() },
                    onToggleSystemBars = { show -> configureSystemBars(show) },
                    onOpenAsText = { targetUri ->
                        val textIntent = Intent(this, TextViewerActivity::class.java).apply {
                            action = Intent.ACTION_VIEW
                            setDataAndType(targetUri, "text/plain")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(textIntent)
                        finish()
                    },
                    onCaptureScreenshot = { surfaceView, title ->
                        captureSurfaceScreenshot(surfaceView, title)
                    },
                    onDelete = { targetUri ->
                        val path = resolveUriToPath(this, targetUri, intent.getStringExtra("extra_file_path"))
                            .takeIf { it.isNotBlank() && File(it).exists() }
                        val deleted = if (path != null) {
                            File(path).delete()
                        } else {
                            runCatching { contentResolver.delete(targetUri, null, null) }.getOrDefault(0) > 0
                        }
                        if (deleted) onFileDeleted(path)
                        deleted
                    }
                )
            }
        }
    }

    private fun buildFolderPlaylist(filePath: String): List<Uri> {
        return try {
            val currentFile = File(filePath)
            val parent = currentFile.parentFile ?: return listOf(Uri.fromFile(currentFile))
            val files = parent.listFiles()
                ?.filter { it.isFile && it.extension.lowercase() in FileMimeType.model3dFileType }
                ?.sortedBy { it.name.lowercase() }
                .orEmpty()
            if (files.isEmpty()) listOf(Uri.fromFile(currentFile)) else files.map { Uri.fromFile(it) }
        } catch (_: Exception) {
            listOf(Uri.fromFile(File(filePath)))
        }
    }

    private fun captureSurfaceScreenshot(surfaceView: SurfaceView?, modelTitle: String) {
        if (surfaceView == null || surfaceView.width <= 0 || surfaceView.height <= 0) {
            globalClass.showMsg("Viewport not ready for capture")
            return
        }
        val bitmap = Bitmap.createBitmap(surfaceView.width, surfaceView.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(
            surfaceView,
            bitmap,
            { result ->
                if (result == PixelCopy.SUCCESS) {
                    Thread { saveBitmapToGallery(bitmap, modelTitle) }.start()
                } else {
                    bitmap.recycle()
                    globalClass.showMsg("Failed to capture 3D viewport")
                }
            },
            Handler(Looper.getMainLooper())
        )
    }

    private fun saveBitmapToGallery(bitmap: Bitmap, modelTitle: String) {
        val base = modelTitle.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "model" }
        val fileName = "${base}_${System.currentTimeMillis()}.png"
        try {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Prism 3D")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val itemUri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("Failed to create MediaStore entry")
                    contentResolver.openOutputStream(itemUri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    contentResolver.update(itemUri, values, null, null)
                    com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyUriMutated(this, itemUri)
                } else {
                    val pictures = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        "Prism 3D"
                    ).apply { mkdirs() }
                    val outFile = File(pictures, fileName)
                    FileOutputStream(outFile).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(outFile)
                }
                globalClass.showMsg("Screenshot saved: Pictures/Prism 3D/$fileName")
            }.onFailure {
                globalClass.showMsg("Could not save screenshot: ${it.message}")
            }
        } finally {
            bitmap.recycle()
        }
    }
}
