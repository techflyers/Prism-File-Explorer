package com.techflyers.compose.file.explorer.common.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottomSheetDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    skipPartiallyExpanded: Boolean = true,
    openInFull: Boolean = false,
    preventSwipeDismiss: Boolean = false,
    requireSecondPullToDismiss: Boolean = false,
    content: @Composable () -> Unit
) {
    var consumedInnerDownInGesture by remember { mutableStateOf(false) }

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
        if (sheetState.targetValue == SheetValue.Expanded) scope.launch { sheetState.expand() }
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!preventSwipeDismiss) {
                onDismissRequest()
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
                    .nestedScroll(downwardScrollBlocker)
                    .then(resettleOnResize)
            ) {
                content()
            }
        } else {
            Column(modifier = resettleOnResize) { content() }
        }
    }
}
