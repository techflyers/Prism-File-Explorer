package com.techflyers.compose.file.explorer.screen.terminal

import android.content.Context
import java.io.File

/**
 * Termux-only stub for the `play` flavor: the built-in Ubuntu/PRoot rootfs terminal is
 * excluded from Google Play builds.
 */
object BuiltinTerminalBridge {
    const val isAvailable: Boolean = false

    fun isInstalled(context: Context): Boolean = false

    fun uninstall(context: Context) {
        // No built-in rootfs exists in the play flavor.
    }

    fun openFolder(context: Context, path: String) {
        TerminalLauncher.openTermux(context, path)
    }

    fun runFileCommand(context: Context, workingDir: String, command: String, fileBaseName: String) {
        TerminalLauncher.runCommandInTermux(context, workingDir, command)
    }

    fun normalizePath(path: String): String = path

    fun tempOutPath(safeBinName: String): String =
        "\${TMPDIR:-/data/data/com.termux/files/usr/tmp}/$safeBinName"

    fun workingDirFor(file: File): String = file.parentFile?.absolutePath ?: file.absolutePath
}
