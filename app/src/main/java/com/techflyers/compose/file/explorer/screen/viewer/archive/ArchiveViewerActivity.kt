package com.techflyers.compose.file.explorer.screen.viewer.archive

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.lifecycle.lifecycleScope
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.base.BaseActivity
import com.techflyers.compose.file.explorer.screen.main.MainActivity
import com.techflyers.compose.file.explorer.screen.openwith.OpenWithDispatchActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Trampoline viewer activity presenting "Prism+ Archive Viewer" in Android / in-app Open With
 * pickers and opening any supported archive container inside [MainActivity]'s archive browser.
 */
class ArchiveViewerActivity : BaseActivity() {

    private var dispatched = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkPermissions()
    }

    override fun onPermissionGranted() {
        if (dispatched) return
        dispatched = true

        val uri = intent?.data
        val extraPath = intent?.getStringExtra("extra_file_path")

        if (uri == null && extraPath.isNullOrBlank()) {
            globalClass.showMsg(R.string.failed_to_open_this_file)
            finish()
            return
        }

        lifecycleScope.launch {
            val targetFile = withContext(Dispatchers.IO) {
                resolveArchiveFile(uri, extraPath)
            }
            if (targetFile == null || !targetFile.exists()) {
                globalClass.showMsg(R.string.failed_to_open_this_file)
                finishAndRemoveTask()
                return@launch
            }

            com.techflyers.compose.file.explorer.screen.viewer.LauncherViewerShortcuts.recordLastOpened(
                context = this@ArchiveViewerActivity,
                viewer = com.techflyers.compose.file.explorer.screen.viewer.ViewerShortcutItem.ARCHIVE,
                uri = Uri.fromFile(targetFile),
                fileName = targetFile.name
            )
            val mainIntent = Intent(this@ArchiveViewerActivity, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(OpenWithDispatchActivity.EXTRA_OPEN_ARCHIVE, targetFile.absolutePath)
            }
            startActivity(mainIntent)
            finishAndRemoveTask()
        }
    }

    private fun resolveArchiveFile(uri: Uri?, extraPath: String?): File? {
        if (!extraPath.isNullOrBlank()) {
            val f = File(extraPath)
            if (f.isFile && f.canRead()) return f
        }
        if (uri == null) return null

        if (uri.scheme == "file") {
            uri.path?.let { path ->
                val f = File(path)
                if (f.isFile && f.canRead()) return f
            }
        }

        if (uri.scheme == "content") {
            runCatching {
                contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                        if (idx >= 0) {
                            val dataPath = c.getString(idx)
                            if (!dataPath.isNullOrBlank()) {
                                val f = File(dataPath)
                                if (f.isFile && f.canRead()) return f
                            }
                        }
                    }
                }
            }

            val rawName = runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) c.getString(idx) else null
                    } else null
                }
            }.getOrNull() ?: uri.lastPathSegment ?: "archive.zip"

            val safeName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val cacheFolder = File(cacheDir, "open_with_cache").apply { mkdirs() }
            val dest = File(cacheFolder, "${System.currentTimeMillis()}_$safeName")

            return runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output ->
                        input.copyTo(output)
                    }
                }
                dest.takeIf { it.isFile && it.length() > 0L }
            }.getOrNull()
        }

        return null
    }
}
