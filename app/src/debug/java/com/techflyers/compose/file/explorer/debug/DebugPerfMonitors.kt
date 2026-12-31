package com.techflyers.compose.file.explorer.debug

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.os.Build
import android.os.StrictMode
import android.util.Log

/**
 * Debug-only StrictMode (log-only, never crashes) and memory-trim telemetry.
 * Excluded completely from release APKs because it lives under src/debug/.
 */
object DebugPerfMonitors {
    private const val TAG = "PrismPerfDebug"

    @JvmStatic
    fun install(app: Application) {
        val threadPolicy = StrictMode.ThreadPolicy.Builder()
            .detectDiskReads()
            .detectDiskWrites()
            .detectNetwork()
            .detectCustomSlowCalls()
            .penaltyLog()
            .build()
        StrictMode.setThreadPolicy(threadPolicy)

        val vmPolicyBuilder = StrictMode.VmPolicy.Builder()
            .detectActivityLeaks()
            .detectLeakedClosableObjects()
            .detectLeakedSqlLiteObjects()
            .detectLeakedRegistrationObjects()
            .penaltyLog()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vmPolicyBuilder.detectImplicitDirectBoot()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            vmPolicyBuilder.detectUnsafeIntentLaunch()
        }
        StrictMode.setVmPolicy(vmPolicyBuilder.build())

        app.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                val rt = Runtime.getRuntime()
                val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
                val maxMb = rt.maxMemory() / (1024 * 1024)
                Log.w(TAG, "onTrimMemory(level=$level) javaHeapUsed=${usedMb}MB/${maxMb}MB")
            }

            override fun onConfigurationChanged(newConfig: Configuration) {}

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {
                Log.w(TAG, "onLowMemory()")
            }
        })
        Log.i(TAG, "Installed log-only StrictMode + ComponentCallbacks2 trim monitor")
    }
}
