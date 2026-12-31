package com.techflyers.compose.file.explorer.screen.viewer.markdown

import android.content.Context
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.techflyers.compose.file.explorer.common.destroySafely
import android.widget.Toast
import androidx.activity.compose.setContent
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PictureAsPdf
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ExtendedMetadataSheet
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.common.ConvertioApiKeyDialog
import com.techflyers.compose.file.explorer.common.ConvertioProgressDialog
import com.techflyers.compose.file.explorer.common.ConvertioService
import com.techflyers.compose.file.explorer.common.ui.SafeSurface
import com.techflyers.compose.file.explorer.screen.viewer.ViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import java.io.File

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material3.VerticalDivider
import com.techflyers.compose.file.explorer.common.resolveUriToPath
import com.techflyers.compose.file.explorer.common.ui.LocalAdaptiveLayout
import com.techflyers.compose.file.explorer.common.ui.ProvideAdaptiveLayout

class MarkdownViewerActivity : ViewerActivity() {
    override fun onCreateNewInstance(uri: Uri, uid: String): ViewerInstance {
        val extraPath = intent.getStringExtra("extra_file_path")
        return MarkdownViewerInstance(uri, uid, extraPath)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onReady(instance: ViewerInstance) {
        if (instance !is MarkdownViewerInstance) {
            globalClass.showMsg("Invalid Markdown file")
            finish()
            return
        }

        setContent {
            FileExplorerTheme {
                ProvideAdaptiveLayout {
                    SafeSurface(false) {
                        MarkdownViewerScreen(
                            instance = instance,
                            onBackPress = { onBackPressedDispatcher.onBackPressed() }
                        )
                    }
                }
            }
        }
    }
}

class MarkdownViewerInstance(
    override val uri: Uri,
    override val id: String,
    val extraFilePath: String? = null
) : ViewerInstance {
    override fun onClose() {}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MarkdownViewerScreen(
    instance: MarkdownViewerInstance,
    onBackPress: () -> Unit
) {
    val context = LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val adaptive = LocalAdaptiveLayout.current
    val isLargeLandscape = adaptive.isLargeScreenLandscape
    var sourceContent by remember { mutableStateOf("") }
    var showSource by remember { mutableStateOf(false) }
    var isSplitView by remember { mutableStateOf(false) }
    var showMetadataSheet by remember { mutableStateOf(false) }
    var isPrintLayout by remember { mutableStateOf(false) }
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeMatchIndex by remember { mutableStateOf(0) }
    var totalMatchesCount by remember { mutableStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val scope = rememberCoroutineScope()

    val filePath = remember {
        resolveUriToPath(context, instance.uri, instance.extraFilePath)
    }

    val fileName = remember { filePath.substringAfterLast('/') }

    // Load the source on the first resume; reload after editing in TextEditorActivity
    var sourceLoaded by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch(Dispatchers.IO) {
            try {
                val file = File(filePath)
                val tempFile = File(context.cacheDir, fileName.ifEmpty { "temp.md" })
                // A cache copy left from an earlier document of the same name is not this source
                if (!sourceLoaded && !file.exists()) tempFile.delete()
                val targetFile = if (file.exists()) file else if (tempFile.exists()) tempFile else null
                val newText = when {
                    targetFile != null -> targetFile.readText()
                    else -> context.contentResolver.openInputStream(instance.uri)?.use { stream ->
                        stream.bufferedReader().readText()
                    }
                }
                val firstLoad = !sourceLoaded
                sourceLoaded = true
                if (newText != null && newText != sourceContent) {
                    withContext(Dispatchers.Main) { sourceContent = newText }
                    // Write back only an edited cache copy, never text just read from the document itself
                    if (!firstLoad && targetFile == tempFile && instance.uri.scheme == "content") {
                        try {
                            context.contentResolver.openOutputStream(instance.uri, "wt")?.use { out ->
                                out.write(newText.toByteArray())
                            }
                            com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyUriMutated(context, instance.uri)
                        } catch (_: Exception) {}
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { sourceContent = "Failed to load file: ${e.message}" }
            }
        }
    }

    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val linkColor = MaterialTheme.colorScheme.primary.toArgb()

    val surfaceColor = MaterialTheme.colorScheme.surface.toArgb()
    val sourceScrollState = rememberScrollState()

    // Re-run the find when the rendered view comes back (e.g. after leaving source view or switching layout).
    LaunchedEffect(showSource, isPrintLayout, webViewRef) {
        if (!showSource && searchQuery.length >= 2) webViewRef?.findAllAsync(searchQuery)
    }

    val totalSourceMatches = remember(sourceContent, searchQuery) {
        if (searchQuery.length < 2) 0
        else {
            var count = 0
            var index = sourceContent.indexOf(searchQuery, ignoreCase = true)
            while (index >= 0) {
                count++
                index = sourceContent.indexOf(searchQuery, index + searchQuery.length, ignoreCase = true)
            }
            count
        }
    }

    LaunchedEffect(searchQuery, showSource) {
        if (showSource) {
            totalMatchesCount = totalSourceMatches
            activeMatchIndex = 0
        }
    }

    LaunchedEffect(activeMatchIndex, showSource, searchQuery) {
        if (showSource && totalSourceMatches > 0 && searchQuery.length >= 2) {
            var matchIdx = 0
            var charIdx = sourceContent.indexOf(searchQuery, ignoreCase = true)
            while (charIdx >= 0) {
                if (matchIdx == activeMatchIndex) {
                    val newlinesCount = sourceContent.take(charIdx).count { it == '\n' }
                    val approximateScrollY = newlinesCount * 18
                    val targetScrollPx = with(density) { approximateScrollY.dp.roundToPx() }
                    sourceScrollState.animateScrollTo(targetScrollPx)
                    break
                }
                matchIdx++
                charIdx = sourceContent.indexOf(searchQuery, charIdx + searchQuery.length, ignoreCase = true)
            }
        }
    }

    val annotatedSource = remember(sourceContent, searchQuery, activeMatchIndex, showSource) {
        if (searchQuery.length < 2 || !showSource) {
            androidx.compose.ui.text.AnnotatedString(sourceContent)
        } else {
            androidx.compose.ui.text.buildAnnotatedString {
                append(sourceContent)
                var index = sourceContent.indexOf(searchQuery, ignoreCase = true)
                var matchIdx = 0
                while (index >= 0) {
                    val isCurrent = matchIdx == activeMatchIndex
                    addStyle(
                        style = androidx.compose.ui.text.SpanStyle(
                            background = if (isCurrent) Color(0xFFFF9800).copy(alpha = 0.6f) else Color.Yellow.copy(alpha = 0.4f)
                        ),
                        start = index,
                        end = index + searchQuery.length
                    )
                    matchIdx++
                    index = sourceContent.indexOf(searchQuery, index + searchQuery.length, ignoreCase = true)
                }
            }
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
                    IconButton(onClick = {
                        searchVisible = !searchVisible
                        if (!searchVisible) {
                            searchQuery = ""
                            totalMatchesCount = 0
                        }
                    }) {
                        Icon(
                            imageVector = if (searchVisible) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = "Search"
                        )
                    }
                    if (isLargeLandscape) {
                        IconButton(onClick = {
                            isSplitView = !isSplitView
                            if (isSplitView) {
                                isPrintLayout = false
                                showSource = false
                            }
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.VerticalSplit,
                                contentDescription = if (isSplitView) "Single Pane View" else "Split Source & Preview",
                                tint = if (isSplitView) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    IconButton(onClick = {
                        isPrintLayout = !isPrintLayout
                        if (isPrintLayout) {
                            showSource = false
                            isSplitView = false
                        }
                    }) {
                        Icon(
                            imageVector = if (isPrintLayout) Icons.Rounded.Smartphone else Icons.Rounded.Description,
                            contentDescription = if (isPrintLayout) "Mobile View" else "Print Layout"
                        )
                    }
                    IconButton(onClick = {
                        printMarkdownDocument(context, fileName, sourceContent, filePath)
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Print,
                            contentDescription = "Print / Export PDF"
                        )
                    }
                    IconButton(onClick = {
                        android.util.Log.d("MarkdownViewer", "Opening in text editor: filePath=$filePath")
                        val file = java.io.File(filePath)
                        if (file.exists()) {
                            globalClass.textEditorManager.openTextEditor(
                                LocalFileHolder(file),
                                globalClass
                            )
                        } else {
                            // Fallback: copy content to a temp file and open that
                            try {
                                val tempFile = java.io.File(globalClass.cacheDir, fileName.ifEmpty { "temp.md" })
                                tempFile.writeText(sourceContent)
                                globalClass.textEditorManager.openTextEditor(
                                    LocalFileHolder(tempFile),
                                    globalClass
                                )
                                android.util.Log.d("MarkdownViewer", "Opened via temp file: ${tempFile.absolutePath}")
                            } catch (e: Exception) {
                                android.util.Log.e("MarkdownViewer", "Failed to open text editor: ${e.message}")
                                globalClass.showMsg("Could not open text editor")
                            }
                        }
                    }) {
                        Icon(
                            Icons.Rounded.Code,
                            contentDescription = "View in Text Editor"
                        )
                    }
                    IconButton(onClick = {
                        val openUri = com.techflyers.compose.file.explorer.common.IntentUriHelper.toShareableUri(context, instance.uri)
                        val mime = com.techflyers.compose.file.explorer.common.IntentUriHelper.resolveMimeType(context, openUri, "text/markdown")
                        val openIntent = com.techflyers.compose.file.explorer.common.IntentUriHelper.buildViewIntent(openUri, mime)
                        context.startActivity(
                            com.techflyers.compose.file.explorer.common.IntentUriHelper.createGrantingChooser(
                                openIntent,
                                context.getString(com.techflyers.compose.file.explorer.R.string.open_with)
                            )
                        )
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open with")
                    }
                    IconButton(onClick = { showMetadataSheet = true }) {
                        Icon(Icons.Rounded.Info, contentDescription = "Extended Metadata")
                    }
                    IconButton(onClick = {
                        ConvertioService.convertToPdf(context, filePath)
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
            if (searchVisible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            activeMatchIndex = 0
                            if (!showSource) {
                                if (it.length >= 2) {
                                    webViewRef?.findAllAsync(it)
                                } else {
                                    webViewRef?.clearMatches()
                                    totalMatchesCount = 0
                                }
                            }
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
                    IconButton(onClick = {
                        if (!showSource) {
                            webViewRef?.findNext(false)
                        } else {
                            activeMatchIndex = if (activeMatchIndex <= 0) maxOf(0, totalMatchesCount - 1) else activeMatchIndex - 1
                        }
                    }) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous")
                    }
                    IconButton(onClick = {
                        if (!showSource) {
                            webViewRef?.findNext(true)
                        } else {
                            activeMatchIndex = (activeMatchIndex + 1) % maxOf(1, totalMatchesCount)
                        }
                    }) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next")
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                if (isLargeLandscape && isSplitView) {
                    val baseDir = remember(filePath) {
                        try {
                            val f = File(filePath)
                            if (f.exists() && f.parentFile != null) "file://${f.parentFile!!.absolutePath}/" else null
                        } catch (_: Exception) {
                            null
                        }
                    }
                    val splitHtml = remember(sourceContent, textColor, linkColor, surfaceColor) {
                        generateMobileHtml(sourceContent, textColor, linkColor, surfaceColor)
                    }
                    Row(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        ) {
                            Text(
                                text = "MARKDOWN SOURCE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            androidx.compose.foundation.text.selection.SelectionContainer {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(16.dp)
                                        .verticalScroll(sourceScrollState)
                                ) {
                                    Text(
                                        text = annotatedSource,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            Text(
                                text = "RENDERED PREVIEW",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            AndroidView(
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        webViewClient = ExternalLinkWebViewClient()
                                        setBackgroundColor(surfaceColor)
                                        setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
                                            activeMatchIndex = activeMatchOrdinal
                                            totalMatchesCount = numberOfMatches
                                        }
                                        settings.apply {
                                            javaScriptEnabled = true
                                            allowFileAccess = true
                                            textZoom = 100
                                        }
                                        webViewRef = this
                                    }
                                },
                                update = { webView ->
                                    if (webView.tag != splitHtml) {
                                        webView.tag = splitHtml
                                        webView.loadDataWithBaseURL(baseDir, splitHtml, "text/html", "UTF-8", null)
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
                } else if (showSource) {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp)
                                .verticalScroll(sourceScrollState)
                        ) {
                            Text(
                                text = annotatedSource,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp
                            )
                        }
                    }
                } else if (isPrintLayout) {
                    // Dedicated A4 document/sheet print preview layout
                    val isDark = isSystemInDarkTheme()
                    val baseDir = remember(filePath) {
                        val parent = filePath.takeIf { it.isNotBlank() }?.let { File(it).parent }
                        if (!parent.isNullOrEmpty()) "file://$parent/" else null
                    }
                    val printHtml = remember(fileName, sourceContent, isDark) {
                        generatePrintHtml(
                            title = fileName,
                            markdown = sourceContent,
                            isScreenPreview = true,
                            isDarkBackdrop = isDark
                        )
                    }
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                webViewClient = ExternalLinkWebViewClient()
                                setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
                                    activeMatchIndex = activeMatchOrdinal
                                    totalMatchesCount = numberOfMatches
                                }
                                settings.apply {
                                    javaScriptEnabled = true // only bundled scripts can run: see MARKDOWN_CSP
                                    allowFileAccess = true
                                    useWideViewPort = true
                                    loadWithOverviewMode = true
                                    builtInZoomControls = true
                                    displayZoomControls = false
                                    textZoom = 100
                                    layoutAlgorithm = android.webkit.WebSettings.LayoutAlgorithm.NORMAL
                                }
                                setInitialScale(0)
                                webViewRef = this
                            }
                        },
                        update = { webView ->
                            if (webView.tag != printHtml) {
                                webView.tag = printHtml
                                webView.loadDataWithBaseURL(baseDir, printHtml, "text/html", "UTF-8", null)
                            }
                        },
                        onRelease = { webView ->
                            if (webViewRef === webView) webViewRef = null
                            webView.destroySafely()
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    // Markdown rendered preview (mobile style): commonmark-java HTML in a WebView, colored like the app theme
                    val baseDir = remember(filePath) {
                        val parent = filePath.takeIf { it.isNotBlank() }?.let { File(it).parent }
                        if (!parent.isNullOrEmpty()) "file://$parent/" else null
                    }
                    val mobileHtml = remember(sourceContent, textColor, linkColor, surfaceColor) {
                        generateMobileHtml(sourceContent, textColor, linkColor, surfaceColor)
                    }
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                webViewClient = ExternalLinkWebViewClient()
                                setBackgroundColor(surfaceColor)
                                setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
                                    activeMatchIndex = activeMatchOrdinal
                                    totalMatchesCount = numberOfMatches
                                }
                                settings.apply {
                                    javaScriptEnabled = true // only bundled scripts can run: see MARKDOWN_CSP
                                    allowFileAccess = true // relative images next to the .md file
                                    textZoom = 100
                                }
                                webViewRef = this
                            }
                        },
                        update = { webView ->
                            if (webView.tag != mobileHtml) {
                                webView.tag = mobileHtml
                                webView.loadDataWithBaseURL(baseDir, mobileHtml, "text/html", "UTF-8", null)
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

private fun printMarkdownDocument(context: Context, fileName: String, content: String, sourcePath: String) {
    try {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (printManager == null) {
            Toast.makeText(context, "Printing not supported on this device", Toast.LENGTH_SHORT).show()
            return
        }
        val jobName = "Prism_${fileName.substringBeforeLast('.')}"
        val webView = WebView(context).apply {
            settings.apply {
                javaScriptEnabled = true // only bundled scripts can run: see MARKDOWN_CSP
                allowFileAccess = true
                useWideViewPort = true
                loadWithOverviewMode = true
                textZoom = 100
                layoutAlgorithm = android.webkit.WebSettings.LayoutAlgorithm.NORMAL
            }
            // Lay out offscreen WebView at A4 CSS pixel dimensions (794 x 1123 at 96 DPI)
            measure(
                android.view.View.MeasureSpec.makeMeasureSpec(794, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(1123, android.view.View.MeasureSpec.UNSPECIFIED)
            )
            layout(0, 0, 794, 1123)
        }
        val html = generatePrintHtml(fileName, content, isScreenPreview = false)

        val baseDir = sourcePath.takeIf { it.isNotBlank() }
            ?.let { File(it).parent }
            ?.takeIf { it.isNotEmpty() }
            ?.let { "file://$it/" }

        webView.webViewClient = object : ExternalLinkWebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                webView.measure(
                    android.view.View.MeasureSpec.makeMeasureSpec(794, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED)
                )
                webView.layout(0, 0, 794, webView.measuredHeight.coerceAtLeast(1123))
                val delegate = webView.createPrintDocumentAdapter(jobName)
                val cleanupAdapter = object : android.print.PrintDocumentAdapter() {
                    override fun onStart() = delegate.onStart()
                    override fun onLayout(
                        oldAttributes: PrintAttributes?,
                        newAttributes: PrintAttributes?,
                        cancellationSignal: android.os.CancellationSignal?,
                        callback: LayoutResultCallback?,
                        extras: android.os.Bundle?
                    ) = delegate.onLayout(oldAttributes, newAttributes, cancellationSignal, callback, extras)

                    override fun onWrite(
                        pages: Array<out android.print.PageRange>?,
                        destination: android.os.ParcelFileDescriptor?,
                        cancellationSignal: android.os.CancellationSignal?,
                        callback: WriteResultCallback?
                    ) = delegate.onWrite(pages, destination, cancellationSignal, callback)

                    override fun onFinish() {
                        try {
                            delegate.onFinish()
                        } finally {
                            webView.destroySafely()
                        }
                    }
                }
                val printAttributes = PrintAttributes.Builder()
                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                    .build()
                try {
                    printManager.print(jobName, cleanupAdapter, printAttributes)
                } catch (e: Exception) {
                    webView.destroySafely()
                    throw e
                }
            }
        }
        try {
            webView.loadDataWithBaseURL(baseDir, html, "text/html", "UTF-8", null)
        } catch (e: Exception) {
            webView.destroySafely()
            throw e
        }
    } catch (e: Exception) {
        e.printStackTrace()
        Toast.makeText(context, "Print error: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun generatePrintHtml(
    title: String,
    markdown: String,
    isScreenPreview: Boolean = false,
    isDarkBackdrop: Boolean = false
): String {
    val bodyHtml = markdownToHtml(markdown)

    val escapedTitle = title.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    val backdropColor = if (isDarkBackdrop) "#141416" else "#E8ECEF"
    val screenBodyStyle = if (isScreenPreview) {
        """
        html, body {
            background-color: $backdropColor;
            margin: 0;
            padding: 20px 16px;
        }
        .print-sheet {
            width: 794px;
            min-height: 1123px;
            margin: 0 auto;
            padding: 56px 64px;
            background-color: #ffffff;
            border: 1px solid #d6d8dc;
            border-radius: 4px;
            box-shadow: 0 6px 24px rgba(0, 0, 0, 0.22);
            box-sizing: border-box;
            display: flex;
            flex-direction: column;
        }
        .doc-content {
            flex: 1;
        }
        .doc-footer {
            margin-top: 32px;
            padding-top: 12px;
            border-top: 1px solid #e8e8e8;
            display: flex;
            justify-content: space-between;
            font-size: 12px;
            color: #9e9e9e;
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
        }
        """
    } else {
        """
        html, body {
            background-color: #ffffff;
            margin: 0;
            padding: 0;
        }
        .print-sheet {
            width: 794px;
            margin: 0 auto;
            padding: 16px;
            background-color: #ffffff;
            box-sizing: border-box;
        }
        .print-badge, .doc-footer {
            display: none;
        }
        """
    }

    return """
        <!DOCTYPE html>
        <html>
        <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=840">
            ${markdownHeadExtras(isDark = false)}
            <title>$escapedTitle</title>
            <style>
                @page {
                    size: A4;
                    margin: 20mm 15mm 20mm 15mm;
                }
                body {
                    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", "Georgia", "Times New Roman", Roboto, serif;
                    font-size: 14px;
                    line-height: 1.65;
                    color: #1a1a1a;
                    -webkit-text-size-adjust: 100%;
                }
                $screenBodyStyle
                @media print {
                    html, body {
                        background-color: #ffffff !important;
                        margin: 0 !important;
                        padding: 0 !important;
                    }
                    .print-sheet {
                        width: 100% !important;
                        min-height: 0 !important;
                        margin: 0 !important;
                        padding: 0 !important;
                        border: none !important;
                        box-shadow: none !important;
                    }
                    .print-badge, .doc-footer {
                        display: none !important;
                    }
                }
                .doc-header {
                    border-bottom: 2px solid #333333;
                    padding-bottom: 8px;
                    margin-bottom: 24px;
                    display: flex;
                    justify-content: space-between;
                    align-items: flex-end;
                }
                .doc-title {
                    font-size: 20px;
                    font-weight: 700;
                    margin: 0;
                    color: #111111;
                }
                .print-badge {
                    font-size: 11px;
                    font-weight: 700;
                    letter-spacing: 1px;
                    color: #757575;
                    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                }
                h1, h2, h3, h4, h5, h6 {
                    color: #111111;
                    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                    border-bottom: 1px solid #eaecef;
                    padding-bottom: .3em;
                    margin-top: 24px;
                    margin-bottom: 12px;
                    page-break-after: avoid;
                }
                h1 { font-size: 24px; }
                h2 { font-size: 20px; }
                h3 { font-size: 16px; }
                table {
                    border-collapse: collapse;
                    width: 100%;
                    margin: 16px 0;
                    page-break-inside: avoid;
                }
                th, td {
                    border: 1px solid #cccccc;
                    padding: 8px 12px;
                    text-align: left;
                }
                th {
                    background-color: #f2f2f2;
                    font-weight: 600;
                }
                tr:nth-child(even) {
                    background-color: #fafafa;
                }
                img {
                    max-width: 100%;
                    height: auto;
                    page-break-inside: avoid;
                    border-radius: 4px;
                }
                code {
                    padding: 2px 5px;
                    background-color: #f3f4f6;
                    border-radius: 4px;
                    font-family: "SFMono-Regular", Consolas, "Liberation Mono", Menlo, monospace;
                    font-size: 88%;
                }
                pre {
                    background-color: #f6f8fa;
                    border: 1px solid #e1e4e8;
                    border-radius: 6px;
                    padding: 14px;
                    overflow: auto;
                    page-break-inside: avoid;
                }
                pre code {
                    background-color: transparent;
                    padding: 0;
                }
                blockquote {
                    margin: 16px 0;
                    padding: 8px 16px;
                    border-left: 4px solid #0056b3;
                    background-color: #f8f9fa;
                    color: #495057;
                }
                hr {
                    border: 0;
                    border-top: 1px solid #d0d7de;
                    margin: 24px 0;
                }
                ul, ol {
                    padding-left: 24px;
                }
                li {
                    margin-bottom: 4px;
                }
            </style>
        </head>
        <body>
            <div class="print-sheet">
                <div class="doc-header">
                    <div class="doc-title">$escapedTitle</div>
                    <div class="print-badge">PRINT PREVIEW</div>
                </div>
                <div class="doc-content">
                    $bodyHtml
                </div>
                <div class="doc-footer">
                    <span>Prism File Explorer +</span>
                    <span>Document View</span>
                </div>
            </div>
            $MARKDOWN_SCRIPTS
        </body>
        </html>
    """.trimIndent()
}

private val markdownExtensions = listOf(
    TablesExtension.create(),
    StrikethroughExtension.create(),
    TaskListItemsExtension.create(),
    org.commonmark.ext.autolink.AutolinkExtension.create(), // bare https:// and www. links
    org.commonmark.ext.footnotes.FootnotesExtension.create(),
    org.commonmark.ext.heading.anchor.HeadingAnchorExtension.create(), // ids so [x](#heading) links jump
    org.commonmark.ext.front.matter.YamlFrontMatterExtension.create() // hides the --- metadata --- block
)
private val markdownParser = Parser.builder().extensions(markdownExtensions).build()
// Raw HTML in the markdown is kept (like GitHub); JavaScript stays off in every WebView that shows it.
private val markdownRenderer = HtmlRenderer.builder().extensions(markdownExtensions).build()

internal fun markdownToHtml(markdown: String): String = try {
    val (protectedMarkdown, maths) = protectMath(markdown)
    restoreMath(markdownRenderer.render(markdownParser.parse(protectedMarkdown)), maths)
} catch (_: Exception) {
    "<pre style=\"white-space: pre-wrap;\">${escapeHtml(markdown)}</pre>"
}

private fun escapeHtml(text: String) =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private class MathSpan(val tex: String, val display: Boolean)

// Fenced code blocks and inline code spans are left alone, so "$" inside code stays literal.
// indented (4-space) code blocks are not skipped; math-looking text there would render. Rare in practice.
private val codeRegex = Regex("(?ms)^ {0,3}(`{3,}|~{3,}).*?^ {0,3}\\1[`~]*[ \t]*$|`[^`\n]+`")
private val displayMathRegex = Regex("\\$\\$([\\s\\S]+?)\\$\\$")
// Pandoc's rule: no space just inside the dollars and no digit right after the closing one, so "$5 and $10" stays text.
private val inlineMathRegex = Regex("(?<![\\\\$\\w])\\$(?=\\S)([^$\\n]+?)(?<=\\S)\\$(?![\\w$])")
private fun mathToken(i: Int) = "MDMATHX${i}X"
private val mathTokenRegex = Regex("MDMATHX(\\d+)X")
private val mathTokenInAttrRegex = Regex("(=\"[^\"<>]*?)MDMATHX(\\d+)X")

/** Swaps TeX for plain tokens before markdown parsing, so "_" and "\\" inside math aren't turned into emphasis or escapes. */
private fun protectMath(markdown: String): Pair<String, List<MathSpan>> {
    val maths = mutableListOf<MathSpan>()
    fun replaceIn(text: String): String {
        val withDisplay = displayMathRegex.replace(text) { m ->
            maths += MathSpan(m.groupValues[1].trim(), true); mathToken(maths.lastIndex)
        }
        return inlineMathRegex.replace(withDisplay) { m ->
            maths += MathSpan(m.groupValues[1], false); mathToken(maths.lastIndex)
        }
    }
    val out = StringBuilder()
    var last = 0
    for (code in codeRegex.findAll(markdown)) {
        out.append(replaceIn(markdown.substring(last, code.range.first))).append(code.value)
        last = code.range.last + 1
    }
    out.append(replaceIn(markdown.substring(last)))
    return out.toString() to maths
}

private fun restoreMath(html: String, maths: List<MathSpan>): String {
    if (maths.isEmpty()) return html
    fun span(i: Int) = maths.getOrNull(i)
    // Inside attributes (e.g. image alt text) put the plain TeX back, not markup.
    var result = html
    while (true) {
        val m = mathTokenInAttrRegex.find(result) ?: break
        val tex = span(m.groupValues[2].toInt())?.tex ?: ""
        result = result.replaceRange(m.range, m.groupValues[1] + escapeHtml(tex))
    }
    return mathTokenRegex.replace(result) { m ->
        val math = span(m.groupValues[1].toInt()) ?: return@replace m.value
        val cls = if (math.display) "math-display" else "math-inline"
        "<span class=\"$cls\">${escapeHtml(math.tex)}</span>"
    }
}

private const val ASSET_HOST = "appassets.androidplatform.net"
private const val ASSET_BASE = "https://$ASSET_HOST/markdown/"

// Scripts may only come from the bundled markdown assets: <script> tags, inline handlers and javascript: links
// written in a markdown file are blocked, even though JavaScript is on for KaTeX and highlight.js.
private const val MARKDOWN_CSP =
    "script-src $ASSET_BASE; object-src 'none'; frame-src 'none'; base-uri 'none'; form-action 'none'"

private const val MARKDOWN_SCRIPTS =
    "<script src=\"${ASSET_BASE}katex/katex.min.js\"></script>" +
        "<script src=\"${ASSET_BASE}highlight/highlight.min.js\"></script>" +
        "<script src=\"${ASSET_BASE}render.js\"></script>"

private fun markdownHeadExtras(isDark: Boolean): String =
    "<meta http-equiv=\"Content-Security-Policy\" content=\"$MARKDOWN_CSP\">" +
        "<link rel=\"stylesheet\" href=\"${ASSET_BASE}katex/katex.min.css\">" +
        "<link rel=\"stylesheet\" href=\"${ASSET_BASE}highlight/${if (isDark) "github-dark" else "github"}.min.css\">"

private fun isDarkColor(argb: Int): Boolean {
    val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
    return (0.299 * r + 0.587 * g + 0.114 * b) < 128
}

private fun cssColor(argb: Int) = "rgba(${(argb shr 16) and 0xFF}, ${(argb shr 8) and 0xFF}, ${argb and 0xFF}, ${((argb ushr 24) and 0xFF) / 255.0})"

private fun generateMobileHtml(markdown: String, textArgb: Int, linkArgb: Int, backgroundArgb: Int): String {
    val text = cssColor(textArgb)
    // Borders, code and table backgrounds are the text color at low opacity, so they work in light and dark themes.
    val tint = { alpha: Double -> "rgba(${(textArgb shr 16) and 0xFF}, ${(textArgb shr 8) and 0xFF}, ${textArgb and 0xFF}, $alpha)" }
    return """
        <!DOCTYPE html>
        <html>
        <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            ${markdownHeadExtras(isDark = isDarkColor(backgroundArgb))}
            <style>
                html, body { margin: 0; background: ${cssColor(backgroundArgb)}; }
                body {
                    padding: 16px;
                    color: $text;
                    font-family: Roboto, sans-serif;
                    font-size: 16px;
                    line-height: 1.6;
                    word-wrap: break-word;
                }
                a { color: ${cssColor(linkArgb)}; }
                h1, h2 { border-bottom: 1px solid ${tint(0.15)}; padding-bottom: .3em; }
                img { max-width: 100%; height: auto; }
                code { background: ${tint(0.08)}; padding: 2px 5px; border-radius: 4px; font-family: monospace; font-size: 90%; }
                pre { background: ${tint(0.06)}; padding: 12px; border-radius: 6px; overflow-x: auto; }
                pre code, pre code.hljs { background: transparent; padding: 0; }
                .math-display { display: block; overflow-x: auto; overflow-y: hidden; }
                blockquote { margin: 12px 0; padding: 4px 12px; border-left: 4px solid ${tint(0.3)}; color: ${tint(0.75)}; }
                table { border-collapse: collapse; display: block; overflow-x: auto; }
                th, td { border: 1px solid ${tint(0.2)}; padding: 6px 10px; }
                th { background: ${tint(0.06)}; }
                hr { border: 0; border-top: 1px solid ${tint(0.2)}; }
                li:has(> input[type=checkbox]) { list-style: none; }
                li > input[type=checkbox] { margin: 0 6px 0 -20px; }
                .footnotes { font-size: 90%; border-top: 1px solid ${tint(0.2)}; margin-top: 24px; }
            </style>
        </head>
        <body>
        ${markdownToHtml(markdown)}
        $MARKDOWN_SCRIPTS
        </body>
        </html>
    """.trimIndent()
}

/** Keeps the document in place and opens web/mail links in the user's browser or mail app. */
private open class ExternalLinkWebViewClient : WebViewClient() {
    /** Serves app/src/main/assets/markdown/ at https://appassets.androidplatform.net/markdown/ (no extra library needed). */
    override fun shouldInterceptRequest(view: WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
        val url = request.url
        val path = url.path ?: return null
        if (url.host != ASSET_HOST || !path.startsWith("/markdown/") || ".." in path) return null
        val mime = when (path.substringAfterLast('.')) {
            "js" -> "text/javascript"
            "css" -> "text/css"
            "woff2" -> "font/woff2"
            else -> return null
        }
        return try {
            val stream = view.context.assets.open(path.removePrefix("/"))
            // The page's origin is file:// (or null), so fonts need CORS to load from this host.
            android.webkit.WebResourceResponse(mime, "utf-8", 200, "OK", mapOf("Access-Control-Allow-Origin" to "*"), stream)
        } catch (_: Exception) {
            null
        }
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
        val uri = request.url
        val scheme = uri.scheme?.lowercase()
        if (scheme == "file") {
            // Allow in-page anchor jumps (#heading) without allowing navigation to arbitrary local files.
            val currentBase = view.url?.substringBefore('#')
            val targetBase = uri.toString().substringBefore('#')
            return !(uri.fragment != null && (currentBase == null || targetBase == currentBase))
        }
        if (scheme !in setOf("http", "https", "mailto", "tel")) {
            return true
        }
        return try {
            view.context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            true
        }
    }
}
