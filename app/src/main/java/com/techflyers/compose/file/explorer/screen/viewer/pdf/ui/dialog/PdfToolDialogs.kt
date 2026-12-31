package com.techflyers.compose.file.explorer.screen.viewer.pdf.ui.dialog

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.screen.viewer.pdf.operations.PageNumberAlign
import com.techflyers.compose.file.explorer.screen.viewer.pdf.operations.PdfAnnotationEntry
import com.techflyers.compose.file.explorer.screen.viewer.pdf.operations.PdfOperations
import com.techflyers.compose.file.explorer.screen.viewer.pdf.operations.PdfOutlineItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** "[name].pdf" in [dir], or "[name] (2).pdf" and so on if that is taken. */
private fun uniquePdf(dir: File, name: String): File =
    generateSequence(1) { it + 1 }
        .map { File(dir, if (it == 1) "$name.pdf" else "$name ($it).pdf") }
        .first { !it.exists() }

private fun announceSaved(context: Context, files: List<File>) {
    MediaScannerConnection.scanFile(context, files.map { it.absolutePath }.toTypedArray(), null, null)
    files.forEach {
        com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(it)
    }
    val where = files.first().parentFile?.name ?: "folder"
    val what = if (files.size == 1) files.first().name else "${files.size} files"
    Toast.makeText(context, "Saved to $where: $what", Toast.LENGTH_LONG).show()
}

@Composable
private fun ToolDialog(
    title: String,
    confirmLabel: String,
    busy: Boolean,
    error: String?,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content()
                if (error != null) {
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = confirmEnabled && !busy) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(end = 8.dp).size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } }
    )
}

