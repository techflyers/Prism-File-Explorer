package com.techflyers.compose.file.explorer.common.icons

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Update
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.SortingMethod

val PrismIcons.SortNameAscending: ImageVector by lazy {
    ImageVector.Builder(
        name = "SortNameAscending",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // Rounded downward arrow (left) + stacked rounded A over Z (right)
        path(
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            // Arrow shaft (down)
            moveTo(7f, 4f)
            lineTo(7f, 20f)
            // Arrow head (down)
            moveTo(3.5f, 16.5f)
            lineTo(7f, 20f)
            lineTo(10.5f, 16.5f)

            // Rounded 'A' (top-right, y=4..10)
            moveTo(15f, 10f)
            lineTo(15f, 6.5f)
            arcTo(2.5f, 2.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 20f, 6.5f)
            lineTo(20f, 10f)
            moveTo(15f, 8f)
            lineTo(20f, 8f)

            // Rounded 'Z' (bottom-right, y=14..20)
            moveTo(15f, 14f)
            lineTo(20f, 14f)
            lineTo(15f, 20f)
            lineTo(20f, 20f)
        }
    }.build()
}

val PrismIcons.SortNameDescending: ImageVector by lazy {
    ImageVector.Builder(
        name = "SortNameDescending",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // Rounded upward arrow (left) + stacked rounded Z over A (right)
        path(
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            // Arrow shaft (up)
            moveTo(7f, 20f)
            lineTo(7f, 4f)
            // Arrow head (up)
            moveTo(3.5f, 7.5f)
            lineTo(7f, 4f)
            lineTo(10.5f, 7.5f)

            // Rounded 'Z' (top-right, y=4..10)
            moveTo(15f, 4f)
            lineTo(20f, 4f)
            lineTo(15f, 10f)
            lineTo(20f, 10f)

            // Rounded 'A' (bottom-right, y=14..20)
            moveTo(15f, 20f)
            lineTo(15f, 16.5f)
            arcTo(2.5f, 2.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 20f, 16.5f)
            lineTo(20f, 20f)
            moveTo(15f, 18f)
            lineTo(20f, 18f)
        }
    }.build()
}

val PrismIcons.SortSizeSmaller: ImageVector by lazy {
    ImageVector.Builder(
        name = "SortSizeSmaller",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // 3 horizontal bars: short, medium, long (left-aligned)
        path(fill = SolidColor(Color.White)) {
            // Top bar (short)
            moveTo(4.5f, 6.0f)
            lineTo(9.5f, 6.0f)
            curveTo(10.3f, 6.0f, 11.0f, 6.7f, 11.0f, 7.5f)
            curveTo(11.0f, 8.3f, 10.3f, 9.0f, 9.5f, 9.0f)
            lineTo(4.5f, 9.0f)
            curveTo(3.7f, 9.0f, 3.0f, 8.3f, 3.0f, 7.5f)
            curveTo(3.0f, 6.7f, 3.7f, 6.0f, 4.5f, 6.0f)
            close()

            // Middle bar (medium)
            moveTo(4.5f, 11.0f)
            lineTo(14.5f, 11.0f)
            curveTo(15.3f, 11.0f, 16.0f, 11.7f, 16.0f, 12.5f)
            curveTo(16.0f, 13.3f, 15.3f, 14.0f, 14.5f, 14.0f)
            lineTo(4.5f, 14.0f)
            curveTo(3.7f, 14.0f, 3.0f, 13.3f, 3.0f, 12.5f)
            curveTo(3.0f, 11.7f, 3.7f, 11.0f, 4.5f, 11.0f)
            close()

            // Bottom bar (long)
            moveTo(4.5f, 16.0f)
            lineTo(19.5f, 16.0f)
            curveTo(20.3f, 16.0f, 21.0f, 16.7f, 21.0f, 17.5f)
            curveTo(21.0f, 18.3f, 20.3f, 19.0f, 19.5f, 19.0f)
            lineTo(4.5f, 19.0f)
            curveTo(3.7f, 19.0f, 3.0f, 18.3f, 3.0f, 17.5f)
            curveTo(3.0f, 16.7f, 3.7f, 16.0f, 4.5f, 16.0f)
            close()
        }
    }.build()
}

