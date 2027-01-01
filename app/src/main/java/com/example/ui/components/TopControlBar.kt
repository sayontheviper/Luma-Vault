package com.example.ui.components

import androidx.compose.material.icons.outlined.HdrOn
import androidx.compose.material.icons.outlined.HdrOff
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.Flare
import androidx.compose.material.icons.outlined.GridOff
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Highlight
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.ActivePanel
import com.example.model.CameraUiState
import com.example.model.FlashModeOption
import com.example.model.GridOverlayStyle
import com.example.model.ResolutionMode
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.StatusEmerald

/**
 * Clean translucent liquid glass top bar providing instant one-tap access to Flash/Always-On,
 * Aspect Ratio, Resolution (default / 2×), Front Mirror toggle, and Settings.
 */
@Composable
fun TopControlBar(
    uiState: CameraUiState,
    onCycleFlash: () -> Unit,
    onToggleFramingPanel: () -> Unit,
    onCycleResolution: () -> Unit,
    onOpenFavorites: () -> Unit,
    onToggleMirror: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleHdr: () -> Unit,
    onSetAiScene: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // AI Scene, on or off, in the top left corner
        Column(
            modifier = Modifier.testTag("ai_scene_switch").semantics { contentDescription = "AI Scene" },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IosSwitch(checked = uiState.aiScene && !uiState.economyMode, onCheckedChange = onSetAiScene)
            Text("AI", style = MaterialTheme.typography.labelSmall, color = IvoryWhite)
        }

        // Scrollable liquid glass quick control pill capsule
        Row(
            modifier = Modifier
                .weight(1f)
                .liquidGlass(shape = RoundedCornerShape(28.dp))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val flashIcon: ImageVector = when (uiState.flashMode) {
                FlashModeOption.OFF -> Icons.Outlined.FlashOff
                FlashModeOption.AUTO -> Icons.Outlined.FlashAuto
                FlashModeOption.ON -> Icons.Outlined.FlashOn
                FlashModeOption.ALWAYS_ON -> Icons.Outlined.Highlight
            }
            val flashTint = when (uiState.flashMode) {
                FlashModeOption.ALWAYS_ON -> LumaGoldBright
                FlashModeOption.ON, FlashModeOption.AUTO -> LumaGold
                FlashModeOption.OFF -> IvoryWhite
            }

            // Flash / Always-On Torch Button
            IconButton(
                onClick = onCycleFlash,
                modifier = Modifier
                    .testTag("flash_button")
                    .semantics { contentDescription = "Flash ${uiState.flashMode.label}" },
            ) {
                Icon(
                    imageVector = flashIcon,
                    contentDescription = null,
                    tint = flashTint,
                    modifier = Modifier.size(21.dp).turnsWithPhone(),
                )
            }

            GlassQuickLabelPill(
                label = "HDR",
                icon = if (uiState.hdr) Icons.Outlined.HdrOn else Icons.Outlined.HdrOff,
                active = uiState.hdr,
                testTag = "hdr_button",
                contentDesc = "HDR ${if (uiState.hdr) "on" else "off"}",
                onClick = onToggleHdr,
            )

            // Aspect Ratio Pill (opens Framing & Composition Guide Drawer)
            GlassQuickLabelPill(
                label = uiState.aspectRatio.label,
                icon = Icons.Outlined.AspectRatio,
                active = uiState.activePanel == ActivePanel.FRAMING || uiState.aspectRatio.label != "4:3",
                testTag = "ratio_button",
                contentDesc = "Aspect Ratio ${uiState.aspectRatio.label}",
                onClick = onToggleFramingPanel,
            )

            // Composition Guide / Grid Pill (opens Framing & Composition Guide Drawer)
            GlassQuickLabelPill(
                label = if (uiState.gridStyle == GridOverlayStyle.OFF) "GRID" else uiState.gridStyle.label.uppercase(),
                icon = if (uiState.gridStyle == GridOverlayStyle.OFF) Icons.Outlined.GridOff else Icons.Outlined.GridOn,
                active = uiState.activePanel == ActivePanel.FRAMING || uiState.gridStyle != GridOverlayStyle.OFF,
                testTag = "grid_guide_button",
                contentDesc = "Composition Guide ${uiState.gridStyle.label}",
                onClick = onToggleFramingPanel,
            )

            // Resolution Pill (default / 2×)
            GlassQuickLabelPill(
                label = if (uiState.resolutionMode == ResolutionMode.MP_12 && uiState.captureMegapixels > 0f) {
                    String.format(java.util.Locale.US, "%.1fMP", uiState.captureMegapixels)
                } else {
                    if (uiState.resolutionMode == ResolutionMode.MP_25 && uiState.captureMegapixels > 0f) {
                        String.format(java.util.Locale.US, "2× %.0fMP", uiState.captureMegapixels * 2f)
                    } else {
                        uiState.resolutionMode.label
                    }
                },
                icon = Icons.Outlined.HighQuality,
                active = uiState.resolutionMode == ResolutionMode.MP_25,
                highlightDot = false,
                testTag = "resolution_button",
                contentDesc = "Resolution ${uiState.resolutionMode.label}",
                onClick = onCycleResolution,
            )

            // Starred filters
            GlassQuickLabelPill(
                label = "FAV",
                icon = Icons.Outlined.StarBorder,
                active = uiState.activePanel == ActivePanel.FILTERS &&
                    uiState.selectedCategory == com.example.model.FilterCategory.FAVORITES,
                testTag = "favorites_button",
                contentDesc = "Favourite filters",
                onClick = onOpenFavorites,
            )

            // Dedicated Front-Camera Mirror / Normal quick toggle
            if (uiState.isFrontCamera) {
                GlassQuickLabelPill(
                    label = if (uiState.mirrorFrontPhotos) "MIRROR" else "NORMAL",
                    icon = Icons.Outlined.Flip,
                    active = uiState.mirrorFrontPhotos,
                    testTag = "mirror_toggle_button",
                    contentDesc = "Front mirror ${if (uiState.mirrorFrontPhotos) "on" else "off"}",
                    onClick = onToggleMirror,
                )
            }
        }

        // Settings liquid glass circle
        Box(
            modifier = Modifier
                .liquidGlass(
                    shape = CircleShape,
                    active = uiState.activePanel == ActivePanel.SETTINGS,
                ),
            contentAlignment = Alignment.Center,
        ) {
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .testTag("settings_button")
                    .semantics { contentDescription = "Camera Settings" },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = null,
                    tint = if (uiState.activePanel == ActivePanel.SETTINGS) LumaGoldBright else IvoryWhite,
                    modifier = Modifier.size(21.dp).turnsWithPhone(),
                )
            }
        }
    }
}

