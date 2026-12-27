package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.model.ColorPalette
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.SilverText

/** Drag pad: left/right is cool/warm, up/down is vivid/muted. A slider below sets tone. */
@Composable
fun PalettePanel(
    palette: ColorPalette,
    onChange: (ColorPalette) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(palette)
    val update by rememberUpdatedState(onChange)

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(16.dp))
                .testTag("palette_pad")
                .semantics { contentDescription = "Colour palette pad" }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        fun move(p: Offset) {
                            val x = (p.x / size.width * 2f - 1f).coerceIn(-1f, 1f)
                            val y = (1f - p.y / size.height * 2f).coerceIn(-1f, 1f)
                            update(current.copy(warmth = x, color = y))
                        }
                        val down = awaitFirstDown()
                        down.consume()
                        move(down.position)
                        drag(down.id) {
                            it.consume()
                            move(it.position)
                        }
                    }
                },
        ) {
            drawRect(Brush.horizontalGradient(listOf(Color(0xFF3F7FD0), Color(0xFF9A9A9A), Color(0xFFE08A3A))))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3606060))))
            drawLine(Color.White.copy(alpha = 0.35f), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height))
            drawLine(Color.White.copy(alpha = 0.35f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2))
            val dot = Offset((palette.warmth + 1f) / 2f * size.width, (1f - palette.color) / 2f * size.height)
            drawCircle(Color.Black.copy(alpha = 0.4f), 13.dp.toPx(), dot)
            drawCircle(Color.White, 10.dp.toPx(), dot)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("TONE", style = MaterialTheme.typography.labelSmall, color = SilverText)
            Slider(
                value = palette.tone,
                onValueChange = { onChange(palette.copy(tone = it)) },
                valueRange = -1f..1f,
                modifier = Modifier.weight(1f).testTag("palette_tone_slider"),
                colors = SliderDefaults.colors(thumbColor = LumaGoldBright, activeTrackColor = LumaGold),
            )
            TextButton(onClick = { onChange(ColorPalette()) }, modifier = Modifier.testTag("palette_reset")) {
                Text("Reset", color = IvoryWhite)
            }
        }
    }
}
