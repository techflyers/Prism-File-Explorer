package com.techflyers.compose.file.explorer.engine

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves `System.loadLibrary(...)` calls rewritten at build time inside on-demand native
 * engine packages (`org.videolan.libvlc.*`, ImageMagick) to `.so` files downloaded into
 * app-private `noBackupFilesDir`.
 */
object DynamicNativeLoader {

    private val registeredPaths = ConcurrentHashMap<String, String>()
    private val dependencies = ConcurrentHashMap<String, List<String>>()
    private val loadedLibs = ConcurrentHashMap.newKeySet<String>()

    private val onDemandLibraries = setOf(
        "c++_shared",
        "vlc",
        "vlcjni",
        "omp",
        "magickcore-7",
        "magickwand-7"
    )

    init {
        dependencies["vlc"] = listOf("c++_shared")
        dependencies["vlcjni"] = listOf("c++_shared", "vlc")
        dependencies["magickcore-7"] = listOf("c++_shared", "omp")
        dependencies["magickwand-7"] = listOf("c++_shared", "omp", "magickcore-7")
    }

    @Synchronized
    fun registerLibrary(libName: String, soFile: File) {
        registeredPaths[libName] = soFile.absolutePath
    }

    @Synchronized
    fun registerDirectory(libDir: File, allowedFileNames: Collection<String>? = null) {
        if (!libDir.isDirectory) return
        val allowSet = allowedFileNames?.toSet()
        libDir.listFiles { f ->
            f.isFile &&
                f.name.startsWith("lib") &&
                f.name.endsWith(".so") &&
                (allowSet == null || f.name in allowSet)
        }?.forEach { file ->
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
            if (soFile.canWrite() && !soFile.setWritable(false, false)) {
                throw UnsatisfiedLinkError("Failed to mark on-demand native library read-only: $registeredPath")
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
