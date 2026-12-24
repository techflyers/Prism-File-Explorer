package com.techflyers.prism.plugin.magick

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import com.techflyers.prism.plugin.api.IMagickService
import com.techflyers.prism.plugin.api.PluginCatalog
import com.techflyers.prism.plugin.api.PluginDistribution
import com.techflyers.prism.plugin.api.PluginFdTransfer
import com.techflyers.prism.plugin.api.PluginProtocol
import com.techflyers.prism.plugin.api.PluginServiceKeys
import com.techflyers.prism.plugin.api.PluginTrustVerifier
import com.techflyers.prism.plugin.api.PrismPlugin
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.Locale

/**
 * Zero-permission, UID-isolated ImageMagick plugin service.
 *
 * Security invariants:
 * - Mutual host UID + signing certificate verification on every Binder call.
 * - Strict `ParcelFileDescriptor` data plane (no raw host paths).
 * - Fail-closed XML-escaped `policy.xml` written before initializing ImageMagick.
 */
class MagickPluginService : Service() {

    private val distribution by lazy { PluginDistribution.fromId(BuildConfig.DISTRIBUTION_FLAVOR) }

    private val hostPolicy by lazy {
        val pinned = BuildConfig.HOST_TRUSTED_CERTS
            .split(',')
            .mapNotNull { PluginTrustVerifier.normalizeSha256Hex(it) }
            .toSet()
        when (distribution) {
            PluginDistribution.FDROID -> PluginTrustVerifier.TrustPolicy.allowlistOrUserConsent(pinned)
            PluginDistribution.PLAY,
            PluginDistribution.GITHUB -> PluginTrustVerifier.TrustPolicy.strict(pinned)
        }
    }

    @Volatile
    private var jniInitialized = false

    private val initLock = Any()

    private fun verifyCaller() {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return
        val expectedHosts = PluginCatalog.expectedHostPackages(distribution, allowDebugSuffix = BuildConfig.DEBUG)
        val result = PluginTrustVerifier.android(this).verifyCallingUid(
            callingUid = uid,
            expectedHostPackages = expectedHosts,
            policy = hostPolicy
        )
        if (result !is PluginTrustVerifier.TrustResult.Trusted) {
            throw SecurityException("Caller UID $uid not trusted: $result")
        }
    }

    private fun configDir(): File = File(filesDir, "magick_cfg").apply { mkdirs() }
    private fun tempDir(): File = File(cacheDir, "magick_tmp").apply { mkdirs() }

