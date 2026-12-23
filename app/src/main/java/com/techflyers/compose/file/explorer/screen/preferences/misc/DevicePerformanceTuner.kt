package com.techflyers.compose.file.explorer.screen.preferences.misc

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.techflyers.compose.file.explorer.screen.preferences.PreferencesManager

enum class DevicePerformanceTier(val label: String) {
    LOW("Low / Battery-Saver"),
    MID("Balanced"),
    HIGH("High Performance"),
    ULTRA("Flagship / Ultra")
}

data class DeviceHardwareSpecs(
    val totalRamMb: Long,
    val cpuCores: Int,
    val freeStorageMb: Long,
    val isLowRamDevice: Boolean,
    val sdkInt: Int
)

data class PerformanceTuningProfile(
    val tier: DevicePerformanceTier,
    val recentFilesLimit: Int,
    val folderScanForTint: Boolean,
    val showFolderContentCount: Boolean,
    val extensiveRecentScan: Boolean,
    val deepEmptyFolderCheck: Boolean,
    val viewerOffscreenPages: Int,
    val thumbnailDecodePxCap: Int
)

object DevicePerformanceTuner {

    fun inspectHardware(context: Context): DeviceHardwareSpecs {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
        val isLowRam = am?.isLowRamDevice ?: false
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val freeStorageMb = try {
            val stat = StatFs(Environment.getDataDirectory().absolutePath)
            (stat.availableBytes / (1024L * 1024L)).coerceAtLeast(0L)
        } catch (_: Exception) {
            0L
        }
        return DeviceHardwareSpecs(
            totalRamMb = totalRamMb,
            cpuCores = cpuCores,
            freeStorageMb = freeStorageMb,
            isLowRamDevice = isLowRam,
            sdkInt = Build.VERSION.SDK_INT
        )
    }

    /**
     * Pure deterministic tier classifier (unit-testable without Android framework).
     */
    fun classifyTier(specs: DeviceHardwareSpecs): DevicePerformanceTier {
        if (specs.isLowRamDevice || specs.totalRamMb in 1L..3584L || specs.cpuCores <= 4) {
            return DevicePerformanceTier.LOW
        }
        return when {
            specs.totalRamMb >= 11264L && specs.cpuCores >= 8 && specs.freeStorageMb >= 8192L ->
                DevicePerformanceTier.ULTRA
            specs.totalRamMb >= 7168L && specs.cpuCores >= 6 ->
                DevicePerformanceTier.HIGH
            else ->
                DevicePerformanceTier.MID
        }
    }

    fun recommendProfile(specs: DeviceHardwareSpecs): PerformanceTuningProfile {
        val tier = classifyTier(specs)
        val storageTight = specs.freeStorageMb in 1L..2048L
        return when (tier) {
            DevicePerformanceTier.LOW -> PerformanceTuningProfile(
                tier = tier,
                recentFilesLimit = 100,
                folderScanForTint = false,
                showFolderContentCount = false,
                extensiveRecentScan = false,
                deepEmptyFolderCheck = false,
                viewerOffscreenPages = 1,
                thumbnailDecodePxCap = 256
            )
            DevicePerformanceTier.MID -> PerformanceTuningProfile(
                tier = tier,
                recentFilesLimit = if (storageTight) 150 else 300,
                folderScanForTint = true,
                showFolderContentCount = true,
                extensiveRecentScan = false,
                deepEmptyFolderCheck = false,
                viewerOffscreenPages = 1,
                thumbnailDecodePxCap = 384
            )
            DevicePerformanceTier.HIGH -> PerformanceTuningProfile(
                tier = tier,
                recentFilesLimit = if (storageTight) 300 else 500,
                folderScanForTint = true,
                showFolderContentCount = true,
                extensiveRecentScan = false,
                deepEmptyFolderCheck = false,
                viewerOffscreenPages = 2,
                thumbnailDecodePxCap = 512
            )
            DevicePerformanceTier.ULTRA -> PerformanceTuningProfile(
                tier = tier,
                recentFilesLimit = if (storageTight) 500 else 1000,
                folderScanForTint = true,
                showFolderContentCount = true,
                extensiveRecentScan = true,
                deepEmptyFolderCheck = true,
                viewerOffscreenPages = 3,
                thumbnailDecodePxCap = 640
            )
        }
    }

    fun applyProfile(prefs: PreferencesManager, profile: PerformanceTuningProfile) {
        prefs.recentFilesLimit = profile.recentFilesLimit
        prefs.folderScanForTint = profile.folderScanForTint
        prefs.showFolderContentCount = profile.showFolderContentCount
        prefs.removeHiddenPathsFromRecentFiles = !profile.extensiveRecentScan
        prefs.deepEmptyFolderCheck = profile.deepEmptyFolderCheck
        prefs.viewerOffscreenPages = profile.viewerOffscreenPages
        prefs.thumbnailDecodePxCap = profile.thumbnailDecodePxCap
        prefs.dynamicPerformanceTier = profile.tier.name
    }

    fun formatHardwareSummary(specs: DeviceHardwareSpecs): String {
        val ramGb = String.format(java.util.Locale.US, "%.1f GB", specs.totalRamMb / 1024.0)
        val freeGb = String.format(java.util.Locale.US, "%.1f GB", specs.freeStorageMb / 1024.0)
        val lowRamTag = if (specs.isLowRamDevice) " • Low-RAM" else ""
        return "$ramGb RAM • ${specs.cpuCores} cores • $freeGb free • API ${specs.sdkInt}$lowRamTag"
    }
}
