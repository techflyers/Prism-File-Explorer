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
    val uriContent = uri.getUriInfo(globalClass)
    val scope = CoroutineScope(Dispatchers.IO)

    val warningDialogProperties = WarningDialogProperties()
    val searcher = Searcher()

    var activityTitle by mutableStateOf(uriContent.name ?: globalClass.getString(R.string.unknown))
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
        FileTypeManager.fromFileName(uriContent.name ?: "")
    )
    var isAutoDetectedLanguage by mutableStateOf(false)
    var languageBadgeText by mutableStateOf(
        FileTypeManager.fromFileName(uriContent.name ?: "").title
    )
    var content by mutableStateOf(emptyString)
    var lastModified by mutableLongStateOf(uriContent.lastModified ?: 0L)

    private val textEditorDir = LocalFileHolder(
        File(globalClass.appFiles.uniquePath, "textEditor").apply { if (!exists()) mkdirs() }
    )

    private val customSymbolsFile = LocalFileHolder(
        File(textEditorDir.file, "symbols.txt")
    )

    private val defaultSymbolHolders = listOf(
        "_", "=", "{", "}", File.separator, "\\", "<", ">", "|", "?", "+", "-", "*"
    ).map { SymbolHolder(it) }
    private var customSymbolHolders = arrayListOf<SymbolHolder>()

    fun readContent(scope: CoroutineScope, onLoaded: () -> Unit) {
        analyseFile()
        scope.launch {
            val loaded = readSourceFile(this)
            content = loaded
            if (globalClass.preferencesManager.autoDetectCodeLanguage) {
                val detected = withContext(Dispatchers.IO) {
                    val mimeType = runCatching { globalClass.contentResolver.getType(uri) }.getOrNull()
                    CodeLanguageDetector.detect(
                        fileName = uriContent.name,
                        content = loaded,
                        mimeType = mimeType,
                        useMagika = true
                    )
                }
                updateLanguageMetadata(detected.fileType, autoDetected = detected.isAutoDetected)
            }
            onLoaded()
        }
    }

    private suspend fun readSourceFile(scope: CoroutineScope): String {
        return withContext(scope.coroutineContext) {
            try {
                globalClass.contentResolver.openInputStream(uri)?.use { inputStream ->
                    BufferedReader(InputStreamReader(inputStream)).use { reader ->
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

    fun setCodeEditorLanguage(codeEditor: CodeEditor, scope: String?) {
        if (scope != null) {
            val language = PrismTextMateLanguage.create(scope)
            if (language != null) {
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

    fun applyFileType(codeEditor: CodeEditor, fileType: FileType, autoDetected: Boolean = false) {
        updateLanguageMetadata(fileType, autoDetected)
        setCodeEditorLanguage(codeEditor, fileType.textmateScope)
    }

    fun autoDetectLanguageForEditor(codeEditor: CodeEditor, notifyUser: Boolean = true) {
        val text = codeEditor.text.toString()
        scope.launch {
            val mimeType = runCatching { globalClass.contentResolver.getType(uri) }.getOrNull()
            val detected = CodeLanguageDetector.detect(
                fileName = uriContent.name,
                content = text,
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
        languageBadgeText = if (autoDetected) "Auto: ${fileType.title}" else fileType.title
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
        if (!uri.exists(globalClass)) {
            onFileNotFound()
            return
        }

        if (uri.lastModified(globalClass) isNot lastModified) {
            scope.launch {
                val newText = readSourceFile(this)
                showSourceFileWarningDialog { onSourceReload(newText) }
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
                lastModified = uri.lastModified(globalClass)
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

    }
}
