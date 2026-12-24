package com.techflyers.compose.file.explorer.screen.viewer.pdf

import android.net.Uri
import com.anggrayudi.storage.extension.toDocumentFile
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.name
import com.techflyers.compose.file.explorer.common.toFormattedDate
import com.techflyers.compose.file.explorer.common.toFormattedSize
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.pdf.misc.PdfMetadata

class PdfViewerInstance(
    override val uri: Uri,
    override val id: String
) : ViewerInstance {

    // ── Metadata ──────────────────────────────────────────────────────────────

    val metadata: PdfMetadata by lazy {
        val fileSize = try {
            globalClass.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
        } catch (e: Exception) {
            0L
        }
        PdfMetadata(
            name = uri.name ?: globalClass.getString(R.string.unknown),
            path = uri.toString(),
            size = fileSize,
            lastModified = uri.toDocumentFile(globalClass)?.lastModified() ?: 0L,
            pages = 0  // PdfViewerFragment handles page count display natively
        )
    }

    fun getInfo(): List<Pair<String, String>> = listOf(
        globalClass.getString(R.string.name) to metadata.name,
        globalClass.getString(R.string.size) to metadata.size.toFormattedSize(),
        globalClass.getString(R.string.path) to metadata.path,
        globalClass.getString(R.string.last_modified) to metadata.lastModified.toFormattedDate()
    )

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onClose() {}
}
