package com.example.ui.screens

import androidx.compose.foundation.layout.Column
import com.example.ui.components.IosSlider
import com.example.ui.components.IosTextField
import com.example.camera.PolaroidFrame
import com.example.ui.components.GlassLabel
import com.example.ui.components.GlassStrip
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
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
    Column {
        Row {
            Text("Border width", style = MaterialTheme.typography.labelLarge, color = IvoryWhite, modifier = Modifier.weight(1f))
            Text(
                "${(polaroid.width * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelLarge,
                color = LumaGoldBright,
            )
        }
        IosSlider(
            value = polaroid.width,
            onValueChange = { onChange(polaroid.copy(width = it)) },
            valueRange = PolaroidFrame.MIN_WIDTH..PolaroidFrame.MAX_WIDTH,
            modifier = Modifier.testTag("frame_width"),
        )
    }
    IosTextField(
        value = polaroid.caption,
        onValueChange = { onChange(polaroid.copy(caption = it.take(60))) },
        placeholder = "Write a memory",
        modifier = Modifier.testTag("frame_caption"),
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
