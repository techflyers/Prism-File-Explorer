package com.techflyers.compose.file.explorer.screen.viewer.image.magick

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * IPC client in the main app process that delegates untrusted native ImageMagick operations
 * (`ping`, `decode`, `convert`) to [MagickSandboxService] (`:magick` process).
 */
internal object MagickSandboxClient {

    private const val TAG = "MagickSandboxClient"
    private const val BIND_TIMEOUT_MS = 6_000L
    private const val OP_TIMEOUT_MS = 25_000L
    private const val SANDBOX_CRASH_ERR =
        "The image decoder stopped unexpectedly while reading this faulty image."

    private data class FileFingerprint(
        val path: String,
        val length: Long,
        val lastModified: Long
    )

    private sealed interface ServiceAvailability {
        data class Ready(val binder: IBinder) : ServiceAvailability
        data object MissingInManifest : ServiceAvailability
        data class Unavailable(val reason: String) : ServiceAvailability
    }

    @Volatile
    private var cachedBinder: IBinder? = null

    @Volatile
    private var cachedPid: Int = -1

    @Volatile
    private var cachedConn: ServiceConnection? = null

    @Volatile
    private var bindLatch: CountDownLatch? = null

    private val lock = Any()
    private val ipcExecutor = Executors.newCachedThreadPool()

