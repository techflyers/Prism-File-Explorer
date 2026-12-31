package com.techflyers.compose.file.explorer.screen.viewer.pdf.ui.dialog

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.ui.FilenameExtensionInput
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfSecurityService
import com.techflyers.compose.file.explorer.screen.viewer.pdf.operations.PdfToMarkdown
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Converts a PDF to Markdown. "Save here" writes into [saveFolder] (next to the PDF), picking a free name;
 * "Choose location" lets the user pick any folder and name through Android's file picker.
 */
@Composable
fun PdfToMarkdownDialog(
    sourceUri: Uri,
    pdfName: String,
    saveFolder: File?,
    onSaved: (name: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fileName by remember { mutableStateOf(pdfName.substringBeforeLast('.', pdfName) + ".md") }
    var job by remember { mutableStateOf<Job?>(null) }
    var donePages by remember { mutableIntStateOf(0) }
    var totalPages by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    fun export(write: suspend (String) -> String) {
        error = null
        donePages = 0
        totalPages = 0
        working = true
        job = scope.launch {
            try {
                val markdown = PdfToMarkdown.convert(context, sourceUri) { done, total ->
                    donePages = done
                    totalPages = total
                }
                val savedName = withContext(Dispatchers.IO) { write(markdown) }
                Toast.makeText(context, context.getString(R.string.markdown_saved, savedName), Toast.LENGTH_SHORT).show()
                onSaved(savedName)
            } catch (e: CancellationException) {
                throw e
            } catch (_: PdfSecurityService.PasswordRequiredException) {
                error = context.getString(R.string.markdown_export_locked)
            } catch (e: Exception) {
                error = context.getString(R.string.markdown_export_failed, e.message ?: e.javaClass.simpleName)
            } finally {
                working = false
            }
        }
    }

    val pickLocation = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) export { markdown ->
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(markdown.toByteArray()) }
                ?: error("Unable to write the file")
            com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyUriMutated(context, uri)
            fileName
        }
    }

    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text(stringResource(R.string.export_to_markdown)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.export_to_markdown_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                FilenameExtensionInput(
                    initialFullName = fileName,
                    onFullNameChanged = { fileName = it },
                    outlined = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (working) {
                    LinearProgressIndicator(
                        progress = { if (totalPages > 0) donePages.toFloat() / totalPages else 0f },
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
                    )
                    Text(
                        text = if (totalPages > 0) stringResource(R.string.page_of, donePages, totalPages) else stringResource(R.string.loading),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }
        },
        confirmButton = {
            if (saveFolder != null) {
                Button(
                    enabled = !working && fileName.isNotBlank(),
                    onClick = {
                        export { markdown ->
                            val target = freeFile(saveFolder, fileName.trim())
                            target.writeText(markdown)
                            com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(target)
                            target.name
                        }
                    }
                ) { Text(stringResource(R.string.save_here)) }
            }
        },
        dismissButton = {
            Row {
                if (working) {
                    TextButton(onClick = { job?.cancel() }) { Text(stringResource(R.string.cancel)) }
                } else {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    TextButton(
                        enabled = fileName.isNotBlank(),
                        onClick = { pickLocation.launch(fileName.trim()) }
                    ) { Text(stringResource(R.string.choose_location)) }
                }
            }
        }
    )
}

/** [name] in [folder], or "name (2).md", "name (3).md"… if it's taken. */
private fun freeFile(folder: File, name: String): File {
    val base = name.substringBeforeLast('.', name)
    val ext = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
    return generateSequence(1) { it + 1 }
        .map { n -> File(folder, if (n == 1) name else "$base ($n)$ext") }
        .first { !it.exists() }
}
