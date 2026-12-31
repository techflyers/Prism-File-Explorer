package com.techflyers.compose.file.explorer.screen.viewer.text

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.appJson
import com.techflyers.compose.file.explorer.common.appJsonPretty
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.exists
import com.techflyers.compose.file.explorer.common.getUriInfo
import com.techflyers.compose.file.explorer.common.isDarkTheme
import com.techflyers.compose.file.explorer.common.isNot
import com.techflyers.compose.file.explorer.common.lastModified
import com.techflyers.compose.file.explorer.common.whiteSpace
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.textEditor.detection.CodeLanguageDetector
import com.techflyers.compose.file.explorer.screen.textEditor.filetype.BuiltinFileType
import com.techflyers.compose.file.explorer.screen.textEditor.filetype.FileType
import com.techflyers.compose.file.explorer.screen.textEditor.filetype.FileTypeManager
import com.techflyers.compose.file.explorer.screen.textEditor.holder.SymbolHolder
import com.techflyers.compose.file.explorer.screen.textEditor.intelligent.AutoCloseTag
import com.techflyers.compose.file.explorer.screen.textEditor.intelligent.BulletContinuation
import com.techflyers.compose.file.explorer.screen.textEditor.language.PrismTextMateLanguage
import com.techflyers.compose.file.explorer.screen.textEditor.model.Searcher
import com.techflyers.compose.file.explorer.screen.textEditor.model.WarningDialogProperties
import com.techflyers.compose.file.explorer.screen.textEditor.scheme.DarkScheme
import com.techflyers.compose.file.explorer.screen.textEditor.scheme.LightScheme
import com.techflyers.compose.file.explorer.screen.textEditor.scheme.PrismColorScheme
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import io.github.rosemoe.sora.event.EditorKeyEvent
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion
import io.github.rosemoe.sora.widget.component.Magnifier
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.subscribeAlways
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter

