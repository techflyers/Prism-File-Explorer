package com.techflyers.compose.file.explorer.screen.viewer.document.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.RenderParams
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import java.io.File

/**
 * Read-only PDF jobs through Android's own PDF engine (pdfium, `android.graphics.pdf`), which is much
 * faster and lighter than loading the whole document into MuPDF. Its text, search and password APIs
 * exist from API 35; below that every function returns null and callers fall back to MuPDF.
 * Writing jobs (annotate, watermark, merge, organize) use MuPDF.
 */
object PlatformPdf {

    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

    /** All page text, with a form feed between pages; null if unsupported or unreadable. */
    fun text(file: File): String? {
        if (!supported) return null
        return read({ ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) }) { renderer ->
            (0 until renderer.pageCount).joinToString("\u000C") { index ->
                renderer.openPage(index).use { page -> page.textContents.joinToString("\n") { it.text } }
            }
        }
    }

    /** true if the document can't be opened without a password, false if it can, null if unknown. */
    fun needsPassword(context: Context, uri: Uri): Boolean? {
        if (!supported) return null
        return try {
            open(context, uri, null) { false }
        } catch (_: SecurityException) {
            true
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Writes an unprotected copy of the document to [output].
     * @return false if unsupported, the password is wrong, or pdfium can't handle the encryption: let MuPDF try
     */
    fun removePassword(context: Context, uri: Uri, password: String, output: File): Boolean {
        if (!supported) return false
        return try {
            open(context, uri, password) { renderer ->
                ParcelFileDescriptor.open(
                    output,
                    ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
                ).use { renderer.write(it, true) }
                true
            }
        } catch (_: Exception) {
            output.delete()
            false
        }
    }

    /** Case-insensitive matches over the first [pageCount] pages, as page fractions; null if unsupported or unreadable. */
    fun search(context: Context, uri: Uri, query: String, pageCount: Int): List<PdfSearchMatch>? {
        if (!supported) return null
        return read({ context.contentResolver.openFileDescriptor(uri, "r") }) { renderer ->
            buildList {
                for (index in 0 until minOf(renderer.pageCount, pageCount)) {
                    renderer.openPage(index).use { page ->
                        val w = page.width.toFloat()
                        val h = page.height.toFloat()
                        if (w <= 0f || h <= 0f) return@use
                        page.searchText(query).forEach { match ->
                            match.bounds.forEach { r ->
                                add(PdfSearchMatch(index, r.left / w, r.top / h, r.right / w, r.bottom / h))
                            }
                        }
                    }
                }
            }
        }
    }

    /** Renders [page] into [bitmap], enabling annotation flags on Android 15+. */
    fun renderPageBitmap(page: PdfRenderer.Page, bitmap: Bitmap, matrix: Matrix? = null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val params = RenderParams.Builder(RenderParams.RENDER_MODE_FOR_DISPLAY)
                .setRenderFlags(
                    RenderParams.FLAG_RENDER_HIGHLIGHT_ANNOTATIONS or
                        RenderParams.FLAG_RENDER_TEXT_ANNOTATIONS
                )
                .build()
            page.render(bitmap, null, matrix, params)
        } else {
            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    private fun <T> read(fd: () -> ParcelFileDescriptor?, block: (PdfRenderer) -> T): T? =
        runCatching { fd()?.use { pfd -> PdfRenderer(pfd).use(block) } }.getOrNull()

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun <T> open(context: Context, uri: Uri, password: String?, block: (PdfRenderer) -> T): T {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: error("Unable to read PDF")
        return pfd.use {
            val params = LoadParams.Builder().apply { password?.let { setPassword(it) } }.build()
            PdfRenderer(it, params).use(block)
        }
    }
}
