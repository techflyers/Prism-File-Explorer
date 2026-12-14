package com.techflyers.compose.file.explorer.coil.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.pdfFileType
import com.techflyers.compose.file.explorer.screen.viewer.document.core.PlatformPdf
import com.techflyers.compose.file.explorer.screen.viewer.pdf.core.MuPdfEngine
import java.io.File
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class PdfFileDecoder(val source: File) : Decoder {
    override suspend fun decode(): DecodeResult? {
        val bitmap = renderFirstPage(source) ?: return null
        return DecodeResult(bitmap.asImage(), false)
    }

    companion object {
        private val renderLock = Mutex()

        suspend fun renderFirstPage(source: File, targetWidth: Int = 500): Bitmap? = renderLock.withLock {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                decodeWithPlatformRenderer(source, targetWidth)?.let { return@withLock it }
            }
            runCatching { decodeWithMuPdf(source, targetWidth) }.getOrNull()
                ?: decodeWithPlatformRenderer(source, targetWidth)
        }

        private fun decodeWithPlatformRenderer(source: File, targetWidth: Int): Bitmap? = runCatching {
            ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return null
                    renderer.openPage(0).use { page ->
                        val aspectRatio = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val targetHeight = (targetWidth * aspectRatio).toInt().coerceAtLeast(1)

                        val bitmap = createBitmap(targetWidth, targetHeight)
                        Canvas(bitmap).drawColor(Color.WHITE)
                        PlatformPdf.renderPageBitmap(page, bitmap)
                        bitmap
                    }
                }
            }
        }.getOrNull()

        private fun decodeWithMuPdf(source: File, targetWidth: Int): Bitmap? =
            MuPdfEngine.useDocument(source) { doc ->
                if (doc.countPages() <= 0) return@useDocument null
                MuPdfEngine.renderPageBitmap(doc, 0, targetWidth = targetWidth)
            }
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader
        ): Decoder? {
            val file = runCatching { result.source.file().toFile() }.getOrNull() ?: return null
            if (!file.exists()) return null
            val isPdf = file.extension.lowercase() == pdfFileType ||
                result.mimeType.equals("application/pdf", ignoreCase = true)
            return if (isPdf) PdfFileDecoder(file) else null
        }
    }
}
