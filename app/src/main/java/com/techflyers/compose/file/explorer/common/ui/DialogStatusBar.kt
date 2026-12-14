package com.techflyers.compose.file.explorer.common.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/** Styles the status bar of the enclosing Compose Dialog window. */
@Composable
fun DialogStatusBar(color: Color, darkIcons: Boolean) {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    DisposableEffect(window, darkIcons) {
        // Ignored on Android 15+ (edge-to-edge); still applies on older versions.
        @Suppress("DEPRECATION")
        window.statusBarColor = color.toArgb()
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = darkIcons
        onDispose {}
    }
}
