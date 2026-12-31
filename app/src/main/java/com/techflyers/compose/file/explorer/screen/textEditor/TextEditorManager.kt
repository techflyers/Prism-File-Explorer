package com.techflyers.compose.file.explorer.screen.textEditor

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.view.ViewGroup
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.appJson
import com.techflyers.compose.file.explorer.common.appJsonPretty
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.isDarkTheme
import com.techflyers.compose.file.explorer.common.isNot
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
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.EditorKeyEvent
import io.github.rosemoe.sora.event.PublishSearchResultEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.langs.java.JavaLanguage
import io.github.rosemoe.sora.langs.textmate.TextMateColorScheme
import io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion
import io.github.rosemoe.sora.widget.component.Magnifier
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.subscribeAlways
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File

class TextEditorManager {
    val scope = CoroutineScope(Dispatchers.IO)
    var showSearchPanel by mutableStateOf(false)
    val warningDialogProperties = WarningDialogProperties()
    val recentFileDialog = RecentFileDialog()

    private val untitledFileName = "untitled.txt"

    private val textEditorDir = LocalFileHolder(
        File(globalClass.appFiles.uniquePath, "textEditor").apply { if (!exists()) mkdirs() }
    )

    private val customSymbolsFile = LocalFileHolder(
        File(textEditorDir.file, "symbols.txt")
    )

    private val tempFile = LocalFileHolder(File(textEditorDir.file, untitledFileName))

    var activeFile = tempFile

