package com.techflyers.compose.file.explorer.screen.viewer.image.magick

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.artifex.mupdf.fitz.android.AndroidDrawDevice
import com.techflyers.compose.file.explorer.screen.viewer.pdf.core.MuPdfEngine
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "EpsPreviewExtractor"

/**
 * Extracts embedded raster previews (DOS EPS binary TIFF sections, Adobe EPSI
 * `%%BeginPreview` bitmaps, or PDF-wrapped headers) from `.eps`/`.ps` files when
 * external Ghostscript (`gs`) is not available on Android.
 */
object EpsPreviewExtractor {

    const val UNSUPPORTED_VECTOR_EPS_MESSAGE =
        "Pure vector EPS/PS requires Ghostscript (gs), which is not bundled on Android. " +
            "Save the EPS with an embedded TIFF/EPSI preview or convert it to PDF, SVG, or PNG."

    private val epsExtensions = setOf("eps", "epsf", "epsi", "ept")

    data class DosEpsHeader(
        val psOffset: Long,
        val psLength: Long,
        val wmfOffset: Long,
        val wmfLength: Long,
        val tiffOffset: Long,
        val tiffLength: Long
    ) {
        fun hasValidTiffPreview(fileLength: Long): Boolean =
            tiffLength > 8L &&
                tiffOffset >= 30L &&
                tiffOffset <= fileLength &&
                tiffLength <= fileLength - tiffOffset &&
                tiffLength <= MAX_PREVIEW_BYTES
    }

    data class EpsiRasterPreview(
        val width: Int,
        val height: Int,
        val depth: Int,
        val argbPixels: IntArray
    )

    sealed interface EpsDecodeOutcome {
        data class Success(val frame: MagickDecodedFrame) : EpsDecodeOutcome
        data class UnsupportedPureVector(val message: String) : EpsDecodeOutcome
        data object NotEps : EpsDecodeOutcome
    }

    private const val MAX_PREVIEW_BYTES = 64L * 1024L * 1024L
    private const val MAX_EPSI_DIMENSION = 4096

    fun isEpsExtension(ext: String): Boolean =
        ext.lowercase(Locale.ROOT) in epsExtensions

    fun isEpsFile(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        if (isEpsExtension(file.extension)) return true
        return readPrefix(file, 16).let { prefix ->
            isDosEpsMagic(prefix) || isPostScriptMagic(prefix)
        }
    }

