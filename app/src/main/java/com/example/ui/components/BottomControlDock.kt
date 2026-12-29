package com.example.ui.components

import kotlin.math.roundToInt
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Slider
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.ActivePanel
import com.example.model.LightingMode
import com.example.model.CameraUiState
import com.example.model.FilterCatalog
import com.example.model.HardwareLens
import com.example.model.ResolutionMode
import com.example.ui.theme.GlassBorderSubtle
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.LumaGoldSoft
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SilverText

/**
 * Bottom translucent liquid glass control dock:
 *  - Hardware lens switcher pills (0.6× / 1× / 2× / 3× per real device hardware)
 *  - Quick Filter and Colour Styles buttons
 *  - Photo and lighting mode switcher (strictly NO video mode)
 *  - Gallery thumbnail, Signature Luma Vault Iris Shutter Button, Camera Flip button
 */
@Composable
fun BottomControlDock(
    uiState: CameraUiState,
    onSelectLens: (HardwareLens) -> Unit,
    onSelectLighting: (LightingMode) -> Unit,
    onStepLighting: (Int) -> Unit,
    onLightingStrength: (Float) -> Unit,
    onStepLens: (Int) -> Unit,
    onToggleFilters: () -> Unit,
    onToggleStyles: () -> Unit,
    onOpenPro: () -> Unit,
    onCapture: () -> Unit,
    onSwitchCamera: () -> Unit,
    onOpenGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lenses = uiState.activeLensesForFacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Row 1: Hardware Lens Switcher + Filter and Styles shortcut pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Filter quick button
            DockShortcutPill(
                label = if (uiState.selectedFilter.id == FilterCatalog.DEFAULT_FILTER.id) {
                    "Filters"
                } else {
                    uiState.selectedFilter.name
                },
                icon = Icons.Outlined.AutoAwesome,
                active = uiState.activePanel == ActivePanel.FILTERS ||
                    uiState.selectedFilter.id != FilterCatalog.DEFAULT_FILTER.id,
                testTag = "dock_filters_button",
                onClick = onToggleFilters,
            )

            // Hardware Lens Selector Pill Group
            if (lenses.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .liquidGlass(shape = RoundedCornerShape(26.dp))
                        .swipeToStep(stepWidth = 32.dp, onStep = onStepLens)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    lenses.forEach { lens ->
                        val isSelected = uiState.activeLens?.displayLabel == lens.displayLabel &&
                            uiState.activeLens.isFrontFacing == lens.isFrontFacing
                        val fill by animateColorAsState(if (isSelected) LumaGoldSoft else Color.Transparent, label = "lens")
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(48.dp)
                                .turnsWithPhone()
                                .clip(CircleShape)
                                .background(fill)
                                .border(
                                    width = if (isSelected) 1.dp else 0.dp,
                                    color = if (isSelected) LumaGoldBright else Color.Transparent,
                                    shape = CircleShape,
                                )
                                .clickable(
                                    role = Role.Button,
                                    onClick = { onSelectLens(lens) },
                                    indication = ripple(bounded = true, color = LumaGoldBright),
                                    interactionSource = null,
                                )
                                .testTag("lens_${lens.displayLabel}")
                                .semantics {
                                    contentDescription = "Lens ${lens.displayLabel} ${lens.equiv35mm}mm"
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            // The chosen lens reads out the focal length being framed
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = if (isSelected) "${uiState.focalEquivalent}mm" else lens.displayLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = if (isSelected) LumaGoldBright else IvoryWhite,
                                    maxLines = 1,
                                )
                                if (isSelected) {
                                    Text(
                                        text = String.format(java.util.Locale.US, "%.1f×", uiState.currentZoomRatio),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IvoryWhite.copy(alpha = 0.75f),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Colour styles shortcut
            DockShortcutPill(
                label = if (uiState.palette.isNeutral) "Styles" else uiState.palette.style.label,
                icon = Icons.Outlined.Palette,
                active = uiState.activePanel == ActivePanel.PALETTE || !uiState.palette.isNeutral,
                testTag = "dock_styles_button",
                onClick = onToggleStyles,
            )
        }

        // How strong the chosen light is; slides open only while a light is on
        AnimatedVisibility(
            visible = uiState.lighting != LightingMode.OFF,
            enter = expandVertically(spring(stiffness = 380f)) + fadeIn(),
            exit = shrinkVertically(spring(stiffness = 380f)) + fadeOut(),
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .liquidGlass(shape = RoundedCornerShape(22.dp))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Slider(
                    value = uiState.lightingStrength,
                    onValueChange = onLightingStrength,
                    valueRange = 0f..1.5f,
                    colors = SliderDefaults.colors(thumbColor = LumaGoldBright, activeTrackColor = LumaGold),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("lighting_strength")
                        .semantics { contentDescription = "Light strength" },
                )
                Text(
                    text = "${(uiState.lightingStrength * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = LumaGoldBright,
                    modifier = Modifier.width(40.dp),
                )
            }
        }

        // Row 2: photo and lighting modes (no video mode). A highlight glides to the chosen one.
        val spots = remember { mutableStateMapOf<LightingMode, Pair<Float, Float>>() }
        val spot = spots[uiState.lighting]
        val glide = spring<Float>(dampingRatio = 0.78f, stiffness = 420f)
        val pillX by animateFloatAsState(spot?.first ?: 0f, glide, label = "pillX")
        val pillWidth by animateFloatAsState(spot?.second ?: 0f, glide, label = "pillWidth")
        val pillColour = LumaGoldSoft
        Row(
            modifier = Modifier
                .liquidGlass(shape = RoundedCornerShape(22.dp))
                .swipeToStep(onStep = onStepLighting)
                .padding(horizontal = 4.dp, vertical = 2.dp)
                .drawBehind {
                    if (pillWidth > 0f) {
                        val height = 38.dp.toPx()
                        drawRoundRect(
                            color = pillColour,
                            topLeft = Offset(pillX, (size.height - height) / 2f),
                            size = Size(pillWidth, height),
                            cornerRadius = CornerRadius(18.dp.toPx()),
                        )
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            LightingMode.entries.forEach { mode ->
                val isSelected = mode == uiState.lighting
                Box(
                    modifier = Modifier
                        .onPlaced { spots[mode] = it.positionInParent().x to it.size.width.toFloat() }
                        .turnsWithRoom()
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 38.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(
                            role = Role.Tab,
                            onClick = { onSelectLighting(mode) },
                            indication = ripple(color = LumaGoldBright),
                            interactionSource = null,
                        )
                        .padding(horizontal = 9.dp, vertical = 8.dp)
                        .testTag("mode_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        ),
                        color = if (isSelected) LumaGoldBright else SilverText,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .turnsWithRoom()
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Transparent)
                    .clickable(role = Role.Button, onClick = onOpenPro)
                    .padding(horizontal = 9.dp, vertical = 8.dp)
                    .testTag("mode_pro"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "PRO",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Medium,
                    ),
                    color = SilverText,
                )
            }
        }

        // Row 3: Gallery Thumbnail · Signature Iris Shutter · Flip Camera
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Gallery Vault Thumbnail
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .turnsWithPhone()
                    .liquidGlass(shape = RoundedCornerShape(16.dp))
                    .clickable(
                        role = Role.Button,
                        onClick = onOpenGallery,
                        indication = ripple(color = LumaGoldBright),
                        interactionSource = null,
                    )
                    .testTag("open_gallery_button")
                    .semantics { contentDescription = "Open Luma Vault Gallery" },
                contentAlignment = Alignment.Center,
            ) {
                val last = uiState.lastCapturedPhoto
                if (last != null) {
                    AsyncImage(
                        model = last.uri,
                        contentDescription = "Latest Photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.PhotoLibrary,
                        contentDescription = null,
                        tint = IvoryWhite.copy(alpha = 0.8f),
                        modifier = Modifier.size(22.dp),
                    )
                }

                if (uiState.isProcessing) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .background(ObsidianBlack.copy(alpha = 0.6f), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = LumaGoldBright,
                            strokeWidth = 2.2.dp,
                        )
                    }
                }
            }

            // Signature Luma Vault Iris Shutter Button
            LumaIrisShutterButton(
                isCapturing = uiState.isCapturing,
                isLightingActive = uiState.lighting != LightingMode.OFF,
                is25MpActive = uiState.resolutionMode == ResolutionMode.MP_25,
                onClick = onCapture,
            )

            // Front / Rear Camera Switcher
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .liquidGlass(
                        shape = CircleShape,
                        active = uiState.isFrontCamera,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                IconButton(
                    onClick = onSwitchCamera,
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("switch_camera_button")
                        .semantics {
                            contentDescription = if (uiState.isFrontCamera) "Switch to Rear Camera" else "Switch to Front Camera"
                        },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Cameraswitch,
                        contentDescription = null,
                        tint = if (uiState.isFrontCamera) LumaGoldBright else IvoryWhite,
                        modifier = Modifier.size(24.dp).turnsWithPhone(),
                    )
                }
            }
        }
    }
}

@Composable
private fun DockShortcutPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .turnsWithRoom()
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .liquidGlass(
                shape = RoundedCornerShape(22.dp),
                active = active,
            )
            .clickable(
                role = Role.Button,
                onClick = onClick,
                indication = ripple(color = LumaGoldBright),
                interactionSource = null,
            )
            .padding(horizontal = 11.dp, vertical = 8.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) LumaGoldBright else IvoryWhite,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (active) LumaGoldBright else IvoryWhite,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 92.dp),
            )
        }
    }
}
