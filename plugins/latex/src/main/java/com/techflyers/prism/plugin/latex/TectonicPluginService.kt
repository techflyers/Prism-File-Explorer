package com.techflyers.prism.plugin.latex

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.techflyers.prism.plugin.api.ITectonicCallback
import com.techflyers.prism.plugin.api.ITectonicService
import com.techflyers.prism.plugin.api.PluginCatalog
import com.techflyers.prism.plugin.api.PluginDistribution
import com.techflyers.prism.plugin.api.PluginFdTransfer
import com.techflyers.prism.plugin.api.PluginProtocol
import com.techflyers.prism.plugin.api.PluginServiceKeys
import com.techflyers.prism.plugin.api.PluginTrustVerifier
import com.techflyers.prism.plugin.api.PrismPlugin
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Isolated companion service executing NDK-built `libtectonic.so` directly from
 * `nativeLibraryDir` (no PRoot required).
 *
 * Security invariants:
 * - Verifies calling host UID via [PluginTrustVerifier] before reading any FD.
 * - Accepts only `ParcelFileDescriptor` inputs/outputs (no host paths).
 * - Sanitizes `jobName` and all sibling asset filenames; enforces size and entry caps.
 * - Always passes `--untrusted` and `TECTONIC_UNTRUSTED_MODE=1` because sibling assets are
 *   already staged inside `workDir`.
 */
class TectonicPluginService : Service() {

    override fun onCreate() {
        super.onCreate()
        // Remove orphaned work directories left behind if a previous process was SIGKILL'd.
        runCatching {
            cacheDir.listFiles { f -> f.isDirectory && f.name.startsWith("tex_work_") }
                ?.forEach { it.deleteRecursively() }
        }
    }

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

    private fun tectonicBinary(): File = File(applicationInfo.nativeLibraryDir, "libtectonic.so")

    private val activeProcesses = ConcurrentHashMap<Long, java.lang.Process>()
    private val cancelledRequests: MutableSet<Long> =
        Collections.newSetFromMap(ConcurrentHashMap<Long, Boolean>())
    private val cancelledOrder = ConcurrentLinkedQueue<Long>()

    private fun extractProcessPid(proc: java.lang.Process): Int {
        runCatching {
            val field = proc.javaClass.getDeclaredField("pid")
            field.isAccessible = true
            val v = field.get(proc)
            if (v is Int && v > 0) return v
            if (v is Long && v > 0L && v <= Int.MAX_VALUE) return v.toInt()
        }
        val m = Regex("""pid=(\d+)""").find(proc.toString())
        return m?.groupValues?.get(1)?.toIntOrNull() ?: -1
    }

