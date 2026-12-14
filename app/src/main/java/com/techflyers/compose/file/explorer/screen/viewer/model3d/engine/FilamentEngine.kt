package com.techflyers.compose.file.explorer.screen.viewer.model3d.engine

import android.content.Context
import androidx.work.WorkerParameters
import com.google.android.filament.Filament
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.utils.Utils
import com.techflyers.compose.file.explorer.engine.AarAbiRangeExtractor
import com.techflyers.compose.file.explorer.engine.BaseEngineDownloadWorker
import com.techflyers.compose.file.explorer.engine.DynamicNativeLoader
import com.techflyers.compose.file.explorer.engine.OnDemandEngineController

object FilamentEngineManifest {
    const val VERSION = "1.82.0"

    private const val BASE = "https://repo1.maven.org/maven2/com/google/android/filament"
    private const val FILAMENT_URL = "$BASE/filament-android/$VERSION/filament-android-$VERSION.aar"
    private const val GLTFIO_URL = "$BASE/gltfio-android/$VERSION/gltfio-android-$VERSION.aar"
    private const val UTILS_URL = "$BASE/filament-utils-android/$VERSION/filament-utils-android-$VERSION.aar"

    private const val FILAMENT_SIZE = 5_256_030L
    private const val GLTFIO_SIZE = 6_684_410L
    private const val UTILS_SIZE = 1_212_673L

    val requiredFiles = listOf(
        "libfilament-jni.so",
        "libgltfio-jni.so",
        "libfilament-utils-jni.so"
    )

    fun targetsForAbi(abi: String): List<AarAbiRangeExtractor.ArchiveTarget> = when (abi) {
        "arm64-v8a" -> listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = FILAMENT_URL,
                archiveSizeBytes = FILAMENT_SIZE,
                entryPath = "jni/arm64-v8a/libfilament-jni.so",
                outputFileName = "libfilament-jni.so",
                compressedSizeBytes = 1_207_220L,
                uncompressedSizeBytes = 2_873_160L,
                expectedSha256 = "0138bd2e5bfa64b2d9a1e946eb56c239d7cddd388b9be59fa4fc233e1216563a"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = GLTFIO_URL,
                archiveSizeBytes = GLTFIO_SIZE,
                entryPath = "jni/arm64-v8a/libgltfio-jni.so",
                outputFileName = "libgltfio-jni.so",
                compressedSizeBytes = 1_662_315L,
                uncompressedSizeBytes = 3_254_592L,
                expectedSha256 = "d35a15abe13d49c3e56e431dacf2824daa4ca74d31fab9527da0f63e04639be5"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = UTILS_URL,
                archiveSizeBytes = UTILS_SIZE,
                entryPath = "jni/arm64-v8a/libfilament-utils-jni.so",
                outputFileName = "libfilament-utils-jni.so",
                compressedSizeBytes = 244_244L,
                uncompressedSizeBytes = 561_872L,
                expectedSha256 = "36e073e432516f82329c21493061e5fad259c3d4a6303127763f00326b4e996c"
            )
        )

        "armeabi-v7a" -> listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = FILAMENT_URL,
                archiveSizeBytes = FILAMENT_SIZE,
                entryPath = "jni/armeabi-v7a/libfilament-jni.so",
                outputFileName = "libfilament-jni.so",
                compressedSizeBytes = 1_096_933L,
                uncompressedSizeBytes = 2_196_964L,
                expectedSha256 = "521aa03ad40af55067b6f641313e6c93d5a7c83e95a3e253b3e0c65f93c4d2cc"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = GLTFIO_URL,
                archiveSizeBytes = GLTFIO_SIZE,
                entryPath = "jni/armeabi-v7a/libgltfio-jni.so",
                outputFileName = "libgltfio-jni.so",
                compressedSizeBytes = 1_502_410L,
                uncompressedSizeBytes = 2_429_216L,
                expectedSha256 = "2bb22a3745c73ca5f1aa850eb72eac5f67542c5161b6417ef5926a5cdb869b60"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = UTILS_URL,
                archiveSizeBytes = UTILS_SIZE,
                entryPath = "jni/armeabi-v7a/libfilament-utils-jni.so",
                outputFileName = "libfilament-utils-jni.so",
                compressedSizeBytes = 210_551L,
                uncompressedSizeBytes = 400_120L,
                expectedSha256 = "45801ed5445a4a8d7e8781888f78c08768de35b0da72be88d1103544cdf07056"
            )
        )

        "x86_64" -> listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = FILAMENT_URL,
                archiveSizeBytes = FILAMENT_SIZE,
                entryPath = "jni/x86_64/libfilament-jni.so",
                outputFileName = "libfilament-jni.so",
                compressedSizeBytes = 1_295_999L,
                uncompressedSizeBytes = 3_164_920L,
                expectedSha256 = "b1c1668e0c48633749c75cc51b92cd38c7a2d295f31a62339e548161fbf8ee1b"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = GLTFIO_URL,
                archiveSizeBytes = GLTFIO_SIZE,
                entryPath = "jni/x86_64/libgltfio-jni.so",
                outputFileName = "libgltfio-jni.so",
                compressedSizeBytes = 1_738_790L,
                uncompressedSizeBytes = 3_490_184L,
                expectedSha256 = "591dffa1b13df9480af485a6148eec0584dc3106160cb3bcb954201116d012e"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = UTILS_URL,
                archiveSizeBytes = UTILS_SIZE,
                entryPath = "jni/x86_64/libfilament-utils-jni.so",
                outputFileName = "libfilament-utils-jni.so",
                compressedSizeBytes = 257_032L,
                uncompressedSizeBytes = 603_208L,
                expectedSha256 = "b777eef50ae9441310b2cda52852e979243fc47ad8c85c91062a8731a629bb51"
            )
        )

        else -> emptyList()
    }
}

class FilamentEngineDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : BaseEngineDownloadWorker(appContext, params) {
    override val engineId = "filament"
    override val engineTitle = "Filament 3D Engine"
    override val engineVersion = FilamentEngineManifest.VERSION
    override val engineStoreDirName = "filament-engine"
    override val notificationId = 9413

    override fun targetsForAbi(abi: String): List<AarAbiRangeExtractor.ArchiveTarget> =
        FilamentEngineManifest.targetsForAbi(abi)
}

object FilamentEngine : OnDemandEngineController(
    engineId = "filament",
    engineTitle = "Filament 3D Engine",
    version = FilamentEngineManifest.VERSION,
    storeDirName = "filament-engine",
    uniqueWorkName = "prism_install_filament_engine",
    workerClass = FilamentEngineDownloadWorker::class.java,
    requiredLibraryFiles = FilamentEngineManifest.requiredFiles,
    targetsForAbi = FilamentEngineManifest::targetsForAbi
) {
    @Volatile
    private var initialized = false

    @Synchronized
    fun ensureLoaded(context: Context): Boolean {
        if (initialized) return true
        val dir = ensureRegistered(context) ?: return false
        DynamicNativeLoader.registerDirectory(dir)
        return runCatching {
            DynamicNativeLoader.loadLibrary("filament-jni")
            DynamicNativeLoader.loadLibrary("gltfio-jni")
            DynamicNativeLoader.loadLibrary("filament-utils-jni")
            Filament.init()
            Gltfio.init()
            Utils.init()
            initialized = true
            true
        }.getOrDefault(false)
    }
}
