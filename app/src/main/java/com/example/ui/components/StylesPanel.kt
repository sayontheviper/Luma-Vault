package com.example.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

private enum class Axis(val label: String) { COLOR("Color"), TONE("Tone"), STRENGTH("Strength") }

/**
 * A short, see-through strip: style swatches and one slider at a time, so that the viewfinder
 * stays visible while colours are adjusted.
 */
@Composable
fun StylesPanel(
    palette: ColorPalette,
    onChange: (ColorPalette) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var chosen by remember { mutableStateOf(Axis.COLOR) }
    // Strength only means something for a style with a look of its own
    val axes = if (palette.style == ColorStyle.STANDARD) listOf(Axis.COLOR, Axis.TONE) else Axis.entries.toList()
    val axis = if (chosen in axes) chosen else Axis.COLOR

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.38f))
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = palette.style.label.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = LumaGoldBright,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "RESET",
                style = MaterialTheme.typography.labelMedium,
                color = SilverText,
                modifier = Modifier.clickable { onChange(ColorPalette()) }.padding(8.dp).testTag("style_reset"),
            )
            Text(
                text = "DONE",
                style = MaterialTheme.typography.labelMedium,
                color = LumaGoldBright,
                modifier = Modifier.clickable(onClick = onClose).padding(8.dp).testTag("style_close"),
            )
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(ColorStyle.entries) { style ->
                val selected = style == palette.style
                val size by animateDpAsState(if (selected) 34.dp else 28.dp, label = "swatch")
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(size)
                            .clip(CircleShape)
                            .background(Color(style.swatch))
                            .border(if (selected) 2.dp else 0.8.dp, if (selected) LumaGoldBright else Color.White.copy(alpha = 0.3f), CircleShape)
                            .clickable { onChange(ColorPalette(style = style)) }
                            .testTag("style_${style.name.lowercase()}"),
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
            axes.forEach {
                val value = when (it) {
                    Axis.COLOR -> signed(palette.color)
                    Axis.TONE -> signed(palette.tone)
                    Axis.STRENGTH -> "${palette.strength}"
                }
                Text(
                    text = "${it.label} $value",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (it == axis) LumaGoldBright else IvoryWhite,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (it == axis) LumaGoldSoft else Color.Transparent)
                        .clickable { chosen = it }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                        .testTag("style_axis_${it.name.lowercase()}"),
                )
            }
        }

        Slider(
            value = when (axis) {
                Axis.COLOR -> palette.color
                Axis.TONE -> palette.tone
                Axis.STRENGTH -> palette.strength
            }.toFloat(),
            onValueChange = {
                val v = it.roundToInt()
                val eased = if (abs(v) < 4) 0 else v // easy to return to the middle
                onChange(
                    when (axis) {
                        Axis.COLOR -> palette.copy(color = eased)
                        Axis.TONE -> palette.copy(tone = eased)
                        Axis.STRENGTH -> palette.copy(strength = v)
                    }
                )
            },
            valueRange = if (axis == Axis.STRENGTH) 0f..100f else -100f..100f,
            modifier = Modifier.height(36.dp).testTag("style_slider"),
            colors = SliderDefaults.colors(thumbColor = LumaGoldBright, activeTrackColor = LumaGold),
        )
    }
}

private fun signed(value: Int) = if (value > 0) "+$value" else "$value"