    var activityTitle by mutableStateOf(emptyString)
    var activitySubtitle by mutableStateOf(emptyString)
    var canFormatFile by mutableStateOf(false)
    var showJumpToPositionDialog by mutableStateOf(false)
    var showLanguageSelectorDialog by mutableStateOf(false)
    var showPrettyPrintUnlockDialog by mutableStateOf(false)
    var activeLanguageType by mutableStateOf<FileType>(BuiltinFileType.TEXT)
    var isAutoDetectedLanguage by mutableStateOf(false)
    var languageBadgeText by mutableStateOf("Plain text")
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)
    private var isReading by mutableStateOf(false)
    private var isSaving by mutableStateOf(false)
    var requireSaveCurrentFile by mutableStateOf(false)
    val fileInstanceList = mutableStateListOf<FileInstance>()

    private var defaultSymbolHolders = arrayListOf(
        SymbolHolder("_"),
        SymbolHolder("="),
        SymbolHolder("{"),
        SymbolHolder("}"),
        SymbolHolder(File.separator),
        SymbolHolder("\\"),
        SymbolHolder("<"),
        SymbolHolder(">"),
        SymbolHolder("|"),
        SymbolHolder("?"),
        SymbolHolder("+"),
        SymbolHolder("-"),
        SymbolHolder("*")
    )

    private var customSymbolHolders = arrayListOf<SymbolHolder>()

    fun updateSymbols() {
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
    }

    fun getSymbols(update: Boolean = false): ArrayList<SymbolHolder> {
        if (customSymbolHolders.isNotEmpty()) return customSymbolHolders

        if (update) updateSymbols()

        return customSymbolHolders.ifEmpty { defaultSymbolHolders }
    }

    fun hideSearchPanel(codeEditor: CodeEditor) {
        if (showSearchPanel) toggleSearchPanel(false, codeEditor)
    }

    fun toggleSearchPanel(value: Boolean = !showSearchPanel, codeEditor: CodeEditor) {
        showSearchPanel = value
        if (!value) codeEditor.searcher.stopSearch()
    }

    private fun isDirectReadable(holder: LocalFileHolder): Boolean =
        holder.file.exists() && holder.file.canRead()

    private fun isDirectWritable(holder: LocalFileHolder): Boolean =
        if (holder.file.exists()) holder.file.canWrite() else holder.file.parentFile?.canWrite() == true

    private fun holderExists(holder: LocalFileHolder): Boolean =
        holder.exists() || (
            com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged &&
                com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.exists(holder.uniquePath)
            )

    private fun holderLastModified(holder: LocalFileHolder): Long {
        if (isDirectReadable(holder)) return holder.lastModified
        if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged) {
            return com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager
                .getFileSizeAndMtime(holder.uniquePath)?.second ?: holder.lastModified
        }
        return holder.lastModified
    }

    private fun readHolderText(holder: LocalFileHolder): String {
        if (isDirectReadable(holder)) return holder.readText()
        if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged) {
            val bytes = com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager
                .readBytes(holder.uniquePath)
                ?: throw java.io.IOException("Failed to read privileged file: ${holder.uniquePath}")
            return bytes.toString(Charsets.UTF_8)
        }
        return holder.readText()
    }

    private fun writeHolderText(holder: LocalFileHolder, text: String) {
        if (isDirectWritable(holder)) {
            holder.writeText(text)
            return
        }
        if (com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged) {
            if (!com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.writeText(holder.uniquePath, text)) {
                throw java.io.IOException("Failed to write privileged file: ${holder.uniquePath}")
            }
            com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(java.io.File(holder.uniquePath))
            return
        }
        holder.writeText(text)
    }

    fun checkActiveFileValidity(
        onSourceReload: (newText: String) -> Unit,
        onFileNotFound: () -> Unit
    ) {
        val instance = getFileInstance() ?: return // to prevent checking when no file instance has yet been created
        scope.launch {
            if (!holderExists(activeFile)) {
                withContext(Dispatchers.Main) { onFileNotFound() }
                return@launch
            }
            val currentLastModified = holderLastModified(activeFile)
            if (currentLastModified isNot instance.lastModified) {
                val newText = try {
                    readHolderText(activeFile)
                } catch (e: Exception) {
                    logger.logError(e)
                    return@launch
                }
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
                getFileInstance()?.apply {
                    lastModified = activeFile.lastModified
                    onConfirm()
                    requireSave = false
                }
                requireSaveCurrentFile = false
                showWarningDialog = false
            }
            showWarningDialog = true
        }
    }

    fun getFileInstance(
        contentHolder: LocalFileHolder = activeFile,
        bringToTop: Boolean = false
    ): FileInstance? {
        val index = fileInstanceList.indexOfFirst { it.file.uniquePath == contentHolder.uniquePath }

        if (index == -1) return null

        val instance = fileInstanceList[index]

        if (bringToTop) {
            fileInstanceList.removeAt(index)
            fileInstanceList.add(0, instance)
        }

        return instance
    }

    fun showSaveFileBeforeClose(fileInstance: FileInstance, onFinish: (() -> Unit)? = null) {
        warningDialogProperties.apply {
            title = globalClass.getString(R.string.warning)
            message = globalClass.getString(R.string.save_file_msg)
            confirmText = globalClass.getString(R.string.save)
            dismissText = globalClass.getString(R.string.ignore_changes)
            onDismiss = {
                fileInstanceList.remove(fileInstance)
                showWarningDialog = false
                onFinish?.invoke()
            }
            onConfirm = {
                save(fileInstance) {
                    globalClass.showMsg(R.string.saved)
                    fileInstanceList.remove(fileInstance)
                    onFinish?.invoke()
                }
                showWarningDialog = false
            }
            showWarningDialog = true
        }
    }

    private fun save(fileInstance: FileInstance, onSaved: () -> Unit) {
        isSaving = true
        scope.launch {
            try {
                fileInstance.apply {
                    writeHolderText(file, fileInstance.content.toString())
                    file.resetCachedTimestamp()
                    lastModified = holderLastModified(fileInstance.file)
                    requireSave = false
                    requireSaveCurrentFile = false
                }
                withContext(Dispatchers.Main) { onSaved() }
            } catch (e: Exception) {
                logger.logError(e)
                val targetFile = fileInstance.file.file
                val reason = com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                    targetFile = targetFile,
                    throwable = e
                )
                withContext(Dispatchers.Main) {
                    globalClass.showMsg(
                        com.techflyers.compose.file.explorer.common.FileOperationError.formatMessage(
                            globalClass.getString(R.string.failed_to_save),
                            reason
                        )
                    )
                }
            } finally {
                isSaving = false
            }
        }
    }

    fun save(onSaved: () -> Unit, onFailed: () -> Unit) {
        isSaving = true
        scope.launch {
            try {
                getFileInstance()?.let { instance ->
                    writeHolderText(activeFile, instance.content.toString())
                    activeFile.resetCachedTimestamp()
                    instance.lastModified = holderLastModified(activeFile)
                    instance.requireSave = false
                    requireSaveCurrentFile = false
                    withContext(Dispatchers.Main) { onSaved().also { isSaving = false } }
                } ?: withContext(Dispatchers.Main) { onFailed().also { isSaving = false } }
            } catch (e: Exception) {
                logger.logError(e)
                val targetFile = activeFile.file
                val reason = com.techflyers.compose.file.explorer.common.FileOperationError.diagnosePathError(
                    targetFile = targetFile,
                    throwable = e
                )
                withContext(Dispatchers.Main) {
                    globalClass.showMsg(
                        com.techflyers.compose.file.explorer.common.FileOperationError.formatMessage(
                            globalClass.getString(R.string.failed_to_save),
                            reason
                        )
                    )
                    onFailed().also { isSaving = false }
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

    private fun updateLanguageMetadata(fileType: FileType, autoDetected: Boolean, manual: Boolean = false) {
        activeLanguageType = fileType
        isAutoDetectedLanguage = autoDetected
        languageBadgeText = when {
            autoDetected -> "Auto: ${fileType.title}"
            else -> fileType.title
        }
        val scope = fileType.textmateScope
        canFormatFile = FileTypeManager.isFormattableScope(scope)
        activitySubtitle = if (fileType != BuiltinFileType.UNKNOWN && scope != null) {
            "${fileType.title} • ${activeFile.basePath}"
        } else {
            activeFile.basePath
        }
        getFileInstance()?.let { instance ->
            instance.resolvedLanguage = fileType
            if (manual) instance.manualLanguage = fileType
        }
    }

    fun applyFileType(codeEditor: CodeEditor, fileType: FileType, autoDetected: Boolean = false, manual: Boolean = false) {
        updateLanguageMetadata(fileType, autoDetected, manual)
        setCodeEditorLanguage(codeEditor, fileType.textmateScope)
    }

    fun autoDetectLanguageForEditor(codeEditor: CodeEditor, notifyUser: Boolean = true) {
        val text = codeEditor.text.toString()
        scope.launch {
            val detected = CodeLanguageDetector.detect(
                fileName = activeFile.displayName,
                content = text,
                forceContentAnalysis = true,
                useMagika = true
            )
            withContext(Dispatchers.Main) {
                getFileInstance()?.manualLanguage = detected.fileType
                applyFileType(codeEditor, detected.fileType, autoDetected = detected.isAutoDetected, manual = true)
                if (notifyUser) {
                    globalClass.showMsg("Detected: ${detected.fileType.title}")
                }
            }
        }
    }

    private fun analyseFile() {
        val existing = getFileInstance()
        val fileType = existing?.manualLanguage
            ?: existing?.resolvedLanguage
            ?: FileTypeManager.fromFileName(activeFile.displayName)
        activityTitle = activeFile.displayName
        updateLanguageMetadata(
            fileType = fileType,
            autoDetected = existing?.manualLanguage == null && existing?.resolvedLanguage != null
        )
    }

    private fun setLanguage(codeEditor: CodeEditor) {
        val existing = getFileInstance()
        val fileType = existing?.manualLanguage
            ?: existing?.resolvedLanguage
            ?: FileTypeManager.fromFileName(activeFile.displayName)
        applyFileType(codeEditor, fileType, autoDetected = false)
    }

    fun switchActiveFileTo(
        fileInstance: FileInstance,
        codeEditor: CodeEditor,
        onContentReady: (content: Content, text: String, isSourceFileChanged: Boolean) -> Unit
    ) {
        if (!holderExists(fileInstance.file)) {
            fileInstanceList.remove(fileInstance)
            globalClass.showMsg(R.string.file_not_found)
        }

        activeFile = fileInstance.file

        analyseFile()

        setLanguage(codeEditor)

        readActiveFileContent { content, text, isSourceFileChanged ->
            onContentReady(
                content,
                text,
                isSourceFileChanged
            )
        }
    }

    fun readActiveFileContent(
        onContentReady: (
            content: Content,
            text: String,
            isSourceFileChanged: Boolean
        ) -> Unit
    ) {
        analyseFile()

        scope.launch {
            isReading = true

            val text = try {
                readHolderText(activeFile)
            } catch (e: Exception) {
                logger.logError(e)
                withContext(Dispatchers.Main) {
                    globalClass.showMsg(R.string.failed_to_open_this_file)
                }
                isReading = false
                return@launch
            }

            val currentLastModified = holderLastModified(activeFile)
            val fileInstance = getFileInstance(bringToTop = true)
            val manualType = fileInstance?.manualLanguage
            val detected = if (manualType == null && globalClass.preferencesManager.autoDetectCodeLanguage) {
                CodeLanguageDetector.detect(
                    fileName = activeFile.displayName,
                    content = text,
                    useMagika = true
                )
            } else null

            if (fileInstance isNot null) {
                val isSourceChanged = fileInstance!!.lastModified isNot currentLastModified
                val isUnsaved = fileInstance.content.toString() isNot text

                fileInstance.requireSave = isSourceChanged || isUnsaved
                requireSaveCurrentFile = fileInstance.requireSave
                if (detected != null) {
                    fileInstance.resolvedLanguage = detected.fileType
                }

                withContext(Dispatchers.Main) {
                    if (detected != null) {
                        updateLanguageMetadata(detected.fileType, autoDetected = detected.isAutoDetected)
                    }
                    onContentReady(fileInstance.content, text, isSourceChanged)
                }
            } else {
                val content = Content(text)
                val newFileInstance = FileInstance(
                    file = activeFile,
                    content = content,
                    lastModified = currentLastModified,
                    resolvedLanguage = detected?.fileType
                )
                fileInstanceList.add(0, newFileInstance)

                withContext(Dispatchers.Main) {
                    if (detected != null) {
                        updateLanguageMetadata(detected.fileType, autoDetected = detected.isAutoDetected)
                    }
                    onContentReady(content, text, false)
                }
            }

            isReading = false
        }
    }

    /**
     * Opens a file in text editor.
     * return true if the file exists, false otherwise
     */
    fun openTextEditor(
        localFileHolder: LocalFileHolder,
        context: Context,
        knownSize: Long? = null
    ): Boolean {
        val isDirectValid = runBlocking { localFileHolder.isValid() }
        val privilegedMeta = if (!isDirectValid && com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged) {
            com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.getFileSizeAndMtime(localFileHolder.uniquePath)
        } else null
        val existsViaPrivileged = privilegedMeta != null || (
            !isDirectValid &&
                com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.isPrivileged &&
                com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuManager.exists(localFileHolder.uniquePath)
            )
        if (!isDirectValid && !existsViaPrivileged) {
            globalClass.showMsg(R.string.file_not_found)
            return false
        }

        // Temporary solution to prevent OOM exception. Text Editor needs to be refactored to handle large files.
        val maxFileSizeBytes = 15 * 1024 * 1024 // 15 MB limit
        val effectiveSize = if (isDirectValid) {
            knownSize ?: localFileHolder.size
        } else {
            knownSize ?: privilegedMeta?.first ?: 0L
        }
        if (effectiveSize > maxFileSizeBytes) {
            globalClass.showMsg(globalClass.getString(R.string.file_too_large_to_edit))
            return false
        }

        val isVaultTemp = com.techflyers.compose.file.explorer.screen.main.tab.files.service.VaultService.isVaultTempFile(localFileHolder.file)
        if (isVaultTemp) {
            fileInstanceList.removeAll { it.file.uniquePath == localFileHolder.uniquePath }
        }
        globalClass.preferencesManager.readOnly = globalClass.preferencesManager.openReadOnlyByDefault
        activeFile = getFileInstance(localFileHolder)?.file ?: localFileHolder

        val intent = Intent(context, TextEditorActivity::class.java).apply {
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(intent)

        return true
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

    private fun selectionChangeListener(codeEditor: CodeEditor) {
        activitySubtitle = getFormattedCursorPosition(codeEditor)
    }

    /**
     * Creates a new code editor view.
     */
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

            globalClass.preferencesManager.let {
                val isVaultTemp = com.techflyers.compose.file.explorer.screen.main.tab.files.service.VaultService.isVaultTempFile(activeFile.file)
                if (isVaultTemp) {
                    it.readOnly = false
                    editable = true
                } else {
                    editable = !it.readOnly
                }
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

            subscribeAlways<SelectionChangeEvent> { selectionChangeListener(this) }
            subscribeAlways<PublishSearchResultEvent> { selectionChangeListener(this) }
            subscribeAlways<EditorKeyEvent> { event ->
                val ext = activeLanguageType.extensions.firstOrNull() ?: activeFile.extension
                BulletContinuation.handleKeyEvent(event, this, ext)
            }
            subscribeAlways<ContentChangeEvent> {
                if (it.changedText.length == 1) {
                    val ext = activeLanguageType.extensions.firstOrNull() ?: activeFile.extension
                    AutoCloseTag.handleInsertChar(it.changedText[0], this, ext)
                }
                getFileInstance()?.let { instance ->
                    if (!instance.requireSave && !isReading) {
                        instance.requireSave = true
                        requireSaveCurrentFile = true
                    }
                }
                canUndo = canUndo()
                canRedo = canRedo()
            }
        }
    }

    class RecentFileDialog {
        var showRecentFileDialog by mutableStateOf(false)

        fun getRecentFiles(textEditorManager: TextEditorManager): SnapshotStateList<FileInstance> {
            val limit = globalClass.preferencesManager.recentFilesLimit
            var index = 0
            textEditorManager.fileInstanceList.removeIf {
                if (limit > 0 && index > limit - 1) {
                    !it.file.exists() || !it.requireSave
                } else {
                    !it.file.exists()
                }.also { index++ }
            }
            return textEditorManager.fileInstanceList
        }
    }

    data class FileInstance(
        val file: LocalFileHolder,
        var content: Content,
        var lastModified: Long,
        var requireSave: Boolean = false,
        val searcher: Searcher = Searcher(),
        var manualLanguage: FileType? = null,
        var resolvedLanguage: FileType? = null
    )
}
