package com.techflyers.compose.file.explorer.screen.viewer.image.magick

import android.graphics.Bitmap

/**
 * Low-level JNI bridge (`libprism_magick.so`) that dynamically resolves `libmagickwand-7.so`
 * and `libmagickcore-7.so` symbols at runtime after [com.techflyers.compose.file.explorer.engine.DynamicNativeLoader]
 * loads the on-demand ImageMagick shared libraries.
 */
internal object MagickNativeBridge {

    const val OP_CROP = 1
    const val OP_ROTATE = 2
    const val OP_FLIP_H = 3
    const val OP_FLIP_V = 4
    const val OP_RESIZE = 5
    const val OP_ADJUST = 6
    const val OP_FILTER = 7
    const val OP_DRAW = 8

    const val FILTER_ORIGINAL = 0
    const val FILTER_SEPIA = 1
    const val FILTER_GRAYSCALE = 2
    const val FILTER_INVERT = 3
    const val FILTER_WARM = 4
    const val FILTER_COOL = 5
    const val FILTER_VINTAGE = 6
    const val FILTER_AUTO_LEVEL = 7
    const val FILTER_AUTO_GAMMA = 8
    const val FILTER_NORMALIZE = 9
    const val FILTER_EQUALIZE = 10
    const val FILTER_SHARPEN = 11
    const val FILTER_BLUR = 12
    const val FILTER_OIL_PAINT = 13
    const val FILTER_CHARCOAL = 14
    const val FILTER_SKETCH = 15
    const val FILTER_EMBOSS = 16
    const val FILTER_EDGE = 17
    const val FILTER_VIGNETTE = 18
    const val FILTER_SWIRL = 19
    const val FILTER_SOLARIZE = 20
    const val FILTER_POSTERIZE = 21

    @JvmStatic
    fun createArgbBitmap(width: Int, height: Int): Bitmap? {
        if (width <= 0 || height <= 0) return null
        return runCatching {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }

    @JvmStatic
    external fun nativeInit(
        wandPath: String,
        corePath: String,
        tmpDir: String,
        configDir: String
    ): String?

    @JvmStatic
    external fun nativePing(filePath: String): String

    @JvmStatic
    external fun nativeGetLastError(): String?

    @JvmStatic
    external fun nativeDecodeToBitmap(
        filePath: String,
        maxDimension: Int,
        frameIndex: Int,
        outMeta: IntArray?,
        allowBlobFallback: Boolean
    ): Bitmap?

    @JvmStatic
    external fun nativeEncodeFromBitmap(
        bitmap: Bitmap,
        destPath: String,
        formatHint: String?,
        quality: Int,
        stripMetadata: Boolean
    ): String?

    @JvmStatic
    external fun nativeConvertFile(
        srcPath: String,
        destPath: String,
        targetFormat: String?,
        quality: Int,
        maxDimension: Int,
        stripMetadata: Boolean
    ): String?

    @JvmStatic
    external fun nativeApplyOperation(
        srcBitmap: Bitmap,
        opCode: Int,
        arg1: Double,
        arg2: Double,
        arg3: Double,
        arg4: Double
    ): Bitmap?

    @JvmStatic
    external fun nativeDrawStrokes(
        srcBitmap: Bitmap,
        pathCounts: IntArray,
        pointsXY: FloatArray,
        colorsArgb: IntArray,
        strokeWidths: FloatArray
    ): Bitmap?
}
