package com.techflyers.compose.file.explorer.engine

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

@Serializable
data class InstalledEngineManifest(
    val engineId: String,
    val version: String,
    val abi: String,
    val totalBytes: Long,
    val libraries: List<String>,
    val installedAtEpochMs: Long = System.currentTimeMillis(),
    val fileSizes: Map<String, Long> = emptyMap(),
    val fileSha256s: Map<String, String> = emptyMap()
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
        requiredFileNames: List<String>,
        verifySha256: Boolean = false
    ): File? {
        val manifest = readManifest() ?: return null
        if (manifest.version != expectedVersion || manifest.abi != expectedAbi) return null
        val dir = activeDirFor(manifest.version, manifest.abi)
        if (!areFilesComplete(dir, requiredFileNames, manifest.fileSizes, if (verifySha256) manifest.fileSha256s else emptyMap())) {
            return null
        }
        return dir
    }

    fun areFilesComplete(
        dir: File,
        requiredFileNames: List<String>,
        expectedSizes: Map<String, Long> = emptyMap(),
        expectedSha256s: Map<String, String> = emptyMap()
    ): Boolean {
        if (!dir.isDirectory) return false
        return requiredFileNames.all { name ->
            if (name.contains('/') || name.contains('\\') || name == "." || name == "..") return@all false
            val f = File(dir, name)
            if (!f.isFile || f.length() <= 0L) return@all false
            val expectedSize = expectedSizes[name]
            if (expectedSize != null && f.length() != expectedSize) return@all false
            val expectedSha = expectedSha256s[name]
            if (expectedSha != null && !AarAbiRangeExtractor.verifySha256(f, expectedSha)) return@all false
            true
        }
    }

    fun commitInstall(
        stagingDir: File,
        manifest: InstalledEngineManifest,
        makeExecutable: Boolean = false
    ): File {
        require(areFilesComplete(stagingDir, manifest.libraries, manifest.fileSizes, manifest.fileSha256s)) {
            "Staged libraries incomplete or failed integrity check for ${manifest.engineId}"
        }

        val targetDir = activeDirFor(manifest.version, manifest.abi)
        val pendingTarget = File(targetDir.parentFile ?: activeBaseDir, "${manifest.abi}.new")
        val backupTarget = File(targetDir.parentFile ?: activeBaseDir, "${manifest.abi}.bak")

        pendingTarget.deleteRecursively()
        backupTarget.deleteRecursively()
        pendingTarget.parentFile?.mkdirs()

        // Ensure downloaded binaries are non-writable (Android 14+ W^X), and executable when requested.
        if (!pendingTarget.mkdirs() && !pendingTarget.isDirectory) {
            throw IOException("Failed to create staging commit directory: ${pendingTarget.absolutePath}")
        }
        manifest.libraries.forEach { fileName ->
            val src = File(stagingDir, fileName)
            val dst = File(pendingTarget, fileName)
            if (!src.renameTo(dst)) {
                src.copyTo(dst, overwrite = true)
                src.delete()
            }
            if (!dst.setReadable(true, true)) {
                throw IOException("Failed to mark ${dst.name} readable")
            }
            if (makeExecutable && !dst.setExecutable(true, true)) {
                throw IOException("Failed to mark ${dst.name} executable")
            }
            if (!dst.setWritable(false, false)) {
                throw IOException("Failed to mark ${dst.name} read-only")
            }
        }

        val hadExisting = targetDir.exists()
        if (hadExisting && !targetDir.renameTo(backupTarget)) {
            pendingTarget.deleteRecursively()
            throw IOException("Failed to move existing engine directory out of the way: ${targetDir.absolutePath}")
        }
        if (!pendingTarget.renameTo(targetDir)) {
            if (hadExisting && backupTarget.exists() && !targetDir.exists()) {
                backupTarget.renameTo(targetDir)
            }
            pendingTarget.deleteRecursively()
            error("Failed to commit staged engine directory to ${targetDir.absolutePath}")
        }
        backupTarget.deleteRecursively()

        val tempManifest = File(rootDir, "manifest.json.tmp")
        val manifestBytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        FileOutputStream(tempManifest).use { out ->
            out.write(manifestBytes)
            out.fd.sync()
        }
        if (!tempManifest.renameTo(manifestFile)) {
            FileOutputStream(manifestFile).use { out ->
                out.write(manifestBytes)
                out.fd.sync()
            }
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
