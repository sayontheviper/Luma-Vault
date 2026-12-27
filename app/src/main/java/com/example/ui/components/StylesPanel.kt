package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.ColorPalette
import com.example.model.ColorStyle
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.SilverText
import kotlin.math.abs
import kotlin.math.roundToInt

/** Style swatches, a colour/tone touch pad and a strength slider. The viewfinder shows the result. */
@Composable
fun StylesPanel(
    palette: ColorPalette,
    onChange: (ColorPalette) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassSheet(cornerRadius = 26.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${palette.style.label.uppercase()} · ${if (palette.style.isMood) "MOOD" else "UNDERTONE"}",
                style = MaterialTheme.typography.labelMedium,
                color = LumaGoldBright,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "RESET",
                style = MaterialTheme.typography.labelMedium,
                color = SilverText,
                modifier = Modifier.clickable { onChange(ColorPalette()) }.padding(10.dp).testTag("style_reset"),
            )
            Text(
                text = "DONE",
                style = MaterialTheme.typography.labelMedium,
                color = LumaGoldBright,
                modifier = Modifier.clickable(onClick = onClose).padding(10.dp).testTag("style_close"),
            )
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(ColorStyle.entries) { style ->
                val selected = style == palette.style
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable { onChange(ColorPalette(style = style)) }
                        .testTag("style_${style.name.lowercase()}"),
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(style.swatch))
                            .border(if (selected) 2.5.dp else 0.8.dp, if (selected) LumaGoldBright else Color.White.copy(alpha = 0.3f), CircleShape),
                    )
                    Text(
                        text = style.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) LumaGoldBright else IvoryWhite,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        TonePad(palette, onChange)

        Text(
            text = "Color ${signed(palette.color)}    Tone ${signed(palette.tone)}",
            style = MaterialTheme.typography.labelSmall,
            color = SilverText,
        )

        // Strength only means something for a style with a look of its own
        if (palette.style != ColorStyle.STANDARD) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Palette", style = MaterialTheme.typography.labelSmall, color = SilverText)
                Slider(
                    value = palette.strength.toFloat(),
                    onValueChange = { onChange(palette.copy(strength = it.roundToInt())) },
                    valueRange = 0f..100f,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp).testTag("style_strength"),
                    colors = SliderDefaults.colors(thumbColor = LumaGoldBright, activeTrackColor = LumaGold),
                )
                Text("${palette.strength}", style = MaterialTheme.typography.labelMedium, color = LumaGoldBright)
            }
        }
    }
}

private fun signed(value: Int) = if (value > 0) "+$value" else "$value"

/** Dotted square pad: colour from left to right, tone from bottom to top. */
@Composable
private fun TonePad(palette: ColorPalette, onChange: (ColorPalette) -> Unit) {
    val current by rememberUpdatedState(palette)
    val change by rememberUpdatedState(onChange)
    Canvas(
        modifier = Modifier
            .size(150.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .testTag("style_pad")
            .pointerInput(Unit) {
                awaitEachGesture {
                    fun move(at: Offset) {
                        fun value(fraction: Float): Int {
                            val v = ((fraction.coerceIn(0f, 1f) * 2f - 1f) * 100f).roundToInt()
                            return if (abs(v) < 6) 0 else v // easy to return to the middle
                        }
                        change(current.copy(color = value(at.x / size.width), tone = value(1f - at.y / size.height)))
                    }
                    val down = awaitFirstDown()
                    down.consume()
                    move(down.position)
                    while (true) {
                        val event = awaitPointerEvent()
                        val touch = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!touch.pressed) break
                        move(touch.position)
                        touch.consume()
                    }
                }
            },
    ) {
        val dots = 9
        for (i in 0 until dots) {
            for (j in 0 until dots) {
                drawCircle(
                    color = Color.White.copy(alpha = if (i == dots / 2 || j == dots / 2) 0.55f else 0.22f),
                    radius = 1.8.dp.toPx(),
                    center = Offset(size.width * (i + 0.5f) / dots, size.height * (j + 0.5f) / dots),
                )
            }
        }
        val at = Offset(size.width * (palette.color + 100) / 200f, size.height * (100 - palette.tone) / 200f)
        drawCircle(Color.White, radius = 11.dp.toPx(), center = at)
        drawCircle(Color(palette.style.swatch), radius = 8.dp.toPx(), center = at)
    }
}
