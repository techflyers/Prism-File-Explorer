package com.techflyers.compose.file.explorer.engine

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves `System.loadLibrary(...)` calls rewritten at build time inside on-demand native
 * engine packages (`org.videolan.libvlc.*`, `com.google.android.filament.*`) to `.so` files
 * downloaded into app-private `noBackupFilesDir`.
 */
object DynamicNativeLoader {

    private val registeredPaths = ConcurrentHashMap<String, String>()
    private val dependencies = ConcurrentHashMap<String, List<String>>()
    private val loadedLibs = ConcurrentHashMap.newKeySet<String>()

    private val onDemandLibraries = setOf(
        "c++_shared",
        "vlc",
        "vlcjni",
        "filament-jni",
        "gltfio-jni",
        "filament-utils-jni",
        "omp",
        "magickcore-7",
        "magickwand-7"
    )

    init {
        dependencies["vlc"] = listOf("c++_shared")
        dependencies["vlcjni"] = listOf("c++_shared", "vlc")
        dependencies["gltfio-jni"] = listOf("filament-jni")
        dependencies["filament-utils-jni"] = listOf("filament-jni", "gltfio-jni")
        dependencies["magickcore-7"] = listOf("c++_shared", "omp")
        dependencies["magickwand-7"] = listOf("c++_shared", "omp", "magickcore-7")
    }

    @Synchronized
    fun registerLibrary(libName: String, soFile: File) {
        registeredPaths[libName] = soFile.absolutePath
    }

    @Synchronized
    fun registerDirectory(libDir: File) {
        if (!libDir.isDirectory) return
        libDir.listFiles { f -> f.isFile && f.name.startsWith("lib") && f.name.endsWith(".so") }
            ?.forEach { file ->
                val libName = file.name.removePrefix("lib").removeSuffix(".so")
                registeredPaths[libName] = file.absolutePath
            }
    }

    @Synchronized
    fun isLoaded(libName: String): Boolean = libName in loadedLibs

    @JvmStatic
    @Synchronized
    fun loadLibrary(libName: String) {
        if (libName in loadedLibs) return

        val registeredPath = registeredPaths[libName]
        if (registeredPath != null) {
            dependencies[libName]?.forEach { dep ->
                if (registeredPaths.containsKey(dep)) {
                    loadLibrary(dep)
                }
            }
            val soFile = File(registeredPath)
            if (!soFile.isFile) {
                throw UnsatisfiedLinkError("On-demand native library missing at $registeredPath")
            }
            if (soFile.canWrite()) {
                soFile.setWritable(false, false)
            }
            System.load(soFile.absolutePath)
            loadedLibs.add(libName)
            return
        }

        if (libName in onDemandLibraries) {
            throw UnsatisfiedLinkError(
                "On-demand native library '$libName' has not been downloaded/registered."
            )
        }

        System.loadLibrary(libName)
        loadedLibs.add(libName)
    }
}
