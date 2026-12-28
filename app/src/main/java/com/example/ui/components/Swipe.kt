package com.example.ui.components

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Slide sideways to move through a set of options: a slide to the left goes to the next one (+1),
 * to the right to the previous one (-1). With [repeat], a longer slide moves several places.
 * Taps still reach the options underneath.
 */
fun Modifier.swipeToStep(
    stepWidth: Dp = 44.dp,
    repeat: Boolean = false,
    onStep: (Int) -> Unit,
): Modifier = composed {
    val step by rememberUpdatedState(onStep)
    pointerInput(stepWidth, repeat) {
        val width = stepWidth.toPx()
        var travelled = 0f
        var done = false
        detectHorizontalDragGestures(
            onDragStart = {
                travelled = 0f
                done = false
            },
        ) { change, amount ->
            change.consume()
            travelled += amount
            if (!done && kotlin.math.abs(travelled) >= width) {
                step(if (travelled < 0) 1 else -1)
                travelled = 0f
                done = !repeat
            }
        }
    }
}
