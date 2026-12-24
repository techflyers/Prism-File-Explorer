package com.techflyers.compose.file.explorer.plugin

import android.content.Context
import android.os.Bundle
import android.os.ParcelFileDescriptor
import com.techflyers.compose.file.explorer.common.NativeBinaryResult
import com.techflyers.prism.plugin.api.ITectonicCallback
import com.techflyers.prism.plugin.api.ITectonicService
import com.techflyers.prism.plugin.api.PluginFdTransfer
import com.techflyers.prism.plugin.api.PluginProtocol
import com.techflyers.prism.plugin.api.PluginServiceClient
import com.techflyers.prism.plugin.api.PluginServiceKeys
import com.techflyers.prism.plugin.api.PluginSessionGuard
import com.techflyers.prism.plugin.api.PrismPlugin
import java.io.File
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong

/**
 * Host IPC client delegating LaTeX-to-PDF compilation to the isolated `plugins/latex` APK
 * strictly over `ParcelFileDescriptor`s.
 *
 * Uses a single process-wide [PluginServiceClient] so the executor pool and
 * [PluginSessionGuard] crash-fingerprint cache persist across calls.
 */
object LatexPluginClient {
    private const val COMPILE_TIMEOUT_MS = 375_000L
    private const val MAX_SIBLING_DEPTH = 6
    private const val MAX_CANCELLED_IDS = 128

    private val allowedSiblingExts = setOf(
        "tex", "sty", "cls", "bib", "bst", "png", "jpg", "jpeg", "pdf", "svg", "eps"
    )
    private val requestSeq = AtomicLong(1L)
    private val activeServices = ConcurrentHashMap<Long, ITectonicService>()
    private val cancelledRequests: MutableSet<Long> =
        Collections.newSetFromMap(ConcurrentHashMap<Long, Boolean>())
    private val cancelledOrder = ConcurrentLinkedQueue<Long>()

    @Volatile
    private var appContextRef: Context? = null

    private val client = PluginServiceClient(
        plugin = PrismPlugin.LATEX,
        distribution = HostPluginRegistry.distribution,
        allowDebugSuffix = HostPluginRegistry.allowDebugSuffix,
        trustPolicyProvider = HostPluginRegistry::trustPolicy,
        userApprovedCertsProvider = {
            appContextRef?.let(HostPluginRegistry::loadApprovedCerts).orEmpty()
        },
        metadataReader = { binder ->
            val svc = ITectonicService.Stub.asInterface(binder)
                ?: throw IllegalStateException("Null ITectonicService binder")
            PluginProtocol.PluginMetadata(
                pluginId = svc.pluginId.orEmpty(),
                protocolVersion = svc.protocolVersion,
                engineVersion = svc.engineVersion.orEmpty(),
                remotePid = svc.pid
            )
        }
    )

    fun nextRequestId(): Long = requestSeq.getAndIncrement()

    fun cancelCompile(requestId: Long) {
        if (requestId <= 0L) return
        val svc = activeServices[requestId]
        if (svc != null) {
            Thread({
                runCatching { svc.cancelCompile(requestId) }
            }, "prism-tex-cancel").apply { isDaemon = true; start() }
        } else {
            if (cancelledRequests.add(requestId)) {
                cancelledOrder.add(requestId)
                while (cancelledOrder.size > MAX_CANCELLED_IDS) {
                    val oldest = cancelledOrder.poll() ?: break
                    cancelledRequests.remove(oldest)
                }
            }
        }
    }

    fun isTrustedPluginAvailable(context: Context): Boolean =
        HostPluginRegistry.inspect(context, PrismPlugin.LATEX) is HostPluginRegistry.PluginInstallState.InstalledTrusted

    private fun collectSiblingFiles(
        siblingDir: File,
        inputTex: File,
        siblingFds: Bundle,
        openedFds: MutableList<ParcelFileDescriptor>
    ) {
        val rootCanon = runCatching { siblingDir.canonicalPath + File.separator }.getOrNull() ?: return
        val inputCanon = runCatching { inputTex.canonicalPath }.getOrNull()
        val stack = ArrayDeque<Pair<File, Int>>()
        stack.addLast(siblingDir to 0)
        var added = 0
        while (stack.isNotEmpty() && added < PluginServiceKeys.MAX_SIBLING_FILES) {
            val (dir, depth) = stack.removeFirst()
            val children = dir.listFiles() ?: continue
            for (child in children.sortedBy { it.name }) {
                if (added >= PluginServiceKeys.MAX_SIBLING_FILES) break
                val isSymlink = runCatching { Files.isSymbolicLink(child.toPath()) }.getOrDefault(true)
                if (isSymlink) continue
                val childCanon = runCatching { child.canonicalPath }.getOrNull() ?: continue
                if (!childCanon.startsWith(rootCanon)) continue
                if (child.isDirectory) {
                    if (depth < MAX_SIBLING_DEPTH) {
                        stack.addLast(child to (depth + 1))
                    }
                    continue
                }
                if (!child.isFile) continue
                if (inputCanon != null && childCanon == inputCanon) continue
                if (child.extension.lowercase() !in allowedSiblingExts) continue
                if (child.length() > PluginServiceKeys.MAX_SIBLING_FILE_BYTES) continue
                val relRaw = runCatching { child.relativeTo(siblingDir).invariantSeparatorsPath }.getOrNull() ?: continue
                val relSafe = PluginServiceKeys.sanitizeRelativeFilename(relRaw) ?: continue
                runCatching {
                    val pfd = PluginFdTransfer.openReadOnly(child)
                    openedFds.add(pfd)
                    siblingFds.putParcelable(relSafe, pfd)
                    added++
                }
            }
        }
    }

