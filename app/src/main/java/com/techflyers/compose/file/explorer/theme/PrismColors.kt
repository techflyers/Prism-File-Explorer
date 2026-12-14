package com.techflyers.compose.file.explorer.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.techflyers.compose.file.explorer.App.Companion.globalClass

/**
 * The app's colors: wallpaper colors (Material You) on Android 12+ when the Dynamic color setting is on,
 * otherwise the Prism palette.
 */
fun appColorScheme(context: Context, dark: Boolean): ColorScheme =
    if (globalClass.preferencesManager.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (dark) PrismDarkColorScheme else PrismLightColorScheme
    }

// Generated with Material Color Utilities (SchemeFidelity) from the launcher icon blue, #1883FF.
private val PrismLightColorScheme = lightColorScheme(
    primary = Color(0xFF005AB6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF0072E4),
    onPrimaryContainer = Color(0xFFFEFCFF),
    inversePrimary = Color(0xFFABC7FF),
    secondary = Color(0xFF415E91),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFA7C4FD),
    onSecondaryContainer = Color(0xFF335082),
    tertiary = Color(0xFF994200),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFBF5500),
    onTertiaryContainer = Color(0xFFFFFBFF),
    background = Color(0xFFF9F9FF),
    onBackground = Color(0xFF181C23),
    surface = Color(0xFFF9F9FF),
    onSurface = Color(0xFF181C23),
    surfaceVariant = Color(0xFFDDE2F3),
    onSurfaceVariant = Color(0xFF414754),
    surfaceTint = Color(0xFF005CBB),
    inverseSurface = Color(0xFF2D3038),
    inverseOnSurface = Color(0xFFEEF0FB),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    outline = Color(0xFF717786),
    outlineVariant = Color(0xFFC1C6D6),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFF9F9FF),
    surfaceContainer = Color(0xFFEBEDF8),
    surfaceContainerHigh = Color(0xFFE6E8F2),
    surfaceContainerHighest = Color(0xFFE0E2ED),
    surfaceContainerLow = Color(0xFFF1F3FE),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFD7DAE4),
)

private val PrismDarkColorScheme = darkColorScheme(
    primary = Color(0xFFABC7FF),
    onPrimary = Color(0xFF002F65),
    primaryContainer = Color(0xFF428FFF),
    onPrimaryContainer = Color(0xFF001D44),
    inversePrimary = Color(0xFF005CBB),
    secondary = Color(0xFFABC7FF),
    onSecondary = Color(0xFF0B3060),
    secondaryContainer = Color(0xFF284678),
    onSecondaryContainer = Color(0xFF99B6EE),
    tertiary = Color(0xFFFFB68F),
    onTertiary = Color(0xFF542100),
    tertiaryContainer = Color(0xFFE96C11),
    onTertiaryContainer = Color(0xFF371300),
    background = Color(0xFF10131B),
    onBackground = Color(0xFFE0E2ED),
    surface = Color(0xFF10131B),
    onSurface = Color(0xFFE0E2ED),
    surfaceVariant = Color(0xFF414754),
    onSurfaceVariant = Color(0xFFC1C6D6),
    surfaceTint = Color(0xFFABC7FF),
    inverseSurface = Color(0xFFE0E2ED),
    inverseOnSurface = Color(0xFF2D3038),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF8B91A0),
    outlineVariant = Color(0xFF414754),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF363941),
    surfaceContainer = Color(0xFF1C2027),
    surfaceContainerHigh = Color(0xFF272A32),
    surfaceContainerHighest = Color(0xFF31353D),
    surfaceContainerLow = Color(0xFF181C23),
    surfaceContainerLowest = Color(0xFF0B0E15),
    surfaceDim = Color(0xFF10131B),
)
