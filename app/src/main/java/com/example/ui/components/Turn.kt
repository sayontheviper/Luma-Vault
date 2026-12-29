package com.example.ui.components

import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.abs
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** How far the controls are turned (degrees, clockwise) to stay upright as the phone is turned. */
val LocalPhoneTurn = compositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }

/** For icons and other round or square things, which can turn where they are. */
fun Modifier.turnsWithPhone(): Modifier = composed {
    val angle = LocalPhoneTurn.current
    graphicsLayer { rotationZ = angle.value }
}

fun isSideways(turn: Float): Boolean = (turn / 90f).roundToInt() % 2 != 0

/**
 * For things wider than they are tall: they turn, and the room they take changes with them
 * frame by frame, so that neighbours slide aside instead of being overlapped.
 */
fun Modifier.turnsWithRoom(): Modifier = composed {
    val angle = LocalPhoneTurn.current
    layout { measurable, constraints ->
        val item = measurable.measure(constraints)
        val radians = Math.toRadians(angle.value.toDouble())
        val across = abs(cos(radians)).toFloat()
        val down = abs(sin(radians)).toFloat()
        val width = (item.width * across + item.height * down).roundToInt()
        val height = (item.width * down + item.height * across).roundToInt()
        layout(width, height) {
            item.placeWithLayer((width - item.width) / 2, (height - item.height) / 2) {
                rotationZ = angle.value
            }
        }
    }
}

/**
 * For a whole panel: when the phone is on its side the panel is laid out along the long edge of
 * the screen. It fades out as it turns and back in once it has its new shape.
 */
fun Modifier.turnedPanel(angle: State<Float>): Modifier = layout { measurable, constraints ->
    val sideways = isSideways(angle.value)
    val panel = measurable.measure(
        if (sideways) {
            Constraints(
                maxWidth = minOf(constraints.maxHeight, 380.dp.roundToPx()),
                maxHeight = constraints.maxWidth,
            )
        } else {
            constraints
        }
    )
    val width = if (sideways) panel.height else panel.width
    val height = if (sideways) panel.width else panel.height
    layout(width, height) {
        panel.placeWithLayer((width - panel.width) / 2, (height - panel.height) / 2) {
            rotationZ = angle.value
            // Solid when square to the screen, gone half way round
            alpha = abs(cos(Math.toRadians(angle.value * 2.0))).toFloat()
        }
    }
}
