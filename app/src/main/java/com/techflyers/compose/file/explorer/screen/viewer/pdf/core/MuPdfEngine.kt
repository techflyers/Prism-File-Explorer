package com.techflyers.compose.file.explorer.screen.viewer.pdf.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import com.artifex.mupdf.fitz.Context as FitzContext
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.SeekableInputStream
import com.artifex.mupdf.fitz.SeekableStream
import com.artifex.mupdf.fitz.android.AndroidDrawDevice
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PdfSecurityService
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Shared initialization, safe URI/file loading, and lifecycle helpers for the slim MuPDF Fitz engine.
 * Every native MuPDF handle wraps a C pointer, so callers should prefer [useDocument] / [usePdfDocument]
 * or explicitly call `destroy()` in `finally`.
 */
object MuPdfEngine {

    private val initLock = Any()

    @Volatile
    private var initialized = false

    fun ensureInit() {
        if (initialized) return
        synchronized(initLock) {
            if (!initialized) {
                FitzContext.init()
                initialized = true
            }
        }
    }

    /**
     * Opens a [Document] from [file]. Callers own the returned instance and must call `destroy()`.
     */
    fun openDocument(file: File): Document {
        ensureInit()
        return Document.openDocument(file.absolutePath)
    }

    /**
     * Opens a [Document] from [uri] without loading the entire PDF into JVM heap:
     * uses direct file path for `file://`, a seekable [SeekableInputStream] over a
     * seekable [ParcelFileDescriptor] when available, or a streamed cache file fallback.
     * Callers own the returned instance and must call `destroy()`.
     */
    fun openDocument(context: Context, uri: Uri): Document {
        ensureInit()
        if (uri.scheme == "file") {
            val path = uri.path
            if (!path.isNullOrEmpty()) {
                val file = File(path)
                if (file.exists()) {
                    return Document.openDocument(file.absolutePath)
                }
            }
        }
        val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        if (pfd != null) {
            val isSeekable = runCatching {
                Os.lseek(pfd.fileDescriptor, 0L, OsConstants.SEEK_CUR)
                true
            }.getOrDefault(false)
            if (isSeekable) {
                return runCatching {
                    Document.openDocument(PfdSeekableInputStream(pfd), "application/pdf")
                }.getOrElse { err ->
                    runCatching { pfd.close() }
                    throw err
                }
            }
            runCatching { pfd.close() }
        }
        val cacheDir = File(context.cacheDir, "mupdf_stream").apply { mkdirs() }
        val tempFile = File(cacheDir, "doc_${uri.toString().hashCode().toUInt()}.pdf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempFile).use { output ->
                input.copyTo(output)
            }
        } ?: error("Unable to open PDF stream for $uri")
        return Document.openDocument(tempFile.absolutePath)
    }

    private class PfdSeekableInputStream(
        private val pfd: ParcelFileDescriptor
    ) : SeekableInputStream {
        private val fis = FileInputStream(pfd.fileDescriptor)
        private val channel = fis.channel

        override fun read(buf: ByteArray): Int {
            val read = channel.read(ByteBuffer.wrap(buf))
            return if (read < 0) -1 else read
        }

        override fun seek(offset: Long, whence: Int): Long {
            val target = when (whence) {
                SeekableStream.SEEK_SET -> offset
                SeekableStream.SEEK_CUR -> channel.position() + offset
                SeekableStream.SEEK_END -> channel.size() + offset
                else -> offset
            }.coerceIn(0L, channel.size())
            channel.position(target)
            return target
        }

        override fun position(): Long = channel.position()

        protected fun finalize() {
            runCatching { fis.close() }
            runCatching { pfd.close() }
        }
    }

    /**
     * Opens a [PDFDocument] from [uri]. Throws if the document is not a valid PDF, or is locked and [password] doesn't open it.
     */
    fun openPdfDocument(context: Context, uri: Uri, password: String? = null): PDFDocument {
        val doc = openDocument(context, uri)
        val pdf = doc.asPDF()
        if (pdf == null) {
            try { doc.destroy() } catch (_: Throwable) {}
            error("Document is not a PDF: $uri")
        }
        return unlocked(pdf, password)
    }

    /** Editing and saving a PDF that is still locked writes garbage, so refuse instead. */
    private fun unlocked(pdf: PDFDocument, password: String?): PDFDocument {
        if (pdf.needsPassword() && (password == null || !pdf.authenticatePassword(password))) {
            try { pdf.destroy() } catch (_: Throwable) {}
            throw PdfSecurityService.PasswordRequiredException()
        }
        return pdf
    }

    /**
     * Opens a [PDFDocument] from [file]. Throws if the document is not a valid PDF.
     */
    fun openPdfDocument(file: File): PDFDocument {
        val doc = openDocument(file)
        val pdf = doc.asPDF()
        if (pdf == null) {
            try { doc.destroy() } catch (_: Throwable) {}
            error("Document is not a PDF: ${file.name}")
        }
        return unlocked(pdf, null)
    }

    inline fun <T> useDocument(context: Context, uri: Uri, block: (Document) -> T): T {
        val doc = openDocument(context, uri)
        return try {
            block(doc)
        } finally {
            try { doc.destroy() } catch (_: Throwable) {}
        }
    }

    inline fun <T> useDocument(file: File, block: (Document) -> T): T {
        val doc = openDocument(file)
        return try {
            block(doc)
        } finally {
            try { doc.destroy() } catch (_: Throwable) {}
        }
    }

    inline fun <T> usePdfDocument(context: Context, uri: Uri, password: String? = null, block: (PDFDocument) -> T): T {
        val doc = openPdfDocument(context, uri, password)
        return try {
            block(doc)
        } finally {
            try { doc.destroy() } catch (_: Throwable) {}
        }
    }

    inline fun <T> usePdfDocument(file: File, block: (PDFDocument) -> T): T {
        val doc = openPdfDocument(file)
        return try {
            block(doc)
        } finally {
            try { doc.destroy() } catch (_: Throwable) {}
        }
    }

    /** Renders [pageIndex] of [doc] into an ARGB_8888 [Bitmap] on a white background. */
    fun renderPageBitmap(
        doc: Document,
        pageIndex: Int,
        targetWidth: Int,
        minHeight: Int = 1,
        maxHeight: Int = Int.MAX_VALUE
    ): Bitmap {
        val page = doc.loadPage(pageIndex)
        try {
            val bounds = page.bounds
            val pageW = (bounds.x1 - bounds.x0).coerceAtLeast(1f)
            val pageH = (bounds.y1 - bounds.y0).coerceAtLeast(1f)
            val targetHeight = ((pageH / pageW) * targetWidth).toInt().coerceIn(minHeight, maxHeight)
            val sx = targetWidth.toFloat() / pageW
            val sy = targetHeight.toFloat() / pageH
            val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            val matrix = Matrix(sx, 0f, 0f, sy, -bounds.x0 * sx, -bounds.y0 * sy)
            val device = AndroidDrawDevice(bmp)
            try {
                page.run(device, matrix, null)
            } finally {
                device.destroy()
            }
            return bmp
        } finally {
            page.destroy()
        }
    }

    /**
     * Parses standard PDF date strings such as `D:20250412153045+02'00'` or `D:20250412153045Z`.
     */
    fun parsePdfDate(raw: String?): Date? {
        val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val body = cleaned.removePrefix("D:")
        val digits = buildString {
            for (ch in body) {
                if (ch.isDigit()) append(ch) else break
            }
        }
        if (digits.length < 4) return null
        val padded = digits.padEnd(14, '0').take(14)
        return runCatching {
            val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                val tzStart = digits.length
                val tzSpec = if (tzStart < body.length) body.substring(tzStart) else ""
                timeZone = parsePdfTimeZone(tzSpec)
            }
            fmt.parse(padded)
        }.getOrNull()
    }

    private fun parsePdfTimeZone(tzSpec: String): TimeZone {
        val t = tzSpec.trim()
        if (t.isEmpty() || t.startsWith("Z", ignoreCase = true)) {
            return TimeZone.getTimeZone("UTC")
        }
        val sign = when (t.firstOrNull()) {
            '+', '-' -> t.first()
            else -> return TimeZone.getDefault()
        }
        val nums = t.drop(1).replace("'", "")
        val hours = nums.take(2).padStart(2, '0')
        val mins = nums.drop(2).take(2).padEnd(2, '0')
        return TimeZone.getTimeZone("GMT$sign$hours:$mins")
    }
}
