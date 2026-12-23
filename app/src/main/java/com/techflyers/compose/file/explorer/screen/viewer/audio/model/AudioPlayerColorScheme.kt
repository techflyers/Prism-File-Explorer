package com.techflyers.compose.file.explorer.screen.viewer.audio.model

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils

data class AudioPlayerColorScheme(
    val primary: Color = Color(0xFF6750A4),
    val secondary: Color = Color(0xFF625B71),
    val background: Color = Color(0xFF1C1B1F),
    val surface: Color = Color(0xFF2B2930),
    val onPrimaryOverride: Color? = null
) {
    /**
     * Contrast-safe foreground color for surfaces filled with [primary].
     * Fixes invisible white-on-pastel icons in dark mode (e.g. lavender #D0BCFF primary).
     */
    val onPrimary: Color by lazy {
        onPrimaryOverride ?: if (primary.luminance() > 0.4f) {
            Color(0xFF1C1B1F)
        } else {
            Color.White
        }
    }

    val tintColor: Color by lazy {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(primary.toArgb(), hsl)
        hsl[2] = hsl[2].coerceAtLeast(0.75f)
        Color(ColorUtils.HSLToColor(hsl))
    }
}