    private fun writeSecurityPolicy(): Boolean = runCatching {
        val policyFile = File(configDir(), "policy.xml")
        val escapedTmp = PluginServiceKeys.xmlEscapeAttr(tempDir().absolutePath)
        val content = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE policymap [
              <!ELEMENT policymap (policy)+>
              <!ELEMENT policy EMPTY>
              <!ATTLIST policy domain NMTOKEN #REQUIRED name NMTOKEN #IMPLIED pattern CDATA #IMPLIED rights NMTOKEN #IMPLIED value CDATA #IMPLIED>
            ]>
            <policymap>
              <policy domain="delegate" rights="none" pattern="*" />
              <policy domain="coder" rights="none" pattern="{HTTP,HTTPS,FTP,URL,EPHEMERAL,MSL,MVG,SHOW,WIN,X,VIDEO,TEXT,LABEL,CAPTION,PANGO,TXT,HTML,HTM,SHTML,PS,PS2,PS3,EPS,EPS2,EPS3,EPSF,EPSI,EPT,XPS,CLIPBOARD,FD,INFO,JSON,UIL,C,H}" />
              <policy domain="coder" rights="write" pattern="PDF" />
              <policy domain="path" rights="none" pattern="@*" />
              <policy domain="resource" name="temporary-path" value="$escapedTmp"/>
            </policymap>
        """.trimIndent()
        if (!policyFile.isFile || policyFile.readText() != content) {
            policyFile.writeText(content)
        }
        policyFile.isFile && policyFile.length() > 0L
    }.getOrDefault(false)

    private fun ensureMagickReady(): Boolean {
        if (jniInitialized) return true
        return synchronized(initLock) {
            if (jniInitialized) return@synchronized true
            if (!writeSecurityPolicy()) return@synchronized false
            val loadedBridge = runCatching { System.loadLibrary("prism_magick") }.isSuccess
            if (!loadedBridge) return@synchronized false
            val nativeLibDir = File(applicationInfo.nativeLibraryDir)
            val wandFile = File(nativeLibDir, "libmagickwand-7.so")
            val coreFile = File(nativeLibDir, "libmagickcore-7.so")
            val wandPath = if (wandFile.isFile) wandFile.absolutePath else File(nativeLibDir, "libprism_magick.so").absolutePath
            val corePath = if (coreFile.isFile) coreFile.absolutePath else File(nativeLibDir, "libprism_magick.so").absolutePath
            val err = runCatching {
                MagickNativeBridge.nativeInit(
                    wandPath = wandPath,
                    corePath = corePath,
                    tmpDir = tempDir().absolutePath,
                    configDir = configDir().absolutePath
                )
            }.getOrElse { it.message ?: it.javaClass.simpleName }
            if (err == null) {
                jniInitialized = true
                true
            } else {
                false
            }
        }
    }

    private fun closeQuietly(closeable: Closeable?) {
        try {
            closeable?.close()
        } catch (_: Throwable) {
        }
    }

    private fun Bitmap?.recycleQuietly() {
        try {
            this?.recycle()
        } catch (_: Throwable) {
        }
    }

    private fun failBundle(error: String, binaryMissing: Boolean = false): Bundle = Bundle().apply {
        putBoolean(PluginServiceKeys.KEY_OK, false)
        putString(PluginServiceKeys.KEY_ERROR, error)
        if (binaryMissing) putBoolean(PluginServiceKeys.KEY_BINARY_MISSING, true)
    }

    private fun copyInputTemp(input: ParcelFileDescriptor, extHint: String?): File {
        val ext = PluginServiceKeys.sanitizeExtension(extHint).ifEmpty { "img" }
        val tmp = File(tempDir(), "in_${System.nanoTime()}.$ext")
        PluginFdTransfer.copyFdToFile(input, tmp, maxBytes = PluginServiceKeys.MAX_IMAGE_FILE_BYTES)
        return tmp
    }

    private val binder = object : IMagickService.Stub() {
        override fun getProtocolVersion(): Int {
            verifyCaller()
            return PluginProtocol.PLATFORM_API_VERSION
        }

        override fun getEngineVersion(): String {
            verifyCaller()
            return BuildConfig.ENGINE_VERSION
        }

        override fun getPluginId(): String {
            verifyCaller()
            return PrismPlugin.MAGICK.slug
        }

        override fun getPid(): Int {
            verifyCaller()
            return Process.myPid()
        }

        override fun isNativeEngineReady(): Boolean {
            verifyCaller()
            return ensureMagickReady()
        }

        override fun ping(input: ParcelFileDescriptor?, fileExtHint: String?): Bundle {
            verifyCaller()
            if (input == null) return failBundle("Missing input file descriptor")
            if (!ensureMagickReady()) {
                closeQuietly(input)
                return failBundle(
                    "ImageMagick native coder libraries are not bundled in this plugin build (run plugins/magick/build-native.sh).",
                    binaryMissing = true
                )
            }
            var tmp: File? = null
            return try {
                tmp = copyInputTemp(input, fileExtHint)
                val raw = MagickNativeBridge.nativePing(tmp.absolutePath)
                val parts = raw.split('|')
                if (parts.getOrNull(0) == "ok") {
                    val w = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    val h = parts.getOrNull(2)?.toIntOrNull() ?: 0
                    if (w > 0 && h > 0) {
                        Bundle().apply {
                            putBoolean(PluginServiceKeys.KEY_OK, true)
                            putInt(PluginServiceKeys.KEY_WIDTH, w)
                            putInt(PluginServiceKeys.KEY_HEIGHT, h)
                            putInt(PluginServiceKeys.KEY_FRAME_COUNT, (parts.getOrNull(3)?.toIntOrNull() ?: 1).coerceAtLeast(1))
                            putInt(PluginServiceKeys.KEY_DEPTH, (parts.getOrNull(4)?.toIntOrNull() ?: 8).coerceAtLeast(1))
                            putString(PluginServiceKeys.KEY_FORMAT, parts.getOrNull(5).orEmpty())
                            putString(PluginServiceKeys.KEY_COLORSPACE, parts.getOrNull(6).orEmpty())
                        }
                    } else {
                        failBundle(MagickNativeBridge.nativeGetLastError() ?: "Invalid image dimensions")
                    }
                } else {
                    val err = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
                        ?: MagickNativeBridge.nativeGetLastError()
                        ?: "Unsupported or unreadable image"
                    failBundle(err)
                }
            } catch (t: Throwable) {
                failBundle(t.message ?: t.javaClass.simpleName)
            } finally {
                closeQuietly(input)
                tmp?.delete()
            }
        }

        override fun decode(
            input: ParcelFileDescriptor?,
            fileExtHint: String?,
            maxDimension: Int,
            frameIndex: Int,
            allowBlobFallback: Boolean,
            outRgba: ParcelFileDescriptor?
        ): Bundle {
            verifyCaller()
            if (input == null || outRgba == null) {
                closeQuietly(input)
                closeQuietly(outRgba)
                return failBundle("Missing input or output file descriptor")
            }
            if (!ensureMagickReady()) {
                closeQuietly(input)
                closeQuietly(outRgba)
                return failBundle(
                    "ImageMagick native coder libraries are not bundled in this plugin build (run plugins/magick/build-native.sh).",
                    binaryMissing = true
                )
            }
            var tmp: File? = null
            var bitmap: Bitmap? = null
            var argb: Bitmap? = null
            return try {
                tmp = copyInputTemp(input, fileExtHint)
                val meta = IntArray(3)
                bitmap = MagickNativeBridge.nativeDecodeToBitmap(
                    filePath = tmp.absolutePath,
                    maxDimension = maxDimension,
                    frameIndex = frameIndex,
                    outMeta = meta,
                    allowBlobFallback = allowBlobFallback
                ) ?: return failBundle(MagickNativeBridge.nativeGetLastError() ?: "Failed to decode image")

                argb = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
                if (argb == null) return failBundle("Failed to convert decoded frame to ARGB_8888")
                val byteCount = argb.byteCount.toLong()
                if (byteCount <= 0L || byteCount > PluginServiceKeys.MAX_IPC_RGBA_BYTES) {
                    return failBundle("Decoded image exceeds IPC safety limit")
                }
                val buf = ByteBuffer.allocateDirect(byteCount.toInt())
                argb.copyPixelsToBuffer(buf)
                buf.flip()
                outRgba.use { pfd ->
                    FileOutputStream(pfd.fileDescriptor).channel.use { ch ->
                        while (buf.hasRemaining()) ch.write(buf)
                    }
                }
                Bundle().apply {
                    putBoolean(PluginServiceKeys.KEY_OK, true)
                    putInt(PluginServiceKeys.KEY_WIDTH, argb.width)
                    putInt(PluginServiceKeys.KEY_HEIGHT, argb.height)
                    putInt(PluginServiceKeys.KEY_ORIG_WIDTH, meta[0].takeIf { it > 0 } ?: argb.width)
                    putInt(PluginServiceKeys.KEY_ORIG_HEIGHT, meta[1].takeIf { it > 0 } ?: argb.height)
                    putInt(PluginServiceKeys.KEY_FRAME_COUNT, meta[2].coerceAtLeast(1))
                }
            } catch (t: Throwable) {
                failBundle(t.message ?: t.javaClass.simpleName)
            } finally {
                closeQuietly(input)
                closeQuietly(outRgba)
                if (argb != null && argb !== bitmap) argb.recycleQuietly()
                bitmap.recycleQuietly()
                tmp?.delete()
            }
        }

        override fun convert(
            input: ParcelFileDescriptor?,
            fileExtHint: String?,
            output: ParcelFileDescriptor?,
            targetFormat: String?,
            quality: Int,
            maxDimension: Int,
            stripMetadata: Boolean
        ): Bundle {
            verifyCaller()
            if (input == null || output == null) {
                closeQuietly(input)
                closeQuietly(output)
                return failBundle("Missing input or output file descriptor")
            }
            if (!ensureMagickReady()) {
                closeQuietly(input)
                closeQuietly(output)
                return failBundle(
                    "ImageMagick native coder libraries are not bundled in this plugin build (run plugins/magick/build-native.sh).",
                    binaryMissing = true
                )
            }
            val fmt = PluginServiceKeys.sanitizeExtension(targetFormat).uppercase(Locale.ROOT).ifEmpty { "PNG" }
            var tmpIn: File? = null
            var tmpOut: File? = null
            return try {
                tmpIn = copyInputTemp(input, fileExtHint)
                tmpOut = File(tempDir(), "out_${System.nanoTime()}.${fmt.lowercase(Locale.ROOT)}")
                val err = MagickNativeBridge.nativeConvertFile(
                    srcPath = tmpIn.absolutePath,
                    destPath = tmpOut.absolutePath,
                    targetFormat = fmt,
                    quality = quality.coerceIn(1, 100),
                    maxDimension = maxDimension.coerceAtLeast(0),
                    stripMetadata = stripMetadata
                )
                if (err == null && tmpOut.isFile && tmpOut.length() > 0L) {
                    PluginFdTransfer.copyFileToFd(tmpOut, output, maxBytes = PluginServiceKeys.MAX_IMAGE_FILE_BYTES)
                    Bundle().apply { putBoolean(PluginServiceKeys.KEY_OK, true) }
                } else {
                    failBundle(err ?: "Conversion failed")
                }
            } catch (t: Throwable) {
                failBundle(t.message ?: t.javaClass.simpleName)
            } finally {
                closeQuietly(input)
                closeQuietly(output)
                tmpIn?.delete()
                tmpOut?.delete()
            }
        }

        override fun applyEditOp(
            input: ParcelFileDescriptor?,
            fileExtHint: String?,
            output: ParcelFileDescriptor?,
            targetFormat: String?,
            opCode: Int,
            intArgs: IntArray?,
            floatArgs: FloatArray?,
            quality: Int
        ): Bundle {
            verifyCaller()
            if (input == null || output == null) {
                closeQuietly(input)
                closeQuietly(output)
                return failBundle("Missing input or output file descriptor")
            }
            if (opCode == MagickNativeBridge.OP_DRAW) {
                closeQuietly(input)
                closeQuietly(output)
                return failBundle("OP_DRAW is not supported via applyEditOp; use drawStrokes")
            }
            if (opCode !in MagickNativeBridge.OP_CROP..MagickNativeBridge.OP_FILTER) {
                closeQuietly(input)
                closeQuietly(output)
                return failBundle("Unsupported edit opCode: $opCode")
            }
            if (!ensureMagickReady()) {
                closeQuietly(input)
                closeQuietly(output)
                return failBundle(
                    "ImageMagick native coder libraries are not bundled in this plugin build (run plugins/magick/build-native.sh).",
                    binaryMissing = true
                )
            }
            val iArgs = intArgs ?: IntArray(0)
            val fArgs = floatArgs ?: FloatArray(0)
            val resolvedArgs = DoubleArray(4)
            when (opCode) {
                MagickNativeBridge.OP_CROP -> {
                    when {
                        iArgs.size >= 4 -> for (i in 0..3) resolvedArgs[i] = iArgs[i].toDouble()
                        fArgs.size >= 4 -> for (i in 0..3) resolvedArgs[i] = fArgs[i].toDouble()
                        else -> {
                            closeQuietly(input)
                            closeQuietly(output)
                            return failBundle("OP_CROP requires 4 arguments (x, y, w, h)")
                        }
                    }
                    if (resolvedArgs.any { !it.isFinite() } ||
                        resolvedArgs[0] !in -MAX_IMAGE_DIM.toDouble()..MAX_IMAGE_DIM.toDouble() ||
                        resolvedArgs[1] !in -MAX_IMAGE_DIM.toDouble()..MAX_IMAGE_DIM.toDouble() ||
                        resolvedArgs[2] !in 1.0..MAX_IMAGE_DIM.toDouble() ||
                        resolvedArgs[3] !in 1.0..MAX_IMAGE_DIM.toDouble()
                    ) {
                        closeQuietly(input)
                        closeQuietly(output)
                        return failBundle("Invalid OP_CROP bounds")
                    }
                }
                MagickNativeBridge.OP_ROTATE -> {
                    if (fArgs.isEmpty() || !fArgs[0].isFinite()) {
                        closeQuietly(input)
                        closeQuietly(output)
                        return failBundle("OP_ROTATE requires a finite angle argument")
                    }
                    resolvedArgs[0] = fArgs[0].toDouble()
                }
                MagickNativeBridge.OP_FLIP_H,
                MagickNativeBridge.OP_FLIP_V -> Unit
                MagickNativeBridge.OP_RESIZE -> {
                    when {
                        iArgs.size >= 2 -> {
                            resolvedArgs[0] = iArgs[0].toDouble()
                            resolvedArgs[1] = iArgs[1].toDouble()
                        }
                        fArgs.size >= 2 -> {
                            resolvedArgs[0] = fArgs[0].toDouble()
                            resolvedArgs[1] = fArgs[1].toDouble()
                        }
                        else -> {
                            closeQuietly(input)
                            closeQuietly(output)
                            return failBundle("OP_RESIZE requires 2 arguments (width, height)")
                        }
                    }
                    if (resolvedArgs[0] !in 1.0..MAX_IMAGE_DIM.toDouble() ||
                        resolvedArgs[1] !in 1.0..MAX_IMAGE_DIM.toDouble()
                    ) {
                        closeQuietly(input)
                        closeQuietly(output)
                        return failBundle("Invalid OP_RESIZE dimensions")
                    }
                }
                MagickNativeBridge.OP_ADJUST -> {
                    if (fArgs.size < 3 || (0..2).any { !fArgs[it].isFinite() }) {
                        closeQuietly(input)
                        closeQuietly(output)
                        return failBundle("OP_ADJUST requires 3 finite arguments (brightness, contrast, saturation)")
                    }
                    resolvedArgs[0] = fArgs[0].toDouble()
                    resolvedArgs[1] = fArgs[1].toDouble()
                    resolvedArgs[2] = fArgs[2].toDouble()
                }
                MagickNativeBridge.OP_FILTER -> {
                    val filterId = when {
                        iArgs.isNotEmpty() -> iArgs[0].toDouble()
                        fArgs.isNotEmpty() && fArgs[0].isFinite() -> fArgs[0].toDouble()
                        else -> {
                            closeQuietly(input)
                            closeQuietly(output)
                            return failBundle("OP_FILTER requires a filterId argument")
                        }
                    }
                    if (!filterId.isFinite() || filterId.toInt() !in 0..MAX_FILTER_ID) {
                        closeQuietly(input)
                        closeQuietly(output)
                        return failBundle("Invalid OP_FILTER id: ${filterId.toInt()}")
                    }
                    resolvedArgs[0] = filterId
                }
            }
            val fmt = PluginServiceKeys.sanitizeExtension(targetFormat).uppercase(Locale.ROOT).ifEmpty { "PNG" }
            var tmpIn: File? = null
            var tmpOut: File? = null
            var srcBmp: Bitmap? = null
            var dstBmp: Bitmap? = null
            return try {
                tmpIn = copyInputTemp(input, fileExtHint)
                tmpOut = File(tempDir(), "edit_${System.nanoTime()}.${fmt.lowercase(Locale.ROOT)}")
                srcBmp = BitmapFactory.decodeFile(tmpIn.absolutePath)
                    ?: MagickNativeBridge.nativeDecodeToBitmap(tmpIn.absolutePath, 4096, 0, null, true)
                    ?: return failBundle("Failed to decode image for editing")
                dstBmp = MagickNativeBridge.nativeApplyOperation(
                    srcBitmap = srcBmp,
                    opCode = opCode,
                    arg1 = resolvedArgs[0],
                    arg2 = resolvedArgs[1],
                    arg3 = resolvedArgs[2],
                    arg4 = resolvedArgs[3]
                ) ?: return failBundle(MagickNativeBridge.nativeGetLastError() ?: "Edit operation failed")
                val err = MagickNativeBridge.nativeEncodeFromBitmap(
                    bitmap = dstBmp,
                    destPath = tmpOut.absolutePath,
                    formatHint = fmt,
                    quality = quality.coerceIn(1, 100),
                    stripMetadata = false
                )
                if (err == null && tmpOut.isFile && tmpOut.length() > 0L) {
                    PluginFdTransfer.copyFileToFd(tmpOut, output, maxBytes = PluginServiceKeys.MAX_IMAGE_FILE_BYTES)
                    Bundle().apply { putBoolean(PluginServiceKeys.KEY_OK, true) }
                } else {
                    failBundle(err ?: "Failed to encode edited image")
                }
            } catch (t: Throwable) {
                failBundle(t.message ?: t.javaClass.simpleName)
            } finally {
                closeQuietly(input)
                closeQuietly(output)
                if (dstBmp != null && dstBmp !== srcBmp) dstBmp.recycleQuietly()
                srcBmp.recycleQuietly()
                tmpIn?.delete()
                tmpOut?.delete()
            }
        }

        override fun encodeFromRgba(
            inRgba: ParcelFileDescriptor?,
            width: Int,
            height: Int,
            output: ParcelFileDescriptor?,
            targetFormat: String?,
            quality: Int,
            stripMetadata: Boolean
        ): Bundle {
            verifyCaller()
            if (inRgba == null || output == null) {
                closeQuietly(inRgba)
                closeQuietly(output)
                return failBundle("Missing input or output file descriptor")
            }
            val totalBytes = width.toLong() * height.toLong() * 4L
            if (width !in 1..MAX_IMAGE_DIM || height !in 1..MAX_IMAGE_DIM ||
                totalBytes <= 0L || totalBytes > PluginServiceKeys.MAX_IPC_RGBA_BYTES
            ) {
                closeQuietly(inRgba)
                closeQuietly(output)
                return failBundle("Invalid RGBA dimensions for encoding")
            }
            if (!ensureMagickReady()) {
                closeQuietly(inRgba)
                closeQuietly(output)
                return failBundle(
                    "ImageMagick native coder libraries are not bundled in this plugin build (run plugins/magick/build-native.sh).",
                    binaryMissing = true
                )
            }
            val fmt = PluginServiceKeys.sanitizeExtension(targetFormat).uppercase(Locale.ROOT).ifEmpty { "PNG" }
            var bitmap: Bitmap? = null
            var tmpOut: File? = null
            return try {
                val buf = ByteBuffer.allocateDirect(totalBytes.toInt())
                inRgba.use { pfd ->
                    ParcelFileDescriptor.AutoCloseInputStream(pfd).channel.use { ch ->
                        while (buf.hasRemaining()) {
                            if (ch.read(buf) < 0) break
                        }
                    }
                }
                if (buf.hasRemaining()) {
                    return failBundle("Incomplete RGBA pixel buffer")
                }
                buf.flip()
                bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                    copyPixelsFromBuffer(buf)
                }
                tmpOut = File(tempDir(), "enc_${System.nanoTime()}.${fmt.lowercase(Locale.ROOT)}")
                val err = MagickNativeBridge.nativeEncodeFromBitmap(
                    bitmap = bitmap,
                    destPath = tmpOut.absolutePath,
                    formatHint = fmt,
                    quality = quality.coerceIn(1, 100),
                    stripMetadata = stripMetadata
                )
                if (err == null && tmpOut.isFile && tmpOut.length() > 0L) {
                    PluginFdTransfer.copyFileToFd(tmpOut, output, maxBytes = PluginServiceKeys.MAX_IMAGE_FILE_BYTES)
                    Bundle().apply { putBoolean(PluginServiceKeys.KEY_OK, true) }
                } else {
                    failBundle(err ?: "Failed to encode image")
                }
            } catch (t: Throwable) {
                failBundle(t.message ?: t.javaClass.simpleName)
            } finally {
                closeQuietly(inRgba)
                closeQuietly(output)
                bitmap.recycleQuietly()
                tmpOut?.delete()
            }
        }

        override fun drawStrokes(
            input: ParcelFileDescriptor?,
            fileExtHint: String?,
            output: ParcelFileDescriptor?,
            targetFormat: String?,
            pathCounts: IntArray?,
            pointsXY: FloatArray?,
            colorsArgb: IntArray?,
            strokeWidths: FloatArray?,
            quality: Int
        ): Bundle {
            verifyCaller()
            if (input == null || output == null) {
                closeQuietly(input)
                closeQuietly(output)
                return failBundle("Missing input or output file descriptor")
            }
            if (pathCounts == null || pointsXY == null || colorsArgb == null || strokeWidths == null ||
                pathCounts.isEmpty() || pathCounts.size > MAX_STROKE_PATHS ||
                pathCounts.size != colorsArgb.size || pathCounts.size != strokeWidths.size ||
                pointsXY.size > MAX_STROKE_COORDS || pointsXY.size % 2 != 0
            ) {
                closeQuietly(input)
                closeQuietly(output)
                return failBundle("Invalid stroke geometry arguments")
            }
            var totalPts = 0L
            for (count in pathCounts) {
                if (count < 0) {
                    closeQuietly(input)
                    closeQuietly(output)
                    return failBundle("Negative stroke point count")
                }
                totalPts += count
            }
            if (totalPts * 2L > pointsXY.size.toLong() ||
                pointsXY.any { !it.isFinite() } ||
                strokeWidths.any { !it.isFinite() || it < 0f }
            ) {
                closeQuietly(input)
                closeQuietly(output)
                return failBundle("Stroke points exceed buffer or contain non-finite values")
            }
            if (!ensureMagickReady()) {
                closeQuietly(input)
                closeQuietly(output)
                return failBundle(
                    "ImageMagick native coder libraries are not bundled in this plugin build (run plugins/magick/build-native.sh).",
                    binaryMissing = true
                )
            }
            val fmt = PluginServiceKeys.sanitizeExtension(targetFormat).uppercase(Locale.ROOT).ifEmpty { "PNG" }
            var tmpIn: File? = null
            var tmpOut: File? = null
            var srcBmp: Bitmap? = null
            var dstBmp: Bitmap? = null
            return try {
                tmpIn = copyInputTemp(input, fileExtHint)
                tmpOut = File(tempDir(), "draw_${System.nanoTime()}.${fmt.lowercase(Locale.ROOT)}")
                srcBmp = BitmapFactory.decodeFile(tmpIn.absolutePath)
                    ?: MagickNativeBridge.nativeDecodeToBitmap(tmpIn.absolutePath, 4096, 0, null, true)
                    ?: return failBundle("Failed to decode image for drawing")
                dstBmp = MagickNativeBridge.nativeDrawStrokes(
                    srcBitmap = srcBmp,
                    pathCounts = pathCounts,
                    pointsXY = pointsXY,
                    colorsArgb = colorsArgb,
                    strokeWidths = strokeWidths
                ) ?: return failBundle(MagickNativeBridge.nativeGetLastError() ?: "Drawing strokes failed")
                val err = MagickNativeBridge.nativeEncodeFromBitmap(
                    bitmap = dstBmp,
                    destPath = tmpOut.absolutePath,
                    formatHint = fmt,
                    quality = quality.coerceIn(1, 100),
                    stripMetadata = false
                )
                if (err == null && tmpOut.isFile && tmpOut.length() > 0L) {
                    PluginFdTransfer.copyFileToFd(tmpOut, output, maxBytes = PluginServiceKeys.MAX_IMAGE_FILE_BYTES)
                    Bundle().apply { putBoolean(PluginServiceKeys.KEY_OK, true) }
                } else {
                    failBundle(err ?: "Failed to encode drawn image")
                }
            } catch (t: Throwable) {
                failBundle(t.message ?: t.javaClass.simpleName)
            } finally {
                closeQuietly(input)
                closeQuietly(output)
                if (dstBmp != null && dstBmp !== srcBmp) dstBmp.recycleQuietly()
                srcBmp.recycleQuietly()
                tmpIn?.delete()
                tmpOut?.delete()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    companion object {
        private const val MAX_IMAGE_DIM = 32768
        private const val MAX_FILTER_ID = 21
        private const val MAX_STROKE_PATHS = 4096
        private const val MAX_STROKE_COORDS = 200_000
    }
}
