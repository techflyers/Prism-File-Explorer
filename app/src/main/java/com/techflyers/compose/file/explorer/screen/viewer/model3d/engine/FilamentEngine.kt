package com.techflyers.compose.file.explorer.screen.viewer.model3d.engine

import android.content.Context
import android.util.Log
import com.google.android.filament.Filament
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.utils.Utils

private const val TAG = "FilamentEngine"

/**
 * Bundled Google Filament 3D PBR rendering engine initializer (Apache-2.0, 16 KB aligned).
 *
 * Native libraries (`libfilament-jni.so`, `libgltfio-jni.so`, `libfilament-utils-jni.so`) are
 * packaged directly inside the APK in all flavors (`github` & `play` from Maven Central 1.82.0
 * AARs; `fdroid` optionally from source-built AARs via `-Pprism.filamentAarDir`).
 */
object FilamentEngine {
    const val VERSION = "1.82.0"

    @Volatile
    private var initialized = false

    @Volatile
    private var lastInitError: String? = null

    fun lastError(): String? = lastInitError

    @Suppress("UNUSED_PARAMETER")
    fun isInstalled(context: Context): Boolean = true

    @Synchronized
    fun ensureLoaded(@Suppress("UNUSED_PARAMETER") context: Context): Boolean {
        if (initialized) return true
        return runCatching {
            Filament.init()
            Gltfio.init()
            Utils.init()
            lastInitError = null
            initialized = true
            true
        }.onFailure { err ->
            lastInitError = err.message ?: err.javaClass.simpleName
            Log.e(TAG, "Failed to initialize bundled Filament 3D libraries", err)
        }.getOrDefault(false)
    }
}
