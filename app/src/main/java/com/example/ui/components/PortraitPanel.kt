package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.BokehStyle
import com.example.model.PortraitConfig
import com.example.ui.theme.GlassBorderSubtle
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.LumaGoldSoft
import com.example.ui.theme.SilverText
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Full-customization Portrait Bokeh Studio with 6 optical bokeh shapes and granular depth controls.
 */
@Composable
fun PortraitPanel(
    config: PortraitConfig,
    onSelectBokehStyle: (BokehStyle) -> Unit,
    onUpdateConfig: ((PortraitConfig) -> PortraitConfig) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 350.dp)
            .liquidGlassSheet(cornerRadius = 26.dp)
            .padding(top = 10.dp, bottom = 10.dp),
    ) {
        // Header row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "BOKEH STUDIO",
                    style = MaterialTheme.typography.labelLarge,
                    color = LumaGoldBright,
                )
                Text(
                    text = "${config.bokehStyle.label} · ${config.bokehStyle.description}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverText,
                )
            }
            IconButton(
                onClick = onReset,
                modifier = Modifier
                    .testTag("reset_portrait_button")
                    .semantics { contentDescription = "Reset Portrait Controls" },
            ) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = null,
                    tint = SilverText,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .testTag("close_portrait_button")
                    .semantics { contentDescription = "Close Bokeh Studio" },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    tint = SilverText,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // 6 Optical Bokeh Style Selector Cards
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(BokehStyle.entries) { style ->
                BokehStyleCard(
                    style = style,
                    isSelected = style == config.bokehStyle,
                    onClick = { onSelectBokehStyle(style) },
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Scrollable Full Customization Sliders
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            PortraitSliderRow(
                label = "APERTURE",
                valueLabel = "f/${String.format(Locale.US, "%.1f", config.apertureFStop)}",
                value = (16f - config.apertureFStop) / 15f, // left = sharper f/16, right = blurrier f/1.0
                testTag = "slider_aperture",
                onValueChange = { norm ->
                    val fStop = (16f - norm * 15f).coerceIn(1.0f, 16.0f)
                    onUpdateConfig { it.copy(apertureFStop = fStop) }
                },
            )
            PortraitSliderRow(
                label = "DEPTH ZONE",
                valueLabel = "${(config.focusZoneRadius * 100).roundToInt()}%",
                value = (config.focusZoneRadius - 0.14f) / 0.41f,
                testTag = "slider_depth_zone",
                onValueChange = { norm ->
                    onUpdateConfig { it.copy(focusZoneRadius = 0.14f + norm * 0.41f) }
                },
            )
            PortraitSliderRow(
                label = "FEATHER",
                valueLabel = "${(config.edgeFeather * 100).roundToInt()}%",
                value = (config.edgeFeather - 0.15f) / 0.85f,
                testTag = "slider_feather",
                onValueChange = { norm ->
                    onUpdateConfig { it.copy(edgeFeather = 0.15f + norm * 0.85f) }
                },
            )
            PortraitSliderRow(
                label = "HIGHLIGHTS",
                valueLabel = "${(config.highlightBoost * 100).roundToInt()}%",
                value = config.highlightBoost,
                testTag = "slider_highlight_boost",
                onValueChange = { norm ->
                    onUpdateConfig { it.copy(highlightBoost = norm) }
                },
            )
            PortraitSliderRow(
                label = "VIGNETTE",
                valueLabel = "${(config.vignetteStrength * 100).roundToInt()}%",
                value = config.vignetteStrength / 0.85f,
                testTag = "slider_vignette",
                onValueChange = { norm ->
                    onUpdateConfig { it.copy(vignetteStrength = norm * 0.85f) }
                },
            )
        }
    }
}

@Composable
private fun BokehStyleCard(
    style: BokehStyle,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(74.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (isSelected) LumaGoldSoft else Color.White.copy(alpha = 0.05f))
            .border(
                width = if (isSelected) 1.5.dp else 0.8.dp,
                color = if (isSelected) LumaGoldBright else GlassBorderSubtle,
                shape = RoundedCornerShape(16.dp),
            )
            .clickable(
                role = Role.Button,
                onClick = onClick,
                indication = ripple(color = LumaGoldBright),
                interactionSource = null,
            )
            .padding(vertical = 8.dp, horizontal = 6.dp)
            .testTag("bokeh_${style.name.lowercase()}"),
    ) {
        BokehMiniDiagram(
            style = style,
            tint = if (isSelected) LumaGoldBright else IvoryWhite.copy(alpha = 0.8f),
            modifier = Modifier.size(34.dp),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = style.label,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (isSelected) LumaGoldBright else IvoryWhite,
            maxLines = 1,
        )
    }
}

@Composable
private fun BokehMiniDiagram(
    style: BokehStyle,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.32f
        val spots = listOf(
            Offset(c.x - r * 0.65f, c.y - r * 0.35f) to (r * 0.72f),
            Offset(c.x + r * 0.55f, c.y + r * 0.38f) to (r * 0.82f),
            Offset(c.x + r * 0.45f, c.y - r * 0.55f) to (r * 0.52f),
        )
        for ((pos, rad) in spots) {
            when (style) {
                BokehStyle.NATURAL -> drawCircle(tint.copy(alpha = 0.55f), rad, pos)
                BokehStyle.CREAMY -> {
                    drawCircle(tint.copy(alpha = 0.28f), rad * 1.35f, pos)
                    drawCircle(tint.copy(alpha = 0.45f), rad * 0.8f, pos)
                }
                BokehStyle.HEXAGON -> {
                    val path = Path()
                    for (i in 0..5) {
                        val a = Math.toRadians(i * 60.0 - 30.0)
                        val px = pos.x + (cos(a) * rad).toFloat()
                        val py = pos.y + (sin(a) * rad).toFloat()
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    path.close()
                    drawPath(path, tint.copy(alpha = 0.6f))
                }
                BokehStyle.ANAMORPHIC -> {
                    drawOval(
                        color = tint.copy(alpha = 0.55f),
                        topLeft = Offset(pos.x - rad * 1.15f, pos.y - rad * 0.45f),
                        size = Size(rad * 2.3f, rad * 0.9f),
                    )
                }
                BokehStyle.SWIRLY -> {
                    rotate(degrees = 32f, pivot = pos) {
                        drawOval(
                            color = tint.copy(alpha = 0.55f),
                            topLeft = Offset(pos.x - rad * 1.1f, pos.y - rad * 0.48f),
                            size = Size(rad * 2.2f, rad * 0.96f),
                        )
                    }
                }
                BokehStyle.STARBURST -> {
                    val path = Path()
                    for (i in 0 until 12) {
                        val lr = if (i % 2 == 0) rad * 1.15f else rad * 0.34f
                        val a = Math.PI * i / 6.0
                        val px = pos.x + (cos(a) * lr).toFloat()
                        val py = pos.y + (sin(a) * lr).toFloat()
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    path.close()
                    drawPath(path, tint.copy(alpha = 0.68f))
                }
            }
        }
    }
}

@Composable
private fun PortraitSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    testTag: String,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SilverText,
            modifier = Modifier.width(78.dp),
        )
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onValueChange,
            valueRange = 0f..1f,
            modifier = Modifier
                .weight(1f)
                .testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = LumaGoldBright,
                activeTrackColor = LumaGold,
                inactiveTrackColor = Color.White.copy(alpha = 0.18f),
            ),
        )
        Text(
            text = valueLabel,
            style = MaterialTheme.typography.labelMedium,
            color = LumaGoldBright,
            modifier = Modifier.width(46.dp),
        )
    }
}
