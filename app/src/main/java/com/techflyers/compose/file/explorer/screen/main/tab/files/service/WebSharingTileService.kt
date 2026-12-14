package com.techflyers.compose.file.explorer.screen.main.tab.files.service

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.techflyers.compose.file.explorer.screen.main.MainActivity

/** Quick Settings tile that toggles local web sharing of the folder shared last. */
class WebSharingTileService : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        if (isLocked) unlockAndRun { toggle() } else toggle()
    }

    private fun toggle() {
        val serviceIntent = Intent(this, WebSharingForegroundService::class.java)
        if (WebSharingServer.isLocalActive()) {
            WebSharingServer.stop {}
            runCatching { stopService(serviceIntent) }
        } else {
            // The shared folder is only known after the web share screen started the server once in this process.
            val root = WebSharingServer.getSharedRootDir()
            if (root.isBlank()) return openAppTool(MainActivity.TOOL_WEB_SHARE)
            WebSharingServer.start(applicationContext, root) {}
            runCatching {
                serviceIntent.putExtra("url", WebSharingServer.getLocalUrl()).putExtra("isInternet", false)
                ContextCompat.startForegroundService(this, serviceIntent)
            }.onFailure {
                WebSharingServer.stop {}
                openAppTool(MainActivity.TOOL_WEB_SHARE)
            }
        }
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val running = WebSharingServer.isLocalActive()
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Drop the access key: the tile can be visible on the lock screen.
            tile.subtitle = if (running) WebSharingServer.getLocalUrl().substringBefore("/?").removePrefix("http://") else null
        }
        tile.updateTile()
    }
}
