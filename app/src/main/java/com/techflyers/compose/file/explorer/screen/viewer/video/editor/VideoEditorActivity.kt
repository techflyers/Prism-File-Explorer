package com.techflyers.compose.file.explorer.screen.viewer.video.editor

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import com.techflyers.compose.file.explorer.screen.viewer.video.VideoPlayerActivity
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.ui.VideoEditorScreen
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme

/**
 * Built-in hardware-accelerated Video Editor Activity powered by Media3 Transformer
 * and custom single-pass OpenGL ES shaders (< 1 MB APK overhead).
 */
class VideoEditorActivity : ComponentActivity() {

    private var controller: VideoEditorController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val videoUri: Uri? = intent?.data
        if (videoUri == null) {
            finish()
            return
        }
        val extraPath = intent.getStringExtra(EXTRA_FILE_PATH)
        val resolvedPath = VideoPlayerActivity.resolveFilePath(this, videoUri, extraPath)
        val recordFile = resolvedPath?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }
            ?.takeIf { it.isFile && it.canRead() }
        com.techflyers.compose.file.explorer.screen.viewer.LauncherViewerShortcuts.recordLastOpened(
            context = this,
            viewer = com.techflyers.compose.file.explorer.screen.viewer.ViewerShortcutItem.VIDEO_EDITOR,
            uri = recordFile?.let { Uri.fromFile(it) } ?: videoUri,
            fileName = recordFile?.name
        )

        val editorController = VideoEditorController(applicationContext).also {
            controller = it
            it.loadInitialVideo(videoUri, resolvedPath)
        }

        setContent {
            FileExplorerTheme {
                VideoEditorScreen(
                    controller = editorController,
                    onClose = { finish() }
                )
            }
        }
    }

    override fun onPause() {
        super.onPause()
        controller?.exoPlayer?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        controller?.release()
        controller = null
    }

    companion object {
        const val EXTRA_FILE_PATH = "extra_file_path"

        fun createIntent(context: Context, uri: Uri, filePath: String? = null): Intent {
            return Intent(context, VideoEditorActivity::class.java).apply {
                data = uri
                if (!filePath.isNullOrBlank()) {
                    putExtra(EXTRA_FILE_PATH, filePath)
                }
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
        }
    }
}
