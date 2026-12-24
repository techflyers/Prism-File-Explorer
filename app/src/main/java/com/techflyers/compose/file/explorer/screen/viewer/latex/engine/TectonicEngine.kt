package com.techflyers.compose.file.explorer.screen.viewer.latex.engine

import android.content.Context
import android.os.Build
import androidx.work.WorkerParameters
import com.techflyers.compose.file.explorer.engine.AarAbiRangeExtractor
import com.techflyers.compose.file.explorer.engine.BaseEngineDownloadWorker
import com.techflyers.compose.file.explorer.engine.InstalledEngineManifest
import com.techflyers.compose.file.explorer.engine.OnDemandEngineController
import com.techflyers.compose.file.explorer.engine.OnDemandEngineStore
import com.techflyers.compose.file.explorer.engine.TarGzBinaryExtractor
import java.io.File

/**
 * Pinned official release manifest for Tectonic 0.16.9 static Linux musl executables.
 *
 * Source: https://github.com/tectonic-typesetting/tectonic/releases/tag/tectonic%400.16.9
 * Byte-for-byte identical to the previously bundled `app/src/main/jniLibs/<abi>/libtectonic.so`
 * binaries (~9.3-9.7 MB download per ABI; ~23-25 MB extracted).
 */
object TectonicEngineManifest {
    const val VERSION = "0.16.9"
    const val BINARY_FILE_NAME = "libtectonic.so"

    private const val BASE_URL =
        "https://github.com/tectonic-typesetting/tectonic/releases/download/tectonic%40$VERSION"

    val requiredFiles = listOf(BINARY_FILE_NAME)

    fun tarTargetForAbi(abi: String): TarGzBinaryExtractor.TarGzTarget? = when (abi) {
        "arm64-v8a" -> TarGzBinaryExtractor.TarGzTarget(
            url = "$BASE_URL/tectonic-$VERSION-aarch64-unknown-linux-musl.tar.gz",
            archiveSizeBytes = 9_923_433L,
            archiveSha256 = "f9aa39017dbd51f111fdb93dda222178cbe51c8193508fc567b523cc74fff9c1",
            entryPath = "tectonic",
            outputFileName = BINARY_FILE_NAME,
            uncompressedSizeBytes = 25_001_336L,
            expectedSha256 = "d5bc7fdf216689a14996a4d06b3807841336bbb9aff4114102701f7c1e39579f"
        )

        "armeabi-v7a" -> TarGzBinaryExtractor.TarGzTarget(
            url = "$BASE_URL/tectonic-$VERSION-arm-unknown-linux-musleabihf.tar.gz",
            archiveSizeBytes = 9_779_190L,
            archiveSha256 = "518eec6784010d12c7c1015d72abce5f1baeea25c7c0984817069662f70770be",
            entryPath = "tectonic",
            outputFileName = BINARY_FILE_NAME,
            uncompressedSizeBytes = 23_286_092L,
            expectedSha256 = "b60d2cdcdc80ee82351d5ae065f40197f8bd10371ac87aea79b0a621db998dcf"
        )

        "x86_64" -> TarGzBinaryExtractor.TarGzTarget(
            url = "$BASE_URL/tectonic-$VERSION-x86_64-unknown-linux-musl.tar.gz",
            archiveSizeBytes = 10_146_030L,
            archiveSha256 = "60b13a0826ae7ad9ce34b4a2df06bff2cfcfa6dda8a915477c0cbb84e1a4a902",
            entryPath = "tectonic",
            outputFileName = BINARY_FILE_NAME,
            uncompressedSizeBytes = 24_929_664L,
            expectedSha256 = "397efac4cabf7dfa02f238fe23681215b535ea665e99ba27d123b8bc655b88cb"
        )

        else -> null
    }

    fun targetsForAbi(abi: String): List<AarAbiRangeExtractor.ArchiveTarget> =
        tarTargetForAbi(abi)?.let { listOf(it.asArchiveTarget()) }.orEmpty()
}

class TectonicEngineDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : BaseEngineDownloadWorker(appContext, params) {
    override val engineId = "tectonic"
    override val engineTitle = "Tectonic LaTeX Engine"
    override val engineVersion = TectonicEngineManifest.VERSION
    override val engineStoreDirName = "tectonic-engine"
    override val notificationId = 9415
    override val makeFilesExecutable = true

    override fun targetsForAbi(abi: String): List<AarAbiRangeExtractor.ArchiveTarget> =
        TectonicEngineManifest.targetsForAbi(abi)

    override suspend fun downloadToStaging(
        abi: String,
        stagingDir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long, statusLabel: String) -> Unit
    ): InstalledEngineManifest? {
        val target = TectonicEngineManifest.tarTargetForAbi(abi) ?: return null
        TarGzBinaryExtractor.extract(
            target = target,
            stagingDir = stagingDir,
            isCancelled = { isStopped },
            onProgress = onProgress
        )
        return InstalledEngineManifest(
            engineId = engineId,
            version = engineVersion,
            abi = abi,
            totalBytes = target.uncompressedSizeBytes,
            libraries = listOf(target.outputFileName),
            fileSizes = mapOf(target.outputFileName to target.uncompressedSizeBytes),
            fileSha256s = mapOf(target.outputFileName to target.expectedSha256)
        )
    }

    override suspend fun onInstallCommitted(context: Context) {
        TectonicEngine.refreshState(context)
    }
}