    fun isDosEpsMagic(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0xC5.toByte() &&
            bytes[1] == 0xD0.toByte() &&
            bytes[2] == 0xD3.toByte() &&
            bytes[3] == 0xC6.toByte()

    fun isPostScriptMagic(bytes: ByteArray): Boolean {
        if (bytes.size >= 2 && bytes[0] == 0x25.toByte() && bytes[1] == 0x21.toByte()) return true
        if (bytes.size >= 3 && bytes[0] == 0x04.toByte() && bytes[1] == 0x25.toByte() && bytes[2] == 0x21.toByte()) {
            return true
        }
        return false
    }

    private fun isPdfMagic(bytes: ByteArray): Boolean =
        bytes.size >= 5 &&
            bytes[0] == 0x25.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x44.toByte() &&
            bytes[3] == 0x46.toByte() &&
            bytes[4] == 0x2D.toByte()

    internal fun parseDosEpsHeader(header: ByteArray): DosEpsHeader? {
        if (header.size < 30 || !isDosEpsMagic(header)) return null
        return DosEpsHeader(
            psOffset = leUInt32(header, 4),
            psLength = leUInt32(header, 8),
            wmfOffset = leUInt32(header, 12),
            wmfLength = leUInt32(header, 16),
            tiffOffset = leUInt32(header, 20),
            tiffLength = leUInt32(header, 24)
        )
    }

    /**
     * Decodes Adobe TN #5002 `%%BeginPreview: <w> <h> <depth> <lines>` ASCII hex previews.
     * In EPSI, 0 = white (255) and max sample = black (0), row-major, MSB-first, byte-padded per row.
     */
    internal fun parseEpsiPreviewPixels(input: InputStream): EpsiRasterPreview? {
        val reader = BufferedReader(InputStreamReader(input, Charsets.ISO_8859_1))
        var width = 0
        var height = 0
        var depth = 0
        var expectedLines = 0
        var inPreview = false
        var linesRead = 0
        val hexNibbles = StringBuilder()

        var lineCount = 0
        while (lineCount < 250_000) {
            val rawLine = reader.readLine() ?: break
            lineCount++
            val trimmed = rawLine.trim()
            if (!inPreview) {
                if (trimmed.startsWith("%%BeginPreview:", ignoreCase = true)) {
                    val parts = trimmed.substringAfter(':').trim().split(Regex("\\s+"))
                    if (parts.size < 3) return null
                    width = parts[0].toIntOrNull() ?: return null
                    height = parts[1].toIntOrNull() ?: return null
                    depth = parts[2].toIntOrNull() ?: return null
                    expectedLines = parts.getOrNull(3)?.toIntOrNull() ?: Int.MAX_VALUE
                    if (width !in 1..MAX_EPSI_DIMENSION || height !in 1..MAX_EPSI_DIMENSION) return null
                    if (depth !in setOf(1, 2, 4, 8)) return null
                    if (width.toLong() * height.toLong() > 16_000_000L) return null
                    inPreview = true
                } else if (lineCount > 256 && !trimmed.startsWith("%")) {
                    // Passed the DSC header/prolog without any preview block.
                    break
                }
            } else {
                if (trimmed.startsWith("%%EndPreview", ignoreCase = true) || linesRead >= expectedLines) {
                    break
                }
                if (!trimmed.startsWith("%")) continue
                linesRead++
                for (ch in trimmed) {
                    if (ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F') {
                        hexNibbles.append(ch)
                    }
                }
            }
        }

        if (!inPreview || width <= 0 || height <= 0 || hexNibbles.length < 2) return null

        val rowBytes = (width * depth + 7) / 8
        val requiredBytes = rowBytes * height
        val rawByteCount = hexNibbles.length / 2
        if (rawByteCount < requiredBytes) return null

        val rawBytes = ByteArray(requiredBytes)
        for (i in 0 until requiredBytes) {
            val hi = hexVal(hexNibbles[i * 2])
            val lo = hexVal(hexNibbles[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            rawBytes[i] = ((hi shl 4) or lo).toByte()
        }

        val pixels = IntArray(width * height)
        val maxSample = (1 shl depth) - 1
        val samplesPerByte = 8 / depth
        val mask = maxSample

        for (y in 0 until height) {
            val rowStart = y * rowBytes
            var x = 0
            for (b in 0 until rowBytes) {
                val byteVal = rawBytes[rowStart + b].toInt() and 0xFF
                for (s in (samplesPerByte - 1) downTo 0) {
                    if (x >= width) break
                    val sample = (byteVal ushr (s * depth)) and mask
                    val gray = 255 - (sample * 255) / maxSample
                    pixels[y * width + x] = (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
                    x++
                }
            }
        }

        return EpsiRasterPreview(width = width, height = height, depth = depth, argbPixels = pixels)
    }

    fun decodeEmbeddedPreview(
        context: Context,
        file: File,
        maxDimension: Int,
        tiffDecoder: ((File, Int) -> MagickDecodedFrame?)? = null
    ): EpsDecodeOutcome {
        if (!file.isFile || file.length() < 4L) return EpsDecodeOutcome.NotEps
        val prefix = readPrefix(file, 32)
        val extIsEps = isEpsExtension(file.extension)
        val dosEps = parseDosEpsHeader(prefix)
        val isPs = dosEps != null || isPostScriptMagic(prefix)

        if (!extIsEps && !isPs) {
            return EpsDecodeOutcome.NotEps
        }

        // 1. PDF-wrapped EPS / Illustrator hybrid file (%PDF-)
        if (isPdfMagic(prefix)) {
            decodePdfPage(file, maxDimension)?.let { return EpsDecodeOutcome.Success(it) }
        }

        // 2. DOS EPS Binary (C5 D0 D3 C6) with embedded TIFF preview
        if (dosEps != null && dosEps.hasValidTiffPreview(file.length())) {
            val tempTiff = File(
                MagickEngine.tempDir(context),
                "eps_preview_${System.nanoTime()}.tif"
            )
            try {
                FileInputStream(file).use { fis ->
                    skipFully(fis, dosEps.tiffOffset)
                    FileOutputStream(tempTiff).use { out ->
                        copyExactBytes(fis, out, dosEps.tiffLength)
                    }
                }
                val fromMagick = tiffDecoder?.invoke(tempTiff, maxDimension)
                if (fromMagick != null) return EpsDecodeOutcome.Success(fromMagick)

                decodeViaBitmapFactory(tempTiff, maxDimension)?.let {
                    return EpsDecodeOutcome.Success(it)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Failed extracting DOS EPS TIFF preview from ${file.name}", t)
            } finally {
                tempTiff.delete()
            }
        }

        // 3. EPSI ASCII raster preview (%%BeginPreview: w h depth lines)
        runCatching {
            FileInputStream(file).use { parseEpsiPreviewPixels(it) }
        }.getOrNull()?.let { epsi ->
            val rawBmp = Bitmap.createBitmap(
                epsi.argbPixels,
                epsi.width,
                epsi.height,
                Bitmap.Config.ARGB_8888
            )
            val finalBmp = scaleDownIfNeeded(rawBmp, maxDimension)
            if (finalBmp !== rawBmp) rawBmp.recycle()
            return EpsDecodeOutcome.Success(
                MagickDecodedFrame(
                    bitmap = finalBmp,
                    originalWidth = epsi.width,
                    originalHeight = epsi.height,
                    frameCount = 1
                )
            )
        }

        // 4. Pure vector PostScript without embedded preview -> explain Ghostscript requirement
        return EpsDecodeOutcome.UnsupportedPureVector(UNSUPPORTED_VECTOR_EPS_MESSAGE)
    }

    private fun decodeViaBitmapFactory(file: File, maxDimension: Int): MagickDecodedFrame? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        val origW = opts.outWidth
        val origH = opts.outHeight
        var sample = 1
        val limit = maxDimension.coerceAtLeast(64)
        while ((origW / (sample * 2)) >= limit || (origH / (sample * 2)) >= limit) {
            sample *= 2
        }
        val decOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, decOpts) ?: return null
        return MagickDecodedFrame(bmp, origW, origH, frameCount = 1)
    }

    private fun decodePdfPage(file: File, maxDimension: Int): MagickDecodedFrame? = runCatching {
        MuPdfEngine.useDocument(file) { doc ->
            val count = doc.countPages()
            if (count <= 0) return@useDocument null
            val page = doc.loadPage(0)
            try {
                val bounds = page.bounds
                val pw = (bounds.x1 - bounds.x0).coerceAtLeast(1f)
                val ph = (bounds.y1 - bounds.y0).coerceAtLeast(1f)
                val targetMax = maxDimension.coerceIn(256, 2048).toFloat()
                val scale = (targetMax / max(pw, ph)).coerceIn(0.25f, 4f)
                val ctm = com.artifex.mupdf.fitz.Matrix(scale)
                val bmp = AndroidDrawDevice.drawPage(page, ctm)
                MagickDecodedFrame(
                    bitmap = bmp,
                    originalWidth = (pw * scale).roundToInt().coerceAtLeast(1),
                    originalHeight = (ph * scale).roundToInt().coerceAtLeast(1),
                    frameCount = count
                )
            } finally {
                page.destroy()
            }
        }
    }.getOrNull()

    private fun scaleDownIfNeeded(bmp: Bitmap, maxDimension: Int): Bitmap {
        if (maxDimension <= 0 || (bmp.width <= maxDimension && bmp.height <= maxDimension)) return bmp
        val ratio = maxDimension.toFloat() / max(bmp.width, bmp.height).toFloat()
        val nw = (bmp.width * ratio).roundToInt().coerceAtLeast(1)
        val nh = (bmp.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, nw, nh, true)
    }

    private fun readPrefix(file: File, len: Int): ByteArray = runCatching {
        val count = minOf(file.length(), len.toLong()).toInt()
        ByteArray(count).also { buf ->
            FileInputStream(file).use { fis ->
                var offset = 0
                while (offset < count) {
                    val r = fis.read(buf, offset, count - offset)
                    if (r <= 0) break
                    offset += r
                }
            }
        }
    }.getOrDefault(ByteArray(0))

    private fun leUInt32(b: ByteArray, offset: Int): Long =
        ((b[offset].toLong() and 0xFFL)) or
            ((b[offset + 1].toLong() and 0xFFL) shl 8) or
            ((b[offset + 2].toLong() and 0xFFL) shl 16) or
            ((b[offset + 3].toLong() and 0xFFL) shl 24)

    private fun hexVal(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> -1
    }

    private fun skipFully(input: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val buf = ByteArray(8192)
        while (remaining > 0L) {
            val n = input.read(buf, 0, minOf(remaining, buf.size.toLong()).toInt())
            if (n <= 0) break
            remaining -= n
        }
    }

    private fun copyExactBytes(input: InputStream, output: FileOutputStream, length: Long) {
        var remaining = length
        val buf = ByteArray(8192)
        while (remaining > 0L) {
            val n = input.read(buf, 0, minOf(remaining, buf.size.toLong()).toInt())
            if (n <= 0) break
            output.write(buf, 0, n)
            remaining -= n
        }
        output.flush()
    }
}
