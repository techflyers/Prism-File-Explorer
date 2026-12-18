package com.techflyers.compose.file.explorer.screen.viewer.image.magick

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.Locale

internal object MagickSandboxContract {
    const val TX_PING = IBinder.FIRST_CALL_TRANSACTION
    const val TX_DECODE = IBinder.FIRST_CALL_TRANSACTION + 1
    const val TX_CONVERT = IBinder.FIRST_CALL_TRANSACTION + 2
    const val TX_GET_PID = IBinder.FIRST_CALL_TRANSACTION + 3
}

/**
 * Isolated background worker process (`android:process=":magick"`) that hosts native
 * ImageMagick calls (`libmagickcore-7.so`, `libmagickwand-7.so`, `libprism_magick.so`).
 *
 * If a malformed or fuzzed image triggers a native SIGSEGV/SIGABRT or OOM inside any
 * ImageMagick coder, only this worker process terminates; the UI process remains alive
 * and surfaces a clean error dialog instead of crashing the app.
 */
class MagickSandboxService : Service() {

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            return when (code) {
                MagickSandboxContract.TX_PING -> {
                    handlePing(data, reply)
                    true
                }
                MagickSandboxContract.TX_DECODE -> {
                    handleDecode(data, reply)
                    true
                }
                MagickSandboxContract.TX_CONVERT -> {
                    handleConvert(data, reply)
                    true
                }
                MagickSandboxContract.TX_GET_PID -> {
                    reply?.writeInt(android.os.Process.myPid())
                    true
                }
                else -> super.onTransact(code, data, reply, flags)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun handlePing(data: Parcel, reply: Parcel?) {
        val path = data.readString().orEmpty()
        try {
            val meta = if (path.isNotEmpty()) {
                MagickEngine.pingFileInProcess(applicationContext, File(path))
            } else {
                null
            }
            if (meta != null) {
                reply?.writeInt(1)
                reply?.writeInt(meta.width)
                reply?.writeInt(meta.height)
                reply?.writeInt(meta.frameCount)
                reply?.writeInt(meta.depth)
                reply?.writeString(meta.format)
                reply?.writeString(meta.colorspace)
                reply?.writeString(null)
            } else {
                reply?.writeInt(0)
                reply?.writeString(MagickEngine.lastErrorFor(explicitPath = path))
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Sandbox ping failed", t)
            reply?.writeInt(0)
            reply?.writeString(t.message ?: t.javaClass.simpleName)
        }
    }

    private fun handleDecode(data: Parcel, reply: Parcel?) {
        val path = data.readString().orEmpty()
        val maxDimension = data.readInt()
        val frameIndex = data.readInt()
        val allowBlobFallback = data.readInt() != 0
        val outPfd = ParcelFileDescriptor.CREATOR.createFromParcel(data)

        var frameBitmap: Bitmap? = null
        var argbBitmap: Bitmap? = null
        try {
            outPfd.use { pfd ->
                if (path.isEmpty()) {
                    reply?.writeInt(0)
                    reply?.writeString("Missing image path")
                    return
                }
                val frame = MagickEngine.decodeFileInProcess(
                    context = applicationContext,
                    file = File(path),
                    maxDimension = maxDimension,
                    frameIndex = frameIndex,
                    allowBlobFallback = allowBlobFallback
                )
                if (frame == null) {
                    reply?.writeInt(0)
                    reply?.writeString(MagickEngine.lastErrorFor(explicitPath = path))
                    return
                }

                frameBitmap = frame.bitmap
                val argb = if (frame.bitmap.config == Bitmap.Config.ARGB_8888) {
                    frame.bitmap
                } else {
                    frame.bitmap.copy(Bitmap.Config.ARGB_8888, false)
                }
                if (argb == null) {
                    reply?.writeInt(0)
                    reply?.writeString("Failed to prepare ARGB pixel buffer")
                    return
                }
                argbBitmap = argb

                val byteCount = argb.byteCount
                if (byteCount <= 0 || byteCount > MAX_IPC_PIXEL_BYTES) {
                    reply?.writeInt(0)
                    reply?.writeString("Decoded image exceeds buffer safety limit")
                    return
                }

                val buffer = ByteBuffer.allocateDirect(byteCount)
                argb.copyPixelsToBuffer(buffer)
                buffer.flip()

                FileOutputStream(pfd.fileDescriptor).channel.use { ch ->
                    while (buffer.hasRemaining()) {
                        ch.write(buffer)
                    }
                }

                reply?.writeInt(1)
                reply?.writeInt(argb.width)
                reply?.writeInt(argb.height)
                reply?.writeInt(frame.originalWidth)
                reply?.writeInt(frame.originalHeight)
                reply?.writeInt(frame.frameCount)
                reply?.writeString(null)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Sandbox decode failed", t)
            reply?.writeInt(0)
            reply?.writeString(t.message ?: t.javaClass.simpleName)
        } finally {
            try {
                if (argbBitmap != null && argbBitmap !== frameBitmap) {
                    argbBitmap.recycle()
                }
            } catch (_: Throwable) {
            }
            try {
                frameBitmap?.recycle()
            } catch (_: Throwable) {
            }
        }
    }

    private fun handleConvert(data: Parcel, reply: Parcel?) {
        val srcPath = data.readString().orEmpty()
        val dstPath = data.readString().orEmpty()
        val targetFormat = data.readString().orEmpty().uppercase(Locale.ROOT)
        val quality = data.readInt()
        val maxDimension = data.readInt()
        val stripMetadata = data.readInt() != 0
        try {
            val res = MagickEngine.convertFileInProcess(
                context = applicationContext,
                srcFile = File(srcPath),
                destFile = File(dstPath),
                targetFormat = targetFormat,
                quality = quality,
                maxDimension = maxDimension,
                stripMetadata = stripMetadata
            )
            reply?.writeInt(if (res.success) 1 else 0)
            reply?.writeString(res.error)
        } catch (t: Throwable) {
            Log.e(TAG, "Sandbox convert failed", t)
            reply?.writeInt(0)
            reply?.writeString(t.message ?: t.javaClass.simpleName)
        }
    }

    companion object {
        private const val TAG = "MagickSandboxService"
        internal const val MAX_IPC_PIXEL_BYTES = 128 * 1024 * 1024
    }
}
