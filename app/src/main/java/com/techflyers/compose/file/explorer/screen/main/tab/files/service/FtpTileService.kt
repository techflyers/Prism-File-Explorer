package com.techflyers.compose.file.explorer.screen.main.tab.files.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.techflyers.compose.file.explorer.screen.main.MainActivity

/** Quick Settings tile that toggles the FTP server with the settings last used on the FTP screen. */
class FtpTileService : TileService() {
    override fun onStartListening() = refresh(FtpServer.isRunning())

    override fun onClick() {
        if (isLocked) unlockAndRun { toggle() } else toggle()
    }

    private fun toggle() {
        val intent = Intent(this, FtpForegroundService::class.java)
        when {
            FtpServer.isRunning() -> {
                stopService(intent)
                refresh(false)
            }
            // Settings (incl. password) live only in memory; after a restart the user must set them again.
            !FtpServer.canStartWithLastSettings() -> openAppTool(MainActivity.TOOL_FTP)
            else -> runCatching { ContextCompat.startForegroundService(this, intent) }
                .onSuccess { refresh(true) }
                .onFailure { openAppTool(MainActivity.TOOL_FTP) }
        }
    }

    private fun refresh(running: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (running) "${FtpServer.getLocalIpAddress()}:${FtpServer.getPort()}" else null
        }
        tile.updateTile()
    }
}

/** Opens the given tool tab in the app and collapses the Quick Settings panel. */
internal fun TileService.openAppTool(tool: String) {
    val intent = Intent(this, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_OPEN_TOOL, tool)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        startActivityAndCollapse(
            PendingIntent.getActivity(
                this, tool.hashCode(), intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        )
    } else {
        @Suppress("DEPRECATION")
        startActivityAndCollapse(intent)
    }
}
