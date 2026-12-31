package com.techflyers.compose.file.explorer.screen.viewer.video.editor.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ExportConfig
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.VideoClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/**
 * Ultra-compact (~5 KB DEX) pure-Kotlin Animated GIF89a LZW encoder.
 * Zero external libraries or native .so dependencies.
 */
object GifExporter {

    private const val LZW_MIN_CODE_SIZE = 8

    suspend fun exportToGif(
        context: Context,
        clips: List<VideoClip>,
        config: ExportConfig,
        outputFile: File,
        onProgress: (Int) -> Unit
    ) = withContext(Dispatchers.IO) {
        if (clips.isEmpty()) error("No clips to export")

        val fps = config.gifFps.coerceIn(5, 20)
        val delayCs = (100f / fps).roundToInt().coerceAtLeast(5) // centiseconds
        val maxWidth = config.gifMaxWidth.coerceIn(200, 640)

        // Determine output dimensions from first clip
        val firstClip = clips.first()
        val srcW = firstClip.width.coerceAtLeast(16)
        val srcH = firstClip.height.coerceAtLeast(16)
        val rotated = (firstClip.rotationDegrees % 180) != 0
        val effW = if (rotated) srcH else srcW
        val effH = if (rotated) srcW else srcH
        val cropW = (effW * firstClip.cropBounds.width).roundToInt().coerceAtLeast(16)
        val cropH = (effH * firstClip.cropBounds.height).roundToInt().coerceAtLeast(16)
        val scale = (maxWidth.toFloat() / cropW.toFloat()).coerceAtMost(1f)
        val outW = ((cropW * scale).roundToInt() / 2 * 2).coerceAtLeast(16)
        val outH = ((cropH * scale).roundToInt() / 2 * 2).coerceAtLeast(16)

        val totalEffectiveMs = clips.sumOf { it.effectiveDurationMs }.coerceAtLeast(100L)
        val stepMs = (1000L / fps).coerceAtLeast(50L)
        val totalFrames = ((totalEffectiveMs / stepMs).toInt()).coerceIn(1, 300) // cap at 300 frames for fast export

        BufferedOutputStream(FileOutputStream(outputFile), 65536).use { out ->
            writeGifHeader(out, outW, outH)
            writeGlobalColorTable(out)
            writeNetscapeLoopExtension(out)

            val pixels = IntArray(outW * outH)
            val indexed = ByteArray(outW * outH)
            val canvasBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(canvasBitmap)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)

            var frameIndex = 0
            for (clip in clips) {
                coroutineContext.ensureActive()
                val retriever = MediaMetadataRetriever()
                try {
                    if (!clip.isImage) {
                        if (!clip.filePath.isNullOrBlank() && File(clip.filePath).exists()) {
                            retriever.setDataSource(clip.filePath)
                        } else {
                            retriever.setDataSource(context, clip.uri)
                        }
                    }

                    val clipSteps = ((clip.effectiveDurationMs / stepMs).toInt()).coerceAtLeast(1)
                    for (s in 0 until clipSteps) {
                        if (frameIndex >= totalFrames) break
                        coroutineContext.ensureActive()

                        val sourceTimeMs = clip.trimStartMs + (s * stepMs * clip.speed).toLong()
                        val rawFrame: Bitmap? = if (clip.isImage) {
                            clip.filePath?.let { android.graphics.BitmapFactory.decodeFile(it) }
                        } else {
                            retriever.getFrameAtTime(
                                sourceTimeMs.coerceIn(clip.trimStartMs, clip.trimEndMs) * 1000L,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                            )
                        }

                        if (rawFrame != null) {
                            drawTransformedFrame(rawFrame, clip, canvas, outW, outH, paint)
                            if (!clip.isImage) rawFrame.recycle()
                            canvasBitmap.getPixels(pixels, 0, outW, 0, 0, outW, outH)
                            quantizeToPalette(pixels, indexed)
                            writeGraphicControlExtension(out, delayCs)
                            writeImageDescriptor(out, outW, outH)
                            writeLzwImageData(out, indexed)
                        }

                        frameIndex++
                        onProgress(((frameIndex * 100) / totalFrames).coerceIn(1, 99))
                    }
                } finally {
                    runCatching { retriever.release() }
                }
            }

            canvasBitmap.recycle()
            out.write(0x3B) // GIF Trailer
            out.flush()
        }
        com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.notifyFileMutated(outputFile)
        onProgress(100)
    }

    private fun drawTransformedFrame(
        src: Bitmap,
        clip: VideoClip,
        canvas: Canvas,
        outW: Int,
        outH: Int,
        paint: Paint
    ) {
        canvas.drawColor(Color.BLACK)
        val matrix = Matrix()
        val cx = src.width / 2f
        val cy = src.height / 2f
        matrix.postTranslate(-cx, -cy)
        if (clip.flipHorizontal || clip.flipVertical) {
            matrix.postScale(if (clip.flipHorizontal) -1f else 1f, if (clip.flipVertical) -1f else 1f)
        }
        val totalRot = clip.rotationDegrees + clip.straightenDegrees
        if (totalRot != 0f) {
            matrix.postRotate(totalRot)
        }
        val rotated = (clip.rotationDegrees % 180) != 0
        val effW = if (rotated) src.height.toFloat() else src.width.toFloat()
        val effH = if (rotated) src.width.toFloat() else src.height.toFloat()
        val scale = maxOf(outW / (effW * clip.cropBounds.width), outH / (effH * clip.cropBounds.height))
        matrix.postScale(scale, scale)
        matrix.postTranslate(outW / 2f, outH / 2f)
        canvas.drawBitmap(src, matrix, paint)
    }

    /**
     * 256-color fixed palette: 6x6x6 RGB color cube (216 colors) + 40-step grayscale ramp.
     * Fast O(1) per-pixel quantization with zero clustering latency.
     */
    private fun writeGlobalColorTable(out: OutputStream) {
        // 216 RGB cube colors (indices 0..215)
        for (r in 0..5) {
            for (g in 0..5) {
                for (b in 0..5) {
                    out.write(r * 51)
                    out.write(g * 51)
                    out.write(b * 51)
                }
            }
        }
        // 40 grayscale shades (indices 216..255)
        for (i in 0 until 40) {
            val v = (i * 255) / 39
            out.write(v)
            out.write(v)
            out.write(v)
        }
    }

    private fun quantizeToPalette(pixels: IntArray, outIndices: ByteArray) {
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val maxC = maxOf(r, maxOf(g, b))
            val minC = minOf(r, minOf(g, b))
            outIndices[i] = if (maxC - minC < 14) {
                val gray = (r * 77 + g * 150 + b * 29) shr 8
                (216 + (gray * 39) / 255).toByte()
            } else {
                val ri = (r * 5 + 127) / 255
                val gi = (g * 5 + 127) / 255
                val bi = (b * 5 + 127) / 255
                (ri * 36 + gi * 6 + bi).toByte()
            }
        }
    }

    private fun writeGifHeader(out: OutputStream, w: Int, h: Int) {
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeShortLE(out, w)
        writeShortLE(out, h)
        out.write(0xF7) // Global Color Table flag=1, color res=7, sort=0, size=7 (256 colors)
        out.write(0x00) // Background color index
        out.write(0x00) // Pixel aspect ratio
    }

    private fun writeNetscapeLoopExtension(out: OutputStream) {
        out.write(0x21)
        out.write(0xFF)
        out.write(11)
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(3)
        out.write(1)
        writeShortLE(out, 0) // Loop forever
        out.write(0)
    }

    private fun writeGraphicControlExtension(out: OutputStream, delayCs: Int) {
        out.write(0x21)
        out.write(0xF9)
        out.write(4)
        out.write(0x04) // Disposal = do not dispose
        writeShortLE(out, delayCs)
        out.write(0x00) // Transparent color index (unused)
        out.write(0x00)
    }

    private fun writeImageDescriptor(out: OutputStream, w: Int, h: Int) {
        out.write(0x2C)
        writeShortLE(out, 0)
        writeShortLE(out, 0)
        writeShortLE(out, w)
        writeShortLE(out, h)
        out.write(0x00) // No local color table
    }

    private fun writeLzwImageData(out: OutputStream, indices: ByteArray) {
        out.write(LZW_MIN_CODE_SIZE)
        val clearCode = 1 shl LZW_MIN_CODE_SIZE
        val eoiCode = clearCode + 1

        val bitStream = BitSubBlockWriter(out)
        val tableSize = 5003 // prime hash table size
        val hashKeys = IntArray(tableSize) { -1 }
        val hashCodes = IntArray(tableSize)

        var codeSize = LZW_MIN_CODE_SIZE + 1
        var nextCode = eoiCode + 1
        var maxCodeForSize = (1 shl codeSize) - 1

        fun resetTable() {
            hashKeys.fill(-1)
            codeSize = LZW_MIN_CODE_SIZE + 1
            nextCode = eoiCode + 1
            maxCodeForSize = (1 shl codeSize) - 1
        }

        bitStream.writeCode(clearCode, codeSize)
        if (indices.isEmpty()) {
            bitStream.writeCode(eoiCode, codeSize)
            bitStream.finish()
            return
        }

        var prefix = indices[0].toInt() and 0xFF
        for (i in 1 until indices.size) {
            val k = indices[i].toInt() and 0xFF
            val key = (prefix shl 8) or k
            var slot = (key * 2654435761L).toInt().ushr(1) % tableSize
            var found = -1
            while (hashKeys[slot] != -1) {
                if (hashKeys[slot] == key) {
                    found = hashCodes[slot]
                    break
                }
                slot++
                if (slot >= tableSize) slot = 0
            }

            if (found != -1) {
                prefix = found
            } else {
                bitStream.writeCode(prefix, codeSize)
                if (nextCode < 4096) {
                    hashKeys[slot] = key
                    hashCodes[slot] = nextCode++
                    if (nextCode > maxCodeForSize + 1 && codeSize < 12) {
                        codeSize++
                        maxCodeForSize = (1 shl codeSize) - 1
                    }
                } else {
                    bitStream.writeCode(clearCode, codeSize)
                    resetTable()
                }
                prefix = k
            }
        }

        bitStream.writeCode(prefix, codeSize)
        bitStream.writeCode(eoiCode, codeSize)
        bitStream.finish()
    }

    private fun writeShortLE(out: OutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
    }

    private class BitSubBlockWriter(private val out: OutputStream) {
        private val block = ByteArrayOutputStream(256)
        private var bitBuf = 0
        private var bitCount = 0

        fun writeCode(code: Int, size: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += size
            while (bitCount >= 8) {
                block.write(bitBuf and 0xFF)
                bitBuf = bitBuf ushr 8
                bitCount -= 8
                if (block.size() == 255) flushBlock()
            }
        }

        fun finish() {
            if (bitCount > 0) {
                block.write(bitBuf and 0xFF)
            }
            if (block.size() > 0) flushBlock()
            out.write(0x00) // Block terminator
        }

        private fun flushBlock() {
            val bytes = block.toByteArray()
            out.write(bytes.size)
            out.write(bytes)
            block.reset()
        }
    }
}
