package com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.BundleCompat
import com.techflyers.compose.file.explorer.App
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import moe.shizuku.api.BinderContainer
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Manages Shizuku, modern forks (Shevery, Nightzuku), and root (su) access for privileged file operations.
 */
object ShizukuManager {

    enum class AccessMode { NONE, SHIZUKU, ROOT }

    var accessMode by mutableStateOf(AccessMode.NONE)
        private set

    var isShizukuInstalled by mutableStateOf(false)
        private set

    var isShizukuGranted by mutableStateOf(false)
        private set

    var isBinderAlive by mutableStateOf(false)
        private set

    var permissionDeniedVersion by mutableIntStateOf(0)
        private set

    var isRootAvailable by mutableStateOf(false)
        private set

    var detectedManagerPackage by mutableStateOf<String?>(null)
        private set

    var detectedManagerName by mutableStateOf("Shizuku")
        private set

    val isShizukuReady get() = accessMode == AccessMode.SHIZUKU && isShizukuGranted
    val isPrivileged get() = accessMode != AccessMode.NONE

    private const val STAT_SEP = "::PRISM_SEP::"

    @Volatile
    private var cachedPreferredMode: AccessMode? = null

    private fun readPersistedMode(): AccessMode {
        cachedPreferredMode?.let { return it }
        if (!App.isInitialized) return AccessMode.NONE
        val raw = runCatching { globalClass.preferencesManager.shizukuAccessMode }.getOrDefault("NONE")
        return runCatching { AccessMode.valueOf(raw) }.getOrDefault(AccessMode.NONE).also {
            cachedPreferredMode = it
        }
    }

    private fun persistMode(mode: AccessMode) {
        cachedPreferredMode = mode
        if (!App.isInitialized) return
        runCatching { globalClass.preferencesManager.shizukuAccessMode = mode.name }
    }

    private fun logBreadcrumb(msg: String) {
        if (!App.isInitialized) return
        runCatching { logger.recordBreadcrumb("Shizuku", msg) }
    }

