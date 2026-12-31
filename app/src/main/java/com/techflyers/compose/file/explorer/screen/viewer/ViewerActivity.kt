package com.techflyers.compose.file.explorer.screen.viewer

import android.net.Uri
import android.provider.MediaStore
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.base.BaseActivity
import com.techflyers.compose.file.explorer.common.PerfTrace
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.randomString
import com.techflyers.compose.file.explorer.common.resolveUriToPath
import com.techflyers.compose.file.explorer.screen.main.tab.home.HomeTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

abstract class ViewerActivity : BaseActivity() {
    private var uri: Uri? = null
    private var uid: String = emptyString
    private var currentInstance: ViewerInstance? = null

    abstract fun onCreateNewInstance(uri: Uri, uid: String): ViewerInstance
    abstract fun onReady(instance: ViewerInstance)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        val incomingUri = intent.data
            ?: (if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(android.content.Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(android.content.Intent.EXTRA_STREAM)
            })
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri

        if (incomingUri == null) {
            finish()
            return
        }

        uri = incomingUri

        // Record last opened file for non-PDF/Document viewers (PDF & Document viewers record
        // their resolved/cached URI in EnhancedPdfViewerContent after copying external URIs).
        val activityClass = this::class.java
        if (activityClass != com.techflyers.compose.file.explorer.screen.viewer.pdf.PdfViewerActivity::class.java &&
            activityClass != com.techflyers.compose.file.explorer.screen.viewer.document.DocumentViewerActivity::class.java
        ) {
            val extraPath = intent.getStringExtra("extra_file_path")
            lifecycleScope.launch(Dispatchers.IO) {
                val resolvedPath = resolveUriToPath(this@ViewerActivity, incomingUri, extraPath)
                val targetFile = resolvedPath.takeIf { it.isNotBlank() }?.let(::File)
                    ?.takeIf { it.isFile && it.canRead() }
                val recordUri = targetFile?.let { Uri.fromFile(it) } ?: incomingUri
                LauncherViewerShortcuts.recordLastOpenedForActivity(
                    context = this@ViewerActivity,
                    activityClass = activityClass,
                    uri = recordUri,
                    fileName = targetFile?.name
                )
            }
        }

        if (savedInstanceState != null) {
            uid = savedInstanceState.getString("uid", String.randomString(12))
        }

        if (uid.isEmpty()) {
            uid = String.randomString(12)
        }

        val instance = globalClass.viewersManager.instances.find { it.id == uid }

        if (instance == null) {
            val newInstance = PerfTrace.trace({ "prism.viewer.${this::class.java.simpleName}.create" }) {
                onCreateNewInstance(uri!!, uid)
            }
            currentInstance = newInstance
            globalClass.viewersManager.instances.add(newInstance)
        } else {
            currentInstance = instance
        }

        checkPermissions()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("uid", uid)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!isChangingConfigurations || currentInstance?.retainAcrossConfigChanges != true) {
            currentInstance?.onClose()
            globalClass.viewersManager.instances.remove(currentInstance)
        }
    }

    /**
     * Removes stale MediaStore and in-memory Recent Files references after a viewer deletion.
     */
    fun onFileDeleted(path: String?) {
        if (!path.isNullOrEmpty()) {
            runCatching {
                contentResolver.delete(
                    MediaStore.Files.getContentUri("external"),
                    "${MediaStore.Files.FileColumns.DATA} = ?",
                    arrayOf(path)
                )
            }
            globalClass.mainActivityManager.state.value.tabs
                .filterIsInstance<HomeTab>()
                .forEach { it.removeRecentFile(path) }
            com.techflyers.compose.file.explorer.screen.viewer.pdf.PdfDocumentSessionManager.onFileDeleted(this, path)
            com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(java.io.File(path))
            globalClass.mainActivityManager.refreshAllTabs()
        }
    }

    override fun onPermissionGranted() {
        PerfTrace.trace({ "prism.viewer.${this::class.java.simpleName}.onReady" }) {
            onReady(currentInstance!!)
        }
    }
}