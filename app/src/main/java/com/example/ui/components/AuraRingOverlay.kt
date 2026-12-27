package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.model.AuraLightState

/**
 * Converts Kelvin color temperature (2700K Warm Candle .. 5600K Daylight .. 7000K Cool Studio)
 * to a soft natural fill-light Color.
 */
fun kelvinToAuraColor(kelvin: Int): Color {
    val t = ((kelvin.coerceIn(2700, 7000) - 2700f) / 4300f)
    return if (t <= 0.55f) {
        val local = t / 0.55f
        Color(
            red = 1.0f,
            green = 0.78f + 0.19f * local,
            blue = 0.52f + 0.41f * local,
            alpha = 1f,
        )
    } else {
        val local = (t - 0.55f) / 0.45f
        Color(
            red = 1.0f - 0.18f * local,
            green = 0.97f - 0.05f * local,
            blue = 0.93f + 0.07f * local,
            alpha = 1f,
        )
    }
}

/**
 * Luminous Screen Aura Fill Ring for front-camera portraits and devices without hardware
 * Vivo Aura Light ring LEDs.
 */
@Composable
fun AuraRingOverlay(
    auraState: AuraLightState,
    modifier: Modifier = Modifier,
) {
    val showRing = auraState.isEnabled && auraState.useScreenFillRing
    val alpha by animateFloatAsState(
        targetValue = if (showRing) (0.35f + auraState.brightness * 0.65f).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(280),
        label = "aura_alpha",
    )

    if (alpha <= 0.01f) return

    val glowColor = kelvinToAuraColor(auraState.kelvinTemperature)

    Canvas(modifier = modifier.fillMaxSize()) {
        val strokePx = (24.dp + (24.dp * auraState.brightness)).toPx()
        val inset = strokePx / 2f
        val corner = 42.dp.toPx()

        // Outer luminous fill band
        drawRoundRect(
            color = glowColor.copy(alpha = alpha * 0.94f),
            topLeft = Offset(inset, inset),
            size = Size(size.width - strokePx, size.height - strokePx),
            cornerRadius = CornerRadius(corner, corner),
            style = Stroke(width = strokePx),
        )

        // Inner soft feathered halo so light wraps naturally on the subject's face
        val haloPx = strokePx * 0.9f
        drawRoundRect(
            color = glowColor.copy(alpha = alpha * 0.34f),
            topLeft = Offset(strokePx + haloPx / 2f - 4.dp.toPx(), strokePx + haloPx / 2f - 4.dp.toPx()),
            size = Size(size.width - (strokePx * 2f) - haloPx + 8.dp.toPx(), size.height - (strokePx * 2f) - haloPx + 8.dp.toPx()),
            cornerRadius = CornerRadius(corner * 0.85f, corner * 0.85f),
            style = Stroke(width = haloPx),
            blendMode = BlendMode.Screen,
        )
    }
}
