package com.example.ui.components

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.ColorPalette
import com.example.model.ColorStyle
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.LumaGoldSoft
import com.example.ui.theme.SilverText
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Styles in the manner of a phone camera: slide to change style, drag the small square pad for
 * colour (across) and tone (up and down), and set the strength. It is see-through and short so
 * that the viewfinder stays visible.
 */
@Composable
fun StylesPanel(
    palette: ColorPalette,
    onChange: (ColorPalette) -> Unit,
    onStepStyle: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Color.Black.copy(alpha = 0.34f))
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TonePad(palette, onChange)

        Column(Modifier.weight(1f)) {
            // Slide across the name and dots, or across the viewfinder
            Column(
                modifier = Modifier.fillMaxWidth().swipeToStep(stepWidth = 28.dp, repeat = true, onStep = onStepStyle),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Arrow("‹", "style_previous") { onStepStyle(-1) }
                    Text(
                        text = palette.style.label.uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = LumaGoldBright,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Arrow("›", "style_next") { onStepStyle(1) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    ColorStyle.entries.forEach { style ->
                        val size by animateDpAsState(if (style == palette.style) 8.dp else 5.dp, label = "dot")
                        Box(Modifier.size(size).clip(CircleShape).background(Color(style.swatch)))
                    }
                }
            }

            Text(
                text = "TONE ${signed(palette.tone)}   COLOR ${signed(palette.color)}",
                style = MaterialTheme.typography.labelSmall,
                color = IvoryWhite,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )

            // Strength only means something for a style with a look of its own
            Slider(
                value = palette.strength.toFloat(),
                onValueChange = { onChange(palette.copy(strength = it.roundToInt())) },
                valueRange = 0f..100f,
                enabled = palette.style != ColorStyle.STANDARD,
                modifier = Modifier.height(30.dp).testTag("style_strength"),
                colors = SliderDefaults.colors(thumbColor = LumaGoldBright, activeTrackColor = LumaGold),
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "RESET",
                    style = MaterialTheme.typography.labelMedium,
                    color = SilverText,
                    modifier = Modifier.clickable { onChange(ColorPalette()) }.padding(6.dp).testTag("style_reset"),
                )
                Text(
                    text = "DONE",
                    style = MaterialTheme.typography.labelMedium,
                    color = LumaGoldBright,
                    modifier = Modifier.clickable(onClick = onClose).padding(6.dp).testTag("style_close"),
                )
            }
        }
    }
}

@Composable
private fun Arrow(symbol: String, tag: String, onClick: () -> Unit) {
    Text(
        text = symbol,
        style = MaterialTheme.typography.titleLarge,
        color = IvoryWhite,
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 10.dp).testTag(tag),
    )
}

/** The square pad: a grid of dots with a knob. A double tap returns to the middle. */
@Composable
private fun TonePad(palette: ColorPalette, onChange: (ColorPalette) -> Unit) {
    val current by rememberUpdatedState(palette)
    val change by rememberUpdatedState(onChange)
    val accent = LumaGoldBright

    fun PointerInputScope.moveTo(at: Offset) {
        fun value(fraction: Float): Int {
            val v = (fraction.coerceIn(0f, 1f) * 200f - 100f).roundToInt()
            return if (abs(v) < 8) 0 else v // easy to return to the middle
        }
        change(current.copy(color = value(at.x / size.width), tone = value(1f - at.y / size.height)))
    }

    Canvas(
        Modifier
            .size(104.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { change(current.copy(color = 0, tone = 0)) },
                    onTap = { moveTo(it) },
                )
            }
            .pointerInput(Unit) {
                detectDragGestures { event, _ ->
                    event.consume()
                    moveTo(event.position)
                }
            }
            .testTag("style_pad"),
    ) {
        val inset = 10.dp.toPx()
        val span = size.width - inset * 2
        for (i in 0..6) for (j in 0..6) {
            val middle = i == 3 || j == 3
            drawCircle(
                Color.White.copy(alpha = if (middle) 0.6f else 0.3f),
                radius = 1.3.dp.toPx(),
                center = Offset(inset + span * i / 6, inset + span * j / 6),
            )
        }
        val knob = Offset(
            inset + span * (palette.color + 100) / 200f,
            inset + span * (100 - palette.tone) / 200f,
        )
        drawCircle(accent, radius = 8.dp.toPx(), center = knob)
        drawCircle(Color.White, radius = 8.dp.toPx(), center = knob, style = Stroke(2.dp.toPx()))
    }
}

private fun signed(value: Int) = if (value > 0) "+$value" else "$value"
