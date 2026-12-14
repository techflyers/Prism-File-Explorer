package com.techflyers.compose.file.explorer.screen.viewer.media.vlc

import android.content.Context
import androidx.work.WorkerParameters
import com.techflyers.compose.file.explorer.engine.AarAbiRangeExtractor
import com.techflyers.compose.file.explorer.engine.BaseEngineDownloadWorker
import com.techflyers.compose.file.explorer.engine.DynamicNativeLoader
import com.techflyers.compose.file.explorer.engine.OnDemandEngineController
import org.videolan.libvlc.LibVLC

object VlcEngineManifest {
    const val VERSION = "3.7.8"
    private const val AAR_URL =
        "https://repo1.maven.org/maven2/org/videolan/android/libvlc-all/$VERSION/libvlc-all-$VERSION.aar"
    private const val AAR_SIZE = 92_582_960L

    val requiredFiles = listOf("libc++_shared.so", "libvlc.so", "libvlcjni.so")

    fun targetsForAbi(abi: String): List<AarAbiRangeExtractor.ArchiveTarget> = when (abi) {
        "arm64-v8a" -> listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = AAR_URL,
                archiveSizeBytes = AAR_SIZE,
                entryPath = "jni/arm64-v8a/libc++_shared.so",
                outputFileName = "libc++_shared.so",
                compressedSizeBytes = 2_378_572L,
                uncompressedSizeBytes = 9_290_184L,
                expectedSha256 = "0c52cfab2df0d957d8b346a2bdc5ae8d71feca2591924d77e1cd724d5bf74352"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = AAR_URL,
                archiveSizeBytes = AAR_SIZE,
                entryPath = "jni/arm64-v8a/libvlc.so",
                outputFileName = "libvlc.so",
                compressedSizeBytes = 21_739_278L,
                uncompressedSizeBytes = 45_875_392L,
                expectedSha256 = "ff467e3014a794bd97e59bf0088180588014b76bad8e40cc08aa32df22fe9d45"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = AAR_URL,
                archiveSizeBytes = AAR_SIZE,
                entryPath = "jni/arm64-v8a/libvlcjni.so",
                outputFileName = "libvlcjni.so",
                compressedSizeBytes = 27_843L,
                uncompressedSizeBytes = 101_104L,
                expectedSha256 = "956cc34ec81f798accb84fce707267d0247821a29af64ab20e129ff320f90c4c"
            )
        )

        "armeabi-v7a" -> listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = AAR_URL,
                archiveSizeBytes = AAR_SIZE,
                entryPath = "jni/armeabi-v7a/libc++_shared.so",
                outputFileName = "libc++_shared.so",
                compressedSizeBytes = 208_550L,
                uncompressedSizeBytes = 554_808L,
                expectedSha256 = "092a44574c247982e265743acb1227e11a2f079a765814fef1b627dbfb2b79d5"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = AAR_URL,
                archiveSizeBytes = AAR_SIZE,
                entryPath = "jni/armeabi-v7a/libvlc.so",
                outputFileName = "libvlc.so",
                compressedSizeBytes = 20_216_619L,
                uncompressedSizeBytes = 39_822_028L,
                expectedSha256 = "297cc63d89d42767608d9f917af3cc62dbb68dc131b902409b181a10d61e2905"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = AAR_URL,
                archiveSizeBytes = AAR_SIZE,
                entryPath = "jni/armeabi-v7a/libvlcjni.so",
                outputFileName = "libvlcjni.so",
                compressedSizeBytes = 25_951L,
                uncompressedSizeBytes = 83_496L,
                expectedSha256 = "55122290e190d8b3dd5578fc50cd5583a38e16313c44715a82618a3224610ef1"
            )
        )

        "x86_64" -> listOf(
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = AAR_URL,
                archiveSizeBytes = AAR_SIZE,
                entryPath = "jni/x86_64/libc++_shared.so",
                outputFileName = "libc++_shared.so",
                compressedSizeBytes = 2_389_454L,
                uncompressedSizeBytes = 9_015_544L,
                expectedSha256 = "e28cb9e0f456caf8498d0e8562b3ac3f73bf78c07555a52b5602396f240abec3"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = AAR_URL,
                archiveSizeBytes = AAR_SIZE,
                entryPath = "jni/x86_64/libvlc.so",
                outputFileName = "libvlc.so",
                compressedSizeBytes = 23_437_363L,
                uncompressedSizeBytes = 54_389_392L,
                expectedSha256 = "0d09fc40ebef0a5b083f4f0d1924910dba29648e2747a9f24442aadbc9a44bf4"
            ),
            AarAbiRangeExtractor.ArchiveTarget(
                aarUrl = AAR_URL,
                archiveSizeBytes = AAR_SIZE,
                entryPath = "jni/x86_64/libvlcjni.so",
                outputFileName = "libvlcjni.so",
                compressedSizeBytes = 29_805L,
                uncompressedSizeBytes = 97_104L,
                expectedSha256 = "d3b67d1baa91feacd0fc6cf8f6d054ecc3240693e5bb03c20ec46584a9542322"
            )
        )

        else -> emptyList()
    }
}

class VlcEngineDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : BaseEngineDownloadWorker(appContext, params) {
    override val engineId = "libvlc"
    override val engineTitle = "LibVLC Media Decoder Engine"
    override val engineVersion = VlcEngineManifest.VERSION
    override val engineStoreDirName = "vlc-engine"
    override val notificationId = 9412

    override fun targetsForAbi(abi: String): List<AarAbiRangeExtractor.ArchiveTarget> =
        VlcEngineManifest.targetsForAbi(abi)
}

object VlcEngine : OnDemandEngineController(
    engineId = "libvlc",
    engineTitle = "LibVLC Media Decoder",
    version = VlcEngineManifest.VERSION,
    storeDirName = "vlc-engine",
    uniqueWorkName = "prism_install_vlc_engine",
    workerClass = VlcEngineDownloadWorker::class.java,
    requiredLibraryFiles = VlcEngineManifest.requiredFiles,
    targetsForAbi = VlcEngineManifest::targetsForAbi
) {
    @Synchronized
    fun ensureLoaded(context: Context): Boolean {
        if (DynamicNativeLoader.isLoaded("vlcjni")) return true
        val dir = ensureRegistered(context) ?: return false
        DynamicNativeLoader.registerDirectory(dir)
        return runCatching {
            // Load strictly before touching LibVLC so LibVLC.loadLibraries never hits UnsatisfiedLinkError -> System.exit(1).
            DynamicNativeLoader.loadLibrary("c++_shared")
            DynamicNativeLoader.loadLibrary("vlc")
            DynamicNativeLoader.loadLibrary("vlcjni")
            true
        }.getOrDefault(false)
    }

    fun createLibVlc(context: Context, options: ArrayList<String>): LibVLC? {
        if (!ensureLoaded(context)) return null
        return LibVLC(context.applicationContext, options)
    }
}
