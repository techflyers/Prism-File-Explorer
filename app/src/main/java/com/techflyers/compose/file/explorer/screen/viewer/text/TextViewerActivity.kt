package com.techflyers.compose.file.explorer.screen.viewer.text

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandIn
import androidx.compose.animation.shrinkOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.ui.SafeSurface
import com.techflyers.compose.file.explorer.screen.textEditor.holder.SymbolHolder
import com.techflyers.compose.file.explorer.screen.textEditor.intelligent.AutoCloseTag
import com.techflyers.compose.file.explorer.screen.textEditor.ui.BottomBarView
import com.techflyers.compose.file.explorer.screen.textEditor.ui.InfoBar
import com.techflyers.compose.file.explorer.screen.textEditor.ui.JumpToPositionDialog
import com.techflyers.compose.file.explorer.screen.textEditor.ui.LanguageSelectorDialog
import com.techflyers.compose.file.explorer.screen.textEditor.ui.PrettyPrintUnlockDialog
import com.techflyers.compose.file.explorer.screen.textEditor.ui.SearchPanel
import com.techflyers.compose.file.explorer.screen.textEditor.ui.WarningDialog
import com.techflyers.compose.file.explorer.screen.viewer.ViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.text.ui.ToolbarView
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.PublishSearchResultEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.subscribeAlways
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TextViewerActivity : ViewerActivity() {
    private lateinit var codeEditor: CodeEditor

    override fun onCreateNewInstance(
        uri: Uri,
        uid: String
    ): ViewerInstance {
        return TextViewerInstance(uri, uid)
    }

    override fun onReady(instance: ViewerInstance) {
        val textViewerInstance = instance as TextViewerInstance
        codeEditor = textViewerInstance.createCodeEditorView(this)
        setContent {
            FileExplorerTheme {
                SafeSurface {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val symbols = remember { mutableStateListOf<SymbolHolder>() }

                        BackHandler(
                            textViewerInstance.requireSave
                                    || textViewerInstance.showSearchPanel
                        ) {
                            if (textViewerInstance.showSearchPanel) {
                                textViewerInstance.hideSearchPanel(codeEditor)
                            } else {
                                textViewerInstance.showUnsavedChangesWarningDialog(
                                    onSaved = { finish() },
                                    onFailed = {
                                        if (it is SecurityException) {
                                            globalClass.showMsg(getString(R.string.permission_denied))
                                        } else {
                                            globalClass.showMsg(getString(R.string.failed_to_save))
                                        }
                                    },
                                    onIgnore = { finish() }
                                )
                            }
                        }

                        LaunchedEffect(Unit) {
                            // Temporary solution to prevent OOM exception. Text Editor needs to be refactored to handle large files.
                            val maxFileSizeBytes = 15 * 1024 * 1024 // 15 MB limit
                            val fileSize = withContext(Dispatchers.IO) {
                                try {
                                    contentResolver.openFileDescriptor(textViewerInstance.uri, "r")
                                        ?.use { pfd ->
                                            pfd.statSize
                                        } ?: 0L
                                } catch (_: Exception) {
                                    0L
                                }
                            }

                            if (fileSize > maxFileSizeBytes) {
                                globalClass.showMsg(globalClass.getString(R.string.file_too_large_to_edit))
                                finish()
                                return@LaunchedEffect
                            }

                            textViewerInstance.readContent(scope = textViewerInstance.scope) {
                                codeEditor.apply {
                                    setText(textViewerInstance.content, false, null)
                                    subscribeAlways<SelectionChangeEvent> {
                                        textViewerInstance.selectionChangeListener(
                                            this
                                        )
                                    }
                                    subscribeAlways<PublishSearchResultEvent> {
                                        textViewerInstance.selectionChangeListener(
                                            this
                                        )
                                    }
                                    subscribeAlways<ContentChangeEvent> {
                                        textViewerInstance.content = it.editor.text.toString()
                                        if (it.changedText.length == 1) {
                                            val ext = textViewerInstance.activeLanguageType.extensions.firstOrNull()
                                                ?: textViewerInstance.uriContent.extension
                                                ?: ""
                                            AutoCloseTag.handleInsertChar(it.changedText[0], this, ext)
                                        }
                                        textViewerInstance.requireSave = true
                                        textViewerInstance.canUndo = canUndo()
                                        textViewerInstance.canRedo = canRedo()
                                    }
                                }
                                textViewerInstance.setLanguage(codeEditor)
                                textViewerInstance.changeFontStyle(codeEditor)
                            }

                            val loadedSymbols = withContext(Dispatchers.IO) {
                                textViewerInstance.updateSymbols()
                            }
                            symbols.addAll(loadedSymbols)
                        }

                        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                            textViewerInstance.resetColorScheme(codeEditor, true)
                            textViewerInstance.checkActiveFileValidity(
                                onSourceReload = {
                                    codeEditor.setText(it, true, null)
                                },
                                onFileNotFound = {
                                    globalClass.showMsg(getString(R.string.file_no_longer_exists))
                                    finish()
                                }
                            )
                        }

                        if (textViewerInstance.warningDialogProperties.showWarningDialog) {
                            WarningDialog(textViewerInstance.warningDialogProperties)
                        }

                        if (textViewerInstance.showJumpToPositionDialog) {
                            JumpToPositionDialog(codeEditor) {
                                textViewerInstance.showJumpToPositionDialog = false
                            }
                        }

                        if (textViewerInstance.showPrettyPrintUnlockDialog) {
                            PrettyPrintUnlockDialog(
                                onUnlockAndPrettyPrint = {
                                    globalClass.preferencesManager.readOnly = false
                                    codeEditor.editable = true
                                    textViewerInstance.showPrettyPrintUnlockDialog = false
                                    codeEditor.formatCodeAsync()
                                },
                                onDismiss = {
                                    textViewerInstance.showPrettyPrintUnlockDialog = false
                                }
                            )
                        }

                        if (textViewerInstance.showLanguageSelectorDialog) {
                            LanguageSelectorDialog(
                                currentScope = textViewerInstance.activeLanguageType.textmateScope,
                                onAutoDetect = { textViewerInstance.autoDetectLanguageForEditor(codeEditor) },
                                onSelectLanguage = { selectedType ->
                                    textViewerInstance.applyFileType(
                                        codeEditor,
                                        selectedType,
                                        autoDetected = false,
                                        allowLargeFileHighlight = true
                                    )
                                },
                                onDismiss = { textViewerInstance.showLanguageSelectorDialog = false }
                            )
                        }

                        ToolbarView(textViewerInstance, codeEditor, onBackPressedDispatcher)
                        HorizontalDivider()
                        InfoBar(
                            subtitle = textViewerInstance.activitySubtitle,
                            languageBadge = textViewerInstance.languageBadgeText,
                            onLanguageClick = { textViewerInstance.showLanguageSelectorDialog = true }
                        )
                        AndroidView(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            factory = { codeEditor },
                            update = {},
                            onRelease = { codeEditor.release() }
                        )
                        HorizontalDivider()
                        BottomBarView(codeEditor, symbols)
                        AnimatedVisibility(
                            visible = textViewerInstance.showSearchPanel,
                            enter = expandIn(expandFrom = Alignment.TopCenter) + slideInVertically(
                                initialOffsetY = { it }),
                            exit = shrinkOut(shrinkTowards = Alignment.BottomCenter) + slideOutVertically(
                                targetOffsetY = { it })
                        ) {
                            SearchPanel(codeEditor, textViewerInstance.searcher)
                        }
                    }
                }
            }
        }
    }
}