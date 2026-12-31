package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.camera.Grading
import com.example.camera.MixColor
import com.example.camera.Shift
import com.example.camera.Tones
import com.example.camera.Wheel
import com.example.camera.hueColor
import com.example.ui.components.GlassLabel
import com.example.ui.components.GlassStrip
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private fun colorOf(hue: Int): Color = hueColor(hue.toFloat()).let { Color(it[0], it[1], it[2]) }

/** Hue, saturation and luminance for one colour family at a time. */
@Composable
internal fun MixerControls(mixer: List<Shift>, onChange: (List<Shift>) -> Unit) {
    var colour by remember { mutableStateOf(MixColor.RED) }
    GlassStrip(MixColor.entries, colour, { colour = it }) { it, chosen ->
        Box(
            Modifier
                .size(if (chosen) 24.dp else 18.dp)
                .background(colorOf(it.hue), CircleShape)
                .border(if (chosen) 2.dp else 0.5.dp, Color.White, CircleShape)
                .semantics { contentDescription = it.label },
        )
    }
    val shift = mixer[colour.ordinal]
    fun set(next: Shift) = onChange(mixer.toMutableList().also { it[colour.ordinal] = next })
    Adjust("${colour.label} hue", shift.hue) { set(shift.copy(hue = it)) }
    Adjust("${colour.label} saturation", shift.saturation) { set(shift.copy(saturation = it)) }
    Adjust("${colour.label} luminance", shift.luminance) { set(shift.copy(luminance = it)) }
}

/** A colour wheel for each tonal range, with blending and balance between them. */
@Composable
internal fun GradingControls(grading: Grading, onChange: (Grading) -> Unit) {
    var tones by remember { mutableStateOf(Tones.SHADOWS) }
    GlassStrip(Tones.entries, tones, { tones = it }) { it, chosen -> GlassLabel(it.label, chosen) }
    val wheel = grading[tones]
    fun set(next: Wheel) = onChange(grading.with(tones, next))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        HueWheel(wheel) { hue, saturation -> set(wheel.copy(hue = hue, saturation = saturation)) }
    }
    Adjust("Hue", wheel.hue, 0, 360, signed = false) { set(wheel.copy(hue = it)) }
    Adjust("Saturation", wheel.saturation, 0, signed = false) { set(wheel.copy(saturation = it)) }
    Adjust("Luminance", wheel.luminance) { set(wheel.copy(luminance = it)) }
    Adjust("Blending", grading.blending, 0, rest = 50, signed = false) { onChange(grading.copy(blending = it)) }
    Adjust("Balance", grading.balance) { onChange(grading.copy(balance = it)) }
}

/** Drag round the wheel for hue and out from the middle for saturation. */
@Composable
private fun HueWheel(wheel: Wheel, onPick: (hue: Int, saturation: Int) -> Unit) {
    val pick by rememberUpdatedState(onPick)
    val hues = remember { List(7) { colorOf(it * 60) } }
    Canvas(
        Modifier
            .size(140.dp)
            .testTag("grading_wheel")
            .pointerInput(Unit) {
                awaitEachGesture {
                    fun choose(at: Offset) {
                        val x = at.x - size.width / 2f
                        val y = at.y - size.height / 2f
                        val degrees = Math.toDegrees(atan2(y, x).toDouble()).roundToInt()
                        val reach = hypot(x, y) / (size.width / 2f)
                        pick((degrees + 360) % 360, (reach * 100f).roundToInt().coerceIn(0, 100))
                    }
                    val down = awaitFirstDown()
                    down.consume()
                    choose(down.position)
                    // Consumed, so the panel doesn't scroll under the finger
                    drag(down.id) {
                        it.consume()
                        choose(it.position)
                    }
                }
            },
    ) {
        val radius = size.minDimension / 2f
        drawCircle(Brush.sweepGradient(hues), radius)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF808080), Color(0x00808080)), radius = radius), radius)
        val angle = Math.toRadians(wheel.hue.toDouble())
        val reach = radius * wheel.saturation / 100f
        val puck = center + Offset((cos(angle) * reach).toFloat(), (sin(angle) * reach).toFloat())
        drawCircle(Color.Black.copy(alpha = 0.35f), 11.dp.toPx(), puck)
        drawCircle(Color.White, 9.dp.toPx(), puck, style = Stroke(2.5.dp.toPx()))
    }
}
