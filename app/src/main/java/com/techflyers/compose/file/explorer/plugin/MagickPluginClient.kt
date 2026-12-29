package com.techflyers.compose.file.explorer.plugin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickDecodedFrame
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickImageMeta
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickOperationResult
import com.techflyers.prism.plugin.api.IMagickService
import com.techflyers.prism.plugin.api.PluginFdTransfer
import com.techflyers.prism.plugin.api.PluginProtocol
import com.techflyers.prism.plugin.api.PluginServiceClient
import com.techflyers.prism.plugin.api.PluginServiceKeys
import com.techflyers.prism.plugin.api.PluginSessionGuard
import com.techflyers.prism.plugin.api.PrismPlugin
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * Host IPC client delegating untrusted ImageMagick operations to the zero-permission
 * `plugins/magick` companion APK strictly via `ParcelFileDescriptor`s.
 *
 * Uses a single process-wide [PluginServiceClient] to avoid leaking executors and to
 * retain crash-fingerprint isolation across calls.
 */
object MagickPluginClient {
    private const val OP_TIMEOUT_MS = 25_000L
    const val BINARY_MISSING_MESSAGE =
        "ImageMagick native coder libraries are not bundled in this plugin build (run plugins/magick/build-native.sh)."

    sealed interface PluginCallResult<out T> {
        data class Handled<T>(val value: T) : PluginCallResult<T>
        data class BinaryMissing(val reason: String) : PluginCallResult<Nothing>
        data class Error(val reason: String) : PluginCallResult<Nothing>
        data object NotInstalled : PluginCallResult<Nothing>
    }

    @Volatile
    private var appContextRef: Context? = null

    private val client = PluginServiceClient(
        plugin = PrismPlugin.MAGICK,
        distribution = HostPluginRegistry.distribution,
        allowDebugSuffix = HostPluginRegistry.allowDebugSuffix,
        trustPolicyProvider = HostPluginRegistry::trustPolicy,
        userApprovedCertsProvider = {
            appContextRef?.let(HostPluginRegistry::loadApprovedCerts).orEmpty()
        },
        metadataReader = { binder ->
            val svc = IMagickService.Stub.asInterface(binder)
                ?: throw IllegalStateException("Null IMagickService binder")
            PluginProtocol.PluginMetadata(
                pluginId = svc.pluginId.orEmpty(),
                protocolVersion = svc.protocolVersion,
                engineVersion = svc.engineVersion.orEmpty(),
                remotePid = svc.pid
            )
        }
    )

    fun isTrustedPluginAvailable(context: Context): Boolean =
        HostPluginRegistry.inspect(context, PrismPlugin.MAGICK) is HostPluginRegistry.PluginInstallState.InstalledTrusted

    fun pingResult(context: Context, file: File): PluginCallResult<MagickImageMeta?> {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        if (!isTrustedPluginAvailable(appCtx)) return PluginCallResult.NotInstalled
        val fp = PluginSessionGuard.ResourceFingerprint(file.name, file.length(), file.lastModified())
        val inPfd = runCatching { PluginFdTransfer.openReadOnly(file) }.getOrElse { t ->
            return PluginCallResult.Error(t.message ?: "Unable to open image for ImageMagick plugin")
        }
        return try {
            val res = client.callGuarded(appCtx, fp, timeoutMs = OP_TIMEOUT_MS) { ready ->
                val svc = IMagickService.Stub.asInterface(ready.binder)
                    ?: throw IllegalStateException("Null IMagickService binder")
                if (!svc.isNativeEngineReady) return@callGuarded null
                svc.ping(inPfd, file.extension)
            }
            val bundle = res.getOrElse { t ->
                return PluginCallResult.Error(t.message ?: "ImageMagick plugin error")
            } ?: return PluginCallResult.BinaryMissing(BINARY_MISSING_MESSAGE)
            if (!bundle.getBoolean(PluginServiceKeys.KEY_OK, false)) {
                val err = bundle.getString(PluginServiceKeys.KEY_ERROR)
                return if (bundle.getBoolean(PluginServiceKeys.KEY_BINARY_MISSING, false)) {
                    PluginCallResult.BinaryMissing(err ?: BINARY_MISSING_MESSAGE)
                } else {
                    if (!err.isNullOrBlank()) {
                        PluginCallResult.Error(err)
                    } else {
                        PluginCallResult.Handled(null)
                    }
                }
            }
            val w = bundle.getInt(PluginServiceKeys.KEY_WIDTH)
            val h = bundle.getInt(PluginServiceKeys.KEY_HEIGHT)
            if (w <= 0 || h <= 0) return PluginCallResult.Handled(null)
            PluginCallResult.Handled(
                MagickImageMeta(
                    width = w,
                    height = h,
                    frameCount = bundle.getInt(PluginServiceKeys.KEY_FRAME_COUNT, 1).coerceAtLeast(1),
                    depth = bundle.getInt(PluginServiceKeys.KEY_DEPTH, 8).coerceAtLeast(1),
                    format = bundle.getString(PluginServiceKeys.KEY_FORMAT).orEmpty(),
                    colorspace = bundle.getString(PluginServiceKeys.KEY_COLORSPACE).orEmpty()
                )
            )
        } finally {
            runCatching { inPfd.close() }
            client.unbind(appCtx, killRemote = false)
        }
    }

