package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(onClick = { onChange(null) }) {
            Text("None", color = if (polaroid == null) LumaGoldBright else SilverText)
        }
        FrameStyle.entries.forEach { style ->
            TextButton(onClick = { onChange((polaroid ?: Polaroid()).copy(style = style)) }) {
                Text(style.label, color = if (polaroid?.style == style) LumaGoldBright else SilverText)
            }
        }
    }
    if (polaroid == null) return
    OutlinedTextField(
        value = polaroid.caption,
        onValueChange = { onChange(polaroid.copy(caption = it.take(60))) },
        label = { Text("Write a memory", color = SilverText) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("frame_caption"),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = IvoryWhite),
    )
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        CaptionFont.entries.forEach { font ->
            TextButton(onClick = { onChange(polaroid.copy(font = font)) }) {
                // Each name in its own handwriting
                Text(
                    font.label,
                    fontFamily = FontFamily(Font(font.font)),
                    style = MaterialTheme.typography.titleLarge,
                    color = if (polaroid.font == font) LumaGoldBright else IvoryWhite,
                )
            }
        }
    }
    Row {
        CaptionInk.entries.forEach { ink ->
            TextButton(onClick = { onChange(polaroid.copy(ink = ink)) }) {
                Text(ink.label, color = if (polaroid.ink == ink) LumaGoldBright else SilverText)
            }
        }
    }
}
