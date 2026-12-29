package com.techflyers.prism.plugin.office

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.Os
import com.techflyers.prism.plugin.api.IOfficeService
import com.techflyers.prism.plugin.api.PluginCatalog
import com.techflyers.prism.plugin.api.PluginDistribution
import com.techflyers.prism.plugin.api.PluginFdTransfer
import com.techflyers.prism.plugin.api.PluginProtocol
import com.techflyers.prism.plugin.api.PluginServiceKeys
import com.techflyers.prism.plugin.api.PluginTrustVerifier
import com.techflyers.prism.plugin.api.PrismPlugin
import org.libreoffice.kit.LibreOfficeKit
import org.libreoffice.kit.Office
import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Zero-permission, UID-isolated LibreOffice-Lite conversion plugin service.
 *
 * Security invariants:
 * - Mutual host UID + signing certificate check before reading any FD.
 * - Strict `ParcelFileDescriptor` data plane (no raw host paths).
 * - Export format restricted to [PluginServiceKeys.ALLOWED_OFFICE_FORMATS].
 * - Serialized single-thread LibreOfficeKit execution (LOK has global mutable state).
 * - XML-escaped fontconfig paths and automatic idle teardown.
 */
class OfficePluginService : Service() {

    private class ConversionException(message: String, val needsPassword: Boolean = false) : Exception(message)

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

    private lateinit var worker: HandlerThread
    private lateinit var workerHandler: Handler

