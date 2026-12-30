package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.example.camera.PolaroidFrame
import com.example.ui.components.GlassLabel
import com.example.ui.components.GlassStrip
import com.example.ui.theme.LumaGold
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.example.camera.CaptionFont
import com.example.camera.CaptionInk
import com.example.camera.FrameStyle
import com.example.camera.Polaroid
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.SilverText

/** The Polaroid borders and the memory written under the picture. */
@Composable
internal fun FrameControls(polaroid: Polaroid?, onChange: (Polaroid?) -> Unit) {
    // Null stands for no frame
    val styles: List<FrameStyle?> = listOf(null) + FrameStyle.entries
    GlassStrip(
        items = styles,
        selected = polaroid?.style,
        onSelect = { style -> onChange(style?.let { (polaroid ?: Polaroid()).copy(style = it) }) },
    ) { style, chosen -> GlassLabel(style?.label ?: "None", chosen) }
    if (polaroid == null) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Border width", style = MaterialTheme.typography.labelMedium, color = IvoryWhite)
        Slider(
            value = polaroid.width,
            onValueChange = { onChange(polaroid.copy(width = it)) },
            valueRange = PolaroidFrame.MIN_WIDTH..PolaroidFrame.MAX_WIDTH,
            modifier = Modifier.weight(1f).testTag("frame_width"),
            colors = SliderDefaults.colors(thumbColor = LumaGoldBright, activeTrackColor = LumaGold),
        )
        Text(
            "${(polaroid.width * 100).roundToInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = LumaGoldBright,
        )
    }
    OutlinedTextField(
        value = polaroid.caption,
        onValueChange = { onChange(polaroid.copy(caption = it.take(60))) },
        label = { Text("Write a memory", color = SilverText) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("frame_caption"),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = IvoryWhite),
    )
    GlassStrip(CaptionFont.entries, polaroid.font, { onChange(polaroid.copy(font = it)) }) { font, chosen ->
        // Each name in its own handwriting
        Text(
            font.label,
            fontFamily = FontFamily(Font(font.font)),
            style = MaterialTheme.typography.titleLarge,
            color = if (chosen) IvoryWhite else SilverText,
        )
    }
    GlassStrip(CaptionInk.entries, polaroid.ink, { onChange(polaroid.copy(ink = it)) }) { ink, chosen ->
        GlassLabel(ink.label, chosen)
    }
}
