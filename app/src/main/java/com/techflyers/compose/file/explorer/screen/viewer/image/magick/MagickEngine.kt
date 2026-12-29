package com.techflyers.compose.file.explorer.screen.viewer.image.magick

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.work.WorkerParameters
import com.techflyers.compose.file.explorer.engine.AarAbiRangeExtractor
import com.techflyers.compose.file.explorer.engine.BaseEngineDownloadWorker
import com.techflyers.compose.file.explorer.engine.DynamicNativeLoader
import com.techflyers.compose.file.explorer.engine.OnDemandEngineController
import com.techflyers.compose.file.explorer.engine.OnDemandEngineStore
import com.techflyers.compose.file.explorer.plugin.MagickPluginClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Collections
import java.util.Locale

private const val TAG = "MagickEngine"

/**
 * Pinned release manifest for ImageMagick 7 (libMagickWand + libMagickCore) on Android.
 *
 * Source: https://github.com/MolotovCherry/Android-ImageMagick7 release 7.1.2-38
 * (ImageMagick License; static delegates: libjpeg-turbo, libpng, libtiff, libwebp,
 * libopenjpeg, libfreetype2, libxml2, liblcms2, libfftw3, libbz2, liblzma, zlib).
 *
 * Uses HTTP Range extraction via [AarAbiRangeExtractor] to pull only the 4 required
 * shared libraries (~7.2 MB on arm64-v8a) and verifies SHA-256 checksums before activation.
 */
object MagickEngineManifest {
    const val VERSION = "7.1.2-38"

    private const val BASE_URL =
        "https://github.com/MolotovCherry/Android-ImageMagick7/releases/download/$VERSION"

    private const val ARM64_ZIP = "$BASE_URL/imagemagick-7-android-arm64-v8a.zip"
    private const val ARM32_ZIP = "$BASE_URL/imagemagick-7-android-armeabi-v7a.zip"
    private const val X86_64_ZIP = "$BASE_URL/imagemagick-7-android-x86_64.zip"

    private const val ARM64_ZIP_SIZE = 14_584_717L
    private const val ARM32_ZIP_SIZE = 14_699_318L
    private const val X86_64_ZIP_SIZE = 15_649_714L

    val requiredFiles = listOf(
        "libc++_shared.so",
        "libomp.so",
        "libmagickcore-7.so",
        "libmagickwand-7.so"
    )

    fun targetsForAbi(abi: String): List<AarAbiRangeExtractor.ArchiveTarget> = when (abi) {
        "arm64-v8a" -> listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = ARM64_ZIP,
                archiveSizeBytes = ARM64_ZIP_SIZE,
                entryPath = "shared/libc++_shared.so",
                outputFileName = "libc++_shared.so",
                compressedSizeBytes = 2_393_096L,
                uncompressedSizeBytes = 9_290_184L,
                expectedSha256 = "0c52cfab2df0d957d8b346a2bdc5ae8d71feca2591924d77e1cd724d5bf74352"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = ARM64_ZIP,
                archiveSizeBytes = ARM64_ZIP_SIZE,
                entryPath = "shared/libomp.so",
                outputFileName = "libomp.so",
                compressedSizeBytes = 407_932L,
                uncompressedSizeBytes = 1_234_864L,
                expectedSha256 = "b0b507bb9e89360304272ba335d5fb2f6661f88842c2b3c749474cb7b8acda76"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = ARM64_ZIP,
                archiveSizeBytes = ARM64_ZIP_SIZE,
                entryPath = "shared/libmagickcore-7.so",
                outputFileName = "libmagickcore-7.so",
                compressedSizeBytes = 4_452_204L,
                uncompressedSizeBytes = 9_195_664L,
                expectedSha256 = "e76ca9c88ff7a13ab60978550288623f825f773e95b1bb366c72b1eaa792c9f6"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = ARM64_ZIP,
                archiveSizeBytes = ARM64_ZIP_SIZE,
                entryPath = "shared/libmagickwand-7.so",
                outputFileName = "libmagickwand-7.so",
                compressedSizeBytes = 297_855L,
                uncompressedSizeBytes = 1_008_672L,
                expectedSha256 = "86a3584d9bc5d995ac6e1c82515386901bf78c222ddd1974d93a2f2291d78f36"
            )
        )

        "armeabi-v7a" -> listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = ARM32_ZIP,
                archiveSizeBytes = ARM32_ZIP_SIZE,
                entryPath = "shared/libc++_shared.so",
                outputFileName = "libc++_shared.so",
                compressedSizeBytes = 2_356_077L,
                uncompressedSizeBytes = 7_422_084L,
                expectedSha256 = "7ce65fd0fdd49236bc2ee618f6968dbb3fca46434845f563f2bb4c994878853e"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = ARM32_ZIP,
                archiveSizeBytes = ARM32_ZIP_SIZE,
                entryPath = "shared/libomp.so",
                outputFileName = "libomp.so",
                compressedSizeBytes = 375_848L,
                uncompressedSizeBytes = 994_812L,
                expectedSha256 = "c533187575eedfa92b56f8b462ba66bb8ab809b03a04d951d07bff7720ef9c5f"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = ARM32_ZIP,
                archiveSizeBytes = ARM32_ZIP_SIZE,
                entryPath = "shared/libmagickcore-7.so",
                outputFileName = "libmagickcore-7.so",
                compressedSizeBytes = 4_544_836L,
                uncompressedSizeBytes = 9_194_608L,
                expectedSha256 = "533c162d76562a8c5b19e5b5f9425ab20851f9a530b91e24061ac79e012551f8"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = ARM32_ZIP,
                archiveSizeBytes = ARM32_ZIP_SIZE,
                entryPath = "shared/libmagickwand-7.so",
                outputFileName = "libmagickwand-7.so",
                compressedSizeBytes = 344_874L,
                uncompressedSizeBytes = 1_098_040L,
                expectedSha256 = "a3e4c6d48b901ac19acae4753aabd47617497e1752cec03a361994742eca46cf"
            )
        )

        "x86_64" -> listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = X86_64_ZIP,
                archiveSizeBytes = X86_64_ZIP_SIZE,
                entryPath = "shared/libc++_shared.so",
                outputFileName = "libc++_shared.so",
                compressedSizeBytes = 2_407_188L,
                uncompressedSizeBytes = 9_015_544L,
                expectedSha256 = "e28cb9e0f456caf8498d0e8562b3ac3f73bf78c07555a52b5602396f240abec3"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = X86_64_ZIP,
                archiveSizeBytes = X86_64_ZIP_SIZE,
                entryPath = "shared/libomp.so",
                outputFileName = "libomp.so",
                compressedSizeBytes = 431_053L,
                uncompressedSizeBytes = 1_164_912L,
                expectedSha256 = "dbd0e8727752ff227ebb0c2a4dcb23a76a9c66d90bb86d22c30f47bb719022bf"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = X86_64_ZIP,
                archiveSizeBytes = X86_64_ZIP_SIZE,
                entryPath = "shared/libmagickcore-7.so",
                outputFileName = "libmagickcore-7.so",
                compressedSizeBytes = 4_916_096L,
                uncompressedSizeBytes = 11_048_728L,
                expectedSha256 = "c6f990b299a804e55eb934ba1b4d1d74ba5f1fb34b32c56c9fc16a2c08c9d36e"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = X86_64_ZIP,
                archiveSizeBytes = X86_64_ZIP_SIZE,
                entryPath = "shared/libmagickwand-7.so",
                outputFileName = "libmagickwand-7.so",
                compressedSizeBytes = 347_030L,
                uncompressedSizeBytes = 1_121_792L,
                expectedSha256 = "0311eb3dc9bb07d6a5c1ad2ca8ab9ad41c0f9f2e5ea4481eb77c48aa9642c830"
            )
        )

        else -> emptyList()
    }
}

class MagickEngineDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : BaseEngineDownloadWorker(appContext, params) {
    override val engineId = "magickwand"
    override val engineTitle = "ImageMagick Wand Engine"
    override val engineVersion = MagickEngineManifest.VERSION
    override val engineStoreDirName = "magick-engine"
    override val notificationId = 9414

    override fun targetsForAbi(abi: String): List<AarAbiRangeExtractor.ArchiveTarget> =
        MagickEngineManifest.targetsForAbi(abi)

    override suspend fun onInstallCommitted(context: Context) {
        MagickEngine.writeSecurityPolicy(context)
        MagickEngine.refreshState(context)
    }
}

data class MagickImageMeta(
    val width: Int,
    val height: Int,
    val frameCount: Int,
    val depth: Int,
    val format: String,
    val colorspace: String
)

data class MagickDecodedFrame(
    val bitmap: Bitmap,
    val originalWidth: Int,
    val originalHeight: Int,
    val frameCount: Int
)

data class MagickOperationResult(
    val success: Boolean,
    val error: String? = null
)

data class MagickDrawStroke(
    val points: List<Pair<Float, Float>>,
    val colorArgb: Int,
    val strokeWidth: Float
)

enum class MagickSwFilter(val label: String, val filterId: Int, val requiresMagick: Boolean) {
    ORIGINAL("Original", MagickNativeBridge.FILTER_ORIGINAL, false),
    SEPIA("Sepia", MagickNativeBridge.FILTER_SEPIA, false),
    GRAYSCALE("Grayscale", MagickNativeBridge.FILTER_GRAYSCALE, false),
    INVERT("Invert", MagickNativeBridge.FILTER_INVERT, false),
    WARM("Warm", MagickNativeBridge.FILTER_WARM, false),
    COOL("Cool", MagickNativeBridge.FILTER_COOL, false),
    VINTAGE("Vintage", MagickNativeBridge.FILTER_VINTAGE, false),
    AUTO_LEVEL("Auto-Level", MagickNativeBridge.FILTER_AUTO_LEVEL, true),
    AUTO_GAMMA("Auto-Gamma", MagickNativeBridge.FILTER_AUTO_GAMMA, true),
    NORMALIZE("Normalize", MagickNativeBridge.FILTER_NORMALIZE, true),
    EQUALIZE("Equalize", MagickNativeBridge.FILTER_EQUALIZE, true),
    SHARPEN("Sharpen", MagickNativeBridge.FILTER_SHARPEN, true),
    BLUR("Blur", MagickNativeBridge.FILTER_BLUR, true),
    OIL_PAINT("Oil Paint", MagickNativeBridge.FILTER_OIL_PAINT, true),
    CHARCOAL("Charcoal", MagickNativeBridge.FILTER_CHARCOAL, true),
    SKETCH("Sketch", MagickNativeBridge.FILTER_SKETCH, true),
    EMBOSS("Emboss", MagickNativeBridge.FILTER_EMBOSS, true),
    EDGE("Edge Detect", MagickNativeBridge.FILTER_EDGE, true),
    VIGNETTE("Vignette", MagickNativeBridge.FILTER_VIGNETTE, true),
    SWIRL("Swirl", MagickNativeBridge.FILTER_SWIRL, true),
    SOLARIZE("Solarize", MagickNativeBridge.FILTER_SOLARIZE, true),
    POSTERIZE("Posterize", MagickNativeBridge.FILTER_POSTERIZE, true)
}

