package com.v2ray.ang.ui.main

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt

internal fun ribbonIndex(fraction: Float, count: Int): Int? =
    if (count < 1 || !fraction.isFinite()) null
    else (fraction.coerceIn(0f, 1f) * (count - 1)).roundToInt()

internal fun ribbonChange(value: Long, previous: Long?): Long? =
    previous?.takeIf { it > 0 }?.let { Math.round((value - it) * 100.0 / it) }

// Wait for a hold so a normal horizontal swipe still goes to the pager.
@Composable
internal fun Modifier.scrubRibbon(enabled: Boolean, select: (Float?) -> Unit): Modifier {
    val latest by rememberUpdatedState(select)
    if (!enabled) return this
    return pointerInput(Unit) {
        try {
            detectDragGesturesAfterLongPress(
                onDragStart = { latest(it.x / size.width.coerceAtLeast(1)) },
                onDragCancel = { latest(null) },
                onDragEnd = { latest(null) }
            ) { change, _ ->
                change.consume()
                latest(change.position.x / size.width.coerceAtLeast(1))
            }
        } finally {
            latest(null)
        }
    }
}
