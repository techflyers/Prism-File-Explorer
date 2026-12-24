package com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * FLOSS [OcrEngine] implementation powered by Tesseract4Android (`4.9.0`).
 *
 * Used exclusively in the `fdroid` flavor so zero proprietary Google ML Kit code is
 * compiled or packaged into F-Droid builds.
 */
class TesseractOcrEngine(private val context: Context) : OcrEngine {

    private val mutex = Mutex()
    private var api: TessBaseAPI? = null
    private var initAttemptedAndFailed = false
    private var closed = false

    private suspend fun getApi(): TessBaseAPI? {
        if (closed || initAttemptedAndFailed) return null
        api?.let { return it }
        val baseDir = TessDataManager.ensureEngDataDir(context)
        if (baseDir == null) {
            initAttemptedAndFailed = true
            return null
        }
        return try {
            val instance = TessBaseAPI()
            if (!instance.init(baseDir.absolutePath, TessDataManager.DEFAULT_LANGUAGE)) {
                instance.recycle()
                initAttemptedAndFailed = true
                null
            } else {
                instance.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                api = instance
                instance
            }
        } catch (_: Throwable) {
            initAttemptedAndFailed = true
            null
        }
    }

    override suspend fun extractTextFromImage(imageFile: File): String =
        withContext(Dispatchers.IO) {
            val bitmap = decodeImageForOcr(context, imageFile) ?: return@withContext ""
            try {
                mutex.withLock {
                    val tess = getApi() ?: return@withLock ""
                    try {
                        tess.setImage(bitmap)
                        tess.utF8Text.orEmpty()
                    } finally {
                        tess.clear()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                ""
            } finally {
                bitmap.recycle()
            }
        }

    override suspend fun extractTextFromPdf(pdfFile: File): String =
        withContext(Dispatchers.IO) {
            val sb = StringBuilder()
            try {
                ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        for (i in 0 until renderer.pageCount) {
                            try {
                                renderer.openPage(i).use { sb.append(recognizePage(it)) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                // Skip pages that fail to render
                            }
                            sb.append('\u000C')
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Return text collected before error
            }
            sb.toString()
        }

    override suspend fun recognizePage(page: PdfRenderer.Page): String =
        withContext(Dispatchers.IO) {
            val bitmap = renderPageBitmap(page)
            try {
                mutex.withLock {
                    val tess = getApi() ?: return@withLock ""
                    try {
                        tess.setImage(bitmap)
                        tess.utF8Text.orEmpty()
                    } finally {
                        tess.clear()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                ""
            } finally {
                bitmap.recycle()
            }
        }

    override suspend fun recognizePageBlocks(page: PdfRenderer.Page): List<String> =
        withContext(Dispatchers.IO) {
            val bitmap = renderPageBitmap(page)
            try {
                mutex.withLock {
                    val tess = getApi() ?: return@withLock emptyList()
                    try {
                        tess.setImage(bitmap)
                        // Trigger layout analysis + recognition before reading ResultIterator.
                        val fallbackText = tess.utF8Text.orEmpty()
                        val iterator = tess.resultIterator
                        if (iterator == null) {
                            return@withLock fallbackText.takeIf { it.isNotBlank() }?.let(::listOf)
                                ?: emptyList()
                        }
                        try {
                            val blocks = ArrayList<Pair<Int, String>>()
                            val level = TessBaseAPI.PageIteratorLevel.RIL_PARA
                            iterator.begin()
                            do {
                                val text = iterator.getUTF8Text(level)
                                    ?.replace(Regex("\\s+"), " ")
                                    ?.trim()
                                    .orEmpty()
                                if (text.isNotEmpty()) {
                                    val top = iterator.getBoundingRect(level)?.top ?: 0
                                    blocks.add(top to text)
                                }
                            } while (iterator.next(level))
                            blocks.sortedBy { it.first }.map { it.second }
                        } finally {
                            iterator.delete()
                        }
                    } finally {
                        tess.clear()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            } finally {
                bitmap.recycle()
            }
        }

    override fun close() {
        closed = true
        val current = api
        api = null
        try {
            current?.recycle()
        } catch (_: Throwable) {
        }
    }

    private fun renderPageBitmap(page: PdfRenderer.Page): Bitmap {
        val bitmap = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bitmap
    }
}