@Composable
private fun GlassQuickLabelPill(
    label: String,
    icon: ImageVector,
    active: Boolean,
    highlightDot: Boolean = false,
    testTag: String,
    contentDesc: String,
    onClick: () -> Unit,
) {
    val contentColor = if (active) LumaGoldBright else IvoryWhite
    Box(
        modifier = Modifier
            .turnsWithRoom()
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(
                role = Role.Button,
                onClick = onClick,
                indication = ripple(color = LumaGoldBright),
                interactionSource = null,
            )
            .padding(horizontal = 8.dp)
            .testTag(testTag)
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
            )
            if (highlightDot) {
                Spacer(modifier = Modifier.width(1.dp))
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(LumaGoldBright)
                )
            }
        }
    }
}

/**
 * Tiny floating optical telemetry badge beneath the top bar showing active lens focal length,
 * output size, or Always-On Torch warning.
 */
@Composable
fun OpticalTelemetryRibbon(
    uiState: CameraUiState,
    modifier: Modifier = Modifier,
) {
    val lens = uiState.activeLens
    Row(
        modifier = modifier
            .liquidGlass(shape = RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (lens != null) {
            Text(
                text = "${uiState.focalEquivalent}mm",
                style = MaterialTheme.typography.labelSmall,
                color = LumaGoldBright,
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(10.dp)
                    .background(Color.White.copy(alpha = 0.25f))
            )
            Text(
                text = "f/${String.format(java.util.Locale.US, "%.1f", lens.apertureFStop)}",
                style = MaterialTheme.typography.labelSmall,
                color = IvoryWhite,
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(10.dp)
                    .background(Color.White.copy(alpha = 0.25f))
            )
        }
        uiState.activeScene?.let {
            Text(
                text = "AI · ${it.label.uppercase()}",
                style = MaterialTheme.typography.labelSmall,
                color = LumaGoldBright,
            )
        }
        Text(
            text = uiState.effectiveOutputMpLabel,
            style = MaterialTheme.typography.labelSmall,
            color = if (uiState.resolutionMode == ResolutionMode.MP_25) LumaGoldBright else IvoryWhite,
        )
        if (uiState.flashMode == FlashModeOption.ALWAYS_ON) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(10.dp)
                    .background(Color.White.copy(alpha = 0.25f))
            )
            Text(
                text = "TORCH ON",
                style = MaterialTheme.typography.labelSmall,
                color = LumaGoldBright,
            )
        }
        if (uiState.selectedFilter.id != com.example.model.FilterCatalog.DEFAULT_FILTER.id) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(10.dp)
                    .background(Color.White.copy(alpha = 0.25f))
            )
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = LumaGoldBright,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = uiState.selectedFilter.name.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = IvoryWhite,
            )
        }
    }
}