val PrismIcons.SortSizeLarger: ImageVector by lazy {
    ImageVector.Builder(
        name = "SortSizeLarger",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // 3 horizontal bars: long, medium, short (left-aligned)
        path(fill = SolidColor(Color.White)) {
            // Top bar (long)
            moveTo(4.5f, 6.0f)
            lineTo(19.5f, 6.0f)
            curveTo(20.3f, 6.0f, 21.0f, 6.7f, 21.0f, 7.5f)
            curveTo(21.0f, 8.3f, 20.3f, 9.0f, 19.5f, 9.0f)
            lineTo(4.5f, 9.0f)
            curveTo(3.7f, 9.0f, 3.0f, 8.3f, 3.0f, 7.5f)
            curveTo(3.0f, 6.7f, 3.7f, 6.0f, 4.5f, 6.0f)
            close()

            // Middle bar (medium)
            moveTo(4.5f, 11.0f)
            lineTo(14.5f, 11.0f)
            curveTo(15.3f, 11.0f, 16.0f, 11.7f, 16.0f, 12.5f)
            curveTo(16.0f, 13.3f, 15.3f, 14.0f, 14.5f, 14.0f)
            lineTo(4.5f, 14.0f)
            curveTo(3.7f, 14.0f, 3.0f, 13.3f, 3.0f, 12.5f)
            curveTo(3.0f, 11.7f, 3.7f, 11.0f, 4.5f, 11.0f)
            close()

            // Bottom bar (short)
            moveTo(4.5f, 16.0f)
            lineTo(9.5f, 16.0f)
            curveTo(10.3f, 16.0f, 11.0f, 16.7f, 11.0f, 17.5f)
            curveTo(11.0f, 18.3f, 10.3f, 19.0f, 9.5f, 19.0f)
            lineTo(4.5f, 19.0f)
            curveTo(3.7f, 19.0f, 3.0f, 18.3f, 3.0f, 17.5f)
            curveTo(3.0f, 16.7f, 3.7f, 16.0f, 4.5f, 16.0f)
            close()
        }
    }.build()
}

val PrismIcons.SortTypeAscending: ImageVector by lazy {
    ImageVector.Builder(
        name = "SortTypeAscending",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // Puzzle piece
        path(fill = SolidColor(Color.White)) {
            moveTo(15.0f, 10.5f)
            lineTo(14.0f, 10.5f)
            lineTo(14.0f, 7.5f)
            curveTo(14.0f, 6.7f, 13.3f, 6.0f, 12.5f, 6.0f)
            lineTo(9.5f, 6.0f)
            lineTo(9.5f, 4.8f)
            curveTo(9.5f, 3.8f, 8.7f, 3.0f, 7.7f, 3.0f)
            curveTo(6.7f, 3.0f, 5.9f, 3.8f, 5.9f, 4.8f)
            lineTo(5.9f, 6.0f)
            lineTo(3.5f, 6.0f)
            curveTo(2.7f, 6.0f, 2.0f, 6.7f, 2.0f, 7.5f)
            lineTo(2.0f, 10.3f)
            lineTo(3.2f, 10.3f)
            curveTo(4.2f, 10.3f, 5.0f, 11.1f, 5.0f, 12.1f)
            curveTo(5.0f, 13.1f, 4.2f, 13.9f, 3.2f, 13.9f)
            lineTo(2.0f, 13.9f)
            lineTo(2.0f, 19.5f)
            curveTo(2.0f, 20.3f, 2.7f, 21.0f, 3.5f, 21.0f)
            lineTo(6.5f, 21.0f)
            lineTo(6.5f, 19.8f)
            curveTo(6.5f, 18.8f, 7.3f, 18.0f, 8.3f, 18.0f)
            curveTo(9.3f, 18.0f, 10.1f, 18.8f, 10.1f, 19.8f)
            lineTo(10.1f, 21.0f)
            lineTo(12.5f, 21.0f)
            curveTo(13.3f, 21.0f, 14.0f, 20.3f, 14.0f, 19.5f)
            lineTo(14.0f, 16.5f)
            lineTo(15.0f, 16.5f)
            curveTo(16.0f, 16.5f, 16.8f, 15.7f, 16.8f, 14.7f)
            curveTo(16.8f, 13.7f, 16.0f, 12.9f, 15.0f, 12.9f)
            lineTo(14.0f, 12.9f)
            lineTo(14.0f, 10.5f)
            close()
        }
        // Downward indicator arrow at top-right
        path(fill = SolidColor(Color.White)) {
            moveTo(16.5f, 4.0f)
            lineTo(22.5f, 4.0f)
            lineTo(19.5f, 8.5f)
            close()
        }
    }.build()
}