    override fun onCreate() {
        super.onCreate()
        synchronized(idleLock) {
            mainHandler.removeCallbacks(idleKill)
        }
        worker = HandlerThread("office-lok-worker").apply { start() }
        workerHandler = Handler(worker.looper)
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

    private fun loNativeLib(): File = File(applicationInfo.nativeLibraryDir, "liblo-native-code.so")

    private fun hasFundamentalRc(): Boolean = try {
        assets.open(FUNDAMENTAL_RC_ASSET).use { it.read() >= 0 }
    } catch (_: Throwable) {
        false
    }

    private fun closeQuietly(closeable: Closeable?) {
        try {
            closeable?.close()
        } catch (_: Throwable) {
        }
    }

    private fun okBundle(): Bundle = Bundle().apply {
        putBoolean(PluginServiceKeys.KEY_OK, true)
    }

    private fun failBundle(
        error: String,
        binaryMissing: Boolean = false,
        needsPassword: Boolean = false
    ): Bundle = Bundle().apply {
        putBoolean(PluginServiceKeys.KEY_OK, false)
        putString(PluginServiceKeys.KEY_ERROR, error)
        if (binaryMissing) putBoolean(PluginServiceKeys.KEY_BINARY_MISSING, true)
        if (needsPassword) putBoolean(PluginServiceKeys.KEY_NEEDS_PASSWORD, true)
    }

    private fun onCallFinished() {
        synchronized(idleLock) {
            activeCalls = (activeCalls - 1).coerceAtLeast(0)
            if (activeCalls == 0 && !shuttingDown) {
                mainHandler.removeCallbacks(idleKill)
                mainHandler.postDelayed(idleKill, IDLE_KILL_MS)
            }
        }
    }

    private val binder = object : IOfficeService.Stub() {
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
            return PrismPlugin.OFFICE.slug
        }

        override fun getPid(): Int {
            verifyCaller()
            return Process.myPid()
        }

        override fun isNativeEngineReady(): Boolean {
            verifyCaller()
            return loNativeLib().isFile && hasFundamentalRc()
        }

        override fun convert(
            input: ParcelFileDescriptor?,
            fileExt: String?,
            format: String?,
            password: String?,
            output: ParcelFileDescriptor?
        ): Bundle {
            verifyCaller()
            if (input == null || output == null) {
                closeQuietly(input)
                closeQuietly(output)
                return failBundle("Missing input or output file descriptor")
            }

            if (!loNativeLib().isFile || !hasFundamentalRc()) {
                closeQuietly(input)
                closeQuietly(output)
                return failBundle(
                    "LibreOffice native runtime or assets are not bundled in this plugin build (run plugins/office/build-native.sh).",
                    binaryMissing = true
                )
            }

            val ext = PluginServiceKeys.sanitizeExtension(fileExt).ifEmpty { "docx" }
            val normalizedFormat = format?.trim()?.lowercase()
            val outFormat = when {
                normalizedFormat.isNullOrEmpty() -> "pdf"
                normalizedFormat in PluginServiceKeys.ALLOWED_OFFICE_FORMATS -> normalizedFormat
                else -> {
                    closeQuietly(input)
                    closeQuietly(output)
                    return failBundle("Unsupported export format: $format")
                }
            }
            val resultRef = AtomicReference<Bundle?>()
            val latch = CountDownLatch(1)

            synchronized(idleLock) {
                if (shuttingDown) {
                    closeQuietly(input)
                    closeQuietly(output)
                    return failBundle("Office plugin process is shutting down")
                }
                mainHandler.removeCallbacks(idleKill)
                activeCalls++
            }

            val posted = workerHandler.post {
                val workDir = File(cacheDir, "office_work_${System.nanoTime()}").apply { mkdirs() }
                val inFile = File(workDir, "in.$ext")
                val outFile = File(workDir, "out.$outFormat")
                val result = try {
                    PluginFdTransfer.copyFdToFile(input, inFile, maxBytes = PluginServiceKeys.MAX_OFFICE_INPUT_BYTES)
                    runConversionLocked(applicationContext, inFile, outFile, outFormat, password)
                    if (!outFile.isFile || outFile.length() == 0L) {
                        failBundle("LibreOffice produced an empty $outFormat output")
                    } else {
                        PluginFdTransfer.copyFileToFd(
                            outFile,
                            output,
                            maxBytes = PluginServiceKeys.MAX_OFFICE_OUTPUT_BYTES
                        )
                        okBundle()
                    }
                } catch (e: ConversionException) {
                    failBundle(e.message ?: "Conversion failed", needsPassword = e.needsPassword)
                } catch (t: Throwable) {
                    failBundle(t.message ?: t.javaClass.simpleName)
                } finally {
                    closeQuietly(input)
                    closeQuietly(output)
                    outFile.delete()
                    inFile.delete()
                    workDir.deleteRecursively()
                    onCallFinished()
                }
                resultRef.set(result)
                latch.countDown()
            }

            if (!posted) {
                closeQuietly(input)
                closeQuietly(output)
                onCallFinished()
                return failBundle("Office plugin worker thread is shutting down")
            }

            return try {
                if (!latch.await(CONVERSION_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    // Cross-UID killProcess() from host fails with EPERM; self-terminate after
                    // flushing the Binder reply so lokLock does not stay permanently wedged.
                    synchronized(idleLock) {
                        shuttingDown = true
                        mainHandler.removeCallbacks(idleKill)
                        mainHandler.postDelayed(forceKill, TIMEOUT_KILL_GRACE_MS)
                    }
                    failBundle("LibreOffice conversion timed out")
                } else {
                    resultRef.get() ?: failBundle("Office plugin produced no result")
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                failBundle("Office conversion interrupted")
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder {
        synchronized(idleLock) {
            mainHandler.removeCallbacks(idleKill)
        }
        return binder
    }

    override fun onDestroy() {
        synchronized(idleLock) {
            mainHandler.removeCallbacks(idleKill)
            if (activeCalls == 0 && !shuttingDown) {
                mainHandler.postDelayed(idleKill, IDLE_KILL_MS)
            }
        }
        worker.quitSafely()
        super.onDestroy()
    }

    companion object {
        private const val IDLE_KILL_MS = 60_000L
        // Stay below the host's default 90 s IPC timeout so a hung LOK conversion replies
        // with a timeout error and self-terminates before the host abandons the call.
        private const val CONVERSION_TIMEOUT_MS = 85_000L
        private const val TIMEOUT_KILL_GRACE_MS = 200L
        private const val FUNDAMENTAL_RC_ASSET = "program/fundamentalrc"
        private const val VERSION_RC_ASSET = "program/versionrc"
        private const val UNPACK_ROOT_ASSET = "unpack"
        private const val UNPACK_STAMP_FILE = ".prism_lo_assets_stamp"
        private const val FONTS_CONF_REL = "etc/fonts/fonts.conf"

        private val REQUIRED_UNPACKED_FILES = listOf(
            "program/sofficerc",
            "program/udkapi.rdb",
            "program/offapi.rdb",
            "program/oovbaapi.rdb"
        )

        private val mainHandler = Handler(Looper.getMainLooper())
        private val idleLock = Any()
        private var activeCalls = 0
        private var shuttingDown = false
        private val forceKill = Runnable {
            Process.killProcess(Process.myPid())
        }
        private val idleKill = Runnable {
            val shouldKill = synchronized(idleLock) {
                if (activeCalls == 0) {
                    shuttingDown = true
                    true
                } else {
                    false
                }
            }
            if (shouldKill) {
                Process.killProcess(Process.myPid())
            }
        }

        private val lokLock = Any()

        @Volatile
        private var nativeLoaded = false

        @Volatile
        private var nativeInitialized = false

        @Volatile
        private var officeInstance: Office? = null

        private fun runConversionLocked(
            app: Context,
            inFile: File,
            outFile: File,
            outFormat: String,
            password: String?
        ) = synchronized(lokLock) {
            val office = ensureStartedLocked(app)
            val inUrl = Uri.fromFile(inFile).toString()
            val outUrl = Uri.fromFile(outFile).toString()

            var requestedPassword = false
            var passwordAttempted = false
            office.setOptionalFeatures(Office.FEATURE_DOCUMENT_PASSWORD)
            office.callback = { type, payload ->
                if (type == Office.LOK_CALLBACK_DOCUMENT_PASSWORD) {
                    requestedPassword = true
                    val url = payload?.takeIf { it.isNotBlank() } ?: inUrl
                    val reply = if (!passwordAttempted && !password.isNullOrEmpty()) {
                        passwordAttempted = true
                        password
                    } else {
                        null
                    }
                    office.setDocumentPassword(url, reply)
                }
            }
            val doc = try {
                office.documentLoad(inUrl)
            } finally {
                office.callback = null
            }

            if (doc == null) {
                if (requestedPassword && password == null) {
                    throw ConversionException("Password required", needsPassword = true)
                }
                if (requestedPassword) {
                    throw ConversionException("Incorrect password", needsPassword = true)
                }
                throw ConversionException(office.getError() ?: "Failed to open document")
            }

            try {
                outFile.parentFile?.mkdirs()
                outFile.delete()
                doc.saveAs(outUrl, outFormat, "")
                if (!outFile.isFile || outFile.length() == 0L) {
                    throw ConversionException(office.getError() ?: "Failed to export $outFormat")
                }
            } finally {
                doc.destroy()
            }
        }

        private fun ensureStartedLocked(app: Context): Office {
            officeInstance?.let { return it }

            val dataDir = File(app.applicationInfo.dataDir)
            val cacheDir = app.cacheDir.apply { mkdirs() }
            val tmpDir = File(cacheDir, "office-tmp").apply { mkdirs() }
            val homeDir = File(app.filesDir, "office-home").apply { mkdirs() }
            val unoRoot = File(cacheDir, "uno_packages").apply { mkdirs() }
            val sharedPackagesCache = File(unoRoot, "shared").apply { mkdirs() }
            val userPackagesCache = File(unoRoot, "user").apply { mkdirs() }
            val bundledExtensions = File(unoRoot, "bundled").apply { mkdirs() }
            val bundledExtensionsUser = File(unoRoot, "bundled_user").apply { mkdirs() }
            val sharedExtensionsUser = File(unoRoot, "shared_user").apply { mkdirs() }
            val tmpExtensions = File(unoRoot, "tmp").apply { mkdirs() }

            unpackAssetsIfNeeded(app.assets, dataDir)
            val (fontsDir, confFile) = writeSafeFontConfig(dataDir, cacheDir)

            if (!nativeLoaded) {
                System.loadLibrary("lo-native-code")
                nativeLoaded = true
            }

            val env = listOf(
                "FONTCONFIG_FILE" to confFile.absolutePath,
                "FONTCONFIG_PATH" to fontsDir.absolutePath,
                "XDG_CACHE_HOME" to cacheDir.absolutePath,
                "HOME" to homeDir.absolutePath,
                "TMPDIR" to tmpDir.absolutePath,
                "UNO_SHARED_PACKAGES_CACHE" to Uri.fromFile(sharedPackagesCache).toString(),
                "UNO_USER_PACKAGES_CACHE" to Uri.fromFile(userPackagesCache).toString(),
                "BUNDLED_EXTENSIONS" to Uri.fromFile(bundledExtensions).toString(),
                "BUNDLED_EXTENSIONS_USER" to Uri.fromFile(bundledExtensionsUser).toString(),
                "SHARED_EXTENSIONS_USER" to Uri.fromFile(sharedExtensionsUser).toString(),
                "TMP_EXTENSIONS" to Uri.fromFile(tmpExtensions).toString(),
                "SAL_LOG" to "-WARN-INFO",
                "SAL_LOK_OPTIONS" to "compact_fonts"
            )
            for ((k, v) in env) {
                try {
                    Os.setenv(k, v, true)
                } catch (_: Throwable) {
                }
                LibreOfficeKit.putenv("$k=$v")
            }

            if (!nativeInitialized) {
                LibreOfficeKit.redirectStdio(true)
                val ok = LibreOfficeKit.initializeNative(
                    dataDir.absolutePath,
                    tmpDir.absolutePath,
                    app.packageResourcePath,
                    app.assets
                )
                if (!ok) {
                    throw ConversionException("LibreOfficeKit failed to initialize")
                }
                nativeInitialized = true
            }
            val handle = LibreOfficeKit.getLibreOfficeKitHandle()
                ?: throw ConversionException("LibreOfficeKit returned a null handle")
            return Office(handle).also { officeInstance = it }
        }

        private fun unpackAssetsIfNeeded(assets: AssetManager, dataDir: File) {
            val versionRc = try {
                assets.open(VERSION_RC_ASSET).bufferedReader().use { it.readText() }.trim()
            } catch (_: Throwable) {
                "unknown"
            }
            val expectedStamp = "${BuildConfig.VERSION_CODE}|$versionRc"
            val stampFile = File(dataDir, UNPACK_STAMP_FILE)
            val currentStamp = try {
                if (stampFile.isFile) stampFile.readText().trim() else null
            } catch (_: Throwable) {
                null
            }
            val filesPresent = REQUIRED_UNPACKED_FILES.all { File(dataDir, it).isFile }
            if (currentStamp == expectedStamp && filesPresent) {
                return
            }

            copyAssetTree(assets, UNPACK_ROOT_ASSET, "", dataDir)

            val missing = REQUIRED_UNPACKED_FILES.filterNot { File(dataDir, it).isFile }
            if (missing.isNotEmpty()) {
                throw ConversionException("Missing unpacked LibreOffice asset(s): ${missing.joinToString(", ")}")
            }

            val stampTmp = File(dataDir, "$UNPACK_STAMP_FILE.tmp")
            stampTmp.writeText(expectedStamp)
            if (!stampTmp.renameTo(stampFile)) {
                stampFile.writeText(expectedStamp)
                stampTmp.delete()
            }
        }

        private fun copyAssetTree(
            assets: AssetManager,
            assetPath: String,
            relPath: String,
            targetRoot: File
        ) {
            val children = assets.list(assetPath)
            if (children.isNullOrEmpty()) {
                if (relPath.isEmpty() || relPath == FONTS_CONF_REL) return
                val sanitized = PluginServiceKeys.sanitizeRelativeFilename(relPath) ?: return
                val dest = File(targetRoot, sanitized)
                dest.parentFile?.mkdirs()
                val tmp = File(dest.parentFile, "${dest.name}.tmp")
                try {
                    assets.open(assetPath).use { input ->
                        FileOutputStream(tmp).use { output ->
                            input.copyTo(output)
                            output.fd.sync()
                        }
                    }
                    if (!tmp.renameTo(dest)) {
                        dest.delete()
                        if (!tmp.renameTo(dest)) {
                            tmp.copyTo(dest, overwrite = true)
                            tmp.delete()
                        }
                    }
                } catch (_: FileNotFoundException) {
                    tmp.delete()
                } catch (t: Throwable) {
                    tmp.delete()
                    throw t
                }
                return
            }

            for (child in children) {
                val childAsset = "$assetPath/$child"
                val childRel = if (relPath.isEmpty()) child else "$relPath/$child"
                copyAssetTree(assets, childAsset, childRel, targetRoot)
            }
        }

        private fun writeSafeFontConfig(dataDir: File, cacheDir: File): Pair<File, File> {
            val fontsDir = File(dataDir, "etc/fonts").apply { mkdirs() }
            val fcCache = File(cacheDir, "fontconfig").apply { mkdirs() }
            val dirs = (
                listOf("/system/fonts", "/product/fonts", "/system/product/fonts") +
                    listOf("user/fonts", "share/fonts", "share/fonts/truetype")
                        .map { File(dataDir, it).absolutePath }
                ).filter { File(it).isDirectory }

            fun alias(from: String, to: String): String =
                "  <alias binding=\"same\"><family>$from</family><prefer><family>$to</family></prefer></alias>\n"

            val conf = buildString {
                append("<?xml version=\"1.0\"?>\n<!DOCTYPE fontconfig SYSTEM \"fonts.dtd\">\n<fontconfig>\n")
                for (dir in dirs) {
                    append("  <dir>").append(PluginServiceKeys.xmlEscapeAttr(dir)).append("</dir>\n")
                }
                append("  <cachedir>")
                    .append(PluginServiceKeys.xmlEscapeAttr(fcCache.absolutePath))
                    .append("</cachedir>\n")
                append(alias("Calibri", "Carlito"))
                append(alias("Cambria", "Caladea"))
                append(alias("Arial", "Liberation Sans"))
                append(alias("Helvetica", "Liberation Sans"))
                append(alias("Arial Narrow", "Liberation Sans Narrow"))
                append(alias("Times New Roman", "Liberation Serif"))
                append(alias("Times", "Liberation Serif"))
                append(alias("Courier New", "Liberation Mono"))
                append(alias("Courier", "Liberation Mono"))
                append(alias("sans-serif", "Roboto"))
                append(alias("serif", "Noto Serif"))
                append(alias("monospace", "Droid Sans Mono"))
                append("</fontconfig>\n")
            }

            val confFile = File(fontsDir, "fonts.conf")
            if (!confFile.isFile || confFile.readText() != conf) {
                val tmp = File(fontsDir, "fonts.conf.tmp")
                tmp.writeText(conf)
                if (!tmp.renameTo(confFile)) {
                    confFile.writeText(conf)
                    tmp.delete()
                }
            }
            return fontsDir to confFile
        }
    }
}
