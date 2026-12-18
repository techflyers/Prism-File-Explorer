package com.techflyers.compose.file.explorer.common.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.screen.preferences.constant.FileItemSize

enum class WindowWidthTier {
    COMPACT,   // < 600dp (phones portrait, narrow split-screen)
    MEDIUM,    // 600dp..839dp (portrait small tablets, medium split-screen)
    EXPANDED,  // 840dp..1199dp (landscape tablets, unfolded foldables, desktop windows)
    LARGE      // >= 1200dp (large tablets, Chromebooks, wide desktop displays)
}

enum class WindowHeightTier {
    COMPACT,   // < 480dp (phones in landscape)
    MEDIUM,    // 480dp..899dp (tablets in landscape, standard desktop windows)
    EXPANDED   // >= 900dp (large tablets portrait, tall desktop monitors)
}

@Immutable
data class AdaptiveLayoutInfo(
    val windowWidthDp: Dp = 412.dp,
    val windowHeightDp: Dp = 915.dp,
    val widthTier: WindowWidthTier = WindowWidthTier.COMPACT,
    val heightTier: WindowHeightTier = WindowHeightTier.EXPANDED,
    val isLandscapeOrientation: Boolean = false
) {
    /**
     * True ONLY for large screens in landscape orientation (tablets, unfolded foldables,
     * Chromebooks, desktop windowing).
     *
     * Explicitly excludes:
     * - Phones in portrait (windowWidthDp < 840dp)
     * - Phones in landscape (windowHeightDp < 480dp)
     * - Portrait tablets (windowWidthDp <= windowHeightDp)
     * - Narrow split-screen windows on tablets (windowWidthDp < 840dp)
     */
    val isLargeScreenLandscape: Boolean
        get() = windowWidthDp >= 840.dp &&
                windowHeightDp >= 480.dp &&
                windowWidthDp > windowHeightDp

    /**
     * True on wide landscape displays (11"–14" tablets, Chromebooks, desktops) where
     * a full sidebar can comfortably coexist alongside Dual-Pane or an Inspector panel.
     */
    val isExtraLargeLandscape: Boolean
        get() = windowWidthDp >= 1120.dp &&
                windowHeightDp >= 480.dp &&
                windowWidthDp > windowHeightDp

    val sidebarWidth: Dp
        get() = when {
            windowWidthDp >= 1280.dp -> 284.dp
            windowWidthDp >= 1040.dp -> 264.dp
            else -> 244.dp
        }

    val inspectorWidth: Dp
        get() = when {
            windowWidthDp >= 1280.dp -> 312.dp
            else -> 276.dp
        }

    val homeCategoryColumns: Int
        get() = when {
            windowWidthDp >= 1240.dp -> 5
            windowWidthDp >= 840.dp -> 4
            else -> 3
        }

    /**
     * Computes an adaptive grid column count for a file pane on large-screen landscape,
     * never dropping below the user's configured [baseColumns].
     */
    fun adaptiveGridColumns(paneWidthDp: Dp, baseColumns: Int, itemSizeOrdinal: Int): Int {
        if (!isLargeScreenLandscape) return maxOf(1, baseColumns)
        val targetTileWidthDp = when (itemSizeOrdinal) {
            FileItemSize.EXTRA_SMALL.ordinal -> 96f
            FileItemSize.SMALL.ordinal -> 110f
            FileItemSize.MEDIUM.ordinal -> 128f
            FileItemSize.LARGE.ordinal -> 150f
            FileItemSize.EXTRA_LARGE.ordinal -> 172f
            else -> 128f
        }
        val computed = (paneWidthDp.value / targetTileWidthDp).toInt().coerceIn(2, 10)
        return maxOf(baseColumns, computed)
    }
}

val LocalAdaptiveLayout = compositionLocalOf { AdaptiveLayoutInfo() }

@Composable
fun ProvideAdaptiveLayout(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val configuration = LocalConfiguration.current
    val isLandscapeConfig = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val widthDp = maxWidth
        val heightDp = maxHeight
        val widthTier = when {
            widthDp >= 1200.dp -> WindowWidthTier.LARGE
            widthDp >= 840.dp -> WindowWidthTier.EXPANDED
            widthDp >= 600.dp -> WindowWidthTier.MEDIUM
            else -> WindowWidthTier.COMPACT
        }
        val heightTier = when {
            heightDp >= 900.dp -> WindowHeightTier.EXPANDED
            heightDp >= 480.dp -> WindowHeightTier.MEDIUM
            else -> WindowHeightTier.COMPACT
        }

        // Quantize to nearest 16dp buckets for stability so minor inset/keyboard jitter
        // does not cause unnecessary recomposition storms, while preserving exact breakpoints.
        val layoutInfo = remember(
            widthTier,
            heightTier,
            isLandscapeConfig,
            widthDp >= 840.dp,
            widthDp >= 1040.dp,
            widthDp >= 1120.dp,
            widthDp >= 1240.dp,
            widthDp >= 1280.dp,
            heightDp >= 480.dp,
            widthDp > heightDp
        ) {
            AdaptiveLayoutInfo(
                windowWidthDp = widthDp,
                windowHeightDp = heightDp,
                widthTier = widthTier,
                heightTier = heightTier,
                isLandscapeOrientation = isLandscapeConfig
            )
        }

        CompositionLocalProvider(LocalAdaptiveLayout provides layoutInfo) {
            content()
        }
    }
}