    // ─── Lifecycle ────────────────────────────────────────────────────────────

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        isBinderAlive = true
        logBreadcrumb("binderReceived")
        onShizukuBinderReceived()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        isBinderAlive = false
        logBreadcrumb("binderDead accessMode=$accessMode")
        if (accessMode == AccessMode.SHIZUKU) {
            accessMode = AccessMode.NONE
            isShizukuGranted = false
        }
    }

    private val requestResultListener = Shizuku.OnRequestPermissionResultListener { _, result ->
        isShizukuGranted = result == PackageManager.PERMISSION_GRANTED
        logBreadcrumb("permissionResult granted=$isShizukuGranted result=$result")
        if (isShizukuGranted) {
            accessMode = AccessMode.SHIZUKU
            persistMode(AccessMode.SHIZUKU)
        } else {
            permissionDeniedVersion++
        }
    }

    @Volatile
    private var listenersRegistered = false

    @Synchronized
    fun initialize() {
        logBreadcrumb("initialize start listenersRegistered=$listenersRegistered")
        // Register listeners and run binder/manager IPC off the main thread so startup never blocks or ANRs.
        thread(name = "ShizukuStatusCheck", isDaemon = true) {
            try {
                readPersistedMode()
                synchronized(this@ShizukuManager) {
                    if (!listenersRegistered) {
                        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                        Shizuku.addBinderDeadListener(binderDeadListener)
                        Shizuku.addRequestPermissionResultListener(requestResultListener)
                        listenersRegistered = true
                        logBreadcrumb("listeners registered")
                    }
                }
            } catch (t: Throwable) {
                logBreadcrumb("listener registration failed: ${t::class.java.simpleName}: ${t.message}")
                runCatching { logger.logError(t) }
            }
            try {
                checkStatus()
            } catch (t: Throwable) {
                logBreadcrumb("async checkStatus failed: ${t::class.java.simpleName}: ${t.message}")
                runCatching { logger.logError(t) }
            }
        }
    }

    @Synchronized
    fun cleanup() {
        if (!listenersRegistered) return
        try {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(requestResultListener)
            listenersRegistered = false
        } catch (t: Throwable) {
            logBreadcrumb("cleanup failed: ${t::class.java.simpleName}: ${t.message}")
        }
    }

    // ─── Status ───────────────────────────────────────────────────────────────

    fun checkStatus() {
        val preferredMode = readPersistedMode()

        // 1. Detect installed manager dynamically (Shevery, Nightzuku, official Shizuku, or any fork)
        detectManager()

        // 2. Check if Shizuku binder is alive directly (works with any manager, Sui, or root daemon)
        isBinderAlive = try {
            Shizuku.pingBinder()
        } catch (t: Throwable) {
            logBreadcrumb("pingBinder threw ${t::class.java.simpleName}: ${t.message}")
            false
        }

        // 3. If binder is not yet alive, attempt proactive ContentProvider binder fetch
        if (!isBinderAlive) {
            isBinderAlive = tryFetchBinder()
        }

        if (isBinderAlive) {
            onShizukuBinderReceived()
        }

        // Marked installed if binder is alive or any compatible manager package is detected
        isShizukuInstalled = isBinderAlive || detectedManagerPackage != null

        // Auto-select Shizuku mode if granted, or restore persisted ROOT preference on demand
        if (accessMode == AccessMode.NONE) {
            when {
                isShizukuGranted && preferredMode != AccessMode.ROOT -> accessMode = AccessMode.SHIZUKU
                preferredMode == AccessMode.ROOT -> {
                    isRootAvailable = checkRoot()
                    if (isRootAvailable) accessMode = AccessMode.ROOT
                }
            }
        }
        logBreadcrumb("checkStatus installed=$isShizukuInstalled pkg=$detectedManagerPackage binderAlive=$isBinderAlive granted=$isShizukuGranted mode=$accessMode preferred=$preferredMode")
    }

    /**
     * Dynamically autodetects any installed Shizuku-compatible manager application
     * (including official Shizuku, Shevery, Nightzuku, or future community forks)
     * without hardcoding any package names.
     */
    private fun detectManager() {
        val pm = globalClass.packageManager

        // 1. Dynamic autodetection via permission request Activity intent
        try {
            val intent = Intent("moe.shizuku.privileged.api.intent.action.REQUEST_PERMISSION")
            val resolveInfos = pm.queryIntentActivities(intent, 0)
            val info = resolveInfos.firstOrNull()?.activityInfo
            if (info != null && info.packageName != globalClass.packageName) {
                detectedManagerPackage = info.packageName
                val label = info.loadLabel(pm)?.toString()
                detectedManagerName = if (!label.isNullOrBlank()) label else "Shizuku"
                return
            }
        } catch (_: Exception) {}

        // 2. Dynamic autodetection via REQUEST_BINDER BroadcastReceiver intent
        try {
            val intent = Intent("rikka.shizuku.intent.action.REQUEST_BINDER")
            val resolveInfos = pm.queryBroadcastReceivers(intent, 0)
            val info = resolveInfos.firstOrNull()?.activityInfo
            if (info != null && info.packageName != globalClass.packageName) {
                detectedManagerPackage = info.packageName
                val label = info.loadLabel(pm)?.toString()
                detectedManagerName = if (!label.isNullOrBlank()) label else "Shizuku"
                return
            }
        } catch (_: Exception) {}

        // 3. Dynamic autodetection via ContentProvider authority
        try {
            val providerInfo = pm.resolveContentProvider("moe.shizuku.privileged.api.shizuku", 0)
            if (providerInfo != null && providerInfo.packageName != globalClass.packageName) {
                detectedManagerPackage = providerInfo.packageName
                val label = providerInfo.loadLabel(pm)?.toString()
                detectedManagerName = if (!label.isNullOrBlank()) label else "Shizuku"
                return
            }
        } catch (_: Exception) {}

        detectedManagerPackage = null
        detectedManagerName = "Shizuku"
    }

    /**
     * Proactively queries Shizuku ContentProvider authorities to retrieve and bind
     * the server binder directly via IPC without waiting for system broadcasts.
     */
    fun tryFetchBinder(): Boolean {
        try {
            if (Shizuku.pingBinder()) return true
        } catch (_: Exception) {}

        val authorities = linkedSetOf(
            "${globalClass.packageName}.shizuku",
            "moe.shizuku.privileged.api.shizuku"
        )
        detectedManagerPackage?.let { pkg ->
            authorities.add("$pkg.shizuku")
        }

        for (authority in authorities) {
            try {
                val uri = Uri.parse("content://$authority")
                val reply = globalClass.contentResolver.call(uri, "getBinder", null, Bundle())
                if (reply != null) {
                    reply.classLoader = BinderContainer::class.java.classLoader
                    val container = BundleCompat.getParcelable(
                        reply,
                        "moe.shizuku.privileged.api.intent.extra.BINDER",
                        BinderContainer::class.java
                    )
                    val binder = container?.binder
                    if (binder != null && binder.pingBinder()) {
                        Shizuku.onBinderReceived(binder, globalClass.packageName)
                        return true
                    }
                }
            } catch (_: Throwable) {}
        }

        return try {
            Shizuku.pingBinder()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Probes root availability on-demand (does NOT run on app startup).
     * Call this when opening the Privileged Access settings screen or when user opts into Root.
     */
    fun probeRoot(): Boolean {
        isRootAvailable = checkRoot()
        if (accessMode == AccessMode.NONE && isRootAvailable && !isShizukuGranted) {
            accessMode = AccessMode.ROOT
        }
        return isRootAvailable
    }

    private fun onShizukuBinderReceived() {
        try {
            isBinderAlive = Shizuku.pingBinder()
            isShizukuGranted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            val preferred = readPersistedMode()
            if (isShizukuGranted && accessMode == AccessMode.NONE && preferred != AccessMode.ROOT) {
                accessMode = AccessMode.SHIZUKU
            }
        } catch (t: Throwable) {
            logBreadcrumb("onShizukuBinderReceived threw ${t::class.java.simpleName}: ${t.message}")
        }
    }

    fun requestShizukuPermission() {
        try {
            if (!Shizuku.pingBinder()) {
                tryFetchBinder()
            }
            if (!Shizuku.pingBinder()) {
                logger.logWarning("Cannot request Shizuku permission: Binder is not alive")
                return
            }
            Shizuku.requestPermission(1001)
        } catch (t: Throwable) {
            logBreadcrumb("requestShizukuPermission threw ${t::class.java.simpleName}: ${t.message}")
            runCatching { logger.logError(t) }
        }
    }

    fun openManagerApp(context: Context): Boolean {
        val pkg = detectedManagerPackage ?: return false
        return try {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun openDownloadPage(context: Context) {
        openSheveryReleases(context)
    }

    fun openSheveryReleases(context: Context) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/HmnDev-Tech/shevery/releases")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {}
    }

    fun openShizukuPlayStore(context: Context) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=moe.shizuku.privileged.api")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(webIntent)
            } catch (_: Exception) {
                openShizukuReleases(context)
            }
        }
    }

    fun openShizukuReleases(context: Context) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RikkaApps/Shizuku/releases")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {}
    }

    fun updateAccessMode(mode: AccessMode) {
        accessMode = mode
        persistMode(mode)
        logBreadcrumb("updateAccessMode=$mode")
    }

    // ─── Shell Utility ────────────────────────────────────────────────────────

    fun escapeShellArg(arg: String): String {
        return "'" + arg.replace("'", "'\\''") + "'"
    }

    data class CommandResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String
    ) {
        val isSuccess: Boolean get() = exitCode == 0
    }

    // ─── Command execution ────────────────────────────────────────────────────

    /**
     * Executes a command in privileged shell and returns exitCode, stdout, and stderr.
     */
    fun executeCommand(command: String): CommandResult? {
        return when (accessMode) {
            AccessMode.SHIZUKU -> executeViaShizuku(command)
            AccessMode.ROOT -> executeViaRoot(command)
            AccessMode.NONE -> null
        }
    }

    /**
     * Runs a shell command with the current privileged access mode.
     * @return stdout output, or null on failure
     */
    fun runCommand(command: String): String? {
        val result = executeCommand(command) ?: return null
        return result.stdout
    }

    private fun executeViaShizuku(command: String): CommandResult? {
        return try {
            val newProcessMethod = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            newProcessMethod.isAccessible = true
            val process = newProcessMethod.invoke(
                null,
                arrayOf("sh", "-c", command),
                null,
                null
            ) as Process

            val stdout = BufferedReader(InputStreamReader(process.inputStream))
                .readLines()
                .joinToString("\n")
            val stderr = BufferedReader(InputStreamReader(process.errorStream))
                .readLines()
                .joinToString("\n")
            val exitCode = process.waitFor()

            if (exitCode != 0 && stderr.isNotBlank()) {
                logger.logWarning("Shizuku command exited with $exitCode: $command\nStderr: $stderr")
            }

            CommandResult(exitCode, stdout, stderr)
        } catch (t: Throwable) {
            logBreadcrumb("executeViaShizuku threw ${t::class.java.simpleName}: ${t.message}")
            runCatching { logger.logError(t) }
            null
        }
    }

    private fun executeViaRoot(command: String): CommandResult? {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
            val stdout = BufferedReader(InputStreamReader(process.inputStream))
                .readLines()
                .joinToString("\n")
            val stderr = BufferedReader(InputStreamReader(process.errorStream))
                .readLines()
                .joinToString("\n")
            val exitCode = process.waitFor()

            if (exitCode != 0 && stderr.isNotBlank()) {
                logger.logWarning("Root command exited with $exitCode: $command\nStderr: $stderr")
            }

            CommandResult(exitCode, stdout, stderr)
        } catch (t: Throwable) {
            logBreadcrumb("executeViaRoot threw ${t::class.java.simpleName}: ${t.message}")
            runCatching { logger.logError(t) }
            null
        }
    }

    // ─── Root detection ───────────────────────────────────────────────────────

    private fun checkRoot(): Boolean {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val finished = process.waitFor(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                return false
            }
            val output = BufferedReader(InputStreamReader(process.inputStream)).readLine() ?: ""
            output.contains("uid=0")
        } catch (_: Exception) {
            false
        }
    }

    // ─── Privileged File Operations ───────────────────────────────────────────

    fun createFile(path: String): Boolean {
        val cmd = "touch " + escapeShellArg(path)
        return executeCommand(cmd)?.isSuccess == true
    }

    fun createDirectory(path: String): Boolean {
        val cmd = "mkdir -p " + escapeShellArg(path)
        return executeCommand(cmd)?.isSuccess == true
    }

    fun delete(path: String): Boolean {
        val cmd = "rm -rf " + escapeShellArg(path)
        return executeCommand(cmd)?.isSuccess == true
    }

    fun rename(src: String, dst: String): Boolean {
        val cmd = "mv " + escapeShellArg(src) + " " + escapeShellArg(dst)
        return executeCommand(cmd)?.isSuccess == true
    }

    fun copy(src: String, dst: String): Boolean {
        val cmd = "cp -a " + escapeShellArg(src) + " " + escapeShellArg(dst) +
                " || cp -r " + escapeShellArg(src) + " " + escapeShellArg(dst)
        return executeCommand(cmd)?.isSuccess == true
    }

    fun exists(path: String): Boolean {
        val cmd = "[ -e " + escapeShellArg(path) + " ]"
        return executeCommand(cmd)?.isSuccess == true
    }

    fun isDirectory(path: String): Boolean {
        val cmd = "[ -d " + escapeShellArg(path) + " ]"
        return executeCommand(cmd)?.isSuccess == true
    }

    private fun executeWithStdin(command: String, stdinBytes: ByteArray): CommandResult? {
        return when (accessMode) {
            AccessMode.SHIZUKU -> try {
                val newProcessMethod = Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java
                )
                newProcessMethod.isAccessible = true
                val process = newProcessMethod.invoke(
                    null,
                    arrayOf("sh", "-c", command),
                    null,
                    null
                ) as Process
                runProcessWithStdin(process, stdinBytes, command, "Shizuku")
            } catch (t: Throwable) {
                logBreadcrumb("executeWithStdin(Shizuku) threw ${t::class.java.simpleName}: ${t.message}")
                runCatching { logger.logError(t) }
                null
            }
            AccessMode.ROOT -> try {
                val process = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
                runProcessWithStdin(process, stdinBytes, command, "Root")
            } catch (t: Throwable) {
                logBreadcrumb("executeWithStdin(Root) threw ${t::class.java.simpleName}: ${t.message}")
                runCatching { logger.logError(t) }
                null
            }
            AccessMode.NONE -> null
        }
    }

    private const val STDIN_COMMAND_TIMEOUT_SECONDS = 30L
    private const val STREAM_JOIN_TIMEOUT_MS = 2_000L

    private fun terminateProcess(process: Process) {
        process.destroy()
        try {
            if (!process.waitFor(1, TimeUnit.SECONDS)) {
                process.destroyForcibly()
            }
        } catch (_: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
        }
    }

    internal fun runProcessWithStdin(
        process: Process,
        stdinBytes: ByteArray,
        command: String,
        label: String,
        timeout: Long = STDIN_COMMAND_TIMEOUT_SECONDS,
        timeUnit: TimeUnit = TimeUnit.SECONDS,
        joinTimeoutMs: Long = STREAM_JOIN_TIMEOUT_MS
    ): CommandResult? {
        val outBuf = StringBuffer()
        val errBuf = StringBuffer()
        val outThread = Thread({
            try {
                outBuf.append(process.inputStream.bufferedReader().readText())
            } catch (_: Throwable) {
            }
        }, "ShizukuStdinOut").apply {
            isDaemon = true
            start()
        }
        val errThread = Thread({
            try {
                errBuf.append(process.errorStream.bufferedReader().readText())
            } catch (_: Throwable) {
            }
        }, "ShizukuStdinErr").apply {
            isDaemon = true
            start()
        }

        val writeErrorRef = AtomicReference<Throwable?>(null)
        val writeThread = Thread({
            try {
                process.outputStream.use { os ->
                    os.write(stdinBytes)
                    os.flush()
                }
            } catch (t: Throwable) {
                writeErrorRef.set(t)
            }
        }, "ShizukuStdinWrite").apply {
            isDaemon = true
            start()
        }

        val safeJoinMs = joinTimeoutMs.coerceAtLeast(0L)
        fun joinBounded(target: Thread) {
            if (safeJoinMs <= 0L) return
            try {
                target.join(safeJoinMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        fun joinWorkersBounded(includeWriter: Boolean = false) {
            if (includeWriter) joinBounded(writeThread)
            joinBounded(outThread)
            joinBounded(errThread)
        }

        fun logWarningSafe(msg: String, error: Throwable? = null) {
            if (!App.isInitialized) return
            try {
                logger.logWarning(msg)
                if (error != null) logger.logError(error)
            } catch (_: Throwable) {
            }
        }

        val timeoutNanos = timeUnit.toNanos(timeout).coerceAtLeast(0L)
        val startNanos = System.nanoTime()
        val timeoutDesc = "$timeout ${timeUnit.name.lowercase()}"

        return try {
            // Bound stdin writing to the shared command timeout so a stalled process
            // that stops draining stdin with a payload > pipe buffer cannot block forever.
            if (timeoutNanos > 0L) {
                val writeJoinMs = maxOf(1L, TimeUnit.NANOSECONDS.toMillis(timeoutNanos))
                writeThread.join(writeJoinMs)
            }
            if (writeThread.isAlive) {
                terminateProcess(process)
                joinWorkersBounded(includeWriter = true)
                logBreadcrumb("runProcessWithStdin($label) stdin write timed out after $timeoutDesc: $command")
                logWarningSafe("$label command stdin write timed out after $timeoutDesc: $command")
                return null
            }

            val writeError = writeErrorRef.get()
            if (writeError != null) {
                terminateProcess(process)
                joinWorkersBounded()
                val stderr = errBuf.toString()
                logBreadcrumb("runProcessWithStdin($label) stdin write failed: ${writeError::class.java.simpleName}: ${writeError.message}")
                val stderrSuffix = if (stderr.isNotBlank()) "\nStderr: $stderr" else ""
                logWarningSafe("$label stdin write failed for $command: ${writeError.message}$stderrSuffix", writeError)
                return null
            }

            val remainingNanos = (timeoutNanos - (System.nanoTime() - startNanos)).coerceAtLeast(0L)
            val finished = process.waitFor(remainingNanos, TimeUnit.NANOSECONDS)
            if (!finished) {
                terminateProcess(process)
                joinWorkersBounded()
                logBreadcrumb("runProcessWithStdin($label) timed out after $timeoutDesc: $command")
                logWarningSafe("$label command timed out after $timeoutDesc: $command")
                null
            } else {
                val exitCode = process.exitValue()
                joinWorkersBounded()
                val stderr = errBuf.toString()
                if (exitCode != 0 && stderr.isNotBlank()) {
                    logWarningSafe("$label command exited with $exitCode: $command\nStderr: $stderr")
                }
                CommandResult(exitCode, outBuf.toString(), stderr)
            }
        } catch (_: InterruptedException) {
            process.destroy()
            Thread.currentThread().interrupt()
            logBreadcrumb("runProcessWithStdin($label) interrupted: $command")
            logWarningSafe("$label command interrupted: $command")
            null
        }
    }

    fun getFileSizeAndMtime(path: String): Pair<Long, Long>? {
        val res = executeCommand("stat -c '%s|%Y' " + escapeShellArg(path)) ?: return null
        if (!res.isSuccess) return null
        val parts = res.stdout.trim().split('|')
        if (parts.size < 2) return null
        val size = parts[0].trim().toLongOrNull() ?: return null
        val mtimeMs = parts[1].trim().toLongOrNull()?.times(1000L) ?: 0L
        return size to mtimeMs
    }

    fun readText(path: String): String? {
        val cmd = "cat " + escapeShellArg(path)
        val res = executeCommand(cmd)
        return if (res?.isSuccess == true) res.stdout else null
    }

    fun writeText(path: String, content: String): Boolean =
        writeBytes(path, content.toByteArray(Charsets.UTF_8))

    fun readBytes(path: String): ByteArray? {
        val cmd = "base64 " + escapeShellArg(path)
        val res = executeCommand(cmd)
        if (res?.isSuccess == true) {
            if (res.stdout.isEmpty()) return ByteArray(0)
            return try {
                Base64.decode(res.stdout, Base64.DEFAULT)
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    fun writeBytes(path: String, bytes: ByteArray): Boolean {
        val cmd = "cat > " + escapeShellArg(path)
        return executeWithStdin(cmd, bytes)?.isSuccess == true
    }

    fun copyToLocal(privilegedSrc: String, localDst: File): Boolean {
        localDst.parentFile?.mkdirs()
        // Try direct cp first (if target directory is accessible to shell user)
        val cpCmd = "cp -a " + escapeShellArg(privilegedSrc) + " " + escapeShellArg(localDst.absolutePath)
        val cpRes = executeCommand(cpCmd)
        if (cpRes?.isSuccess == true && localDst.exists() && localDst.canRead()) {
            return true
        }
        // Fallback: pipe bytes
        val bytes = readBytes(privilegedSrc)
        if (bytes != null) {
            return try {
                localDst.writeBytes(bytes)
                true
            } catch (_: Exception) {
                false
            }
        }
        return false
    }

    fun copyFromLocal(localSrc: File, privilegedDst: String): Boolean {
        val cpCmd = "cp -a " + escapeShellArg(localSrc.absolutePath) + " " + escapeShellArg(privilegedDst)
        val cpRes = executeCommand(cpCmd)
        if (cpRes?.isSuccess == true && exists(privilegedDst)) {
            return true
        }
        return try {
            val bytes = localSrc.readBytes()
            writeBytes(privilegedDst, bytes)
        } catch (_: Exception) {
            false
        }
    }

    // ─── Privileged POSIX & SELinux Operations ───────────────────────────────

    fun chmod(path: String, modeOctal: String, recursive: Boolean = false): Boolean {
        val r = if (recursive) "-R " else ""
        val cmd = "chmod $r$modeOctal " + escapeShellArg(path)
        return executeCommand(cmd)?.isSuccess == true
    }

    fun chown(path: String, uid: Int, gid: Int, recursive: Boolean = false): Boolean {
        val r = if (recursive) "-R " else ""
        val groupPart = if (gid >= 0) ":$gid" else ""
        val cmd = "chown $r$uid$groupPart " + escapeShellArg(path)
        return executeCommand(cmd)?.isSuccess == true
    }

    fun chcon(path: String, context: String, recursive: Boolean = false): Boolean {
        val r = if (recursive) "-R " else ""
        val cmd = "chcon $r" + escapeShellArg(context) + " " + escapeShellArg(path)
        return executeCommand(cmd)?.isSuccess == true
    }

    fun restorecon(path: String, recursive: Boolean = false): Boolean {
        val r = if (recursive) "-R " else ""
        val cmd = "restorecon $r" + escapeShellArg(path)
        return executeCommand(cmd)?.isSuccess == true
    }

    // ─── File listing ─────────────────────────────────────────────────────────

    /**
     * Lists files in the given directory path using privileged shell.
     * Uses `find <dir> -mindepth 1 -maxdepth 1 -exec stat -c "%F|%s|%Y|%n|%N" {} +`
     * to detect symbolic links, permissions, size, and mod times.
     */
    fun listFiles(dirPath: String): List<ShizukuFileEntry> {
        val cleanPath = if (dirPath.length > 1 && dirPath.endsWith("/")) {
            dirPath.removeSuffix("/")
        } else {
            dirPath
        }
        val safePath = escapeShellArg(cleanPath)

        val fmt = "%F$STAT_SEP%s$STAT_SEP%Y$STAT_SEP%n$STAT_SEP%N"
        val command = "find $safePath -mindepth 1 -maxdepth 1 -exec stat -c \"$fmt\" {} + 2>/dev/null || " +
                "stat -c \"$fmt\" $safePath/* 2>/dev/null || " +
                "find $safePath -mindepth 1 -maxdepth 1 -exec stat -L -c \"%F$STAT_SEP%s$STAT_SEP%Y$STAT_SEP%n\" {} + 2>/dev/null"

        val output = runCommand(command) ?: return emptyList()
        return parseStatOutput(output)
    }

    internal fun parseStatOutput(output: String, separator: String = STAT_SEP): List<ShizukuFileEntry> {
        return output.lines()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                try {
                    val effectiveSep = if (line.contains(separator)) separator else "|"
                    val parts = line.split(effectiveSep, limit = 5)
                    if (parts.size >= 4) {
                        val type = parts[0].trim().lowercase()
                        val size = parts[1].trim().toLongOrNull() ?: 0L
                        val modTime = parts[2].trim().toLongOrNull()?.times(1000L) ?: 0L
                        val fullPath = parts[3].trim()
                        val name = fullPath.substringAfterLast("/")
                        if (name.isNotEmpty() && name != "." && name != "..") {
                            val isSymlink = type.contains("symbolic") || type.contains("link")
                            val rawTarget = if (isSymlink && parts.size >= 5) {
                                parts[4].substringAfter("->", "").trim().trim('\'', '"')
                            } else null
                            val target = if (rawTarget.isNullOrEmpty()) null else rawTarget
                            val isDir = type.contains("directory")

                            ShizukuFileEntry(
                                name = name,
                                path = fullPath,
                                isDirectory = isDir,
                                size = size,
                                lastModified = modTime,
                                isSymbolicLink = isSymlink,
                                isSymbolicLinkBroken = false,
                                symbolicLinkTarget = target
                            )
                        } else null
                    } else null
                } catch (_: Exception) {
                    null
                }
            }
    }
}

data class ShizukuFileEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val isSymbolicLink: Boolean = false,
    val isSymbolicLinkBroken: Boolean = false,
    val symbolicLinkTarget: String? = null
)
