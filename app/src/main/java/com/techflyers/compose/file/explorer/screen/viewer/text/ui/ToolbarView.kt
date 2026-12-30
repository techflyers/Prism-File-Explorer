package com.techflyers.compose.file.explorer.screen.viewer.text.ui

import android.content.Intent
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ExtendedMetadataSheet
import com.techflyers.compose.file.explorer.screen.viewer.text.TextViewerInstance
import io.github.rosemoe.sora.widget.CodeEditor

@Composable
fun ToolbarView(
    textViewerInstance: TextViewerInstance,
    codeEditor: CodeEditor,
    onBackPressedDispatcher: OnBackPressedDispatcher
) {
    var showOptionsMenu by remember { mutableStateOf(false) }
    var showMetadataSheet by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(color = colorScheme.surfaceContainer)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { onBackPressedDispatcher.onBackPressed() }) {
            Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
        }

        Column(
            Modifier
                .weight(1f)
        ) {
            Text(
                modifier = Modifier.fillMaxWidth(),
                text = textViewerInstance.activityTitle,
                fontSize = 21.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(enabled = textViewerInstance.canUndo, onClick = { codeEditor.undo() }) {
            Icon(imageVector = Icons.AutoMirrored.Rounded.Undo, contentDescription = null)
        }

        IconButton(enabled = textViewerInstance.canRedo, onClick = { codeEditor.redo() }) {
            Icon(imageVector = Icons.AutoMirrored.Rounded.Redo, contentDescription = null)
        }

        IconButton(
            onClick = {
                textViewerInstance.save(
                    onSaved = {
                        globalClass.showMsg(R.string.saved)
                        textViewerInstance.requireSave = false
                    },
                    onFailed = {
                        if (it is SecurityException) {
                            globalClass.showMsg(R.string.permission_denied)
                        } else {
                            globalClass.showMsg(R.string.failed_to_save)
                        }
                    }
                )
            }
        ) {
            Icon(
                imageVector = if (textViewerInstance.requireSave) {
                    Icons.Rounded.SaveAs
                } else {
                    Icons.Rounded.Save
                }, contentDescription = null
            )
        }

        IconButton(onClick = { showMetadataSheet = true }) {
            Icon(imageVector = Icons.Rounded.Info, contentDescription = "Extended Metadata")
        }

        val context = LocalContext.current
        IconButton(onClick = {
            val openUri = com.techflyers.compose.file.explorer.common.IntentUriHelper.toShareableUri(context, textViewerInstance.uri)
            val mime = com.techflyers.compose.file.explorer.common.IntentUriHelper.resolveMimeType(context, openUri, "text/*")
            val openIntent = com.techflyers.compose.file.explorer.common.IntentUriHelper.buildViewIntent(openUri, mime)
            context.startActivity(
                com.techflyers.compose.file.explorer.common.IntentUriHelper.createGrantingChooser(
                    openIntent,
                    globalClass.getString(R.string.open_with)
                )
            )
        }) {
            Icon(imageVector = Icons.Rounded.OpenInNew, contentDescription = "Open with")
        }

        IconButton(onClick = { showOptionsMenu = !showOptionsMenu }) {
            Icon(imageVector = Icons.Rounded.Menu, contentDescription = null)
            OptionsMenu(
                textViewerInstance = textViewerInstance,
                expanded = showOptionsMenu,
                codeEditor = codeEditor
            ) {
                showOptionsMenu = false
            }
        }
    }

    if (showMetadataSheet) {
        ExtendedMetadataSheet(
            uri = textViewerInstance.uri,
            displayNameHint = textViewerInstance.activityTitle,
            onDismiss = { showMetadataSheet = false }
        )
    }
}
