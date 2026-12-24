package com.techflyers.compose.file.explorer.screen.preferences.misc

import org.junit.Assert.assertEquals
import org.junit.Test

class DevicePerformanceTunerTest {

    @Test
    fun classifiesLowMidHighUltraHardwareTiers() {
        val low = DeviceHardwareSpecs(totalRamMb = 3072, cpuCores = 4, freeStorageMb = 10_000, isLowRamDevice = false, sdkInt = 31)
        val lowFlag = DeviceHardwareSpecs(totalRamMb = 8192, cpuCores = 8, freeStorageMb = 50_000, isLowRamDevice = true, sdkInt = 34)
        val mid = DeviceHardwareSpecs(totalRamMb = 6144, cpuCores = 8, freeStorageMb = 20_000, isLowRamDevice = false, sdkInt = 34)
        val high = DeviceHardwareSpecs(totalRamMb = 8192, cpuCores = 8, freeStorageMb = 20_000, isLowRamDevice = false, sdkInt = 35)
        val ultra = DeviceHardwareSpecs(totalRamMb = 16384, cpuCores = 8, freeStorageMb = 50_000, isLowRamDevice = false, sdkInt = 36)

        assertEquals(DevicePerformanceTier.LOW, DevicePerformanceTuner.classifyTier(low))
        assertEquals(DevicePerformanceTier.LOW, DevicePerformanceTuner.classifyTier(lowFlag))
        assertEquals(DevicePerformanceTier.MID, DevicePerformanceTuner.classifyTier(mid))
        assertEquals(DevicePerformanceTier.HIGH, DevicePerformanceTuner.classifyTier(high))
        assertEquals(DevicePerformanceTier.ULTRA, DevicePerformanceTuner.classifyTier(ultra))

        assertEquals(100, DevicePerformanceTuner.recommendProfile(low).recentFilesLimit)
        assertEquals(300, DevicePerformanceTuner.recommendProfile(mid).recentFilesLimit)
        assertEquals(500, DevicePerformanceTuner.recommendProfile(high).recentFilesLimit)
        assertEquals(1000, DevicePerformanceTuner.recommendProfile(ultra).recentFilesLimit)
    }
}