    private fun terminateProcess(proc: java.lang.Process) {
        val result = runCatching {
            val pid = extractProcessPid(proc)
            proc.destroy()
            if (!proc.waitFor(250, TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly()
                // On Android's UNIXProcess, destroyForcibly() does not reliably deliver SIGKILL
                // (observed on Android 15 / SM-M146B where libtectonic.so kept running past waitFor).
                if (pid > 0 && pid != Process.myPid() && proc.isAlive) {
                    Process.sendSignal(pid, Process.SIGNAL_KILL)
                }
                proc.waitFor(500, TimeUnit.MILLISECONDS)
            }
        }
        result.onFailure { Log.w(TAG, "Failed to terminate Tectonic process", it) }
    }

    private fun markCancelled(requestId: Long) {
        if (requestId <= 0L) return
        if (cancelledRequests.add(requestId)) {
            cancelledOrder.add(requestId)
            while (cancelledOrder.size > MAX_CANCELLED_IDS) {
                val oldest = cancelledOrder.poll() ?: break
                cancelledRequests.remove(oldest)
            }
        }
        val proc = activeProcesses.remove(requestId)
        if (proc != null) {
            terminateProcess(proc)
        }
    }

    private val binder = object : ITectonicService.Stub() {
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
            return PrismPlugin.LATEX.slug
        }

        override fun getPid(): Int {
            verifyCaller()
            return Process.myPid()
        }

        override fun isBinaryAvailable(): Boolean {
            verifyCaller()
            val bin = tectonicBinary()
            return bin.isFile && bin.canExecute()
        }

        override fun compile(
            inputTex: ParcelFileDescriptor?,
            jobName: String?,
            siblingFiles: Bundle?,
            untrusted: Boolean,
            bundleUrl: String?,
            outputPdf: ParcelFileDescriptor?,
            callback: ITectonicCallback?
        ): Bundle = compileWithRequestId(
            requestId = 0L,
            inputTex = inputTex,
            jobName = jobName,
            siblingFiles = siblingFiles,
            untrusted = untrusted,
            bundleUrl = bundleUrl,
            outputPdf = outputPdf,
            callback = callback
        )

        override fun cancelCompile(requestId: Long) {
            verifyCaller()
            markCancelled(requestId)
        }

        override fun compileWithRequestId(
            requestId: Long,
            inputTex: ParcelFileDescriptor?,
            jobName: String?,
            siblingFiles: Bundle?,
            untrusted: Boolean,
            bundleUrl: String?,
            outputPdf: ParcelFileDescriptor?,
            callback: ITectonicCallback?
        ): Bundle {
            verifyCaller()
            val result = Bundle()
            if (inputTex == null || outputPdf == null) {
                runCatching { inputTex?.close() }
                runCatching { outputPdf?.close() }
                closeBundleFds(siblingFiles)
                return result.apply {
                    putBoolean(PluginServiceKeys.KEY_OK, false)
                    putString(PluginServiceKeys.KEY_ERROR, "Missing input or output file descriptor")
                }
            }

            val binary = tectonicBinary()
            if (!binary.isFile || !binary.canExecute()) {
                runCatching { inputTex.close() }
                runCatching { outputPdf.close() }
                closeBundleFds(siblingFiles)
                return result.apply {
                    putBoolean(PluginServiceKeys.KEY_OK, false)
                    putBoolean(PluginServiceKeys.KEY_BINARY_MISSING, true)
                    putString(
                        PluginServiceKeys.KEY_ERROR,
                        "Tectonic native binary is not bundled in this plugin build (run plugins/latex/build-native.sh)."
                    )
                }
            }

            val workDir = File(cacheDir, "tex_work_${System.nanoTime()}").apply { mkdirs() }
            val safeName = PluginServiceKeys.sanitizeJobName(jobName)
            val texFile = File(workDir, "$safeName.tex")
            val pdfFile = File(workDir, "$safeName.pdf")
            val logBuf = StringBuffer()

            try {
                if (requestId > 0L && cancelledRequests.remove(requestId)) {
                    return result.apply {
                        putBoolean(PluginServiceKeys.KEY_OK, false)
                        putInt(PluginServiceKeys.KEY_EXIT_CODE, -2)
                        putString(PluginServiceKeys.KEY_ERROR, "LaTeX compilation cancelled")
                    }
                }
                check(texFile.canonicalPath.startsWith(workDir.canonicalPath + File.separator)) {
                    "Invalid LaTeX job name"
                }
                PluginFdTransfer.copyFdToFile(inputTex, texFile, maxBytes = PluginServiceKeys.MAX_TEX_BYTES)

                // Copy capped, strictly sanitized sibling assets (\input, images, .bib).
                if (siblingFiles != null) {
                    val keys = siblingFiles.keySet().take(PluginServiceKeys.MAX_SIBLING_FILES)
                    val workRootCanon = workDir.canonicalPath + File.separator
                    for (rawKey in keys) {
                        @Suppress("DEPRECATION")
                        val pfd = siblingFiles.getParcelable<ParcelFileDescriptor>(rawKey) ?: continue
                        val relPath = PluginServiceKeys.sanitizeRelativeFilename(rawKey)
                        if (relPath == null) {
                            runCatching { pfd.close() }
                            continue
                        }
                        val dest = File(workDir, relPath)
                        val destCanon = dest.canonicalPath
                        if (!destCanon.startsWith(workRootCanon) || destCanon == texFile.canonicalPath) {
                            runCatching { pfd.close() }
                            continue
                        }
                        dest.parentFile?.mkdirs()
                        PluginFdTransfer.copyFdToFile(pfd, dest, maxBytes = PluginServiceKeys.MAX_SIBLING_FILE_BYTES)
                    }
                }

                if (requestId > 0L && cancelledRequests.remove(requestId)) {
                    return result.apply {
                        putBoolean(PluginServiceKeys.KEY_OK, false)
                        putInt(PluginServiceKeys.KEY_EXIT_CODE, -2)
                        putString(PluginServiceKeys.KEY_ERROR, "LaTeX compilation cancelled")
                    }
                }

                val cmd = buildList {
                    add(binary.absolutePath)
                    if (PluginServiceKeys.isAllowedTectonicBundleUrl(bundleUrl)) {
                        add("--bundle")
                        add(bundleUrl!!)
                    }
                    // Sibling assets are already copied into workDir; never allow extra search paths,
                    // shell-escape, or unconfined filesystem access inside the plugin sandbox.
                    add("--untrusted")
                    add("--outdir")
                    add(workDir.absolutePath)
                    add(texFile.absolutePath)
                }

                runCatching { callback?.onStatus("Compiling LaTeX…") }
                val pb = ProcessBuilder(cmd).apply {
                    directory(workDir)
                    redirectErrorStream(true)
                    environment()["XDG_CACHE_HOME"] = File(filesDir, "tectonic-cache").apply { mkdirs() }.absolutePath
                    environment()["HOME"] = workDir.absolutePath
                    environment()["TECTONIC_UNTRUSTED_MODE"] = "1"
                }
                val proc = pb.start()
                if (requestId > 0L) {
                    activeProcesses[requestId] = proc
                    if (cancelledRequests.remove(requestId)) {
                        activeProcesses.remove(requestId, proc)
                        terminateProcess(proc)
                        return result.apply {
                            putBoolean(PluginServiceKeys.KEY_OK, false)
                            putInt(PluginServiceKeys.KEY_EXIT_CODE, -2)
                            putString(PluginServiceKeys.KEY_ERROR, "LaTeX compilation cancelled")
                        }
                    }
                }
                val startedAtMs = SystemClock.elapsedRealtime()
                val lastProgressAtMs = AtomicLong(startedAtMs)
                val readerThread = Thread {
                    runCatching {
                        BufferedReader(InputStreamReader(proc.inputStream)).useLines { lines ->
                            for (line in lines) {
                                if (line.startsWith("note: downloading ")) {
                                    lastProgressAtMs.set(SystemClock.elapsedRealtime())
                                }
                                if (logBuf.length < MAX_LOG_CHARS) {
                                    logBuf.append(line).append('\n')
                                }
                                runCatching { callback?.onLogLine(line) }
                            }
                        }
                    }
                }.apply { isDaemon = true; start() }

                var finished = false
                var timeoutMessage: String? = null
                while (true) {
                    if (proc.waitFor(POLL_INTERVAL_SECONDS, TimeUnit.SECONDS)) {
                        finished = true
                        break
                    }
                    val now = SystemClock.elapsedRealtime()
                    val totalElapsedMs = now - startedAtMs
                    val idleElapsedMs = now - lastProgressAtMs.get()
                    if (totalElapsedMs >= MAX_TOTAL_TIMEOUT_MS) {
                        timeoutMessage = "LaTeX compilation timed out after ${totalElapsedMs / 1000L}s"
                        Log.w(TAG, "timeout total requestId=$requestId elapsed=${totalElapsedMs}ms")
                        break
                    }
                    if (idleElapsedMs >= IDLE_TIMEOUT_MS) {
                        timeoutMessage = "LaTeX compilation timed out after ${idleElapsedMs / 1000L}s without download progress"
                        Log.w(TAG, "timeout idle requestId=$requestId idle=${idleElapsedMs}ms")
                        break
                    }
                }
                if (!finished) {
                    if (requestId > 0L) {
                        activeProcesses.remove(requestId, proc)
                    }
                    terminateProcess(proc)
                    readerThread.join(500L)
                    return result.apply {
                        putBoolean(PluginServiceKeys.KEY_OK, false)
                        putInt(PluginServiceKeys.KEY_EXIT_CODE, -1)
                        putString(PluginServiceKeys.KEY_ERROR, timeoutMessage ?: "LaTeX compilation timed out")
                        putString(PluginServiceKeys.KEY_LOG, logBuf.toString())
                    }
                }
                readerThread.join(1_000L)
                if (requestId > 0L && cancelledRequests.remove(requestId)) {
                    return result.apply {
                        putBoolean(PluginServiceKeys.KEY_OK, false)
                        putInt(PluginServiceKeys.KEY_EXIT_CODE, -2)
                        putString(PluginServiceKeys.KEY_ERROR, "LaTeX compilation cancelled")
                        putString(PluginServiceKeys.KEY_LOG, logBuf.toString())
                    }
                }
                val exitCode = proc.exitValue()
                if (exitCode == 0 && pdfFile.isFile && hasPdfMagic(pdfFile)) {
                    PluginFdTransfer.copyFileToFd(pdfFile, outputPdf, maxBytes = PluginServiceKeys.MAX_OUTPUT_PDF_BYTES)
                    return result.apply {
                        putBoolean(PluginServiceKeys.KEY_OK, true)
                        putInt(PluginServiceKeys.KEY_EXIT_CODE, 0)
                        putString(PluginServiceKeys.KEY_LOG, logBuf.toString())
                    }
                }
                return result.apply {
                    putBoolean(PluginServiceKeys.KEY_OK, false)
                    putInt(PluginServiceKeys.KEY_EXIT_CODE, exitCode)
                    putString(PluginServiceKeys.KEY_ERROR, "Compilation failed (exit code $exitCode)")
                    putString(PluginServiceKeys.KEY_LOG, logBuf.toString())
                }
            } catch (t: Throwable) {
                return result.apply {
                    putBoolean(PluginServiceKeys.KEY_OK, false)
                    putString(PluginServiceKeys.KEY_ERROR, t.message ?: t.javaClass.simpleName)
                    putString(PluginServiceKeys.KEY_LOG, logBuf.toString())
                }
            } finally {
                if (requestId > 0L) {
                    activeProcesses.remove(requestId)
                    cancelledRequests.remove(requestId)
                }
                runCatching { inputTex.close() }
                runCatching { outputPdf.close() }
                closeBundleFds(siblingFiles)
                workDir.deleteRecursively()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun closeBundleFds(bundle: Bundle?) {
        bundle ?: return
        for (key in bundle.keySet()) {
            @Suppress("DEPRECATION")
            runCatching { bundle.getParcelable<ParcelFileDescriptor>(key)?.close() }
        }
    }

    private fun hasPdfMagic(file: File): Boolean = runCatching {
        if (file.length() < 5L) return@runCatching false
        val header = ByteArray(5)
        file.inputStream().use { it.read(header) } == 5 &&
            String(header, Charsets.US_ASCII) == "%PDF-"
    }.getOrDefault(false)

    companion object {
        private const val TAG = "TectonicPluginService"
        private const val POLL_INTERVAL_SECONDS = 2L
        private const val IDLE_TIMEOUT_MS = 120_000L
        private const val MAX_TOTAL_TIMEOUT_MS = 360_000L
        private const val MAX_LOG_CHARS = 64 * 1024
        private const val MAX_CANCELLED_IDS = 256
    }
}