    fun compile(
        context: Context,
        inputTex: File,
        outputPdf: File,
        jobName: String,
        siblingDir: File?,
        untrusted: Boolean,
        bundleUrl: String?,
        requestId: Long = nextRequestId(),
        onStatus: (String) -> Unit = {},
        onOutputLine: (String) -> Unit = {}
    ): NativeBinaryResult? {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        if (!isTrustedPluginAvailable(appCtx)) return null
        if (cancelledRequests.remove(requestId)) {
            return NativeBinaryResult(exitCode = -2, output = "LaTeX compilation cancelled")
        }
        val fp = PluginSessionGuard.ResourceFingerprint(
            id = "tex:${inputTex.name}",
            length = inputTex.length(),
            lastModified = inputTex.lastModified()
        )
        val siblingFds = Bundle()
        val openedFds = ArrayList<ParcelFileDescriptor>()
        try {
            val inPfd = PluginFdTransfer.openReadOnly(inputTex).also { openedFds.add(it) }
            val outPfd = PluginFdTransfer.openWriteTruncate(outputPdf).also { openedFds.add(it) }

            if (!untrusted && siblingDir != null && siblingDir.isDirectory) {
                collectSiblingFiles(siblingDir, inputTex, siblingFds, openedFds)
            }

            val cb = object : ITectonicCallback.Stub() {
                override fun onLogLine(line: String?) {
                    if (line != null) runCatching { onOutputLine(line) }
                }

                override fun onStatus(message: String?) {
                    if (message != null) runCatching { onStatus(message) }
                }
            }

            val res = client.callGuarded(appCtx, fp, timeoutMs = COMPILE_TIMEOUT_MS) { ready ->
                val svc = ITectonicService.Stub.asInterface(ready.binder)
                    ?: throw IllegalStateException("Null ITectonicService binder")
                if (!svc.isBinaryAvailable) {
                    return@callGuarded null
                }
                activeServices[requestId] = svc
                if (cancelledRequests.remove(requestId)) {
                    runCatching { svc.cancelCompile(requestId) }
                    return@callGuarded Bundle().apply {
                        putBoolean(PluginServiceKeys.KEY_OK, false)
                        putInt(PluginServiceKeys.KEY_EXIT_CODE, -2)
                        putString(PluginServiceKeys.KEY_ERROR, "LaTeX compilation cancelled")
                    }
                }
                svc.compileWithRequestId(requestId, inPfd, jobName, siblingFds, untrusted, bundleUrl, outPfd, cb)
            }
            val bundle = res.getOrElse { t ->
                outputPdf.delete()
                return NativeBinaryResult(
                    exitCode = -1,
                    output = t.message ?: "LaTeX plugin error"
                )
            } ?: return null

            val ok = bundle.getBoolean(PluginServiceKeys.KEY_OK, false)
            val exitCode = bundle.getInt(PluginServiceKeys.KEY_EXIT_CODE, if (ok) 0 else -1)
            val log = bundle.getString(PluginServiceKeys.KEY_LOG).orEmpty()
            val err = bundle.getString(PluginServiceKeys.KEY_ERROR).orEmpty()
            if (!ok) {
                outputPdf.delete()
            }
            return NativeBinaryResult(
                exitCode = exitCode,
                output = formatCompileOutput(ok = ok, log = log, err = err)
            )
        } finally {
            activeServices.remove(requestId)
            cancelledRequests.remove(requestId)
            openedFds.forEach { runCatching { it.close() } }
            client.unbind(appCtx, killRemote = false)
        }
    }

    internal fun formatCompileOutput(ok: Boolean, log: String, err: String): String = when {
        ok -> if (log.isNotBlank()) log else err
        err.isBlank() -> log
        log.isBlank() -> err
        log.contains(err) -> log
        else -> "$err\n\n$log"
    }
}