object MagickEngine : OnDemandEngineController(
    engineId = "magickwand",
    engineTitle = "ImageMagick Wand",
    version = MagickEngineManifest.VERSION,
    storeDirName = "magick-engine",
    uniqueWorkName = "prism_install_magick_engine",
    workerClass = MagickEngineDownloadWorker::class.java,
    requiredLibraryFiles = MagickEngineManifest.requiredFiles,
    targetsForAbi = MagickEngineManifest::targetsForAbi
) {
    /** Image formats where Android's built-in BitmapFactory / Coil lack native support. */
    val specialtyImageExtensions = setOf(
        "psd", "psb", "xcf", "tiff", "tif", "tga", "pcx", "dds", "hdr",
        "jp2", "j2k", "jpc", "jpt", "qoi", "farbfeld",
        "eps", "epsf", "epsi", "ept",
        "pbm", "pgm", "ppm", "pam", "pfm", "pnm",
        "sgi", "rgb", "rgba", "cur", "wbmp", "xbm", "xpm",
        "fits", "fit", "fts", "dpx", "cin", "pcd", "pict", "pct",
        "sun", "ras", "wpg", "xwd", "mng", "jng", "viff", "vicar", "tim", "tm2", "dib", "fax"
    )

    /** Formats supported natively by Android's `Bitmap.CompressFormat`. */
    val nativeWritableExtensions = setOf("jpg", "jpeg", "png", "webp")

    /** Formats writable via ImageMagick when downloaded. */
    val magickWritableExtensions = setOf(
        "jpg", "jpeg", "png", "webp", "tiff", "tif", "bmp", "gif",
        "tga", "jp2", "psd", "ico", "qoi", "pcx", "ppm", "sgi", "pdf"
    )

    fun isSpecialtyImageExtension(ext: String): Boolean =
        ext.lowercase(Locale.ROOT) in specialtyImageExtensions

    fun requiresMagickForSaving(ext: String): Boolean {
        val lower = ext.lowercase(Locale.ROOT)
        return lower.isNotEmpty() && lower !in nativeWritableExtensions && lower in magickWritableExtensions
    }

    @Volatile
    private var jniInitialized = false

    @Volatile
    private var lastInitError: String? = null

    @Volatile
    private var lastDecodeError: String? = null

    @Volatile
    private var pluginAvailableCache: Boolean? = null

    @Volatile
    private var pluginCacheCheckedAtMs: Long = 0L

    private const val PLUGIN_CACHE_TTL_MS = 3_000L

    fun isPluginAvailable(context: Context): Boolean =
        MagickPluginClient.isTrustedPluginAvailable(context).also {
            pluginAvailableCache = it
            pluginCacheCheckedAtMs = android.os.SystemClock.elapsedRealtime()
        }

    fun isEngineAvailable(context: Context): Boolean =
        isInstalled(context) || isPluginAvailable(context)

    fun isEngineAvailableFast(context: Context): Boolean {
        if (isInstalledFast(context)) return true
        val now = android.os.SystemClock.elapsedRealtime()
        val cached = pluginAvailableCache
        return if (cached != null && now - pluginCacheCheckedAtMs < PLUGIN_CACHE_TTL_MS) {
            cached
        } else {
            isPluginAvailable(context)
        }
    }

    private val initLock = Any()
    private val decodePermits = Semaphore(1)
    private val lastErrorsByKey = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > 64
        }
    )

    private fun recordError(err: String?, file: File? = null, uri: Uri? = null, explicitPath: String? = null) {
        if (err.isNullOrBlank()) return
        lastDecodeError = err
        file?.let { f ->
            lastErrorsByKey[f.absolutePath] = err
            runCatching { f.canonicalPath }.getOrNull()?.let { lastErrorsByKey[it] = err }
        }
        explicitPath?.takeIf { it.isNotBlank() }?.let { lastErrorsByKey[it] = err }
        uri?.toString()?.let { lastErrorsByKey[it] = err }
    }

    private fun clearError(file: File? = null, uri: Uri? = null, explicitPath: String? = null) {
        file?.let { f ->
            lastErrorsByKey.remove(f.absolutePath)
            runCatching { f.canonicalPath }.getOrNull()?.let { lastErrorsByKey.remove(it) }
        }
        explicitPath?.takeIf { it.isNotBlank() }?.let { lastErrorsByKey.remove(it) }
        uri?.toString()?.let { lastErrorsByKey.remove(it) }
    }

    internal fun configDir(context: Context): File =
        File(OnDemandEngineStore(context.applicationContext, "magick-engine").rootDir, "config")
            .apply { mkdirs() }

    internal fun tempDir(context: Context): File =
        File(context.applicationContext.cacheDir, "magick_tmp").apply { mkdirs() }

    internal fun writeSecurityPolicy(context: Context): Boolean {
        return runCatching {
            val policyFile = File(configDir(context), "policy.xml")
            val escapedTmp = xmlEscapeAttr(tempDir(context).absolutePath)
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
    }

    internal fun xmlEscapeAttr(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '&' -> append("&amp;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                else -> append(ch)
            }
        }
    }

    fun ensureLoaded(context: Context): Boolean {
        val appCtx = context.applicationContext
        if (!isInstalled(appCtx)) return false
        if (jniInitialized) return true

        synchronized(initLock) {
            if (!isInstalled(appCtx)) return false
            if (jniInitialized) return true

            val dir = ensureRegistered(appCtx) ?: return false
            DynamicNativeLoader.registerDirectory(dir, MagickEngineManifest.requiredFiles)
            if (!writeSecurityPolicy(appCtx)) {
                lastInitError = "Failed to write ImageMagick security policy"
                Log.e(TAG, lastInitError!!)
                return false
            }

            return runCatching {
                DynamicNativeLoader.loadLibrary("c++_shared")
                DynamicNativeLoader.loadLibrary("omp")
                DynamicNativeLoader.loadLibrary("magickcore-7")
                DynamicNativeLoader.loadLibrary("magickwand-7")
                System.loadLibrary("prism_magick")

                val wandSo = File(dir, "libmagickwand-7.so")
                val coreSo = File(dir, "libmagickcore-7.so")
                val err = MagickNativeBridge.nativeInit(
                    wandPath = wandSo.absolutePath,
                    corePath = coreSo.absolutePath,
                    tmpDir = tempDir(appCtx).absolutePath,
                    configDir = configDir(appCtx).absolutePath
                )
                if (err != null) {
                    lastInitError = err
                    Log.e(TAG, "nativeInit failed: $err")
                    false
                } else {
                    lastInitError = null
                    jniInitialized = true
                    true
                }
            }.onFailure { t ->
                lastInitError = t.message ?: t.javaClass.simpleName
                Log.e(TAG, "Failed loading ImageMagick engine", t)
            }.getOrDefault(false)
        }
    }

    fun lastError(): String? = lastDecodeError ?: lastInitError

    fun lastErrorFor(uri: Uri? = null, explicitPath: String? = null): String? {
        explicitPath?.takeIf { it.isNotBlank() }?.let { path ->
            lastErrorsByKey[path]?.let { return it }
            runCatching { File(path).canonicalPath }.getOrNull()?.let { canon ->
                lastErrorsByKey[canon]?.let { return it }
            }
        }
        uri?.toString()?.let { key ->
            lastErrorsByKey[key]?.let { return it }
        }
        return lastError()
    }

    suspend fun pingInfo(
        context: Context,
        uri: Uri? = null,
        explicitPath: String? = null
    ): MagickImageMeta? = withContext(Dispatchers.IO) {
        if (!isEngineAvailable(context)) return@withContext null
        decodePermits.withPermit {
            withResolvedLocalFile(context, uri, explicitPath) { file ->
                pingFileBlocking(context, file)
            }
        }
    }

    suspend fun pingFile(context: Context, file: File): MagickImageMeta? = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext null
        decodePermits.withPermit {
            pingFileBlocking(context, file)
        }
    }

    fun pingFileBlocking(context: Context, file: File): MagickImageMeta? {
        if (!file.isFile) return null
        val localInstalled = isInstalled(context)
        when (val pluginRes = MagickPluginClient.pingResult(context, file)) {
            is MagickPluginClient.PluginCallResult.Handled -> return pluginRes.value
            is MagickPluginClient.PluginCallResult.BinaryMissing -> {
                if (!localInstalled) {
                    recordError(pluginRes.reason, file = file)
                    return null
                }
            }
            is MagickPluginClient.PluginCallResult.Error -> {
                if (!localInstalled) {
                    recordError(pluginRes.reason, file = file)
                    return null
                }
            }
            MagickPluginClient.PluginCallResult.NotInstalled -> Unit
        }
        if (!localInstalled) return null
        if (!MagickSandboxClient.isInSandboxProcess()) {
            var sandboxErr: String? = null
            val (meta, handled) = MagickSandboxClient.ping(context, file) { sandboxErr = it }
            if (handled) {
                if (sandboxErr != null) {
                    recordError(sandboxErr, file = file)
                }
                return meta
            }
        }
        return pingFileInProcess(context, file)
    }

    internal fun pingFileInProcess(context: Context, file: File): MagickImageMeta? {
        if (!file.isFile || !ensureLoaded(context)) return null
        val raw = runCatching { MagickNativeBridge.nativePing(file.absolutePath) }.getOrNull() ?: return null
        return parsePingResponse(raw)
    }

    internal fun parsePingResponse(raw: String): MagickImageMeta? {
        if (!raw.startsWith("ok|")) return null
        val parts = raw.split('|')
        if (parts.size < 7) return null
        val w = parts[1].toIntOrNull() ?: return null
        val h = parts[2].toIntOrNull() ?: return null
        if (w <= 0 || h <= 0) return null
        return MagickImageMeta(
            width = w,
            height = h,
            frameCount = (parts[3].toIntOrNull() ?: 1).coerceAtLeast(1),
            depth = (parts[4].toIntOrNull() ?: 8).coerceAtLeast(1),
            format = parts[5],
            colorspace = parts[6]
        )
    }

    suspend fun decodeToBitmap(
        context: Context,
        uri: Uri,
        explicitPath: String? = null,
        maxDimension: Int = 4096,
        frameIndex: Int = 0
    ): MagickDecodedFrame? = withContext(Dispatchers.IO) {
        clearError(uri = uri, explicitPath = explicitPath)
        decodePermits.withPermit {
            withResolvedLocalFile(context, uri, explicitPath) { file ->
                val result = decodeFileBlocking(context, file, maxDimension, frameIndex)
                if (result != null) {
                    clearError(file = file, uri = uri, explicitPath = explicitPath)
                } else {
                    recordError(lastErrorFor(explicitPath = file.absolutePath), file = file, uri = uri, explicitPath = explicitPath)
                }
                result
            }
        }
    }

    suspend fun decodeFile(
        context: Context,
        file: File,
        maxDimension: Int = 4096,
        frameIndex: Int = 0,
        allowBlobFallback: Boolean = true
    ): MagickDecodedFrame? = withContext(Dispatchers.IO) {
        clearError(file = file)
        decodePermits.withPermit {
            decodeFileBlocking(context, file, maxDimension, frameIndex, allowBlobFallback)
        }
    }

    fun decodeFileBlocking(
        context: Context,
        file: File,
        maxDimension: Int = 4096,
        frameIndex: Int = 0,
        allowBlobFallback: Boolean = true
    ): MagickDecodedFrame? {
        if (!file.isFile) return null
        clearError(file = file)

        val magickInstalled = isInstalled(context)
        when (
            val pluginRes = MagickPluginClient.decodeResult(
                context = context,
                file = file,
                maxDimension = maxDimension,
                frameIndex = frameIndex,
                allowBlobFallback = allowBlobFallback
            )
        ) {
            is MagickPluginClient.PluginCallResult.Handled -> {
                val frame = pluginRes.value
                if (frame == null) {
                    recordError("ImageMagick plugin could not decode ${file.name}", file = file)
                }
                return frame
            }
            is MagickPluginClient.PluginCallResult.BinaryMissing -> {
                if (!magickInstalled && !EpsPreviewExtractor.isEpsFile(file)) {
                    recordError(pluginRes.reason, file = file)
                    return null
                }
                if (!magickInstalled) {
                    recordError(pluginRes.reason, file = file)
                }
            }
            is MagickPluginClient.PluginCallResult.Error -> {
                if (!magickInstalled && !EpsPreviewExtractor.isEpsFile(file)) {
                    recordError(pluginRes.reason, file = file)
                    return null
                }
                if (!magickInstalled) {
                    recordError(pluginRes.reason, file = file)
                }
            }
            MagickPluginClient.PluginCallResult.NotInstalled -> Unit
        }

        if (!magickInstalled && !EpsPreviewExtractor.isEpsFile(file)) {
            return null
        }

        if (magickInstalled && !MagickSandboxClient.isInSandboxProcess()) {
            var sandboxErr: String? = null
            val (frame, handled) = MagickSandboxClient.decode(
                context = context,
                file = file,
                maxDimension = maxDimension,
                frameIndex = frameIndex,
                allowBlobFallback = allowBlobFallback
            ) { sandboxErr = it }
            if (handled) {
                if (frame == null) {
                    recordError(sandboxErr ?: "ImageMagick could not decode ${file.name}", file = file)
                }
                return frame
            }
        }

        return decodeFileInProcess(context, file, maxDimension, frameIndex, allowBlobFallback)
    }

    internal fun decodeFileInProcess(
        context: Context,
        file: File,
        maxDimension: Int = 4096,
        frameIndex: Int = 0,
        allowBlobFallback: Boolean = true
    ): MagickDecodedFrame? {
        if (!file.isFile) return null
        clearError(file = file)

        if (EpsPreviewExtractor.isEpsFile(file)) {
            when (
                val epsResult = EpsPreviewExtractor.decodeEmbeddedPreview(
                    context = context,
                    file = file,
                    maxDimension = maxDimension,
                    tiffDecoder = { tempTiff, limit ->
                        when (
                            val pluginRes = MagickPluginClient.decodeResult(
                                context = context,
                                file = tempTiff,
                                maxDimension = limit,
                                frameIndex = 0,
                                allowBlobFallback = allowBlobFallback
                            )
                        ) {
                            is MagickPluginClient.PluginCallResult.Handled -> pluginRes.value
                            is MagickPluginClient.PluginCallResult.BinaryMissing,
                            is MagickPluginClient.PluginCallResult.Error -> {
                                if (ensureLoaded(context)) {
                                    decodeNativeFile(tempTiff, limit, 0, allowBlobFallback)
                                } else {
                                    null
                                }
                            }
                            MagickPluginClient.PluginCallResult.NotInstalled -> {
                                if (ensureLoaded(context)) {
                                    decodeNativeFile(tempTiff, limit, 0, allowBlobFallback)
                                } else {
                                    null
                                }
                            }
                        }
                    }
                )
            ) {
                is EpsPreviewExtractor.EpsDecodeOutcome.Success -> return epsResult.frame
                is EpsPreviewExtractor.EpsDecodeOutcome.UnsupportedPureVector -> {
                    recordError(epsResult.message, file = file)
                    return null
                }
                EpsPreviewExtractor.EpsDecodeOutcome.NotEps -> Unit
            }
        }

        if (!ensureLoaded(context)) {
            recordError(lastInitError, file = file)
            return null
        }
        return decodeNativeFile(file, maxDimension, frameIndex, allowBlobFallback)
    }

    private fun decodeNativeFile(
        file: File,
        maxDimension: Int,
        frameIndex: Int,
        allowBlobFallback: Boolean = true
    ): MagickDecodedFrame? {
        val metaOut = IntArray(3)
        val bmp = MagickNativeBridge.nativeDecodeToBitmap(
            filePath = file.absolutePath,
            maxDimension = maxDimension,
            frameIndex = frameIndex,
            outMeta = metaOut,
            allowBlobFallback = allowBlobFallback
        )
        if (bmp == null) {
            val nativeErr = runCatching { MagickNativeBridge.nativeGetLastError() }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: if (allowBlobFallback) {
                    runCatching { MagickNativeBridge.nativePing(file.absolutePath) }.getOrNull()
                        ?.takeIf { it.startsWith("err|") }
                        ?.substringAfter("err|")
                        ?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            val err = nativeErr ?: "ImageMagick could not decode ${file.name}"
            recordError(err, file = file)
            return null
        }
        clearError(file = file)
        return MagickDecodedFrame(
            bitmap = bmp,
            originalWidth = metaOut[0].takeIf { it > 0 } ?: bmp.width,
            originalHeight = metaOut[1].takeIf { it > 0 } ?: bmp.height,
            frameCount = metaOut[2].coerceAtLeast(1)
        )
    }

    suspend fun encodeBitmapToFile(
        context: Context,
        bitmap: Bitmap,
        destFile: File,
        formatHint: String? = null,
        quality: Int = 92,
        stripMetadata: Boolean = false
    ): MagickOperationResult = withContext(Dispatchers.IO) {
        val localInstalled = isInstalled(context)
        val clampedQuality = quality.coerceIn(10, 100)
        decodePermits.withPermit {
            when (
                val pluginRes = MagickPluginClient.encodeFromBitmapResult(
                    context = context,
                    bitmap = bitmap,
                    destFile = destFile,
                    formatHint = formatHint,
                    quality = clampedQuality,
                    stripMetadata = stripMetadata
                )
            ) {
                is MagickPluginClient.PluginCallResult.Handled -> return@withPermit pluginRes.value
                is MagickPluginClient.PluginCallResult.BinaryMissing -> {
                    if (!localInstalled) return@withPermit MagickOperationResult(false, pluginRes.reason)
                }
                is MagickPluginClient.PluginCallResult.Error -> {
                    if (!localInstalled) return@withPermit MagickOperationResult(false, pluginRes.reason)
                }
                MagickPluginClient.PluginCallResult.NotInstalled -> Unit
            }
            if (!ensureLoaded(context)) {
                return@withPermit MagickOperationResult(false, lastInitError ?: "ImageMagick engine is not loaded")
            }
            destFile.parentFile?.mkdirs()
            val argbBitmap = ensureArgb8888(bitmap)
            try {
                val err = MagickNativeBridge.nativeEncodeFromBitmap(
                    bitmap = argbBitmap,
                    destPath = destFile.absolutePath,
                    formatHint = formatHint?.takeIf { it.isNotBlank() },
                    quality = clampedQuality,
                    stripMetadata = stripMetadata
                )
                if (err == null && destFile.isFile && destFile.length() > 0L) {
                    MagickOperationResult(true)
                } else {
                    MagickOperationResult(false, err ?: "Failed to write ${destFile.name}")
                }
            } finally {
                if (argbBitmap !== bitmap) argbBitmap.recycle()
            }
        }
    }

    suspend fun encodeBitmapToUri(
        context: Context,
        bitmap: Bitmap,
        destUri: Uri,
        extensionHint: String,
        quality: Int = 92
    ): MagickOperationResult = withContext(Dispatchers.IO) {
        if (!isEngineAvailable(context)) {
            return@withContext MagickOperationResult(false, lastInitError ?: "ImageMagick engine is not loaded")
        }
        val ext = extensionHint.lowercase(Locale.ROOT).ifBlank { "png" }
        val tmpFile = File(tempDir(context), "encode_${System.nanoTime()}.$ext")
        try {
            val res = encodeBitmapToFile(context, bitmap, tmpFile, formatHint = ext, quality = quality)
            if (!res.success) return@withContext res
            val outStream = context.contentResolver.openOutputStream(destUri, "wt")
                ?: return@withContext MagickOperationResult(false, "Cannot open output stream for URI")
            outStream.use { out ->
                tmpFile.inputStream().use { input -> input.copyTo(out) }
                out.flush()
            }
            MagickOperationResult(true)
        } catch (t: Throwable) {
            MagickOperationResult(false, t.message ?: "Failed writing to URI")
        } finally {
            tmpFile.delete()
        }
    }

    suspend fun convertFile(
        context: Context,
        sourceUri: Uri,
        destFile: File,
        targetFormat: String,
        quality: Int = 90,
        maxDimension: Int = 0,
        explicitSourcePath: String? = null,
        stripMetadata: Boolean = false
    ): MagickOperationResult = withContext(Dispatchers.IO) {
        val pluginAvailable = isPluginAvailable(context)
        val localInstalled = isInstalled(context)
        if (!pluginAvailable && !localInstalled) {
            return@withContext MagickOperationResult(false, lastInitError ?: "ImageMagick engine is not loaded")
        }
        decodePermits.withPermit {
            withResolvedLocalFile(context, sourceUri, explicitSourcePath) { srcFile ->
                when (
                    val pluginRes = MagickPluginClient.convertResult(
                        context = context,
                        srcFile = srcFile,
                        destFile = destFile,
                        targetFormat = targetFormat,
                        quality = quality,
                        maxDimension = maxDimension,
                        stripMetadata = stripMetadata
                    )
                ) {
                    is MagickPluginClient.PluginCallResult.Handled ->
                        return@withResolvedLocalFile pluginRes.value
                    is MagickPluginClient.PluginCallResult.BinaryMissing -> {
                        if (!localInstalled) {
                            return@withResolvedLocalFile MagickOperationResult(false, pluginRes.reason)
                        }
                    }
                    is MagickPluginClient.PluginCallResult.Error -> {
                        if (!localInstalled) {
                            return@withResolvedLocalFile MagickOperationResult(false, pluginRes.reason)
                        }
                    }
                    MagickPluginClient.PluginCallResult.NotInstalled -> Unit
                }
                if (!localInstalled) {
                    return@withResolvedLocalFile MagickOperationResult(false, lastInitError ?: "ImageMagick engine is not loaded")
                }
                if (!MagickSandboxClient.isInSandboxProcess()) {
                    val (sandboxRes, handled) = MagickSandboxClient.convert(
                        context = context,
                        srcFile = srcFile,
                        destFile = destFile,
                        targetFormat = targetFormat,
                        quality = quality,
                        maxDimension = maxDimension,
                        stripMetadata = stripMetadata
                    )
                    if (handled) {
                        return@withResolvedLocalFile sandboxRes ?: MagickOperationResult(false, "Conversion failed")
                    }
                }
                convertFileInProcess(
                    context = context,
                    srcFile = srcFile,
                    destFile = destFile,
                    targetFormat = targetFormat,
                    quality = quality,
                    maxDimension = maxDimension,
                    stripMetadata = stripMetadata
                )
            } ?: MagickOperationResult(false, "Unable to read source image")
        }
    }

    internal fun convertFileInProcess(
        context: Context,
        srcFile: File,
        destFile: File,
        targetFormat: String,
        quality: Int,
        maxDimension: Int,
        stripMetadata: Boolean
    ): MagickOperationResult {
        if (!ensureLoaded(context)) {
            return MagickOperationResult(false, lastInitError ?: "ImageMagick engine is not loaded")
        }
        destFile.parentFile?.mkdirs()
        val err = runCatching {
            MagickNativeBridge.nativeConvertFile(
                srcPath = srcFile.absolutePath,
                destPath = destFile.absolutePath,
                targetFormat = targetFormat.uppercase(Locale.ROOT),
                quality = quality.coerceIn(10, 100),
                maxDimension = maxDimension,
                stripMetadata = stripMetadata
            )
        }.getOrElse { t -> t.message ?: t.javaClass.simpleName }
        return if (err == null && destFile.isFile && destFile.length() > 0L) {
            MagickOperationResult(true)
        } else {
            destFile.delete()
            MagickOperationResult(false, err ?: "Conversion failed")
        }
    }

    suspend fun cropBitmap(context: Context, source: Bitmap, x: Int, y: Int, w: Int, h: Int): Bitmap? =
        runOp(context, source, MagickNativeBridge.OP_CROP, x.toDouble(), y.toDouble(), w.toDouble(), h.toDouble())

    suspend fun rotateBitmap(context: Context, source: Bitmap, degrees: Float): Bitmap? =
        runOp(context, source, MagickNativeBridge.OP_ROTATE, degrees.toDouble(), 0.0, 0.0, 0.0)

    suspend fun flipBitmap(context: Context, source: Bitmap, horizontal: Boolean): Bitmap? =
        runOp(
            context,
            source,
            if (horizontal) MagickNativeBridge.OP_FLIP_H else MagickNativeBridge.OP_FLIP_V,
            0.0, 0.0, 0.0, 0.0
        )

    suspend fun resizeBitmap(context: Context, source: Bitmap, newWidth: Int, newHeight: Int): Bitmap? =
        runOp(context, source, MagickNativeBridge.OP_RESIZE, newWidth.toDouble(), newHeight.toDouble(), 0.0, 0.0)

    suspend fun adjustBitmap(
        context: Context,
        source: Bitmap,
        brightness: Float,
        contrast: Float,
        saturation: Float
    ): Bitmap? = runOp(
        context,
        source,
        MagickNativeBridge.OP_ADJUST,
        brightness.toDouble(),
        contrast.toDouble(),
        saturation.toDouble(),
        0.0
    )

    suspend fun applyFilter(context: Context, source: Bitmap, filter: MagickSwFilter): Bitmap? =
        runOp(context, source, MagickNativeBridge.OP_FILTER, filter.filterId.toDouble(), 0.0, 0.0, 0.0)

    suspend fun drawStrokes(
        context: Context,
        source: Bitmap,
        strokes: List<MagickDrawStroke>
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (strokes.isEmpty() || !isEngineAvailable(context)) return@withContext null
        val localInstalled = isInstalled(context)
        decodePermits.withPermit {
            val counts = IntArray(strokes.size) { strokes[it].points.size }
            val totalPts = counts.sum()
            val pts = FloatArray(totalPts * 2)
            val colors = IntArray(strokes.size) { strokes[it].colorArgb }
            val widths = FloatArray(strokes.size) { strokes[it].strokeWidth }
            var idx = 0
            for (s in strokes) {
                for ((px, py) in s.points) {
                    pts[idx++] = px
                    pts[idx++] = py
                }
            }
            when (
                val pluginRes = MagickPluginClient.drawStrokesResult(
                    context = context,
                    source = source,
                    pathCounts = counts,
                    pointsXY = pts,
                    colorsArgb = colors,
                    strokeWidths = widths
                )
            ) {
                is MagickPluginClient.PluginCallResult.Handled -> return@withPermit pluginRes.value
                is MagickPluginClient.PluginCallResult.BinaryMissing,
                is MagickPluginClient.PluginCallResult.Error -> {
                    if (!localInstalled) return@withPermit null
                }
                MagickPluginClient.PluginCallResult.NotInstalled -> Unit
            }
            if (!ensureLoaded(context)) return@withPermit null
            val argb = ensureArgb8888(source)
            try {
                MagickNativeBridge.nativeDrawStrokes(argb, counts, pts, colors, widths)
            } finally {
                if (argb !== source) argb.recycle()
            }
        }
    }

    private suspend fun runOp(
        context: Context,
        source: Bitmap,
        opCode: Int,
        a1: Double,
        a2: Double,
        a3: Double,
        a4: Double
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (!isEngineAvailable(context)) return@withContext null
        val localInstalled = isInstalled(context)
        decodePermits.withPermit {
            val intArgs = when (opCode) {
                MagickNativeBridge.OP_CROP -> intArrayOf(a1.toInt(), a2.toInt(), a3.toInt(), a4.toInt())
                MagickNativeBridge.OP_RESIZE -> intArrayOf(a1.toInt(), a2.toInt())
                MagickNativeBridge.OP_FILTER -> intArrayOf(a1.toInt())
                else -> IntArray(0)
            }
            val floatArgs = floatArrayOf(a1.toFloat(), a2.toFloat(), a3.toFloat(), a4.toFloat())
            when (
                val pluginRes = MagickPluginClient.applyEditOpResult(
                    context = context,
                    source = source,
                    opCode = opCode,
                    intArgs = intArgs,
                    floatArgs = floatArgs
                )
            ) {
                is MagickPluginClient.PluginCallResult.Handled -> return@withPermit pluginRes.value
                is MagickPluginClient.PluginCallResult.BinaryMissing,
                is MagickPluginClient.PluginCallResult.Error -> {
                    if (!localInstalled) return@withPermit null
                }
                MagickPluginClient.PluginCallResult.NotInstalled -> Unit
            }
            if (!ensureLoaded(context)) return@withPermit null
            val argb = ensureArgb8888(source)
            try {
                MagickNativeBridge.nativeApplyOperation(argb, opCode, a1, a2, a3, a4)
            } finally {
                if (argb !== source) argb.recycle()
            }
        }
    }

    private fun ensureArgb8888(bitmap: Bitmap): Bitmap {
        if (bitmap.config == Bitmap.Config.ARGB_8888) return bitmap
        return bitmap.copy(Bitmap.Config.ARGB_8888, false)
            ?: Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).apply {
                val c = android.graphics.Canvas(this)
                c.drawColor(Color.TRANSPARENT)
                c.drawBitmap(bitmap, 0f, 0f, null)
            }
    }

    private inline fun <T> withResolvedLocalFile(
        context: Context,
        uri: Uri?,
        explicitPath: String?,
        block: (File) -> T
    ): T? {
        if (!explicitPath.isNullOrBlank()) {
            val f = File(explicitPath)
            if (f.isFile && f.canRead()) {
                return block(f)
            }
        }
        if (uri != null && uri.scheme == "file") {
            val path = uri.path
            if (!path.isNullOrBlank()) {
                val f = File(path)
                if (f.isFile && f.canRead()) {
                    return block(f)
                }
            }
        }
        if (uri == null) return null

        val nameHint = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "image"
        val rawExt = nameHint.substringAfterLast('.', "").take(10)
            .filter { it.isLetterOrDigit() }
        val resolvedExt = rawExt.ifBlank { extensionFromMime(context.contentResolver.getType(uri)) }
        val tmpName = if (!resolvedExt.isNullOrBlank()) {
            "src_${System.nanoTime()}.$resolvedExt"
        } else {
            "src_${System.nanoTime()}"
        }
        val tmpFile = File(tempDir(context), tmpName)
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { stream ->
                FileOutputStream(tmpFile).use { out ->
                    stream.copyTo(out)
                }
            }
            if (!tmpFile.isFile || tmpFile.length() == 0L) null else block(tmpFile)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed staging URI for ImageMagick: $uri", t)
            null
        } finally {
            tmpFile.delete()
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme != "content") return uri.lastPathSegment
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            }
        }.getOrNull()
    }

    private fun extensionFromMime(mime: String?): String? = when (mime?.lowercase(Locale.ROOT)) {
        "image/tiff" -> "tiff"
        "image/x-tga", "image/tga" -> "tga"
        "image/vnd.adobe.photoshop", "image/x-photoshop" -> "psd"
        "image/x-xcf" -> "xcf"
        "image/jp2" -> "jp2"
        "image/x-pcx" -> "pcx"
        "image/x-portable-pixmap" -> "ppm"
        "image/x-icon", "image/vnd.microsoft.icon" -> "ico"
        "image/bmp", "image/x-ms-bmp" -> "bmp"
        "image/svg+xml" -> "svg"
        else -> mime?.substringAfter("image/")?.substringBefore('+')?.takeIf { it.isNotBlank() && it != "*" }
    }
}