    fun decodeResult(
        context: Context,
        file: File,
        maxDimension: Int,
        frameIndex: Int,
        allowBlobFallback: Boolean
    ): PluginCallResult<MagickDecodedFrame?> {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        if (!isTrustedPluginAvailable(appCtx)) return PluginCallResult.NotInstalled
        val fp = PluginSessionGuard.ResourceFingerprint(file.name, file.length(), file.lastModified())
        val rawFile = File(appCtx.cacheDir, "magick_plugin_px_${System.nanoTime()}.rgba")
        val inPfd = runCatching { PluginFdTransfer.openReadOnly(file) }.getOrElse { t ->
            return PluginCallResult.Error(t.message ?: "Unable to open image for ImageMagick plugin")
        }
        val outPfd = runCatching { PluginFdTransfer.openReadWriteTruncate(rawFile) }.getOrElse { t ->
            runCatching { inPfd.close() }
            return PluginCallResult.Error(t.message ?: "Unable to allocate pixel buffer for ImageMagick plugin")
        }
        return try {
            val res = client.callGuarded(appCtx, fp, timeoutMs = OP_TIMEOUT_MS) { ready ->
                val svc = IMagickService.Stub.asInterface(ready.binder)
                    ?: throw IllegalStateException("Null IMagickService binder")
                if (!svc.isNativeEngineReady) return@callGuarded null
                svc.decode(inPfd, file.extension, maxDimension, frameIndex, allowBlobFallback, outPfd)
            }
            val bundle = res.getOrElse { t ->
                return PluginCallResult.Error(t.message ?: "ImageMagick plugin error")
            } ?: return PluginCallResult.BinaryMissing(BINARY_MISSING_MESSAGE)
            if (!bundle.getBoolean(PluginServiceKeys.KEY_OK, false)) {
                val err = bundle.getString(PluginServiceKeys.KEY_ERROR)
                return if (bundle.getBoolean(PluginServiceKeys.KEY_BINARY_MISSING, false)) {
                    PluginCallResult.BinaryMissing(err ?: BINARY_MISSING_MESSAGE)
                } else {
                    PluginCallResult.Error(err ?: "ImageMagick plugin could not decode ${file.name}")
                }
            }
            val w = bundle.getInt(PluginServiceKeys.KEY_WIDTH)
            val h = bundle.getInt(PluginServiceKeys.KEY_HEIGHT)
            val totalBytes = w.toLong() * h.toLong() * 4L
            if (w <= 0 || h <= 0 || totalBytes <= 0L || totalBytes > PluginServiceKeys.MAX_IPC_RGBA_BYTES || rawFile.length() < totalBytes) {
                return PluginCallResult.Error("Invalid pixel buffer returned by ImageMagick plugin")
            }
            val buf = ByteBuffer.allocateDirect(totalBytes.toInt())
            FileInputStream(rawFile).channel.use { ch ->
                while (buf.hasRemaining()) {
                    if (ch.read(buf) < 0) break
                }
            }
            if (buf.hasRemaining()) {
                return PluginCallResult.Error("Incomplete pixel buffer returned by ImageMagick plugin")
            }
            buf.flip()
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                copyPixelsFromBuffer(buf)
            }
            PluginCallResult.Handled(
                MagickDecodedFrame(
                    bitmap = bmp,
                    originalWidth = bundle.getInt(PluginServiceKeys.KEY_ORIG_WIDTH, w).takeIf { it > 0 } ?: w,
                    originalHeight = bundle.getInt(PluginServiceKeys.KEY_ORIG_HEIGHT, h).takeIf { it > 0 } ?: h,
                    frameCount = bundle.getInt(PluginServiceKeys.KEY_FRAME_COUNT, 1).coerceAtLeast(1)
                )
            )
        } finally {
            runCatching { inPfd.close() }
            runCatching { outPfd.close() }
            rawFile.delete()
            client.unbind(appCtx, killRemote = false)
        }
    }

    fun convertResult(
        context: Context,
        srcFile: File,
        destFile: File,
        targetFormat: String,
        quality: Int,
        maxDimension: Int,
        stripMetadata: Boolean
    ): PluginCallResult<MagickOperationResult> {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        if (!isTrustedPluginAvailable(appCtx)) return PluginCallResult.NotInstalled
        val fp = PluginSessionGuard.ResourceFingerprint(srcFile.name, srcFile.length(), srcFile.lastModified())
        val inPfd = runCatching { PluginFdTransfer.openReadOnly(srcFile) }.getOrElse { t ->
            return PluginCallResult.Error(t.message ?: "Unable to open source image for ImageMagick plugin")
        }
        val outPfd = runCatching { PluginFdTransfer.openWriteTruncate(destFile) }.getOrElse { t ->
            runCatching { inPfd.close() }
            return PluginCallResult.Error(t.message ?: "Unable to open destination file for ImageMagick plugin")
        }
        return try {
            val res = client.callGuarded(appCtx, fp, timeoutMs = OP_TIMEOUT_MS) { ready ->
                val svc = IMagickService.Stub.asInterface(ready.binder)
                    ?: throw IllegalStateException("Null IMagickService binder")
                if (!svc.isNativeEngineReady) return@callGuarded null
                svc.convert(inPfd, srcFile.extension, outPfd, targetFormat, quality, maxDimension, stripMetadata)
            }
            val bundle = res.getOrElse { t ->
                destFile.delete()
                return PluginCallResult.Error(t.message ?: "ImageMagick plugin error")
            } ?: run {
                destFile.delete()
                return PluginCallResult.BinaryMissing(BINARY_MISSING_MESSAGE)
            }
            if (bundle.getBoolean(PluginServiceKeys.KEY_BINARY_MISSING, false)) {
                destFile.delete()
                return PluginCallResult.BinaryMissing(bundle.getString(PluginServiceKeys.KEY_ERROR) ?: BINARY_MISSING_MESSAGE)
            }
            val ok = bundle.getBoolean(PluginServiceKeys.KEY_OK, false)
            if (ok && destFile.isFile && destFile.length() > 0L) {
                PluginCallResult.Handled(MagickOperationResult(true))
            } else {
                destFile.delete()
                PluginCallResult.Handled(
                    MagickOperationResult(false, bundle.getString(PluginServiceKeys.KEY_ERROR) ?: "Conversion failed")
                )
            }
        } finally {
            runCatching { inPfd.close() }
            runCatching { outPfd.close() }
            client.unbind(appCtx, killRemote = false)
        }
    }

    fun encodeFromBitmapResult(
        context: Context,
        bitmap: Bitmap,
        destFile: File,
        formatHint: String?,
        quality: Int,
        stripMetadata: Boolean
    ): PluginCallResult<MagickOperationResult> {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        if (!isTrustedPluginAvailable(appCtx)) return PluginCallResult.NotInstalled
        val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
                ?: return PluginCallResult.Error("Unable to copy bitmap to ARGB_8888")
        }
        val totalBytes = argb.byteCount.toLong()
        if (totalBytes <= 0L || totalBytes > PluginServiceKeys.MAX_IPC_RGBA_BYTES) {
            if (argb !== bitmap) argb.recycle()
            return PluginCallResult.Error("Bitmap exceeds IPC safety limit")
        }
        val rawFile = File(appCtx.cacheDir, "magick_plugin_enc_${System.nanoTime()}.rgba")
        var inPfd: android.os.ParcelFileDescriptor? = null
        var outPfd: android.os.ParcelFileDescriptor? = null
        return try {
            val buf = ByteBuffer.allocateDirect(totalBytes.toInt())
            argb.copyPixelsToBuffer(buf)
            buf.flip()
            FileOutputStream(rawFile).channel.use { ch ->
                while (buf.hasRemaining()) ch.write(buf)
            }
            destFile.parentFile?.mkdirs()
            inPfd = PluginFdTransfer.openReadOnly(rawFile)
            outPfd = PluginFdTransfer.openWriteTruncate(destFile)
            val fp = PluginSessionGuard.ResourceFingerprint("enc:${destFile.name}", totalBytes, 0L)
            val fmt = formatHint?.takeIf { it.isNotBlank() } ?: destFile.extension.ifBlank { "PNG" }
            val safeIn = inPfd
            val safeOut = outPfd
            val res = client.callGuarded(appCtx, fp, timeoutMs = OP_TIMEOUT_MS) { ready ->
                val svc = IMagickService.Stub.asInterface(ready.binder)
                    ?: throw IllegalStateException("Null IMagickService binder")
                if (!svc.isNativeEngineReady) return@callGuarded null
                svc.encodeFromRgba(safeIn, argb.width, argb.height, safeOut, fmt, quality, stripMetadata)
            }
            val bundle = res.getOrElse { t ->
                destFile.delete()
                return PluginCallResult.Error(t.message ?: "ImageMagick plugin error")
            } ?: run {
                destFile.delete()
                return PluginCallResult.BinaryMissing(BINARY_MISSING_MESSAGE)
            }
            if (bundle.getBoolean(PluginServiceKeys.KEY_BINARY_MISSING, false)) {
                destFile.delete()
                return PluginCallResult.BinaryMissing(bundle.getString(PluginServiceKeys.KEY_ERROR) ?: BINARY_MISSING_MESSAGE)
            }
            val ok = bundle.getBoolean(PluginServiceKeys.KEY_OK, false)
            if (ok && destFile.isFile && destFile.length() > 0L) {
                PluginCallResult.Handled(MagickOperationResult(true))
            } else {
                destFile.delete()
                PluginCallResult.Handled(
                    MagickOperationResult(false, bundle.getString(PluginServiceKeys.KEY_ERROR) ?: "Failed to encode ${destFile.name}")
                )
            }
        } catch (t: Throwable) {
            destFile.delete()
            PluginCallResult.Error(t.message ?: "ImageMagick plugin error")
        } finally {
            runCatching { inPfd?.close() }
            runCatching { outPfd?.close() }
            rawFile.delete()
            if (argb !== bitmap) runCatching { argb.recycle() }
            client.unbind(appCtx, killRemote = false)
        }
    }

    fun applyEditOpResult(
        context: Context,
        source: Bitmap,
        opCode: Int,
        intArgs: IntArray = IntArray(0),
        floatArgs: FloatArray = FloatArray(0),
        quality: Int = 95
    ): PluginCallResult<Bitmap?> {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        if (!isTrustedPluginAvailable(appCtx)) return PluginCallResult.NotInstalled
        val inFile = File(appCtx.cacheDir, "magick_plugin_edit_in_${System.nanoTime()}.png")
        val outFile = File(appCtx.cacheDir, "magick_plugin_edit_out_${System.nanoTime()}.png")
        var inPfd: android.os.ParcelFileDescriptor? = null
        var outPfd: android.os.ParcelFileDescriptor? = null
        return try {
            FileOutputStream(inFile).use { out ->
                if (!source.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    return PluginCallResult.Error("Failed to stage bitmap for ImageMagick plugin")
                }
            }
            inPfd = PluginFdTransfer.openReadOnly(inFile)
            outPfd = PluginFdTransfer.openWriteTruncate(outFile)
            val fp = PluginSessionGuard.ResourceFingerprint("op:$opCode:${source.width}x${source.height}", inFile.length(), 0L)
            val safeIn = inPfd
            val safeOut = outPfd
            val res = client.callGuarded(appCtx, fp, timeoutMs = OP_TIMEOUT_MS) { ready ->
                val svc = IMagickService.Stub.asInterface(ready.binder)
                    ?: throw IllegalStateException("Null IMagickService binder")
                if (!svc.isNativeEngineReady) return@callGuarded null
                svc.applyEditOp(safeIn, "png", safeOut, "PNG", opCode, intArgs, floatArgs, quality)
            }
            val bundle = res.getOrElse { t ->
                return PluginCallResult.Error(t.message ?: "ImageMagick plugin error")
            } ?: return PluginCallResult.BinaryMissing(BINARY_MISSING_MESSAGE)
            if (bundle.getBoolean(PluginServiceKeys.KEY_BINARY_MISSING, false)) {
                return PluginCallResult.BinaryMissing(bundle.getString(PluginServiceKeys.KEY_ERROR) ?: BINARY_MISSING_MESSAGE)
            }
            if (!bundle.getBoolean(PluginServiceKeys.KEY_OK, false) || !outFile.isFile || outFile.length() == 0L) {
                return PluginCallResult.Error(bundle.getString(PluginServiceKeys.KEY_ERROR) ?: "ImageMagick edit operation failed")
            }
            PluginCallResult.Handled(BitmapFactory.decodeFile(outFile.absolutePath))
        } catch (t: Throwable) {
            PluginCallResult.Error(t.message ?: "ImageMagick plugin error")
        } finally {
            runCatching { inPfd?.close() }
            runCatching { outPfd?.close() }
            inFile.delete()
            outFile.delete()
            client.unbind(appCtx, killRemote = false)
        }
    }

    fun drawStrokesResult(
        context: Context,
        source: Bitmap,
        pathCounts: IntArray,
        pointsXY: FloatArray,
        colorsArgb: IntArray,
        strokeWidths: FloatArray,
        quality: Int = 95
    ): PluginCallResult<Bitmap?> {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        if (!isTrustedPluginAvailable(appCtx)) return PluginCallResult.NotInstalled
        val inFile = File(appCtx.cacheDir, "magick_plugin_draw_in_${System.nanoTime()}.png")
        val outFile = File(appCtx.cacheDir, "magick_plugin_draw_out_${System.nanoTime()}.png")
        var inPfd: android.os.ParcelFileDescriptor? = null
        var outPfd: android.os.ParcelFileDescriptor? = null
        return try {
            FileOutputStream(inFile).use { out ->
                if (!source.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    return PluginCallResult.Error("Failed to stage bitmap for ImageMagick plugin")
                }
            }
            inPfd = PluginFdTransfer.openReadOnly(inFile)
            outPfd = PluginFdTransfer.openWriteTruncate(outFile)
            val fp = PluginSessionGuard.ResourceFingerprint("draw:${source.width}x${source.height}", inFile.length(), 0L)
            val safeIn = inPfd
            val safeOut = outPfd
            val res = client.callGuarded(appCtx, fp, timeoutMs = OP_TIMEOUT_MS) { ready ->
                val svc = IMagickService.Stub.asInterface(ready.binder)
                    ?: throw IllegalStateException("Null IMagickService binder")
                if (!svc.isNativeEngineReady) return@callGuarded null
                svc.drawStrokes(safeIn, "png", safeOut, "PNG", pathCounts, pointsXY, colorsArgb, strokeWidths, quality)
            }
            val bundle = res.getOrElse { t ->
                return PluginCallResult.Error(t.message ?: "ImageMagick plugin error")
            } ?: return PluginCallResult.BinaryMissing(BINARY_MISSING_MESSAGE)
            if (bundle.getBoolean(PluginServiceKeys.KEY_BINARY_MISSING, false)) {
                return PluginCallResult.BinaryMissing(bundle.getString(PluginServiceKeys.KEY_ERROR) ?: BINARY_MISSING_MESSAGE)
            }
            if (!bundle.getBoolean(PluginServiceKeys.KEY_OK, false) || !outFile.isFile || outFile.length() == 0L) {
                return PluginCallResult.Error(bundle.getString(PluginServiceKeys.KEY_ERROR) ?: "ImageMagick drawStrokes failed")
            }
            PluginCallResult.Handled(BitmapFactory.decodeFile(outFile.absolutePath))
        } catch (t: Throwable) {
            PluginCallResult.Error(t.message ?: "ImageMagick plugin error")
        } finally {
            runCatching { inPfd?.close() }
            runCatching { outPfd?.close() }
            inFile.delete()
            outFile.delete()
            client.unbind(appCtx, killRemote = false)
        }
    }
}