/** Saves a password-protected copy next to the original; the open document is left as it is. */
@Composable
fun ProtectPdfDialog(
    currentFile: File,
    baseName: String,
    targetDir: File,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ToolDialog(
        title = "Protect with Password",
        confirmLabel = "Save protected copy",
        busy = busy,
        error = error,
        confirmEnabled = password.isNotEmpty(),
        onDismiss = onDismiss,
        onConfirm = {
            error = when {
                password != confirm -> "Passwords don't match"
                ',' in password -> "The password can't contain a comma"
                else -> null
            }
            if (error != null) return@ToolDialog
            busy = true
            scope.launch {
                val out = withContext(Dispatchers.IO) { uniquePdf(targetDir, "$baseName (Protected)") }
                val ok = PdfOperations.protectPdf(context, Uri.fromFile(currentFile), out, password)
                busy = false
                if (ok) {
                    announceSaved(context, listOf(out))
                    onDismiss()
                } else {
                    error = "Couldn't protect this PDF"
                }
            }
        }
    ) {
        Text(
            "A copy that needs this password to open is saved next to the original. There is no way to recover a lost password.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; error = null },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = confirm,
            onValueChange = { confirm = it; error = null },
            label = { Text("Confirm password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private enum class SplitMode(val label: String) {
    ONE_FILE("One file"),
    PER_RANGE("Per range"),
    PER_PAGE("Per page")
}

/** Copies the chosen pages into new PDFs next to the original; the open document is left as it is. */
@Composable
fun SplitPdfDialog(
    currentFile: File,
    pageCount: Int,
    baseName: String,
    targetDir: File,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rangesText by remember { mutableStateOf("1-$pageCount") }
    var mode by remember { mutableStateOf(SplitMode.ONE_FILE) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ToolDialog(
        title = "Split / Extract Pages",
        confirmLabel = "Extract",
        busy = busy,
        error = error,
        confirmEnabled = rangesText.isNotBlank(),
        onDismiss = onDismiss,
        onConfirm = {
            val ranges = PdfOperations.parsePageRanges(rangesText, pageCount)
            if (ranges == null) {
                error = "Use page numbers from 1 to $pageCount, like 1-3, 5, 8-"
                return@ToolDialog
            }
            // Each entry becomes one output file: its page list and the label used in the file name.
            val jobs: List<Pair<List<Int>, String>> = when (mode) {
                SplitMode.ONE_FILE -> listOf(ranges.flatten() to "pages ${rangesText.trim().replace(Regex("\\s+"), "")}")
                SplitMode.PER_RANGE -> ranges.map { r ->
                    r.toList() to if (r.first == r.last) "page ${r.first + 1}" else "pages ${r.first + 1}-${r.last + 1}"
                }
                SplitMode.PER_PAGE -> ranges.flatten().distinct().map { listOf(it) to "page ${it + 1}" }
            }
            busy = true
            scope.launch {
                val saved = ArrayList<File>()
                // shortcut: reopens the source for every output file; graft all files from one open document if splitting big PDFs gets slow
                for ((pages, label) in jobs) {
                    val out = withContext(Dispatchers.IO) { uniquePdf(targetDir, "$baseName ($label)") }
                    if (!PdfOperations.organizePages(context, Uri.fromFile(currentFile), pages, emptyMap(), out)) break
                    saved += out
                }
                busy = false
                if (saved.isNotEmpty()) announceSaved(context, saved)
                if (saved.size == jobs.size) onDismiss() else error = "Stopped after ${saved.size} of ${jobs.size} files"
            }
        }
    ) {
        OutlinedTextField(
            value = rangesText,
            onValueChange = { rangesText = it; error = null },
            label = { Text("Pages (1-$pageCount)") },
            placeholder = { Text("1-3, 5, 8-") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SplitMode.entries.forEach { m ->
                FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.label) })
            }
        }
        Text(
            "New files are saved next to the original.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun PageNumbersDialog(
    currentFile: File,
    onApplySuccess: (newFile: File) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var align by remember { mutableStateOf(PageNumberAlign.CENTER) }
    var atTop by remember { mutableStateOf(false) }
    var showTotal by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ToolDialog(
        title = "Add Page Numbers",
        confirmLabel = "Apply",
        busy = busy,
        error = error,
        confirmEnabled = true,
        onDismiss = onDismiss,
        onConfirm = {
            busy = true
            error = null
            scope.launch {
                val out = File(context.cacheDir, "numbered_${System.currentTimeMillis()}.pdf")
                val ok = PdfOperations.addPageNumbers(context, Uri.fromFile(currentFile), out, align, atTop, showTotal)
                busy = false
                if (ok) onApplySuccess(out) else error = "Couldn't add page numbers"
            }
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNumberAlign.entries.forEach { a ->
                FilterChip(
                    selected = align == a,
                    onClick = { align = a },
                    label = { Text(a.name.lowercase().replaceFirstChar { it.uppercase() }) }
                )
            }
        }
        SwitchRow("At the top of the page", atTop) { atTop = it }
        SwitchRow("Show total (1 / 12)", showTotal) { showTotal = it }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/**
 * The PDF's own table of contents, user-bookmarked pages, and annotations in the document.
 * @param outline null while it is still loading
 * @param annotations null while still loading
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfContentsSheet(
    outline: List<PdfOutlineItem>?,
    bookmarkedPages: List<Int>,
    annotations: List<PdfAnnotationEntry>? = null,
    onJump: (pageIndex: Int) -> Unit,
    onRemoveBookmark: (pageIndex: Int) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            item { SectionTitle("Contents") }
            when {
                outline == null -> item { SectionNote("Loading…") }
                outline.isEmpty() -> item { SectionNote("This PDF has no table of contents.") }
                else -> items(outline) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = entry.pageIndex >= 0) { onJump(entry.pageIndex) }
                            .padding(start = (24 + entry.level.coerceAtMost(6) * 16).dp, end = 24.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            entry.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (entry.level == 0) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 12.dp)
                        )
                        if (entry.pageIndex >= 0) {
                            Text(
                                "${entry.pageIndex + 1}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item { SectionTitle("Bookmarks") }
            if (bookmarkedPages.isEmpty()) {
                item { SectionNote("No bookmarks yet. Use Bookmark Page in the menu to add one.") }
            } else {
                items(bookmarkedPages) { page ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onJump(page) }
                            .padding(start = 24.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Page ${page + 1}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onRemoveBookmark(page) }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove bookmark")
                        }
                    }
                }
            }

            item { SectionTitle("Annotations") }
            when {
                annotations == null -> item { SectionNote("Loading…") }
                annotations.isEmpty() -> item { SectionNote("No annotations yet.") }
                else -> items(annotations) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = entry.pageIndex >= 0) { onJump(entry.pageIndex) }
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(entry.colorArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.secondary)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.typeLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            if (entry.previewText.isNotBlank()) {
                                Text(
                                    text = entry.previewText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (entry.pageIndex >= 0) {
                            Text(
                                text = "${entry.pageIndex + 1}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun SectionNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
    )
}
