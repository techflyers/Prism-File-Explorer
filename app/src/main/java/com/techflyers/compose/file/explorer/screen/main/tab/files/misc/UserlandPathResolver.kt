package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import android.content.Context
import java.io.File

/**
 * Resolves symbolic links and PRoot link2symlink metadata inside the built-in
 * Linux userland sandbox (`<filesDir>/../local/sandbox`) so File Explorer displays
 * container-absolute symlinks (e.g. `/etc/localtime -> /usr/share/zoneinfo/UTC`)
 * accurately instead of resolving them against Android's root filesystem.
 */
object UserlandPathResolver {
    const val L2S_PREFIX_STANDARD = ".l2s."
    const val L2S_PREFIX_USERLAND = ".proot.l2s."

    fun sandboxRoot(context: Context): String {
        val parent = context.filesDir.parentFile ?: context.filesDir
        return File(parent, "local/sandbox").absolutePath
    }

    fun isInsideSandbox(path: String, sandboxRoot: String): Boolean {
        val normRoot = sandboxRoot.trimEnd('/')
        if (normRoot.isEmpty()) return false
        return path == normRoot || path.startsWith("$normRoot/")
    }

    /**
     * Resolves a raw symlink target read via `Os.readlink(linkPath)`.
     * - If `linkPath` is inside `sandboxRoot` and `rawTarget` is absolute (`/foo/bar`),
     *   maps it to `<sandboxRoot>/foo/bar`.
     * - If `rawTarget` is relative, resolves it against `linkPath`'s parent directory.
     * - Outside the sandbox, returns the normal host-resolved target path.
     */
    fun resolveSymlinkTarget(
        linkPath: String,
        rawTarget: String,
        sandboxRoot: String?
    ): String {
        if (rawTarget.startsWith("/")) {
            return if (!sandboxRoot.isNullOrBlank() && isInsideSandbox(linkPath, sandboxRoot)) {
                val normRoot = sandboxRoot.trimEnd('/')
                "$normRoot$rawTarget"
            } else {
                rawTarget
            }
        }
        val parentDir = File(linkPath).parentFile ?: return rawTarget
        return File(parentDir, rawTarget).normalize().absolutePath
    }

    /**
     * Returns `true` when [fileName] is an internal PRoot `link2symlink` backing file
     * (either `.l2s.*` or `.proot.l2s.*`).
     */
    fun isLink2SymlinkArtifact(fileName: String): Boolean =
        fileName.startsWith(L2S_PREFIX_STANDARD) || fileName.startsWith(L2S_PREFIX_USERLAND)

    /**
     * Returns `true` when a symlink target points to a PRoot `link2symlink` backing file.
     */
    fun pointsToLink2SymlinkBacking(rawTarget: String?): Boolean {
        if (rawTarget.isNullOrBlank()) return false
        val leaf = rawTarget.substringAfterLast('/')
        return isLink2SymlinkArtifact(leaf)
    }
}