    /**
     * Remembers file fingerprints `(path, length, lastModified)` that crashed or timed out the
     * `:magick` worker process during the current session so retrying the same corrupt file
     * immediately surfaces an error popup instead of repeatedly crashing the worker.
     */
    private val crashedFingerprints: MutableSet<FileFingerprint> = Collections.synchronizedSet(
        Collections.newSetFromMap(
            object : LinkedHashMap<FileFingerprint, Boolean>(32, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<FileFingerprint, Boolean>?): Boolean =
                    size > 32
            }
        )
    )

    fun isInSandboxProcess(): Boolean = runCatching {
        val cmdline = File("/proc/self/cmdline")
            .readBytes()
            .takeWhile { it != 0.toByte() }
            .toByteArray()
            .toString(Charsets.UTF_8)
            .trim()
        cmdline.endsWith(":magick")
    }.getOrDefault(false)

    private fun fingerprintFor(file: File): FileFingerprint {
        val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        return FileFingerprint(canonical, file.length(), file.lastModified())
    }

    internal fun wasMarkedCrashed(file: File): Boolean = fingerprintFor(file) in crashedFingerprints

    internal fun clearMarkedCrash(file: File) {
        crashedFingerprints.remove(fingerprintFor(file))
    }

    private fun markCrashed(file: File) {
        crashedFingerprints.add(fingerprintFor(file))
    }

    private fun requireBinder(
        context: Context,
        onUnavailable: (String) -> Unit
    ): Pair<IBinder?, Boolean> {
        return when (val avail = getOrBind(context)) {
            is ServiceAvailability.Ready -> avail.binder to true
            ServiceAvailability.MissingInManifest -> null to false
            is ServiceAvailability.Unavailable -> {
                onUnavailable(avail.reason)
                null to true
            }
        }
    }

    private fun getOrBind(context: Context): ServiceAvailability {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return ServiceAvailability.Unavailable("Cannot decode image on main thread")
        }
        val appCtx = context.applicationContext
        val intent = Intent(appCtx, MagickSandboxService::class.java)
        val resolved = runCatching {
            appCtx.packageManager.resolveService(intent, 0)
        }.getOrNull() ?: return ServiceAvailability.MissingInManifest

        @Suppress("UNUSED_VARIABLE")
        val unusedResolved = resolved

        val existing = cachedBinder
        if (existing != null && existing.isBinderAlive && existing.pingBinder()) {
            return ServiceAvailability.Ready(existing)
        }

        val latch: CountDownLatch
        val connToUnbind: ServiceConnection?
        val activeConn: ServiceConnection
        synchronized(lock) {
            val again = cachedBinder
            if (again != null && again.isBinderAlive && again.pingBinder()) {
                return ServiceAvailability.Ready(again)
            }
            connToUnbind = detachConnectionLocked()

            val newLatch = CountDownLatch(1)
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    synchronized(lock) {
                        if (cachedConn === this) {
                            cachedBinder = service
                            bindLatch?.countDown()
                        }
                    }
                    val remotePid = queryRemotePid(service)
                    synchronized(lock) {
                        if (cachedConn === this && cachedBinder === service) {
                            cachedPid = remotePid
                        }
                    }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    synchronized(lock) {
                        if (cachedConn === this) {
                            cachedBinder = null
                            cachedPid = -1
                            bindLatch?.countDown()
                        }
                    }
                }

                override fun onBindingDied(name: ComponentName?) {
                    synchronized(lock) {
                        if (cachedConn === this) {
                            cachedBinder = null
                            cachedPid = -1
                            bindLatch?.countDown()
                        }
                    }
                }

                override fun onNullBinding(name: ComponentName?) {
                    synchronized(lock) {
                        if (cachedConn === this) {
                            cachedBinder = null
                            cachedPid = -1
                            bindLatch?.countDown()
                        }
                    }
                }
            }
            cachedConn = conn
            bindLatch = newLatch
            activeConn = conn
            latch = newLatch
        }

        if (connToUnbind != null) {
            try {
                appCtx.unbindService(connToUnbind)
            } catch (_: Throwable) {
            }
        }

        val bound = runCatching {
            appCtx.bindService(intent, activeConn, Context.BIND_AUTO_CREATE)
        }.getOrElse { t ->
            resetConnection(appCtx, killRemote = false)
            return ServiceAvailability.Unavailable(t.message ?: "Unable to start isolated image decoder")
        }
        if (!bound) {
            resetConnection(appCtx, killRemote = false)
            return ServiceAvailability.Unavailable("Failed to bind isolated image decoder service")
        }

        val completed = runCatching { latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        val binder = synchronized(lock) { cachedBinder }
        return if (completed && binder != null && binder.isBinderAlive) {
            ServiceAvailability.Ready(binder)
        } else {
            resetConnection(appCtx, killRemote = false)
            ServiceAvailability.Unavailable("Timed out starting isolated image decoder service")
        }
    }

    private fun queryRemotePid(binder: IBinder?): Int {
        if (binder == null) return -1
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            binder.transact(MagickSandboxContract.TX_GET_PID, data, reply, 0)
            reply.readInt()
        } catch (_: Throwable) {
            -1
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun detachConnectionLocked(): ServiceConnection? {
        val prev = cachedConn
        cachedBinder = null
        cachedPid = -1
        cachedConn = null
        bindLatch = null
        return prev
    }

    private fun resetConnection(context: Context, killRemote: Boolean) {
        val appCtx = context.applicationContext
        val pidToKill: Int
        val connToUnbind: ServiceConnection?
        synchronized(lock) {
            pidToKill = if (killRemote) cachedPid else -1
            connToUnbind = detachConnectionLocked()
        }
        if (connToUnbind != null) {
            try {
                appCtx.unbindService(connToUnbind)
            } catch (_: Throwable) {
            }
        }
        if (pidToKill > 0 && pidToKill != Process.myPid()) {
            try {
                Process.killProcess(pidToKill)
            } catch (_: Throwable) {
            }
        }
    }

    fun ping(
        context: Context,
        file: File,
        onError: (String?) -> Unit
    ): Pair<MagickImageMeta?, Boolean> {
        if (wasMarkedCrashed(file)) {
            onError(SANDBOX_CRASH_ERR)
            return null to true
        }
        val (binder, handled) = requireBinder(context) { onError(it) }
        if (binder == null) return null to handled

        return try {
            val res = runWithTimeout {
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                try {
                    data.writeString(file.absolutePath)
                    binder.transact(MagickSandboxContract.TX_PING, data, reply, 0)
                    val ok = reply.readInt() == 1
                    if (ok) {
                        val w = reply.readInt()
                        val h = reply.readInt()
                        val frames = reply.readInt().coerceAtLeast(1)
                        val depth = reply.readInt().coerceAtLeast(1)
                        val fmt = reply.readString().orEmpty()
                        val cs = reply.readString().orEmpty()
                        reply.readString()
                        if (w > 0 && h > 0) {
                            MagickImageMeta(w, h, frames, depth, fmt, cs) to null
                        } else {
                            null to "Invalid image dimensions"
                        }
                    } else {
                        null to reply.readString()
                    }
                } finally {
                    data.recycle()
                    reply.recycle()
                }
            }
            onError(res.second)
            res.first to true
        } catch (t: Throwable) {
            handleIpcFailure(context, file, t, onError)
            null to true
        }
    }

    fun decode(
        context: Context,
        file: File,
        maxDimension: Int,
        frameIndex: Int,
        allowBlobFallback: Boolean,
        onError: (String?) -> Unit
    ): Pair<MagickDecodedFrame?, Boolean> {
        if (wasMarkedCrashed(file)) {
            onError(SANDBOX_CRASH_ERR)
            return null to true
        }
        val (binder, handled) = requireBinder(context) { onError(it) }
        if (binder == null) return null to handled

        val rawFile = File(MagickEngine.tempDir(context), "ipc_px_${System.nanoTime()}.rgba")
        return try {
            val out = runWithTimeout {
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                val pfd = ParcelFileDescriptor.open(
                    rawFile,
                    ParcelFileDescriptor.MODE_CREATE or
                        ParcelFileDescriptor.MODE_READ_WRITE or
                        ParcelFileDescriptor.MODE_TRUNCATE
                )
                try {
                    data.writeString(file.absolutePath)
                    data.writeInt(maxDimension)
                    data.writeInt(frameIndex)
                    data.writeInt(if (allowBlobFallback) 1 else 0)
                    pfd.writeToParcel(data, 0)
                    try {
                        pfd.close()
                    } catch (_: Throwable) {
                    }
                    binder.transact(MagickSandboxContract.TX_DECODE, data, reply, 0)
                    val ok = reply.readInt() == 1
                    if (!ok) {
                        val err = reply.readString()
                        onError(err)
                        null
                    } else {
                        val w = reply.readInt()
                        val h = reply.readInt()
                        val origW = reply.readInt()
                        val origH = reply.readInt()
                        val frameCount = reply.readInt().coerceAtLeast(1)
                        reply.readString()
                        readBitmapFromRawFile(rawFile, w, h, origW, origH, frameCount, onError)
                    }
                } finally {
                    try {
                        pfd.close()
                    } catch (_: Throwable) {
                    }
                    data.recycle()
                    reply.recycle()
                }
            }
            if (out != null) {
                onError(null)
            }
            out to true
        } catch (t: Throwable) {
            handleIpcFailure(context, file, t, onError)
            null to true
        } finally {
            rawFile.delete()
        }
    }

    fun convert(
        context: Context,
        srcFile: File,
        destFile: File,
        targetFormat: String,
        quality: Int,
        maxDimension: Int,
        stripMetadata: Boolean
    ): Pair<MagickOperationResult?, Boolean> {
        if (wasMarkedCrashed(srcFile)) {
            return MagickOperationResult(false, SANDBOX_CRASH_ERR) to true
        }
        var bindErr: String? = null
        val (binder, handled) = requireBinder(context) { bindErr = it }
        if (binder == null) {
            return if (handled) {
                MagickOperationResult(false, bindErr ?: "Isolated decoder unavailable") to true
            } else {
                null to false
            }
        }

        return try {
            val res = runWithTimeout {
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                try {
                    data.writeString(srcFile.absolutePath)
                    data.writeString(destFile.absolutePath)
                    data.writeString(targetFormat)
                    data.writeInt(quality)
                    data.writeInt(maxDimension)
                    data.writeInt(if (stripMetadata) 1 else 0)
                    binder.transact(MagickSandboxContract.TX_CONVERT, data, reply, 0)
                    val ok = reply.readInt() == 1
                    val err = reply.readString()
                    if (ok && destFile.isFile && destFile.length() > 0L) {
                        MagickOperationResult(true)
                    } else {
                        destFile.delete()
                        MagickOperationResult(false, err ?: "Conversion failed")
                    }
                } finally {
                    data.recycle()
                    reply.recycle()
                }
            }
            res to true
        } catch (t: Throwable) {
            destFile.delete()
            var recordedErr: String? = null
            handleIpcFailure(context, srcFile, t) { recordedErr = it }
            MagickOperationResult(false, recordedErr ?: SANDBOX_CRASH_ERR) to true
        }
    }

    private fun readBitmapFromRawFile(
        rawFile: File,
        w: Int,
        h: Int,
        origW: Int,
        origH: Int,
        frameCount: Int,
        onError: (String?) -> Unit
    ): MagickDecodedFrame? {
        val totalBytesLong = w.toLong() * h.toLong() * 4L
        if (w <= 0 || h <= 0 ||
            totalBytesLong <= 0L ||
            totalBytesLong > MagickSandboxService.MAX_IPC_PIXEL_BYTES ||
            rawFile.length() < totalBytesLong
        ) {
            onError("Invalid pixel buffer returned by image decoder")
            return null
        }
        val expectedBytes = totalBytesLong.toInt()
        val buf = try {
            ByteBuffer.allocateDirect(expectedBytes)
        } catch (_: Throwable) {
            onError("Out of memory while receiving decoded image")
            return null
        }
        FileInputStream(rawFile).channel.use { ch ->
            while (buf.hasRemaining()) {
                val read = ch.read(buf)
                if (read < 0) break
            }
        }
        if (buf.hasRemaining()) {
            onError("Incomplete pixel buffer returned by image decoder")
            return null
        }
        buf.flip()
        val bmp = try {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                copyPixelsFromBuffer(buf)
            }
        } catch (t: Throwable) {
            onError(t.message ?: "Out of memory creating image bitmap")
            return null
        }
        return MagickDecodedFrame(
            bitmap = bmp,
            originalWidth = origW.takeIf { it > 0 } ?: w,
            originalHeight = origH.takeIf { it > 0 } ?: h,
            frameCount = frameCount
        )
    }

    private fun handleIpcFailure(
        context: Context,
        file: File,
        t: Throwable,
        onError: (String?) -> Unit
    ) {
        val isTimeout = t is TimeoutException
        val msg = when (t) {
            is DeadObjectException -> {
                markCrashed(file)
                SANDBOX_CRASH_ERR
            }
            is TimeoutException -> {
                markCrashed(file)
                "Image decoder timed out while reading this faulty image."
            }
            else -> t.message ?: "Failed communicating with image decoder service"
        }
        Log.w(TAG, "Sandbox operation aborted for ${file.name}: $msg", t)
        resetConnection(context, killRemote = isTimeout)
        onError(msg)
    }

    private fun <T> runWithTimeout(block: () -> T): T {
        val future = ipcExecutor.submit<T>(block)
        return try {
            future.get(OP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            future.cancel(true)
            throw e
        } catch (e: java.util.concurrent.ExecutionException) {
            throw e.cause ?: e
        }
    }
}
