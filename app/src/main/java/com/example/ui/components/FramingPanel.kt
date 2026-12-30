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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AspectRatioOption
import com.example.model.GridOverlayStyle
import com.example.model.SpiralGuide
import com.example.ui.theme.GlassBorderSubtle
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.LumaGoldSoft
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SilverText

/**
 * Interactive liquid glass drawer for selecting Aspect Ratios (4:3, 3:2, 4:5, 1:1, 16:9, 21:9, FULL)
 * and Composition Guides (Off, 3×3, 4×4, Golden Phi, Fibonacci Spiral, Golden Triangle, Crosshair),
 * with orientation rotation for Spiral & Triangle plus Horizon Level toggle.
 */
@Composable
fun FramingPanel(
    aspectRatio: AspectRatioOption,
    gridStyle: GridOverlayStyle,
    guideOrientation: Int,
    spiral: SpiralGuide,
    showHorizonLevel: Boolean,
    onSelectAspectRatio: (AspectRatioOption) -> Unit,
    onSelectGridStyle: (GridOverlayStyle) -> Unit,
    onRotateGuide: () -> Unit,
    onSetHorizonLevel: (Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canRotate = gridStyle == GridOverlayStyle.SPIRAL || gridStyle == GridOverlayStyle.TRIANGLE

    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassSheet(cornerRadius = 26.dp)
            .padding(top = 10.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.GridOn,
                contentDescription = null,
                tint = LumaGoldBright,
                modifier = Modifier.size(19.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "FRAMING & GUIDES",
                    style = MaterialTheme.typography.labelLarge,
                    color = LumaGoldBright,
                )
                Text(
                    text = "${aspectRatio.label} (${aspectRatio.subtitle}) · ${gridStyle.label} (${gridStyle.subtitle})",
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverText,
                )
            }
            if (canRotate) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(16.dp))
                        .background(LumaGoldSoft)
                        .border(0.9.dp, LumaGold, RoundedCornerShape(16.dp))
                        .clickable(
                            role = Role.Button,
                            onClick = onRotateGuide,
                            indication = ripple(color = LumaGoldBright),
                            interactionSource = null,
                        )
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("rotate_guide_button")
                        .semantics { contentDescription = "Rotate Composition Guide" },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.RotateRight,
                            contentDescription = null,
                            tint = LumaGoldBright,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (gridStyle == GridOverlayStyle.SPIRAL) "TURN" else "FLIP",
                            style = MaterialTheme.typography.labelSmall,
                            color = LumaGoldBright,
                        )
                    }
                }
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .testTag("close_framing_button")
                    .semantics { contentDescription = "Close Framing & Guides" },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    tint = SilverText,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // Aspect Ratios Section
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "ASPECT RATIO",
                style = MaterialTheme.typography.labelSmall,
                color = SilverText,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(AspectRatioOption.entries) { ratio ->
                    AspectRatioMiniCard(
                        option = ratio,
                        isSelected = ratio == aspectRatio,
                        onClick = { onSelectAspectRatio(ratio) },
                    )
                }
            }
        }

        // Composition Guides Section
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "COMPOSITION GUIDE",
                style = MaterialTheme.typography.labelSmall,
                color = SilverText,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(GridOverlayStyle.entries) { style ->
                    CompositionGuideMiniCard(
                        style = style,
                        orientation = guideOrientation,
                        spiral = spiral,
                        isSelected = style == gridStyle,
                        onClick = { onSelectGridStyle(style) },
                    )
                }
            }
        }

        // Horizon Level Quick Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.04f))
                .border(0.8.dp, GlassBorderSubtle, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Horizon Leveler",
                    style = MaterialTheme.typography.titleSmall,
                    color = IvoryWhite,
                )
                Text(
                    text = "Live electronic tilt indicator inside frame",
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverText,
                )
            }
            Switch(
                checked = showHorizonLevel,
                onCheckedChange = onSetHorizonLevel,
                modifier = Modifier.testTag("framing_horizon_switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = ObsidianBlack,
                    checkedTrackColor = LumaGoldBright,
                    uncheckedThumbColor = SilverText,
                    uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
                ),
            )
        }
    }
}

