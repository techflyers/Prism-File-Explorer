package com.techflyers.compose.file.explorer.screen.preferences.misc

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import com.techflyers.compose.file.explorer.R

enum class LauncherAlias(
    val id: String,
    val componentClassName: String,
    @StringRes val labelRes: Int
) {
    DEFAULT(
        id = "default",
        componentClassName = "com.techflyers.compose.file.explorer.LauncherAliasDefault",
        labelRes = R.string.app_name
    ),
    PRISM(
        id = "prism",
        componentClassName = "com.techflyers.compose.file.explorer.LauncherAliasPrism",
        labelRes = R.string.launcher_name_prism
    ),
    FILES(
        id = "files",
        componentClassName = "com.techflyers.compose.file.explorer.LauncherAliasFiles",
        labelRes = R.string.launcher_name_files
    ),
    EXPLORER(
        id = "explorer",
        componentClassName = "com.techflyers.compose.file.explorer.LauncherAliasExplorer",
        labelRes = R.string.launcher_name_explorer
    ),
    FULL(
        id = "full",
        componentClassName = "com.techflyers.compose.file.explorer.LauncherAliasPrismFileExplorer",
        labelRes = R.string.launcher_name_full
    );

    companion object {
        val customEntries: List<LauncherAlias> = listOf(PRISM, FILES, EXPLORER, FULL)

        fun fromId(id: String?): LauncherAlias = entries.find { it.id == id } ?: FILES
    }
}

object LauncherAliasManager {

    fun applyLauncherAlias(context: Context, useCustomName: Boolean, customAliasId: String) {
        val target = if (useCustomName) LauncherAlias.fromId(customAliasId) else LauncherAlias.DEFAULT
        val pm = context.packageManager

        // Enable target first so the launcher always sees at least one active LAUNCHER entry.
        try {
            pm.setComponentEnabledSetting(
                ComponentName(context, target.componentClassName),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        } catch (_: Exception) {
        }

        LauncherAlias.entries.forEach { alias ->
            if (alias != target) {
                try {
                    pm.setComponentEnabledSetting(
                        ComponentName(context, alias.componentClassName),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                } catch (_: Exception) {
                }
            }
        }

        com.techflyers.compose.file.explorer.screen.viewer.LauncherViewerShortcuts.syncDynamicShortcuts(context)
    }
}
