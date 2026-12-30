package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.camera.Watermark
import com.example.model.WatermarkConfig
import com.example.model.WatermarkPosition
import com.example.model.WatermarkStyle
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.SilverText

/** Style, name, date/time, position, size and image picker for the watermark, with a live preview. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WatermarkOptions(
    config: WatermarkConfig,
    onChange: (WatermarkConfig) -> Unit,
    showSample: Boolean = true,
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(config.name) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showSample && config.style != WatermarkStyle.FRAME) {
            val preview = remember(config) {
                Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888).also { bitmap ->
                    val paint = Paint().apply {
                        shader = LinearGradient(
                            0f, 0f, 900f, 600f,
                            intArrayOf(0xFF6E8FA8.toInt(), 0xFFB98F72.toInt(), 0xFF3B3340.toInt()),
                            null, Shader.TileMode.CLAMP,
                        )
                    }
                    Canvas(bitmap).drawRect(0f, 0f, 900f, 600f, paint)
                    Watermark.draw(context, bitmap, config)
                }.asImageBitmap()
            }
            Image(
                bitmap = preview,
                contentDescription = "Watermark preview",
                modifier = Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(14.dp)),
            )
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WatermarkStyle.entries.forEach { style ->
                Chip(style.label, style == config.style, !showSample) { onChange(config.copy(style = style)) }
            }
        }

        val rename = { typed: String ->
            name = typed.take(40)
            onChange(config.copy(name = name))
        }
        if (!showSample) {
            IosTextField(name, rename, "Your name", Modifier.testTag("watermark_name"))
        } else {
            OutlinedTextField(
                value = name,
                onValueChange = rename,
                label = { Text("Your name", color = SilverText) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("watermark_name"),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = IvoryWhite),
            )
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("Date", config.showDate, !showSample) { onChange(config.copy(showDate = !config.showDate)) }
            Chip("Time", config.showTime, !showSample) { onChange(config.copy(showTime = !config.showTime)) }
            if (config.style != WatermarkStyle.IMAGE && Watermark.hasImage(context)) {
                Chip("My image", config.showLogo, !showSample) { onChange(config.copy(showLogo = !config.showLogo)) }
            }
            if (config.style != WatermarkStyle.FRAME) {
                WatermarkPosition.entries.forEach { position ->
                    Chip(position.label, position == config.position, !showSample) { onChange(config.copy(position = position)) }
                }
            }
        }

        if (config.style != WatermarkStyle.FRAME) {
            Text("Size", style = MaterialTheme.typography.labelSmall, color = SilverText)
            if (!showSample) {
                IosSlider(config.scale, { onChange(config.copy(scale = it)) }, 0.6f..1.8f)
            } else Slider(
                value = config.scale,
                onValueChange = { onChange(config.copy(scale = it)) },
                valueRange = 0.6f..1.8f,
            )
        }

        if (config.style == WatermarkStyle.IMAGE) {
            Text(
                text = "Use a transparent background. Photos are still images, so an APNG shows its first frame.",
                style = MaterialTheme.typography.bodySmall,
                color = SilverText,
            )
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, glass: Boolean, onClick: () -> Unit) {
    if (glass) {
        GlassPill(label, onClick, Modifier.padding(vertical = 3.dp), active = selected)
        return
    }
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, color = if (selected) LumaGoldBright else IvoryWhite) },
    )
}
