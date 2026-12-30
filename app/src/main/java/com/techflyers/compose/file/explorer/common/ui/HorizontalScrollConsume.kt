package com.techflyers.compose.file.explorer.common.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

/**
 * Consumes leftover horizontal scroll and post-fling velocity so an enclosing
 * `HorizontalPager` does not steal swipes initiated on horizontally scrollable
 * bars (breadcrumbs, shortcut/category rows, filter ribbons).
 */
@Composable
fun Modifier.consumeLeftoverHorizontalScroll(): Modifier {
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset = Offset(available.x, 0f)

            override suspend fun onPostFling(
                consumed: Velocity,
                available: Velocity
            ): Velocity = Velocity(available.x, 0f)
        }
    }
    return this.nestedScroll(connection)
}
