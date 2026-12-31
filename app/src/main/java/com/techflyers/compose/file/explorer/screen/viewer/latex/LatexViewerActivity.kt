package com.techflyers.compose.file.explorer.screen.viewer.latex

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInNew
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ExtendedMetadataSheet
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.common.ConvertioApiKeyDialog
import com.techflyers.compose.file.explorer.common.ConvertioProgressDialog
import com.techflyers.compose.file.explorer.common.ConvertioService
import com.techflyers.compose.file.explorer.common.NativeBinaryExecutor
import com.techflyers.compose.file.explorer.common.TectonicRelay
import com.techflyers.compose.file.explorer.common.name
import com.techflyers.compose.file.explorer.common.ui.SafeSurface
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.viewer.ViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.latex.engine.TectonicDownloadDialog
import com.techflyers.compose.file.explorer.screen.viewer.latex.engine.TectonicEngine
import com.techflyers.compose.file.explorer.screen.viewer.latex.engine.TectonicEngineManifest
import com.techflyers.compose.file.explorer.screen.viewer.pdf.PdfViewerActivity
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class LatexViewerActivity : ViewerActivity() {
    companion object {
        const val EXTRA_INTERNAL_LAUNCH_TOKEN = "extra_internal_launch_token"
        private const val INTERNAL_TOKEN_TTL_MS = 60_000L
        private const val MAX_INTERNAL_TOKENS = 64
        private val internalLaunchTokens = ConcurrentHashMap<String, Long>()

        fun createInternalLaunchToken(): String {
            val now = System.currentTimeMillis()
            internalLaunchTokens.entries.removeIf { now - it.value > INTERNAL_TOKEN_TTL_MS }
            if (internalLaunchTokens.size >= MAX_INTERNAL_TOKENS) {
                internalLaunchTokens.clear()
            }
            val token = UUID.randomUUID().toString()
            internalLaunchTokens[token] = now
            return token
        }

        internal fun consumeInternalLaunchToken(token: String?): Boolean {
            if (token.isNullOrBlank()) return false
            val issuedAt = internalLaunchTokens.remove(token) ?: return false
            return System.currentTimeMillis() - issuedAt <= INTERNAL_TOKEN_TTL_MS
        }
    }

    override fun onCreateNewInstance(uri: Uri, uid: String): ViewerInstance {
        return LatexViewerInstance(uri, uid)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onReady(instance: ViewerInstance) {
        if (instance !is LatexViewerInstance) {
            globalClass.showMsg("Invalid LaTeX file")
            finish()
            return
        }

        setContent {
            FileExplorerTheme {
                SafeSurface(false) {
                    LatexViewerScreen(
                        instance = instance,
                        onBackPress = { finish() }
                    )
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

class LatexViewerInstance(
    override val uri: Uri,
    override val id: String
) : ViewerInstance {
    override fun onClose() {}
}

private enum class LatexViewState { COMPILING, PDF, ERROR, SOURCE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LatexViewerScreen(
    instance: LatexViewerInstance,
    onBackPress: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var viewState by remember { mutableStateOf(LatexViewState.COMPILING) }

    var pdfPath by remember { mutableStateOf<String?>(null) }
    var errorLog by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf("Preparing LaTeX engine…") }
    var sourceContent by remember { mutableStateOf("") }

    var searchVisible by remember { mutableStateOf(false) }
    var showMetadataSheet by remember { mutableStateOf(false) }
    var showTectonicDownloadDialog by remember { mutableStateOf(false) }
    var sourceFallbackChosen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeMatchIndex by remember { mutableStateOf(0) }
    var totalMatchesCount by remember { mutableStateOf(0) }
    val sourceScrollState = rememberScrollState()

    BackHandler {
        if (searchVisible && viewState == LatexViewState.SOURCE) {
            searchVisible = false
            searchQuery = ""
        } else {
            onBackPress()
        }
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

    LaunchedEffect(searchQuery, viewState) {
        if (viewState == LatexViewState.SOURCE) {
            totalMatchesCount = totalSourceMatches
            activeMatchIndex = 0
        }
    }

    val density = androidx.compose.ui.platform.LocalDensity.current

    LaunchedEffect(activeMatchIndex, viewState, searchQuery) {
        if (viewState == LatexViewState.SOURCE && totalSourceMatches > 0 && searchQuery.length >= 2) {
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

    val annotatedSource = remember(sourceContent, searchQuery, activeMatchIndex, viewState) {
        if (searchQuery.length < 2 || viewState != LatexViewState.SOURCE) {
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

    val context = androidx.compose.ui.platform.LocalContext.current
    val extraPath = (context as? android.app.Activity)?.intent?.getStringExtra("extra_file_path")
    val filePath = remember {
        com.techflyers.compose.file.explorer.common.resolveUriToPath(context, instance.uri, extraPath)
    }

    val fileName = remember(instance.uri) {
        val resolvedName = instance.uri.name
            ?: runCatching {
                context.contentResolver.query(instance.uri, null, null, null, null)?.use { cursor ->
                    val col = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (col != -1 && cursor.moveToFirst()) cursor.getString(col) else null
                }
            }.getOrNull()
        if (!resolvedName.isNullOrBlank() && !resolvedName.startsWith("prism_temp_")) {
            resolvedName
        } else {
            val fallback = filePath.substringAfterLast('/')
            if (fallback.isNotBlank() && !fallback.startsWith("prism_temp_")) {
                fallback
            } else {
                "document.tex"
            }
        }
    }
    val baseName = remember(fileName) {
        sanitizeTexBaseName(fileName)
    }
    val targetTexName = "$baseName.tex"
    val targetPdfName = "$baseName.pdf"
    val activity = context as? android.app.Activity
    val launchToken = activity?.intent?.getStringExtra(LatexViewerActivity.EXTRA_INTERNAL_LAUNCH_TOKEN)
    val isTrustedInternalLaunch = rememberSaveable {
        val caller = activity?.callingPackage
        !extraPath.isNullOrBlank() && (
            caller == context.packageName ||
                LatexViewerActivity.consumeInternalLaunchToken(launchToken)
            )
    }
    val appDataRoot = remember {
        runCatching { File(context.applicationInfo.dataDir).canonicalPath }.getOrNull()
    }

    // Compile function; a new compile (open, resume, retry) cancels the one still running
    var compileJob by remember { mutableStateOf<Job?>(null) }
    val activePluginRequestIds = remember {
        Collections.newSetFromMap(ConcurrentHashMap<Long, Boolean>())
    }
    fun cancelActivePluginRequests() {
        activePluginRequestIds.toList().forEach { id ->
            if (activePluginRequestIds.remove(id)) {
                com.techflyers.compose.file.explorer.plugin.LatexPluginClient.cancelCompile(id)
            }
        }
    }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    DisposableEffect(Unit) {
        onDispose {
            cancelActivePluginRequests()
            compileJob?.cancel()
        }
    }
    fun compile() {
        val pluginAvailable = com.techflyers.compose.file.explorer.plugin.LatexPluginClient.isTrustedPluginAvailable(context)
        val tectonicBinary = if (pluginAvailable) null else TectonicEngine.resolveBinary(context)
        if (!pluginAvailable && tectonicBinary == null) {
            TectonicEngine.refreshState(context)
            showTectonicDownloadDialog = true
            viewState = LatexViewState.SOURCE
            return
        }

        // Cancel the remote plugin process immediately; Job.invokeOnCompletion without
        // onCancelling only runs after the blocking Binder call returns.
        cancelActivePluginRequests()
        val previous = compileJob
        previous?.cancel()
        compileJob = scope.launch {
            // Wait for the old run to stop, so its Tectonic process and relay port are released
            previous?.cancelAndJoin()
            val compileContext = coroutineContext
            viewState = LatexViewState.COMPILING
            statusMessage = "Compiling LaTeX…"
            errorLog = ""

            try {
                // Run file staging, relay startup, and plugin/binary execution off the main thread
                // so Companion plugin Binder calls never violate main-thread bind guards.
                val (workDir, result) = withContext(Dispatchers.IO) {
                    // Drop work folders from earlier compiles; the PDF being shown lives in the newest one
                    context.cacheDir.listFiles { f -> f.isDirectory && f.name.startsWith("latex_work_") }
                        ?.forEach { it.deleteRecursively() }

                    // Create work directory
                    val dir = File(context.cacheDir, "latex_work_${System.currentTimeMillis()}")
                    dir.mkdirs()

                    // Copy source file to workDir/targetTexName to avoid scoped storage restrictions
                    val localTexFile = File(dir, targetTexName)
                    check(localTexFile.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
                        "Invalid LaTeX document filename"
                    }
                    val realFile = File(filePath)
                    val tempTex = File(context.cacheDir, targetTexName)
                    val isRealFileOutsideAppData = realFile.exists() && runCatching {
                        val canon = realFile.canonicalPath
                        appDataRoot != null && !canon.startsWith("$appDataRoot/") && canon != appDataRoot
                    }.getOrDefault(false)
                    val allowSiblingSearchPath = isTrustedInternalLaunch && isRealFileOutsideAppData
                    if (realFile.exists()) {
                        realFile.copyTo(localTexFile, overwrite = true)
                    } else if (tempTex.exists()) {
                        tempTex.copyTo(localTexFile, overwrite = true)
                    } else if (sourceContent.isNotEmpty()) {
                        localTexFile.writeText(sourceContent)
                    } else {
                        context.contentResolver.openInputStream(instance.uri)?.use { input ->
                            localTexFile.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                    }

                    // Run tectonic; it downloads missing TeX files through the relay and caches them
                    val pluginRequestId = if (pluginAvailable) {
                        com.techflyers.compose.file.explorer.plugin.LatexPluginClient.nextRequestId().also {
                            activePluginRequestIds.add(it)
                        }
                    } else 0L
                    val compileResult = try {
                        if (!compileContext.isActive && pluginRequestId > 0L) {
                            if (activePluginRequestIds.remove(pluginRequestId)) {
                                com.techflyers.compose.file.explorer.plugin.LatexPluginClient.cancelCompile(pluginRequestId)
                            }
                            throw CancellationException("LaTeX compilation cancelled")
                        }
                        TectonicRelay.start().use { relay ->
                            val arguments = buildList {
                                add("--bundle"); add(relay.bundleUrl)
                                if (!allowSiblingSearchPath) {
                                    // Disable extra search paths and insecure features for untrusted/external inputs.
                                    add("--untrusted")
                                } else {
                                    // Let \input, images and .bib files next to the document be found
                                    realFile.parentFile?.let { add("-Z"); add("search-path=${it.absolutePath}") }
                                }
                                add("--outdir"); add(dir.absolutePath)
                                add(localTexFile.absolutePath)
                            }
                            var downloads = 0
                            val onLine: (String) -> Unit = { line ->
                                val nextStatus = when {
                                    line.startsWith("note: downloading ") -> {
                                        downloads++
                                        "Downloading LaTeX packages (first use)…\n" +
                                            "$downloads files · ${line.removePrefix("note: downloading ")}"
                                    }
                                    line.startsWith("note: Running xdvipdfmx") -> "Writing PDF…"
                                    else -> null
                                }
                                if (nextStatus != null) {
                                    mainHandler.post {
                                        if (compileContext.isActive) statusMessage = nextStatus
                                    }
                                }
                            }
                            val pluginPdf = File(dir, targetPdfName)
                            val pluginResult = if (pluginAvailable) {
                                com.techflyers.compose.file.explorer.plugin.LatexPluginClient.compile(
                                    context = context,
                                    inputTex = localTexFile,
                                    outputPdf = pluginPdf,
                                    jobName = baseName,
                                    siblingDir = if (allowSiblingSearchPath) realFile.parentFile else null,
                                    untrusted = !allowSiblingSearchPath,
                                    bundleUrl = relay.bundleUrl,
                                    requestId = pluginRequestId,
                                    onStatus = { msg ->
                                        mainHandler.post {
                                            if (compileContext.isActive) statusMessage = msg
                                        }
                                    },
                                    onOutputLine = onLine
                                )
                            } else null
                            if (pluginResult != null) {
                                pluginResult
                            } else {
                                val resolvedBin = tectonicBinary ?: TectonicEngine.resolveBinary(context)
                                    ?: return@use com.techflyers.compose.file.explorer.common.NativeBinaryResult(
                                        exitCode = -1,
                                        output = if (pluginAvailable) {
                                            "Tectonic native binary is not bundled in this plugin build (run plugins/latex/build-native.sh)."
                                        } else {
                                            "Tectonic engine is not installed."
                                        }
                                    )
                                // Host cache seeding applies only to the legacy in-process Tectonic fallback.
                                TectonicRelay.seedCacheEntry(context.filesDir, relay.bundleUrl)
                                val execSpec = TectonicEngine.buildExecution(context, resolvedBin)
                                val firstRun = NativeBinaryExecutor.run(
                                    context = context,
                                    binaryName = TectonicEngineManifest.BINARY_FILE_NAME,
                                    arguments = arguments,
                                    workingDir = dir.absolutePath,
                                    isAborted = { !compileContext.isActive },
                                    onOutputLine = onLine,
                                    binaryFile = execSpec.binaryFile,
                                    commandPrefix = execSpec.commandPrefix,
                                    extraEnv = execSpec.extraEnv
                                )
                                if (!firstRun.success &&
                                    firstRun.output.contains("PROOT_NO_SECCOMP", ignoreCase = true)
                                ) {
                                    val fallbackSpec = TectonicEngine.buildExecution(
                                        context = context,
                                        binaryFile = resolvedBin,
                                        disableSeccomp = true
                                    )
                                    NativeBinaryExecutor.run(
                                        context = context,
                                        binaryName = TectonicEngineManifest.BINARY_FILE_NAME,
                                        arguments = arguments,
                                        workingDir = dir.absolutePath,
                                        isAborted = { !compileContext.isActive },
                                        onOutputLine = onLine,
                                        binaryFile = fallbackSpec.binaryFile,
                                        commandPrefix = fallbackSpec.commandPrefix,
                                        extraEnv = fallbackSpec.extraEnv
                                    )
                                } else {
                                    firstRun
                                }
                            }
                        }
                    } finally {
                        if (pluginRequestId > 0L) {
                            activePluginRequestIds.remove(pluginRequestId)
                        }
                    }
                    dir to compileResult
                }

                if (result.success) {
                    // Find generated PDF with targetPdfName
                    val pdfFile = File(workDir, targetPdfName)
                    if (pdfFile.exists()) {
                        pdfPath = pdfFile.absolutePath
                        viewState = LatexViewState.PDF
                    } else {
                        // Check for any PDF in workdir and rename it to match source filename
                        val anyPdf = workDir.listFiles()?.find { it.extension == "pdf" }
                        if (anyPdf != null) {
                            val targetPdf = File(workDir, targetPdfName)
                            if (anyPdf.absolutePath != targetPdf.absolutePath) {
                                anyPdf.renameTo(targetPdf)
                                pdfPath = targetPdf.absolutePath
                            } else {
                                pdfPath = anyPdf.absolutePath
                            }
                            viewState = LatexViewState.PDF
                        } else {
                            errorLog = "Compilation succeeded but no PDF was generated.\n\n${result.output}"
                            viewState = LatexViewState.ERROR
                        }
                    }
                } else {
                    val offline = result.output.contains("check your network connection") ||
                        result.output.contains("couldn't get it from the internet")
                    errorLog = if (offline) {
                        "LaTeX downloads the packages a document needs the first time they are used. " +
                            "Connect to the internet and retry.\n\n${result.output}"
                    } else result.output
                    viewState = LatexViewState.ERROR
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorLog = "Error: ${e.message}"
                viewState = LatexViewState.ERROR
            }
        }
    }

    // Initial compilation
    LaunchedEffect(Unit) {
        compile()
    }

    // Load the source on the first resume; reload after editing in TextEditorActivity
    var sourceLoaded by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch(Dispatchers.IO) {
            try {
                val file = File(filePath)
                val tempFile = File(context.cacheDir, targetTexName)
                if (!sourceLoaded) {
                    // A cache copy left from an earlier document of the same name is not this source
                    if (!file.exists()) tempFile.delete()
                    val text = if (file.exists()) file.readText()
                    else context.contentResolver.openInputStream(instance.uri)?.use { it.bufferedReader().readText() }
                    withContext(Dispatchers.Main) {
                        if (text != null) sourceContent = text
                        sourceLoaded = true
                    }
                    return@launch
                }
                // Without a real path the editor works on tempFile, which must be written back
                val editedCopy = !file.exists() && tempFile.exists()
                val newText = when {
                    file.exists() -> file.readText()
                    editedCopy -> tempFile.readText()
                    else -> context.contentResolver.openInputStream(instance.uri)?.use { stream ->
                        stream.bufferedReader().readText()
                    }
                }
                if (newText != null && newText != sourceContent) {
                    withContext(Dispatchers.Main) { sourceContent = newText }
                    if (editedCopy && instance.uri.scheme == "content") {
                        try {
                            context.contentResolver.openOutputStream(instance.uri, "wt")?.use { out ->
                                out.write(newText.toByteArray())
                            }
                            com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyUriMutated(context, instance.uri)
                        } catch (_: Exception) {}
                    }
                    withContext(Dispatchers.Main) {
                        if (TectonicEngine.isInstalled(context) ||
                            com.techflyers.compose.file.explorer.plugin.LatexPluginClient.isTrustedPluginAvailable(context)
                        ) {
                            compile()
                        }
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
                    if (viewState == LatexViewState.SOURCE) {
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
                    }
                    // Edit in text editor button
                    IconButton(onClick = {
                        val file = File(filePath)
                        if (file.exists()) {
                            globalClass.textEditorManager.openTextEditor(
                                LocalFileHolder(file),
                                context
                            )
                        } else {
                            try {
                                val tempFile = File(context.cacheDir, targetTexName)
                                tempFile.writeText(sourceContent)
                                globalClass.textEditorManager.openTextEditor(
                                    LocalFileHolder(tempFile),
                                    context
                                )
                            } catch (e: Exception) {
                                globalClass.showMsg("Could not open text editor")
                            }
                        }
                    }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit in text editor")
                    }
                    // View compiled PDF button
                    if (pdfPath != null) {
                        IconButton(onClick = {
                            val pdfFile = File(pdfPath!!)
                            if (pdfFile.exists()) {
                                val pdfUri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.provider",
                                    pdfFile
                                )
                                val intent = Intent(context, PdfViewerActivity::class.java).apply {
                                    data = pdfUri
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
                                }
                                context.startActivity(intent)
                            }
                        }) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = "View Compiled PDF")
                        }
                    }
                    IconButton(onClick = { compile() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Recompile")
                    }
                    IconButton(onClick = { showMetadataSheet = true }) {
                        Icon(Icons.Rounded.Info, contentDescription = "Extended Metadata")
                    }
                    // Open With
                    IconButton(onClick = {
                        val openUri = com.techflyers.compose.file.explorer.common.IntentUriHelper.toShareableUri(context, instance.uri)
                        val mime = com.techflyers.compose.file.explorer.common.IntentUriHelper.resolveMimeType(context, openUri, "text/x-tex")
                        val openIntent = com.techflyers.compose.file.explorer.common.IntentUriHelper.buildViewIntent(openUri, mime)
                        context.startActivity(
                            com.techflyers.compose.file.explorer.common.IntentUriHelper.createGrantingChooser(
                                openIntent,
                                context.getString(com.techflyers.compose.file.explorer.R.string.open_with),
                                extraFlags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                            )
                        )
                    }) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = "Open with")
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
            if (searchVisible && viewState == LatexViewState.SOURCE) {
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
                            activeMatchIndex = 0
                        },
                        placeholder = { Text("Search text...") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = {
                                    searchQuery = ""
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
                        activeMatchIndex = if (activeMatchIndex <= 0) maxOf(0, totalMatchesCount - 1) else activeMatchIndex - 1
                    }) {
                        Icon(androidx.compose.material.icons.Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous")
                    }
                    IconButton(onClick = {
                        activeMatchIndex = (activeMatchIndex + 1) % maxOf(1, totalMatchesCount)
                    }) {
                        Icon(androidx.compose.material.icons.Icons.Rounded.KeyboardArrowDown, contentDescription = "Next")
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                when (viewState) {
                    LatexViewState.COMPILING -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(16.dp))
                            Text(
                                statusMessage,
                                style = MaterialTheme.typography.bodyLarge,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp)
                            )
                            Spacer(Modifier.height(16.dp))
                            androidx.compose.material3.OutlinedButton(
                                onClick = {
                                    cancelActivePluginRequests()
                                    compileJob?.cancel()
                                    viewState = LatexViewState.SOURCE
                                }
                            ) {
                                Text("Cancel")
                            }
                        }
                    }

                    LatexViewState.ERROR -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                "Compilation Failed",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                errorLog,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { compile() }) {
                                    Text("Retry")
                                }
                                Button(onClick = { viewState = LatexViewState.SOURCE }) {
                                    Text("View Source")
                                }
                            }
                        }
                    }

                    LatexViewState.SOURCE -> {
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

                LatexViewState.PDF -> {
                    val path = pdfPath
                    if (path != null) {
                        // Launch compiled PDF in PdfViewerActivity
                        LaunchedEffect(path) {
                            val pdfUri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.provider",
                                File(path)
                            )
                            val intent = Intent(context, PdfViewerActivity::class.java).apply {
                                data = pdfUri
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
                            }
                            context.startActivity(intent)
                            // Reset to source after launching so user can see the source
                            viewState = LatexViewState.SOURCE
                        }
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(16.dp))
                            Text("Opening PDF…", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
    }

    if (showTectonicDownloadDialog) {
        TectonicDownloadDialog(
            secondaryFallbackLabel = "View Source",
            onSecondaryFallback = {
                sourceFallbackChosen = true
                showTectonicDownloadDialog = false
                viewState = LatexViewState.SOURCE
            },
            onInstalledReady = {
                showTectonicDownloadDialog = false
                compile()
            },
            onDismiss = {
                showTectonicDownloadDialog = false
                if (!sourceFallbackChosen && pdfPath == null) {
                    onBackPress()
                }
            }
        )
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

internal fun sanitizeTexBaseName(rawName: String): String {
    val leaf = rawName.substringAfterLast('/').substringAfterLast('\\')
    val stem = if (leaf.contains('.')) leaf.substringBeforeLast('.') else leaf
    val cleaned = buildString(stem.length) {
        for (ch in stem) {
            if (ch.code >= 0x20 && ch != '/' && ch != '\\' && ch != '\u0000' && ch != ':') {
                append(ch)
            } else {
                append('_')
            }
        }
    }.trim().trim('.')
    if (cleaned.isEmpty() || cleaned == "." || cleaned == ".." || cleaned.contains("..")) {
        return "document"
    }
    return cleaned.take(120)
}
