package com.techflyers.compose.file.explorer.screen.textEditor

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandIn
import androidx.compose.animation.shrinkOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.base.BaseActivity
import com.techflyers.compose.file.explorer.common.setContent
import com.techflyers.compose.file.explorer.common.ui.SafeSurface
import com.techflyers.compose.file.explorer.screen.textEditor.ui.BottomBarView
import com.techflyers.compose.file.explorer.screen.textEditor.ui.CodeEditorView
import com.techflyers.compose.file.explorer.screen.textEditor.ui.InfoBar
import com.techflyers.compose.file.explorer.screen.textEditor.ui.JumpToPositionDialog
import com.techflyers.compose.file.explorer.screen.textEditor.ui.LanguageSelectorDialog
import com.techflyers.compose.file.explorer.screen.textEditor.ui.PrettyPrintUnlockDialog
import com.techflyers.compose.file.explorer.screen.textEditor.ui.RecentFilesDialog
import com.techflyers.compose.file.explorer.screen.textEditor.ui.SearchPanel
import com.techflyers.compose.file.explorer.screen.textEditor.ui.ToolbarView
import com.techflyers.compose.file.explorer.screen.textEditor.ui.WarningDialog
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.widget.CodeEditor

class TextEditorActivity : BaseActivity() {
    private val textEditorManager = globalClass.textEditorManager
    private lateinit var codeEditor: CodeEditor

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        checkPermissions()
    }

    override fun onPermissionGranted() {
        codeEditor = textEditorManager.createCodeEditorView(this)

        textEditorManager.readActiveFileContent { content, newText, isSourceChanged ->
            textEditorManager.applyFileType(
                codeEditor,
                textEditorManager.activeLanguageType,
                autoDetected = textEditorManager.isAutoDetectedLanguage
            )
            codeEditor.setContent(content, textEditorManager.getFileInstance()!!)

            if (isSourceChanged) {
                textEditorManager.showSourceFileWarningDialog {
                    codeEditor.setContent(Content(newText), textEditorManager.getFileInstance()!!)
                }
            }
        }

        textEditorManager.updateSymbols()

        setContent {
            FileExplorerTheme {
                SafeSurface {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        BackHandler(enabled = textEditorManager.showSearchPanel) {
                            textEditorManager.hideSearchPanel(codeEditor)
                        }

                        BackHandler(enabled = !textEditorManager.showSearchPanel && textEditorManager.requireSaveCurrentFile) {
                            textEditorManager.getFileInstance()?.let { instance ->
                                textEditorManager.showSaveFileBeforeClose(instance) { finish() }
                            } ?: finish()
                        }

                        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                            textEditorManager.resetColorScheme(codeEditor, true)
                            textEditorManager.checkActiveFileValidity(
                                onSourceReload = {
                                    codeEditor.setContent(
                                        Content(it),
                                        textEditorManager.getFileInstance()!!
                                    )
                                },
                                onFileNotFound = {
                                    textEditorManager.getFileInstance()?.let {
                                        textEditorManager.fileInstanceList.remove(it)
                                    }
                                    globalClass.showMsg(getString(R.string.file_no_longer_exists))
                                    finish()
                                }
                            )
                        }

                        if (textEditorManager.warningDialogProperties.showWarningDialog) {
                            WarningDialog(textEditorManager.warningDialogProperties)
                        }

                        if (textEditorManager.showJumpToPositionDialog) {
                            JumpToPositionDialog(codeEditor) {
                                textEditorManager.showJumpToPositionDialog = false
                            }
                        }

                        if (textEditorManager.showPrettyPrintUnlockDialog) {
                            PrettyPrintUnlockDialog(
                                onUnlockAndPrettyPrint = {
                                    globalClass.preferencesManager.readOnly = false
                                    codeEditor.editable = true
                                    textEditorManager.showPrettyPrintUnlockDialog = false
                                    codeEditor.formatCodeAsync()
                                },
                                onDismiss = {
                                    textEditorManager.showPrettyPrintUnlockDialog = false
                                }
                            )
                        }

                        if (textEditorManager.showLanguageSelectorDialog) {
                            LanguageSelectorDialog(
                                currentScope = textEditorManager.activeLanguageType.textmateScope,
                                onAutoDetect = { textEditorManager.autoDetectLanguageForEditor(codeEditor) },
                                onSelectLanguage = { selectedType ->
                                    textEditorManager.applyFileType(
                                        codeEditor,
                                        selectedType,
                                        autoDetected = false,
                                        manual = true
                                    )
                                },
                                onDismiss = { textEditorManager.showLanguageSelectorDialog = false }
                            )
                        }

                        RecentFilesDialog(codeEditor)
                        ToolbarView(codeEditor, onBackPressedDispatcher)
                        HorizontalDivider()
                        InfoBar(
                            subtitle = textEditorManager.activitySubtitle,
                            languageBadge = textEditorManager.languageBadgeText,
                            onLanguageClick = { textEditorManager.showLanguageSelectorDialog = true }
                        )
                        CodeEditorView(codeEditor)
                        HorizontalDivider()
                        BottomBarView(codeEditor, textEditorManager.getSymbols(true)) {
                            IconButton(onClick = {
                                textEditorManager.hideSearchPanel(codeEditor)
                                textEditorManager.recentFileDialog.showRecentFileDialog = true
                            }) {
                                Icon(
                                    modifier = Modifier.size(21.dp),
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null
                                )
                            }
                        }
                        AnimatedVisibility(
                            visible = textEditorManager.showSearchPanel && textEditorManager.getFileInstance() != null,
                            enter = expandIn(expandFrom = Alignment.TopCenter) + slideInVertically(
                                initialOffsetY = { it }),
                            exit = shrinkOut(shrinkTowards = Alignment.BottomCenter) + slideOutVertically(
                                targetOffsetY = { it })
                        ) {
                            SearchPanel(codeEditor, textEditorManager.getFileInstance()!!.searcher)
                        }
                    }
                }
            }
        }
    }
}