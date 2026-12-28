package com.example.ui.components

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
 * For a whole panel: when the phone is on its side the panel is laid out along the long edge of
 * the screen and takes up the matching space. [turn] is where it is heading, [angle] where it is.
 */
fun Modifier.turnedPanel(turn: Float, angle: State<Float>): Modifier = layout { measurable, constraints ->
    if (isSideways(turn)) {
        val length = minOf(constraints.maxHeight, 380.dp.roundToPx())
        val panel = measurable.measure(Constraints(maxWidth = length, maxHeight = constraints.maxWidth))
        layout(panel.height, panel.width) {
            panel.placeWithLayer((panel.height - panel.width) / 2, (panel.width - panel.height) / 2) {
                rotationZ = angle.value
            }
        }
    } else {
        val panel = measurable.measure(constraints)
        layout(panel.width, panel.height) {
            panel.placeWithLayer(0, 0) { rotationZ = angle.value }
        }
    }
}