/**
 * On-demand controller for the standalone static Tectonic executable.
 *
 * Unlike JNI `.so` engines (LibVLC, Filament, ImageMagick), Tectonic is an `ET_EXEC` binary.
 * Android 10+ (API 29+, `targetSdk = 36`) blocks direct `execve()` from `app_data_file` via
 * SELinux (`execute_no_trans`), so [buildExecution] launches it through the bundled
 * `libproot.so` + `libloader.so` pair in `nativeLibraryDir`, which maps the read-only binary
 * via `mmap(PROT_READ | PROT_EXEC)` (permitted by SELinux on read-only `app_data_file`).
 */
object TectonicEngine : OnDemandEngineController(
    engineId = "tectonic",
    engineTitle = "Tectonic LaTeX Engine",
    version = TectonicEngineManifest.VERSION,
    storeDirName = "tectonic-engine",
    uniqueWorkName = "prism_install_tectonic_engine",
    workerClass = TectonicEngineDownloadWorker::class.java,
    requiredLibraryFiles = TectonicEngineManifest.requiredFiles,
    targetsForAbi = TectonicEngineManifest::targetsForAbi
) {
    data class ExecutionSpec(
        val binaryFile: File,
        val commandPrefix: List<String>,
        val extraEnv: Map<String, String>
    )

    @Volatile
    private var verifiedBinaryKey: String? = null

    fun resolveBinary(context: Context): File? {
        val appCtx = context.applicationContext
        val abi = AarAbiRangeExtractor.selectSupportedAbi() ?: return null
        val target = TectonicEngineManifest.tarTargetForAbi(abi) ?: return null
        val store = OnDemandEngineStore(appCtx, "tectonic-engine")
        val dir = store.resolveInstalledDir(
            expectedVersion = TectonicEngineManifest.VERSION,
            expectedAbi = abi,
            requiredFileNames = TectonicEngineManifest.requiredFiles
        ) ?: return null
        val binary = File(dir, TectonicEngineManifest.BINARY_FILE_NAME)
        if (!binary.isFile || binary.length() != target.uncompressedSizeBytes) return null

        val key = "${binary.absolutePath}:${binary.length()}:${binary.lastModified()}"
        if (verifiedBinaryKey != key) {
            if (!AarAbiRangeExtractor.verifySha256(binary, target.expectedSha256)) {
                verifiedBinaryKey = null
                return null
            }
            verifiedBinaryKey = key
        }

        // PRoot checks access(path, X_OK) before loading via libloader.so.
        if (!binary.canExecute() && !binary.setExecutable(true, true)) {
            return null
        }
        if (binary.canWrite() && !binary.setWritable(false, false)) {
            return null
        }
        return binary
    }

    /**
     * Builds the process invocation spec for running the downloaded [binaryFile].
     * Uses `libproot.so` + `libloader.so` from `nativeLibraryDir` to comply with Android 10+
     * SELinux W^X restrictions on executing files from `noBackupFilesDir`.
     */
    fun buildExecution(
        context: Context,
        binaryFile: File,
        disableSeccomp: Boolean = false
    ): ExecutionSpec {
        val appCtx = context.applicationContext
        val nativeLibDir = appCtx.applicationInfo.nativeLibraryDir
        val proot = File(nativeLibDir, "libproot.so")
        val loader = File(nativeLibDir, "libloader.so")

        if (proot.isFile && loader.isFile) {
            val prootTmpDir = File(appCtx.cacheDir, "proot_tectonic").apply { mkdirs() }
            val env = linkedMapOf(
                "PROOT_LOADER" to loader.absolutePath,
                "PROOT_TMP_DIR" to prootTmpDir.absolutePath
            )
            val loader32 = File(nativeLibDir, "libloader32.so")
            if (loader32.isFile) {
                env["PROOT_LOADER_32"] = loader32.absolutePath
            }
            if (disableSeccomp) {
                env["PROOT_NO_SECCOMP"] = "1"
            }
            return ExecutionSpec(
                binaryFile = binaryFile,
                commandPrefix = listOf(proot.absolutePath, "--kill-on-exit", "-r", "/"),
                extraEnv = env
            )
        }

        // Only reachable if libproot.so/libloader.so were stripped; direct exec still works on API < 29.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return ExecutionSpec(
                binaryFile = binaryFile,
                commandPrefix = emptyList(),
                extraEnv = emptyMap()
            )
        }

        throw IllegalStateException(
            "Required PRoot loader binaries (libproot.so / libloader.so) are missing from $nativeLibDir"
        )
    }
}
