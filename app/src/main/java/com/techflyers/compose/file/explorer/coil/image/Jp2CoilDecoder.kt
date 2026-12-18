package com.techflyers.compose.file.explorer.coil.image

import android.graphics.Bitmap
import android.util.Log
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.Dimension
import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Image
import com.artifex.mupdf.fitz.Pixmap
import com.techflyers.compose.file.explorer.screen.viewer.pdf.core.MuPdfEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "Jp2CoilDecoder"

/**
 * Coil 3 [Decoder] for JPEG 2000 (`.jp2`, `.j2k`, `.jpc`, `.jpx`, or extensionless/renamed)
 * backed by the bundled MuPDF OpenJPEG (`libmupdf_java.so`) codec.
 */
class Jp2CoilDecoder(
    private val source: File,
    private val targetMaxDimension: Int
) : Decoder {

    override suspend fun decode(): DecodeResult? = withContext(Dispatchers.IO) {
        if (!source.isFile || source.length() <= 0L || source.length() > MAX_JP2_BYTES) {
            return@withContext null
        }

        MuPdfEngine.ensureInit()
        var fitzImage: Image? = null
        var pixmap: Pixmap? = null
        var rgbPixmap: Pixmap? = null
        var bmp: Bitmap? = null

        try {
            fitzImage = Image(source.absolutePath)
            pixmap = fitzImage.toPixmap()

            val hasAlpha = pixmap.alpha
            val alreadyDeviceRgb = pixmap.colorSpace === ColorSpace.DeviceRGB &&
                pixmap.numberOfComponents == (if (hasAlpha) 4 else 3)
            rgbPixmap = if (alreadyDeviceRgb) {
                pixmap
            } else {
                pixmap.convertToColorSpace(ColorSpace.DeviceRGB, null, null, 0, hasAlpha)
            }

            val w = rgbPixmap.width
            val h = rgbPixmap.height
            val n = rgbPixmap.numberOfComponents
            val stride = rgbPixmap.stride
            val samples = rgbPixmap.samples
            val totalPixels = w.toLong() * h.toLong()
            val minStride = w.toLong() * n.toLong()
            if (
                w <= 0 || h <= 0 ||
                w > MAX_JP2_DIM || h > MAX_JP2_DIM ||
                totalPixels <= 0L || totalPixels > MAX_JP2_PIXELS ||
                (n != 3 && n != 4) ||
                stride.toLong() < minStride ||
                samples.size.toLong() < h.toLong() * stride.toLong()
            ) {
                return@withContext null
            }

            val pixels = IntArray(totalPixels.toInt())
            if (n == 4) {
                for (y in 0 until h) {
                    val rowOff = y * stride
                    val dstOff = y * w
                    for (x in 0 until w) {
                        val p = rowOff + x * 4
                        val r = samples[p].toInt() and 0xFF
                        val g = samples[p + 1].toInt() and 0xFF
                        val b = samples[p + 2].toInt() and 0xFF
                        val a = samples[p + 3].toInt() and 0xFF
                        pixels[dstOff + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            } else {
                for (y in 0 until h) {
                    val rowOff = y * stride
                    val dstOff = y * w
                    for (x in 0 until w) {
                        val p = rowOff + x * 3
                        val r = samples[p].toInt() and 0xFF
                        val g = samples[p + 1].toInt() and 0xFF
                        val b = samples[p + 2].toInt() and 0xFF
                        pixels[dstOff + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }

            bmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
            val scaled = if (targetMaxDimension > 0 && (w > targetMaxDimension || h > targetMaxDimension)) {
                val scale = targetMaxDimension.toFloat() / max(w, h).toFloat()
                val nw = (w * scale).roundToInt().coerceAtLeast(1)
                val nh = (h * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bmp, nw, nh, true).also {
                    if (it !== bmp) bmp?.recycle()
                    bmp = it
                }
            } else {
                bmp!!
            }

            val result = DecodeResult(
                image = scaled.asImage(),
                isSampled = scaled.width < w || scaled.height < h
            )
            bmp = null
            result
        } catch (t: Throwable) {
            Log.w(TAG, "Failed decoding JP2 image ${source.name}", t)
            null
        } finally {
            bmp?.recycle()
            if (rgbPixmap != null && rgbPixmap !== pixmap) {
                runCatching { rgbPixmap.destroy() }
            }
            runCatching { pixmap?.destroy() }
            runCatching { fitzImage?.destroy() }
        }
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader
        ): Decoder? {
            val directFile = runCatching { result.source.fileOrNull()?.toFile() }.getOrNull()
            val file = directFile ?: runCatching { result.source.file().toFile() }.getOrNull() ?: return null
            if (!file.isFile || file.length() < 12L || file.length() > MAX_JP2_BYTES) return null
            if (!hasJpeg2000Signature(file)) return null

            val reqW = (options.size.width as? Dimension.Pixels)?.px ?: DEFAULT_MAX_DIM
            val reqH = (options.size.height as? Dimension.Pixels)?.px ?: DEFAULT_MAX_DIM
            return Jp2CoilDecoder(file, maxOf(reqW, reqH).coerceIn(256, DEFAULT_MAX_DIM))
        }
    }

    companion object {
        private const val DEFAULT_MAX_DIM = 4096
        private const val MAX_JP2_DIM = 16384
        private const val MAX_JP2_PIXELS = 64L * 1024L * 1024L
        private const val MAX_JP2_BYTES = 64L * 1024L * 1024L

        fun hasJpeg2000Signature(file: File): Boolean = runCatching {
            val hdr = ByteArray(12)
            FileInputStream(file).use { fis ->
                if (fis.read(hdr) < 4) return false
            }
            isJpeg2000Magic(hdr)
        }.getOrDefault(false)

        internal fun isJpeg2000Magic(bytes: ByteArray): Boolean {
            // JP2 ISO BMFF box signature: 00 00 00 0C 6A 50 20 20 0D 0A 87 0A
            if (bytes.size >= 12 &&
                bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() &&
                bytes[2] == 0x00.toByte() && bytes[3] == 0x0C.toByte() &&
                bytes[4] == 0x6A.toByte() && bytes[5] == 0x50.toByte() &&
                bytes[6] == 0x20.toByte() && bytes[7] == 0x20.toByte()
            ) {
                return true
            }
            // J2K / JPC raw codestream SOC + SIZ marker: FF 4F FF 51
            return bytes.size >= 4 &&
                bytes[0] == 0xFF.toByte() && bytes[1] == 0x4F.toByte() &&
                bytes[2] == 0xFF.toByte() && bytes[3] == 0x51.toByte()
        }
    }
}
