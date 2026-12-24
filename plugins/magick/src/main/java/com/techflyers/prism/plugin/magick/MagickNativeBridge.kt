package com.techflyers.prism.plugin.magick

import android.graphics.Bitmap

internal object MagickNativeBridge {

    const val OP_CROP = 1
    const val OP_ROTATE = 2
    const val OP_FLIP_H = 3
    const val OP_FLIP_V = 4
    const val OP_RESIZE = 5
    const val OP_ADJUST = 6
    const val OP_FILTER = 7
    const val OP_DRAW = 8

    @JvmStatic
    fun createArgbBitmap(width: Int, height: Int): Bitmap? {
        if (width <= 0 || height <= 0) return null
        return runCatching {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }

    @JvmStatic
    external fun nativeIsStaticLinked(): Boolean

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
