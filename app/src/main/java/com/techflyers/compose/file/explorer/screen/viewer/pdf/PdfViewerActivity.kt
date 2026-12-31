package com.techflyers.compose.file.explorer.screen.viewer.pdf

import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.pdf.ExperimentalPdfApi
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.ui.ProvideAdaptiveLayout
import com.techflyers.compose.file.explorer.common.ui.SafeSurface
import com.techflyers.compose.file.explorer.screen.viewer.ViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.pdf.ui.EnhancedPdfViewerContent
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class PdfViewerActivity : ViewerActivity() {

    private var activeSessionSourceKey: String? = null

    override fun onCreateNewInstance(uri: Uri, uid: String): ViewerInstance {
        return PdfViewerInstance(uri, uid)
    }

    @OptIn(ExperimentalPdfApi::class)
    override fun onReady(instance: ViewerInstance) {
        if (instance is PdfViewerInstance) {
            val extraPath = intent?.getStringExtra("extra_file_path")
            val immediateLocal = extraPath?.takeIf { it.isNotBlank() }?.let(::File)
                ?.takeIf { it.isFile && it.canRead() }
            val immediateUri: Pair<Uri, String>? = when {
                immediateLocal != null -> Uri.fromFile(immediateLocal) to immediateLocal.name
                instance.uri.scheme.equals("file", ignoreCase = true) -> {
                    val f = instance.uri.path?.let(::File)
                    instance.uri to (f?.name?.takeIf { it.isNotBlank() } ?: instance.metadata.name)
                }
                !PdfDocumentSessionManager.isExternalContentUri(this, instance.uri) -> {
                    instance.uri to instance.metadata.name
                }
                else -> null
            }

            setContent {
                FileExplorerTheme {
                    ProvideAdaptiveLayout {
                        SafeSurface(false) {
                            var resolvedPair by remember(instance.uri) { mutableStateOf(immediateUri) }
                            LaunchedEffect(instance.uri) {
                                if (resolvedPair == null) {
                                    resolvedPair = withContext(Dispatchers.IO) {
                                        PdfDocumentSessionManager.ensureExternalDocumentCached(
                                            context = this@PdfViewerActivity,
                                            uri = instance.uri,
                                            extraFilePath = extraPath,
                                            fallbackName = instance.metadata.name
                                        )
                                    }
                                }
                            }
                            val ready = resolvedPair
                            if (ready == null) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator()
                                }
                            } else {
                                activeSessionSourceKey = ready.first.toString()
                                EnhancedPdfViewerContent(
                                    documentUri = ready.first,
                                    fileName = ready.second,
                                    infoProperties = instance.getInfo(),
                                    isOfficeConverted = false,
                                    originalSourceUri = ready.first,
                                    onActiveSourceChanged = { activeSessionSourceKey = it },
                                    onBackPress = { finish() }
                                )
                            }
                        }
                    }
                }
            }
        } else {
            globalClass.showMsg(getString(R.string.invalid_pdf))
            finish()
        }
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) {
            activeSessionSourceKey?.let { key ->
                PdfDocumentSessionManager.closeTab(applicationContext, key)
            }
        }
        super.onDestroy()
    }

    override fun onWindowStartingActionMode(callback: android.view.ActionMode.Callback?, type: Int): android.view.ActionMode? {
        if (type == android.view.ActionMode.TYPE_FLOATING) {
            val wrapped = object : android.view.ActionMode.Callback2() {
                override fun onCreateActionMode(mode: android.view.ActionMode?, menu: android.view.Menu?): Boolean = false
                override fun onPrepareActionMode(mode: android.view.ActionMode?, menu: android.view.Menu?): Boolean = false
                override fun onActionItemClicked(mode: android.view.ActionMode?, item: android.view.MenuItem?): Boolean = false
                override fun onDestroyActionMode(mode: android.view.ActionMode?) {
                    callback?.onDestroyActionMode(mode)
                }
            }
            return super.onWindowStartingActionMode(wrapped, type)
        }
        return super.onWindowStartingActionMode(callback, type)
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}