@Composable
private fun AspectRatioMiniCard(
    option: AspectRatioOption,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(68.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(if (isSelected) LumaGoldSoft else Color.White.copy(alpha = 0.04f))
            .border(
                width = if (isSelected) 1.4.dp else 0.8.dp,
                color = if (isSelected) LumaGoldBright else GlassBorderSubtle,
                shape = RoundedCornerShape(15.dp),
            )
            .clickable(
                role = Role.RadioButton,
                onClick = onClick,
                indication = ripple(color = LumaGoldBright),
                interactionSource = null,
            )
            .padding(vertical = 8.dp, horizontal = 6.dp)
            .testTag("framing_ratio_${option.label}"),
    ) {
        Canvas(modifier = Modifier.size(width = 36.dp, height = 36.dp)) {
            val maxW = size.width - 6.dp.toPx()
            val maxH = size.height - 6.dp.toPx()
            val rectRatio = when (option) {
                AspectRatioOption.FULL -> 0.56f
                else -> option.ratioWidth / option.ratioHeight
            }
            val drawW: Float
            val drawH: Float
            if (rectRatio >= 1f) {
                drawW = maxW
                drawH = (maxW / rectRatio).coerceAtLeast(10.dp.toPx())
            } else {
                drawH = maxH
                drawW = (maxH * rectRatio).coerceAtLeast(12.dp.toPx())
            }
            val left = (size.width - drawW) / 2f
            val top = (size.height - drawH) / 2f
            drawRoundRect(
                color = if (isSelected) LumaGoldBright else IvoryWhite.copy(alpha = 0.78f),
                topLeft = Offset(left, top),
                size = Size(drawW, drawH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = if (isSelected) 1.8.dp.toPx() else 1.2.dp.toPx()),
            )
            if (option == AspectRatioOption.FULL) {
                drawRect(
                    color = (if (isSelected) LumaGoldBright else IvoryWhite).copy(alpha = 0.2f),
                    topLeft = Offset(left + 2.dp.toPx(), top + 2.dp.toPx()),
                    size = Size(drawW - 4.dp.toPx(), drawH - 4.dp.toPx()),
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = option.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (isSelected) LumaGoldBright else IvoryWhite,
            maxLines = 1,
        )
        Text(
            text = option.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = if (isSelected) LumaGold else SilverText,
            maxLines = 1,
        )
    }
}

@Composable
private fun CompositionGuideMiniCard(
    style: GridOverlayStyle,
    orientation: Int,
    spiral: SpiralGuide,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(74.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(if (isSelected) LumaGoldSoft else Color.White.copy(alpha = 0.04f))
            .border(
                width = if (isSelected) 1.4.dp else 0.8.dp,
                color = if (isSelected) LumaGoldBright else GlassBorderSubtle,
                shape = RoundedCornerShape(15.dp),
            )
            .clickable(
                role = Role.RadioButton,
                onClick = onClick,
                indication = ripple(color = LumaGoldBright),
                interactionSource = null,
            )
            .padding(vertical = 8.dp, horizontal = 6.dp)
            .testTag("framing_guide_${style.name.lowercase()}"),
    ) {
        Canvas(modifier = Modifier.size(width = 40.dp, height = 32.dp)) {
            val frame = Rect(
                left = 2.dp.toPx(),
                top = 2.dp.toPx(),
                right = size.width - 2.dp.toPx(),
                bottom = size.height - 2.dp.toPx(),
            )
            drawRoundRect(
                color = if (isSelected) LumaGold.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.35f),
                topLeft = frame.topLeft,
                size = frame.size,
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCompositionGuide(
                frame = frame,
                style = style,
                orientation = orientation,
                spiral = spiral,
                lineColor = IvoryWhite.copy(alpha = if (isSelected) 0.72f else 0.45f),
                accentColor = if (isSelected) LumaGoldBright else LumaGold.copy(alpha = 0.75f),
                strokePx = 0.9.dp.toPx(),
                accentStrokePx = 1.3.dp.toPx(),
                dotRadius = 1.6.dp.toPx(),
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = style.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (isSelected) LumaGoldBright else IvoryWhite,
            maxLines = 1,
        )
        Text(
            text = style.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = if (isSelected) LumaGold else SilverText,
            maxLines = 1,
        )
    }
}
