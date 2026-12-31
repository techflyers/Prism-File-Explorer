package com.techflyers.compose.file.explorer.screen.viewer.html

import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import com.techflyers.compose.file.explorer.common.destroySafely
import androidx.activity.compose.setContent
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInNew
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ExtendedMetadataSheet
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.common.ConvertioApiKeyDialog
import com.techflyers.compose.file.explorer.common.ConvertioProgressDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.launch
import com.techflyers.compose.file.explorer.common.ConvertioService
import com.techflyers.compose.file.explorer.common.ui.SafeSurface
import com.techflyers.compose.file.explorer.screen.viewer.ViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class HtmlViewerActivity : ViewerActivity() {
    override fun onCreateNewInstance(uri: Uri, uid: String): ViewerInstance {
        return HtmlViewerInstance(uri, uid)
    }

    override fun onReady(instance: ViewerInstance) {
        if (instance !is HtmlViewerInstance) {
            globalClass.showMsg("Invalid HTML file")
            finish()
            return
        }

        setContent {
            FileExplorerTheme {
                SafeSurface(false) {
                    HtmlViewerScreen(
                        instance = instance,
                        onBackPress = { onBackPressedDispatcher.onBackPressed() }
                    )
                }
            }
        }
    }
}

class HtmlViewerInstance(
    override val uri: Uri,
    override val id: String
) : ViewerInstance {
    override fun onClose() {}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HtmlViewerScreen(
    instance: HtmlViewerInstance,
    onBackPress: () -> Unit
) {
    var sourceContent by remember { mutableStateOf("") }
    var fileExists by remember { mutableStateOf(false) }
    var showSource by remember { mutableStateOf(false) }
    var showMetadataSheet by remember { mutableStateOf(false) }
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeMatchIndex by remember { mutableStateOf(0) }
    var totalMatchesCount by remember { mutableStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val extraPath = (context as? android.app.Activity)?.intent?.getStringExtra("extra_file_path")
    val filePath = remember {
        com.techflyers.compose.file.explorer.common.resolveUriToPath(context, instance.uri, extraPath)
    }

    val fileName = remember { filePath.substringAfterLast('/') }

    // Load source
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try {
                val file = if (filePath.isNotBlank()) File(filePath) else null
                val exists = file?.exists() == true
                fileExists = exists
                if (exists && file != null) {
                    sourceContent = file.readText()
                } else {
                    context.contentResolver.openInputStream(instance.uri)?.use { stream ->
                        sourceContent = stream.bufferedReader().readText()
                    }
                }
            } catch (e: Exception) {
                sourceContent = "Failed to load file: ${e.message}"
            }
        }
    }

    // Load / reload content on resume (e.g. after editing in TextEditorActivity)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch(Dispatchers.IO) {
            try {
                val file = File(filePath)
                val tempFile = File(context.cacheDir, fileName.ifEmpty { "temp.html" })
                val targetFile = if (file.exists()) file else if (tempFile.exists()) tempFile else null
                val newText = when {
                    targetFile != null && targetFile.exists() -> targetFile.readText()
                    else -> context.contentResolver.openInputStream(instance.uri)?.use { stream ->
                        stream.bufferedReader().readText()
                    }
                }
                if (newText != null && newText != sourceContent) {
                    withContext(Dispatchers.Main) {
                        sourceContent = newText
                        webViewRef?.loadDataWithBaseURL(null, newText, "text/html", "UTF-8", null)
                    }
                    if (instance.uri.scheme == "content") {
                        try {
                            context.contentResolver.openOutputStream(instance.uri, "wt")?.use { out ->
                                out.write(newText.toByteArray())
                            }
                            com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyUriMutated(context, instance.uri)
                        } catch (_: Exception) {}
                    }
                }
            } catch (_: Exception) {}
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = fileName,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackPress) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (!showSource) {
                        IconButton(onClick = {
                            searchVisible = !searchVisible
                            if (!searchVisible) {
                                searchQuery = ""
                                webViewRef?.clearMatches()
                            }
                        }) {
                            Icon(
                                imageVector = if (searchVisible) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = "Search"
                            )
                        }
                    }
                    IconButton(onClick = {
                        if (showSource) {
                            showSource = false
                        } else {
                            // Open in text editor
                            val file = File(filePath)
                            if (file.exists()) {
                                globalClass.textEditorManager.openTextEditor(
                                    LocalFileHolder(file),
                                    context
                                )
                            } else {
                                try {
                                    val tempFile = File(context.cacheDir, fileName.ifEmpty { "temp.html" })
                                    tempFile.writeText(sourceContent)
                                    globalClass.textEditorManager.openTextEditor(
                                        LocalFileHolder(tempFile),
                                        context
                                    )
                                } catch (e: Exception) {
                                    showSource = true
                                }
                            }
                        }
                    }) {
                        Icon(
                            if (showSource) Icons.Rounded.Preview else Icons.Rounded.Code,
                            contentDescription = if (showSource) "Preview" else "View Source"
                        )
                    }
                    IconButton(onClick = {
                        val openUri = com.techflyers.compose.file.explorer.common.IntentUriHelper.toShareableUri(globalClass, instance.uri)
                        val mime = com.techflyers.compose.file.explorer.common.IntentUriHelper.resolveMimeType(globalClass, openUri, "text/html")
                        val openIntent = com.techflyers.compose.file.explorer.common.IntentUriHelper.buildViewIntent(openUri, mime)
                        globalClass.startActivity(
                            com.techflyers.compose.file.explorer.common.IntentUriHelper.createGrantingChooser(
                                openIntent,
                                globalClass.getString(com.techflyers.compose.file.explorer.R.string.open_with),
                                extraFlags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                            )
                        )
                    }) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = "Open with")
                    }
                    IconButton(onClick = { showMetadataSheet = true }) {
                        Icon(Icons.Rounded.Info, contentDescription = "Extended Metadata")
                    }
                    IconButton(onClick = {
                        ConvertioService.convertToPdf(globalClass, filePath)
                    }) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = "Convert to PDF")
                    }
                }
            )
            if (showMetadataSheet) {
                ExtendedMetadataSheet(
                    uri = instance.uri,
                    extraFilePath = filePath,
                    displayNameHint = fileName,
                    onDismiss = { showMetadataSheet = false }
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (searchVisible && !showSource) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.OutlinedTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            webViewRef?.findAllAsync(it)
                        },
                        placeholder = { Text("Search text...") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = {
                                    searchQuery = ""
                                    webViewRef?.clearMatches()
                                    totalMatchesCount = 0
                                }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear")
                                }
                            }
                        }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    if (totalMatchesCount > 0) {
                        Text(
                            text = "${activeMatchIndex + 1}/$totalMatchesCount",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                    IconButton(onClick = { webViewRef?.findNext(false) }) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous")
                    }
                    IconButton(onClick = { webViewRef?.findNext(true) }) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next")
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                if (showSource) {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                sourceContent,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp
                            )
                        }
                    }
                } else {
                    // WebView preview
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                webViewClient = WebViewClient()
                                setFindListener { activeMatchOrdinal, numberOfMatches, isDoneCounting ->
                                    activeMatchIndex = activeMatchOrdinal
                                    totalMatchesCount = numberOfMatches
                                }
                                settings.apply {
                                    javaScriptEnabled = false
                                    allowFileAccess = true
                                    loadWithOverviewMode = true
                                    useWideViewPort = true
                                    builtInZoomControls = true
                                    displayZoomControls = false
                                }
                                webViewRef = this
                            }
                        },
                        update = { webView ->
                            val targetKey = Triple(filePath, fileExists, sourceContent)
                            if (webView.tag != targetKey) {
                                webView.tag = targetKey
                                if (fileExists && filePath.isNotBlank()) {
                                    webView.loadUrl("file://$filePath")
                                } else {
                                    webView.loadDataWithBaseURL(
                                        null,
                                        sourceContent,
                                        "text/html",
                                        "UTF-8",
                                        null
                                    )
                                }
                            }
                        },
                        onRelease = { webView ->
                            if (webViewRef === webView) webViewRef = null
                            webView.destroySafely()
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }

    // Convertio dialogs
    if (ConvertioService.showApiKeyDialog) {
        ConvertioApiKeyDialog(
            onDismiss = { ConvertioService.showApiKeyDialog = false },
            onConfirm = { ConvertioService.onApiKeyConfirmed(it) }
        )
    }
    if (ConvertioService.showProgressDialog) {
        ConvertioProgressDialog(onCancel = { ConvertioService.cancelConversion() })
        LaunchedEffect(Unit) {
            val ctx = ConvertioService.getPendingContext()
            val path = ConvertioService.getPendingFilePath()
            if (ctx != null && path != null) {
                ConvertioService.executeConversion(ctx, path, globalClass.preferencesManager.convertioApiKey)
            }
        }
    }
}