class TextViewerInstance(
    override val uri: Uri,
    override val id: String
) : ViewerInstance {
    companion object {
        private const val LARGE_TEXT_HIGHLIGHT_THRESHOLD = 512 * 1024
        private const val LANGUAGE_DETECT_SAMPLE_CHARS = 32_768
    }

    private val initialFallbackName: String? = uri.lastPathSegment?.substringAfterLast('/')
    @Volatile
    var uriContent: com.techflyers.compose.file.explorer.common.UriInfo =
        com.techflyers.compose.file.explorer.common.UriInfo(
            uri = uri,
            name = initialFallbackName,
            size = null,
            mimeType = null,
            lastModified = null,
            extension = initialFallbackName?.substringAfterLast('.', ""),
            path = if (uri.scheme.equals("file", ignoreCase = true)) uri.path else null
        )
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val warningDialogProperties = WarningDialogProperties()
    val searcher = Searcher()

    var activityTitle by mutableStateOf(initialFallbackName ?: globalClass.getString(R.string.unknown))
    var activitySubtitle by mutableStateOf(emptyString)
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)
    var canFormatFile by mutableStateOf(false)
    var requireSave by mutableStateOf(false)
    var isSaving by mutableStateOf(false)
    var showSearchPanel by mutableStateOf(false)
    var showJumpToPositionDialog by mutableStateOf(false)
    var showLanguageSelectorDialog by mutableStateOf(false)
    var showPrettyPrintUnlockDialog by mutableStateOf(false)
    var activeLanguageType by mutableStateOf<FileType>(
        FileTypeManager.fromFileName(initialFallbackName ?: "")
    )
    var isAutoDetectedLanguage by mutableStateOf(false)
    var languageBadgeText by mutableStateOf(
        FileTypeManager.fromFileName(initialFallbackName ?: "").title
    )
    var content by mutableStateOf(emptyString)
    var lastModified by mutableLongStateOf(0L)

    private val textEditorDir by lazy {
        LocalFileHolder(File(globalClass.appFiles.uniquePath, "textEditor"))
    }

    private val customSymbolsFile by lazy {
        LocalFileHolder(File(textEditorDir.file, "symbols.txt"))
    }

    private val defaultSymbolHolders = listOf(
        "_", "=", "{", "}", File.separator, "\\", "<", ">", "|", "?", "+", "-", "*"
    ).map { SymbolHolder(it) }
    private var customSymbolHolders = arrayListOf<SymbolHolder>()

    private var highlightDisabledForLargeFile = false

    fun readContent(scope: CoroutineScope, onLoaded: () -> Unit) {
        analyseFile()
        scope.launch(Dispatchers.IO) {
            val resolvedInfo = runCatching { uri.getUriInfo(globalClass) }.getOrNull()
            if (resolvedInfo != null) {
                uriContent = resolvedInfo
            }
            val resolvedName = resolvedInfo?.name ?: uriContent.name
            val resolvedLastMod = resolvedInfo?.lastModified ?: 0L
            val loaded = readSourceFile()
            val detected = if (globalClass.preferencesManager.autoDetectCodeLanguage) {
                val mimeType = resolvedInfo?.mimeType ?: runCatching { globalClass.contentResolver.getType(uri) }.getOrNull()
                CodeLanguageDetector.detect(
                    fileName = resolvedName,
                    content = loaded.take(LANGUAGE_DETECT_SAMPLE_CHARS),
                    mimeType = mimeType,
                    useMagika = true
                )
            } else null
            withContext(Dispatchers.Main) {
                if (!resolvedName.isNullOrEmpty()) {
                    activityTitle = resolvedName
                }
                lastModified = resolvedLastMod
                content = loaded
                highlightDisabledForLargeFile = loaded.length > LARGE_TEXT_HIGHLIGHT_THRESHOLD
                if (detected != null) {
                    updateLanguageMetadata(detected.fileType, autoDetected = detected.isAutoDetected)
                } else {
                    updateLanguageMetadata(FileTypeManager.fromFileName(resolvedName ?: ""), autoDetected = false)
                }
                onLoaded()
            }
        }
    }

    private suspend fun readSourceFile(): String {
        return withContext(Dispatchers.IO) {
            try {
                globalClass.contentResolver.openInputStream(uri)?.use { inputStream ->
                    BufferedReader(InputStreamReader(inputStream), 32 * 1024).use { reader ->
                        reader.readText()
                    }
                } ?: emptyString
            } catch (_: Exception) {
                val path = uri.path
                if (path != null && com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged) {
                    com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.readText(path) ?: emptyString
                } else {
                    emptyString
                }
            }
        }
    }

    fun getLightScheme() = LightScheme()

    fun getDarkScheme() = DarkScheme()

    fun resetColorScheme(codeEditor: CodeEditor, isTextmate: Boolean) {
        PrismColorScheme.applyTheme(codeEditor, globalClass, isTextmate)
    }

    fun setCodeEditorLanguage(
        codeEditor: CodeEditor,
        scope: String?,
        allowLargeFileHighlight: Boolean = false
    ) {
        val skipForLargeFile = !allowLargeFileHighlight &&
            (highlightDisabledForLargeFile || content.length > LARGE_TEXT_HIGHLIGHT_THRESHOLD)
        if (scope != null && !skipForLargeFile) {
            val language = PrismTextMateLanguage.create(scope)
            if (language != null) {
                highlightDisabledForLargeFile = false
                codeEditor.setEditorLanguage(language)
                resetColorScheme(codeEditor, true)
                return
            }
        }
        codeEditor.setEditorLanguage(EmptyLanguage())
        resetColorScheme(codeEditor, false)
    }

    fun setLanguage(codeEditor: CodeEditor) {
        val fileType = activeLanguageType.takeIf { it != BuiltinFileType.UNKNOWN }
            ?: FileTypeManager.fromFileName(uriContent.name ?: "")
        applyFileType(codeEditor, fileType, autoDetected = isAutoDetectedLanguage)
    }

    fun applyFileType(
        codeEditor: CodeEditor,
        fileType: FileType,
        autoDetected: Boolean = false,
        allowLargeFileHighlight: Boolean = false
    ) {
        if (allowLargeFileHighlight) {
            highlightDisabledForLargeFile = false
        }
        updateLanguageMetadata(fileType, autoDetected)
        setCodeEditorLanguage(codeEditor, fileType.textmateScope, allowLargeFileHighlight)
    }

    fun autoDetectLanguageForEditor(codeEditor: CodeEditor, notifyUser: Boolean = true) {
        val editorText = codeEditor.text
        val sampleLen = minOf(editorText.length, LANGUAGE_DETECT_SAMPLE_CHARS)
        val sample = editorText.subSequence(0, sampleLen).toString()
        scope.launch {
            val mimeType = runCatching { globalClass.contentResolver.getType(uri) }.getOrNull()
            val detected = CodeLanguageDetector.detect(
                fileName = uriContent.name,
                content = sample,
                mimeType = mimeType,
                forceContentAnalysis = true,
                useMagika = true
            )
            withContext(Dispatchers.Main) {
                applyFileType(codeEditor, detected.fileType, autoDetected = detected.isAutoDetected)
                if (notifyUser) {
                    globalClass.showMsg("Detected: ${detected.fileType.title}")
                }
            }
        }
    }

    private fun updateLanguageMetadata(fileType: FileType, autoDetected: Boolean) {
        activeLanguageType = fileType
        isAutoDetectedLanguage = autoDetected
        val baseBadge = if (autoDetected) "Auto: ${fileType.title}" else fileType.title
        languageBadgeText = if (highlightDisabledForLargeFile && fileType.textmateScope != null) {
            "$baseBadge • Plain"
        } else {
            baseBadge
        }
        val scope = fileType.textmateScope
        canFormatFile = FileTypeManager.isFormattableScope(scope)
        activitySubtitle = if (fileType != BuiltinFileType.UNKNOWN && scope != null) {
            "${fileType.title} • ${uriContent.name ?: ""}"
        } else {
            uriContent.name ?: ""
        }
    }

    private fun analyseFile() {
        val fileType = FileTypeManager.fromFileName(uriContent.name ?: "")
        activityTitle = uriContent.name ?: globalClass.getString(R.string.unknown)
        updateLanguageMetadata(fileType, autoDetected = false)
    }

    fun hideSearchPanel(codeEditor: CodeEditor) {
        if (showSearchPanel) toggleSearchPanel(false, codeEditor)
    }

    fun toggleSearchPanel(value: Boolean = !showSearchPanel, codeEditor: CodeEditor) {
        showSearchPanel = value
        if (!value) codeEditor.searcher.stopSearch()
    }

    fun checkActiveFileValidity(
        onSourceReload: (newText: String) -> Unit,
        onFileNotFound: () -> Unit
    ) {
        val knownLastModified = lastModified
        scope.launch(Dispatchers.IO) {
            if (!uri.exists(globalClass)) {
                withContext(Dispatchers.Main) { onFileNotFound() }
                return@launch
            }
            val currentLastModified = uri.lastModified(globalClass)
            if (knownLastModified != 0L && currentLastModified isNot knownLastModified) {
                val newText = readSourceFile()
                withContext(Dispatchers.Main) {
                    showSourceFileWarningDialog { onSourceReload(newText) }
                }
            }
        }
    }

    fun showSourceFileWarningDialog(onConfirm: () -> Unit) {
        warningDialogProperties.apply {
            title = globalClass.getString(R.string.warning)
            message = globalClass.getString(R.string.changed_source_file)
            confirmText = globalClass.getString(R.string.reload)
            dismissText = globalClass.getString(R.string.cancel)
            onDismiss = { showWarningDialog = false }
            warningDialogProperties.onConfirm = {
                scope.launch(Dispatchers.IO) {
                    val updatedLastMod = uri.lastModified(globalClass)
                    withContext(Dispatchers.Main) {
                        lastModified = updatedLastMod
                    }
                }
                onConfirm()
                requireSave = false
                showWarningDialog = false
            }
            showWarningDialog = true
        }
    }

    fun showUnsavedChangesWarningDialog(
        onSaved: () -> Unit,
        onFailed: (error: Exception) -> Unit,
        onIgnore: () -> Unit
    ) {
        warningDialogProperties.apply {
            title = globalClass.getString(R.string.warning)
            message = globalClass.getString(R.string.unsaved_changes)
            confirmText = globalClass.getString(R.string.save)
            dismissText = globalClass.getString(R.string.ignore_changes)
            onDismiss = {
                onIgnore()
                showWarningDialog = false
            }
            warningDialogProperties.onConfirm = {
                save(
                    onSaved = onSaved,
                    onFailed = onFailed
                )
                requireSave = false
                showWarningDialog = false
            }
            showWarningDialog = true
        }
    }

    fun updateSymbols(): List<SymbolHolder> {
        runCatching { textEditorDir.file.mkdirs() }
        if (!customSymbolsFile.exists()) {
            customSymbolsFile.writeText(
                appJsonPretty.encodeToString<List<SymbolHolder>>(defaultSymbolHolders)
            )
        }

        try {
            customSymbolHolders = appJson.decodeFromString<ArrayList<SymbolHolder>>(customSymbolsFile.readText())
        } catch (e: Exception) {
            logger.logError(e)
            globalClass.showMsg(R.string.failed_to_load_symbols_file)
        }

        return customSymbolHolders.ifEmpty { defaultSymbolHolders }
    }

    fun save(onSaved: () -> Unit, onFailed: (error: Exception) -> Unit) {
        isSaving = true
        scope.launch {
            try {
                globalClass.contentResolver.openOutputStream(uri, "wt").use { outputStream ->
                    BufferedWriter(OutputStreamWriter(outputStream)).use { writer ->
                        writer.write(content)
                    }
                    com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyUriMutated(globalClass, uri)
                    withContext(Dispatchers.Main) { onSaved().also { isSaving = false } }
                }
            } catch (e: Exception) {
                logger.logError(e)
                withContext(Dispatchers.Main) { onFailed(e).also { isSaving = false } }
            }
        }
    }

    fun createCodeEditorView(context: Context): CodeEditor {
        return CodeEditor(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )

            props.apply {
                globalClass.preferencesManager.let {
                    useICULibToSelectWords = it.useICULibToSelectWords
                    symbolPairAutoCompletion = it.symbolPairAutoCompletion
                    deleteEmptyLineFast = it.deleteEmptyLineFast
                    deleteMultiSpaces = if (it.deleteMultiSpaces) -1 else 1
                    autoIndent = it.autoIndent
                    boldMatchingDelimiters = false
                    formatPastedText = true
                    isWordwrap = it.wordWrap
                }
            }

            // Opening a text/code file should never make it editable by accident.
            // The existing Read only option remains the explicit way to enable edits.
            globalClass.preferencesManager.readOnly = true
            globalClass.preferencesManager.let {
                editable = !it.readOnly
                setPinLineNumber(it.pinLineNumber)
                getComponent(Magnifier::class.java).isEnabled = it.enableMagnifier
                getComponent(EditorAutoCompletion::class.java).apply {
                    isEnabled = it.codeCompletion
                    setEnabledAnimation(true)
                }
            }

            typefaceText =
                Typeface.createFromAsset(context.assets, "font/JetBrainsMono-Regular.ttf")

            setLanguage(this)

            subscribeAlways<EditorKeyEvent> { event ->
                val ext = activeLanguageType.extensions.firstOrNull() ?: uriContent.extension ?: ""
                BulletContinuation.handleKeyEvent(event, this, ext)
            }
        }
    }

    fun selectionChangeListener(codeEditor: CodeEditor) {
        activitySubtitle = getFormattedCursorPosition(codeEditor)
    }

    fun changeFontStyle(codeEditor: CodeEditor) {
        codeEditor.typefaceText =
            Typeface.createFromAsset(globalClass.assets, "font/JetBrainsMono-Regular.ttf")
    }

    private fun getFormattedCursorPosition(codeEditor: CodeEditor) = buildString {
        val cursor = codeEditor.cursor

        append(
            globalClass.getString(
                R.string.cursor_position,
                cursor.leftLine + 1,
                cursor.leftColumn + 1
            )
        )

        append(whiteSpace)

        if (cursor.isSelected) {
            val selectionCount = cursor.right - cursor.left
            append("($selectionCount)")
        }

        val searcher = codeEditor.searcher
        if (searcher.hasQuery()) {
            val idx = searcher.currentMatchedPositionIndex

            append(whiteSpace)
            append(globalClass.getString(R.string.text_editor_search_result))

            if (idx == -1) {
                append("${searcher.matchedPositionCount}")
            } else {
                append("${idx + 1}/${searcher.matchedPositionCount}")
            }
        }
    }

    override fun onClose() {
        scope.cancel()
        content = emptyString
    }
}
