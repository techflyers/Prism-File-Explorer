package com.techflyers.compose.file.explorer.engine

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class InstalledEngineManifest(
    val engineId: String,
    val version: String,
    val abi: String,
    val totalBytes: Long,
    val libraries: List<String>,
    val installedAtEpochMs: Long = System.currentTimeMillis()
)

/**
 * Atomic on-disk storage manager under `noBackupFilesDir/<engineDirName>` for
 * on-demand native `.so` engines.
 */
class OnDemandEngineStore(
    private val context: Context,
    private val engineDirName: String
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val rootDir: File
        get() = File(context.noBackupFilesDir, engineDirName).apply { if (!exists()) mkdirs() }

    private val activeBaseDir: File
        get() = File(rootDir, "active")

    private val stagingBaseDir: File
        get() = File(rootDir, "staging")

    private val manifestFile: File
        get() = File(rootDir, "manifest.json")

    fun stagingDirFor(version: String, abi: String): File =
        File(File(stagingBaseDir, version), abi).apply { mkdirs() }

    fun activeDirFor(version: String, abi: String): File =
        File(File(activeBaseDir, version), abi)

    fun readManifest(): InstalledEngineManifest? {
        val file = manifestFile
        if (!file.isFile) return null
        return runCatching {
            json.decodeFromString<InstalledEngineManifest>(file.readText())
        }.getOrNull()
    }

    fun resolveInstalledDir(
        expectedVersion: String,
        expectedAbi: String,
        requiredFileNames: List<String>
    ): File? {
        val manifest = readManifest() ?: return null
        if (manifest.version != expectedVersion || manifest.abi != expectedAbi) return null
        val dir = activeDirFor(manifest.version, manifest.abi)
        if (!areFilesComplete(dir, requiredFileNames)) return null
        return dir
    }

    fun areFilesComplete(dir: File, requiredFileNames: List<String>): Boolean {
        if (!dir.isDirectory) return false
        return requiredFileNames.all { name ->
            val f = File(dir, name)
            f.isFile && f.length() > 0L
        }
    }

    fun commitInstall(
        stagingDir: File,
        manifest: InstalledEngineManifest,
        makeExecutable: Boolean = false
    ): File {
        require(areFilesComplete(stagingDir, manifest.libraries)) {
            "Staged libraries incomplete for ${manifest.engineId}"
        }

        val targetDir = activeDirFor(manifest.version, manifest.abi)
        val pendingTarget = File(targetDir.parentFile ?: activeBaseDir, "${manifest.abi}.new")
        val backupTarget = File(targetDir.parentFile ?: activeBaseDir, "${manifest.abi}.bak")

        pendingTarget.deleteRecursively()
        backupTarget.deleteRecursively()
        pendingTarget.parentFile?.mkdirs()

        // Ensure downloaded binaries are non-writable (Android 14+ W^X), and executable when requested.
        pendingTarget.mkdirs()
        manifest.libraries.forEach { fileName ->
            val src = File(stagingDir, fileName)
            val dst = File(pendingTarget, fileName)
            if (!src.renameTo(dst)) {
                src.copyTo(dst, overwrite = true)
                src.delete()
            }
            dst.setReadable(true, true)
            if (makeExecutable) {
                dst.setExecutable(true, true)
            }
            dst.setWritable(false, false)
        }

        if (targetDir.exists()) {
            targetDir.renameTo(backupTarget)
        }
        if (!pendingTarget.renameTo(targetDir)) {
            if (backupTarget.exists() && !targetDir.exists()) {
                backupTarget.renameTo(targetDir)
            }
            error("Failed to commit staged engine directory to ${targetDir.absolutePath}")
        }
        backupTarget.deleteRecursively()

        val tempManifest = File(rootDir, "manifest.json.tmp")
        tempManifest.writeText(json.encodeToString(manifest))
        if (!tempManifest.renameTo(manifestFile)) {
            manifestFile.writeText(tempManifest.readText())
            tempManifest.delete()
        }

        // Remove stale versions/staging
        stagingBaseDir.deleteRecursively()
        activeBaseDir.listFiles()?.forEach { versionDir ->
            if (versionDir.isDirectory && versionDir.name != manifest.version) {
                versionDir.deleteRecursively()
            }
        }
        return targetDir
    }

    fun clearAll() {
        rootDir.deleteRecursively()
    }

    fun installedSizeBytes(): Long {
        val manifest = readManifest() ?: return 0L
        val dir = activeDirFor(manifest.version, manifest.abi)
        if (!dir.isDirectory) return 0L
        return dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }
}
