package com.techflyers.compose.file.explorer.screen.terminal

import android.app.Activity
import android.content.Context
import android.content.Intent
import java.io.File

/**
 * Built-in Ubuntu/PRoot terminal bridge for `github` and `fdroid` flavors.
 */
object BuiltinTerminalBridge {
    const val isAvailable: Boolean = true

    fun isInstalled(context: Context): Boolean = isTerminalInstalled(context)

    fun uninstall(context: Context) {
        uninstallTerminal(context)
    }

    fun openFolder(context: Context, path: String) {
        openFolderInTerminal(context, path)
        context.startActivity(
            Intent(context, TerminalActivity::class.java).apply {
                putExtra("cwd", path)
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        )
    }

    fun runFileCommand(context: Context, workingDir: String, command: String, fileBaseName: String) {
        val quotedDir = "'" + workingDir.replace("'", "'\"'\"'") + "'"
        pendingTerminalCommand = TerminalCommand(
            sandbox = true,
            exe = "/bin/bash",
            args = arrayOf("-lc", "cd $quotedDir && $command; exec bash"),
            id = "run-$fileBaseName",
            workingDir = workingDir
        )
        context.startActivity(
            Intent(context, TerminalActivity::class.java).apply {
                putExtra("cwd", workingDir)
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        )
    }

    fun normalizePath(path: String): String =
        path.replace("/storage/emulated/0/", "/sdcard/")
            .replace("/storage/emulated/0", "/sdcard")

    fun tempOutPath(safeBinName: String): String = "/tmp/$safeBinName"

    fun workingDirFor(file: File): String {
        val nativePath = normalizePath(file.absolutePath)
        return File(nativePath).parent ?: nativePath
    }
}
