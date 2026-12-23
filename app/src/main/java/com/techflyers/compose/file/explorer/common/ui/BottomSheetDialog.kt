package com.techflyers.compose.file.explorer.common.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottomSheetDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    skipPartiallyExpanded: Boolean = true,
    openInFull: Boolean = false,
    preventSwipeDismiss: Boolean = false,
    requireSecondPullToDismiss: Boolean = false,
    swipeDownDismissTopFraction: Float? = null,
    canSwipeDownDismiss: () -> Boolean = { true },
    content: @Composable () -> Unit
) {
    var consumedInnerDownInGesture by remember { mutableStateOf(false) }
    var sheetHeightPx by remember { mutableIntStateOf(0) }
    var dismissDispatched by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val viewConfiguration = LocalViewConfiguration.current
    val minDismissVelocityPx = with(density) { 500.dp.toPx() }
    val headerAllowancePx = with(density) { 56.dp.toPx() }
    val latestCanSwipeDownDismiss by rememberUpdatedState(canSwipeDownDismiss)

    fun dispatchDismissOnce() {
        if (!dismissDispatched) {
            dismissDispatched = true
            onDismissRequest()
        }
    }

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = skipPartiallyExpanded || openInFull,
        confirmValueChange = { targetValue ->
            if (targetValue == SheetValue.Hidden &&
                (preventSwipeDismiss || (requireSecondPullToDismiss && consumedInnerDownInGesture))
            ) {
                false
            } else {
                true
            }
        }
    )

    val downwardScrollBlocker = remember(preventSwipeDismiss, requireSecondPullToDismiss) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (preventSwipeDismiss && available.y > 0f) {
                    return Offset(0f, available.y)
                }
                if (requireSecondPullToDismiss) {
                    if (consumed.y > 0f) {
                        consumedInnerDownInGesture = true
                    }
                    if (available.y > 0f &&
                        (consumedInnerDownInGesture || source != NestedScrollSource.UserInput)
                    ) {
                        return Offset(0f, available.y)
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                return if ((preventSwipeDismiss || requireSecondPullToDismiss) && available.y > 0f) {
                    Velocity(0f, available.y)
                } else {
                    Velocity.Zero
                }
            }
        }
    }

    // Content that grows while the sheet is opening (e.g. after loading) leaves the sheet at the old, shorter
    // height with its bottom off screen. Re-settle to the new expanded position whenever the size changes.
    val scope = rememberCoroutineScope()
    val resettleOnResize = Modifier.onSizeChanged {
        sheetHeightPx = it.height
        if (sheetState.targetValue == SheetValue.Expanded) scope.launch { sheetState.expand() }
    }

    val topFractionDismissModifier = if (swipeDownDismissTopFraction != null && !preventSwipeDismiss) {
        val clampedFraction = swipeDownDismissTopFraction.coerceIn(0.1f, 1.0f)
        Modifier.pointerInput(clampedFraction, minDismissVelocityPx, headerAllowancePx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val height = sheetHeightPx.takeIf { it > 0 } ?: size.height
                if (height <= 0 || down.position.y > height * clampedFraction) return@awaitEachGesture
                val inHeaderArea = down.position.y <= headerAllowancePx
                if (!inHeaderArea && !latestCanSwipeDownDismiss()) return@awaitEachGesture

                val velocityTracker = VelocityTracker()
                velocityTracker.addPosition(down.uptimeMillis, down.position)
                var totalDx = 0f
                var totalDy = 0f
                var lockedDownSwipe = false
                var dismissLaunched = false
                val dismissDistPx = (height * 0.25f).coerceAtLeast(viewConfiguration.touchSlop * 6f)

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.count { it.pressed } > 1 || event.changes.size > 1) {
                        return@awaitEachGesture
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (dismissLaunched) {
                        change.consume()
                        if (!change.pressed) break
                        continue
                    }
                    if (!change.pressed) {
                        if (lockedDownSwipe && (inHeaderArea || latestCanSwipeDownDismiss())) {
                            val velY = velocityTracker.calculateVelocity().y
                            if (totalDy >= dismissDistPx || velY >= minDismissVelocityPx) {
                                scope.launch {
                                    sheetState.hide()
                                    dispatchDismissOnce()
                                }
                            }
                        }
                        break
                    }
                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                    val delta = change.positionChange()
                    totalDx += delta.x
                    totalDy += delta.y

                    if (!lockedDownSwipe) {
                        if (abs(totalDx) > viewConfiguration.touchSlop && abs(totalDx) >= abs(totalDy)) {
                            // Horizontal drag (e.g. slider) — do not intercept.
                            return@awaitEachGesture
                        }
                        if (totalDy < -viewConfiguration.touchSlop) {
                            // Upward scroll — let sheet content handle normally.
                            return@awaitEachGesture
                        }
                        if (totalDy > viewConfiguration.touchSlop && totalDy > abs(totalDx) * 1.4f) {
                            if (!inHeaderArea && !latestCanSwipeDownDismiss()) return@awaitEachGesture
                            lockedDownSwipe = true
                        }
                    }

                    if (lockedDownSwipe && totalDy >= dismissDistPx) {
                        change.consume()
                        dismissLaunched = true
                        scope.launch {
                            sheetState.hide()
                            dispatchDismissOnce()
                        }
                    }
                }
            }
        }
    } else Modifier

    ModalBottomSheet(
        onDismissRequest = {
            if (!preventSwipeDismiss) {
                dispatchDismissOnce()
            }
        },
        modifier = if (openInFull) modifier.fillMaxHeight(0.96f) else modifier,
        sheetState = sheetState,
        dragHandle = if (preventSwipeDismiss) null else ({ BottomSheetDefaults.DragHandle() }),
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = !preventSwipeDismiss
        )
    ) {
        val trackGestureLift = if (requireSecondPullToDismiss) {
            Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.none { it.pressed }) {
                            consumedInnerDownInGesture = false
                        }
                    }
                }
            }
        } else Modifier

        if (openInFull || preventSwipeDismiss || requireSecondPullToDismiss) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (openInFull) Modifier.fillMaxHeight() else Modifier)
                    .then(trackGestureLift)
                    .then(topFractionDismissModifier)
                    .nestedScroll(downwardScrollBlocker)
                    .then(resettleOnResize)
            ) {
                content()
            }
        } else {
            Column(modifier = resettleOnResize.then(topFractionDismissModifier)) { content() }
        }
    }
}