val PrismIcons.SortTypeDescending: ImageVector by lazy {
    ImageVector.Builder(
        name = "SortTypeDescending",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // Puzzle piece
        path(fill = SolidColor(Color.White)) {
            moveTo(15.0f, 10.5f)
            lineTo(14.0f, 10.5f)
            lineTo(14.0f, 7.5f)
            curveTo(14.0f, 6.7f, 13.3f, 6.0f, 12.5f, 6.0f)
            lineTo(9.5f, 6.0f)
            lineTo(9.5f, 4.8f)
            curveTo(9.5f, 3.8f, 8.7f, 3.0f, 7.7f, 3.0f)
            curveTo(6.7f, 3.0f, 5.9f, 3.8f, 5.9f, 4.8f)
            lineTo(5.9f, 6.0f)
            lineTo(3.5f, 6.0f)
            curveTo(2.7f, 6.0f, 2.0f, 6.7f, 2.0f, 7.5f)
            lineTo(2.0f, 10.3f)
            lineTo(3.2f, 10.3f)
            curveTo(4.2f, 10.3f, 5.0f, 11.1f, 5.0f, 12.1f)
            curveTo(5.0f, 13.1f, 4.2f, 13.9f, 3.2f, 13.9f)
            lineTo(2.0f, 13.9f)
            lineTo(2.0f, 19.5f)
            curveTo(2.0f, 20.3f, 2.7f, 21.0f, 3.5f, 21.0f)
            lineTo(6.5f, 21.0f)
            lineTo(6.5f, 19.8f)
            curveTo(6.5f, 18.8f, 7.3f, 18.0f, 8.3f, 18.0f)
            curveTo(9.3f, 18.0f, 10.1f, 18.8f, 10.1f, 19.8f)
            lineTo(10.1f, 21.0f)
            lineTo(12.5f, 21.0f)
            curveTo(13.3f, 21.0f, 14.0f, 20.3f, 14.0f, 19.5f)
            lineTo(14.0f, 16.5f)
            lineTo(15.0f, 16.5f)
            curveTo(16.0f, 16.5f, 16.8f, 15.7f, 16.8f, 14.7f)
            curveTo(16.8f, 13.7f, 16.0f, 12.9f, 15.0f, 12.9f)
            lineTo(14.0f, 12.9f)
            lineTo(14.0f, 10.5f)
            close()
        }
        // Upward indicator arrow at top-right
        path(fill = SolidColor(Color.White)) {
            moveTo(19.5f, 4.0f)
            lineTo(16.5f, 8.5f)
            lineTo(22.5f, 8.5f)
            close()
        }
    }.build()
}

fun getSortIcon(method: Int, reverse: Boolean): ImageVector {
    return when (method) {
        SortingMethod.SORT_BY_NAME -> if (reverse) PrismIcons.SortNameDescending else PrismIcons.SortNameAscending
        SortingMethod.SORT_BY_SIZE -> if (reverse) PrismIcons.SortSizeLarger else PrismIcons.SortSizeSmaller
        SortingMethod.SORT_BY_DATE -> if (reverse) Icons.Rounded.History else Icons.Rounded.Update
        SortingMethod.SORT_BY_TYPE -> if (reverse) PrismIcons.SortTypeDescending else PrismIcons.SortTypeAscending
        SortingMethod.SORT_BY_SHUFFLED -> Icons.Default.Shuffle
        else -> PrismIcons.SortNameAscending
    }
}
