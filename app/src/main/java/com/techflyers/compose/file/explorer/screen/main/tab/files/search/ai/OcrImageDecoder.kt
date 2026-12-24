package com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.toBitmap
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickEngine
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * Decodes any supported image format into an upright, white-backed `ARGB_8888` [Bitmap]
 * suitable for OCR (ML Kit or Tesseract).
 *
 * Uses downsampled [BitmapFactory] first (with EXIF rotation applied), then falls back to
 * Prism's [SingletonImageLoader] (SVG, JXL, AVIF, HEIC/HEIF, GIF, WebP, and ImageMagick)
 * and finally direct [MagickEngine] decode when installed.
 */
internal suspend fun decodeImageForOcr(
    context: Context,
    imageFile: File,
    maxDimension: Int = 2400
): Bitmap? {
    val fast = decodeViaBitmapFactory(imageFile, maxDimension)
    if (fast != null) return normalizeForOcr(fast, recycleSource = true)

    try {
        val request = ImageRequest.Builder(context)
            .data(imageFile)
            .size(maxDimension, maxDimension)
            .scale(Scale.FIT)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        val result = SingletonImageLoader.get(context).execute(request)
        if (result is SuccessResult) {
            return normalizeForOcr(result.image.toBitmap(), recycleSource = false)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("OcrImageDecoder", "Coil decode failed for ${imageFile.name}", e)
    }

    if (MagickEngine.isEngineAvailable(context)) {
        try {
            val frame = MagickEngine.decodeToBitmap(
                context = context,
                uri = Uri.fromFile(imageFile),
                explicitPath = imageFile.absolutePath,
                maxDimension = maxDimension
            )
            if (frame != null) return normalizeForOcr(frame.bitmap, recycleSource = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("OcrImageDecoder", "Magick decode failed for ${imageFile.name}", e)
        }
    }
    return null
}

private fun decodeViaBitmapFactory(file: File, maxDimension: Int): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return null

        var sampleSize = 1
        while (maxOf(width / sampleSize, height / sampleSize) > maxDimension) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        applyExifOrientation(file, raw)
    } catch (_: OutOfMemoryError) {
        null
    } catch (_: Exception) {
        null
    }
}

private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
    val orientation = runCatching {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.preScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.preScale(-1f, 1f)
        }
        else -> return bitmap
    }
    return try {
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        rotated
    } catch (_: Exception) {
        bitmap
    }
}

private fun normalizeForOcr(source: Bitmap, recycleSource: Boolean): Bitmap {
    if (!source.hasAlpha() && source.config == Bitmap.Config.ARGB_8888) {
        return source
    }
    val swSource = if (source.config == Bitmap.Config.HARDWARE) {
        source.copy(Bitmap.Config.ARGB_8888, false)
    } else {
        source
    }
    val out = Bitmap.createBitmap(swSource.width, swSource.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(Color.WHITE)
    canvas.drawBitmap(swSource, 0f, 0f, null)
    if (swSource !== source) swSource.recycle()
    if (recycleSource && out !== source) source.recycle()
    return out
}
