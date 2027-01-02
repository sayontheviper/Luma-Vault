package com.example.ui.components

import androidx.compose.material3.OutlinedButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.camera.CameraReport
import com.example.camera.HeifEncoder
import com.example.model.CameraUiState
import com.example.model.GridOverlayStyle
import com.example.model.PhotoProcessingProfile
import com.example.ui.theme.Accent
import com.example.ui.theme.AccentTheme
import com.example.ui.theme.GlassBorderSubtle
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.LumaGoldSoft
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SilverText
import com.example.ui.theme.StatusEmerald
import java.util.Locale

/**
 * Liquid glass Camera Settings sheet featuring Front Mirror/Normal toggle, 25MP processing
 * profiles, grids, horizon leveler, watermark toggle, and live hardware optics diagnostics.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
    uiState: CameraUiState,
    onToggleMirror: () -> Unit,
    onSelectProfile: (PhotoProcessingProfile) -> Unit,
    onSelectGrid: (GridOverlayStyle) -> Unit,
    onSetHorizon: (Boolean) -> Unit,
    onSetWatermark: (Boolean) -> Unit,
    onChangeWatermark: (com.example.model.WatermarkConfig) -> Unit,
    onPickWatermarkImage: (android.net.Uri) -> Unit,
    onSetHeic: (Boolean) -> Unit,
    onSetHaptics: (Boolean) -> Unit,
    onSetSounds: (Boolean) -> Unit,
    onSetVolumeShutter: (Boolean) -> Unit,
    onSetBurstDetail: (Boolean) -> Unit,
    onSetEconomy: (Boolean) -> Unit,
    onUpdate: () -> Unit,
    onSetAccent: (AccentTheme) -> Unit,
    onStepAccent: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp)
            .liquidGlassSheet(cornerRadius = 28.dp)
            .padding(vertical = 14.dp),
    ) {
        // Brand Header with attached Luma Vault logo emblem
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(id = R.drawable.luma_vault_logo),
                contentDescription = "Luma Vault Logo",
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Luma Vault Optics",
                    style = MaterialTheme.typography.titleMedium,
                    color = IvoryWhite,
                )
                Text(
                    text = "Photo Engine · DCIM/LumaVault",
                    style = MaterialTheme.typography.bodySmall,
                    color = LumaGoldBright,
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .testTag("close_settings_button")
                    .semantics { contentDescription = "Close Settings" },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    tint = SilverText,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Front Camera Mirror Toggle (prominent per user request)
            SettingsSwitchTile(
                title = "Mirror Front Photos",
                subtitle = if (uiState.mirrorFrontPhotos) {
                    "Saves selfies mirrored as seen in preview"
                } else {
                    "Saves normal un-mirrored true-to-life photos"
                },
                checked = uiState.mirrorFrontPhotos,
                testTag = "settings_mirror_switch",
                onCheckedChange = { onToggleMirror() },
            )

            Text(
                text = "THEME COLOR · ${Accent.current.label.uppercase()}",
                style = MaterialTheme.typography.labelSmall,
                color = LumaGoldBright,
            )
            Row(
                Modifier.fillMaxWidth().swipeToStep(repeat = true, onStep = onStepAccent),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                AccentTheme.entries.forEach { accent ->
                    val selected = accent == Accent.current
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .border(2.dp, if (selected) accent.bright else Color.Transparent, CircleShape)
                            .padding(5.dp)
                            .clip(CircleShape)
                            .background(accent.base)
                            .clickable(role = Role.RadioButton, onClickLabel = accent.label) { onSetAccent(accent) }
                            .semantics { contentDescription = accent.label }
                            .testTag("accent_${accent.name.lowercase()}"),
                    )
                }
            }

            // Processing Profile Selector
            Text(
                text = "PHOTO PROCESSING ENGINE",
                style = MaterialTheme.typography.labelSmall,
                color = LumaGoldBright,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PhotoProcessingProfile.entries.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { profile ->
                            val selected = profile == uiState.processingProfile
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) LumaGoldSoft else Color.White.copy(alpha = 0.04f))
                                    .border(
                                        width = if (selected) 1.3.dp else 0.8.dp,
                                        color = if (selected) LumaGold else GlassBorderSubtle,
                                        shape = RoundedCornerShape(14.dp),
                                    )
                                    .clickable(
                                        role = Role.RadioButton,
                                        onClick = { onSelectProfile(profile) },
                                        indication = ripple(color = LumaGoldBright),
                                        interactionSource = null,
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("profile_${profile.name.lowercase()}"),
                            ) {
                                Column {
                                    Text(
                                        text = profile.label,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        color = if (selected) LumaGoldBright else IvoryWhite,
                                    )
                                    Text(
                                        text = profile.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SilverText,
                                        maxLines = 2,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Composition Grid Selector
            Text(
                text = "COMPOSITION GUIDE",
                style = MaterialTheme.typography.labelSmall,
                color = LumaGoldBright,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GridOverlayStyle.entries.forEach { style ->
                    val selected = style == uiState.gridStyle
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) LumaGoldSoft else Color.White.copy(alpha = 0.04f))
                            .border(
                                width = if (selected) 1.2.dp else 0.8.dp,
                                color = if (selected) LumaGold else GlassBorderSubtle,
                                shape = RoundedCornerShape(14.dp),
                            )
                            .clickable(
                                role = Role.RadioButton,
                                onClick = { onSelectGrid(style) },
                                indication = ripple(color = LumaGoldBright),
                                interactionSource = null,
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("grid_${style.name.lowercase()}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = style.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) LumaGoldBright else IvoryWhite,
                        )
                    }
                }
            }

            // Utility toggles
            SettingsSwitchTile(
                title = "Electronic Horizon Level",
                subtitle = "Shows live roll tilt indicator inside viewfinder",
                checked = uiState.showHorizonLevel,
                testTag = "settings_horizon_switch",
                onCheckedChange = onSetHorizon,
            )
            SettingsSwitchTile(
                title = "Watermark",
                subtitle = "Name, date and time, or your own PNG image",
                checked = uiState.addWatermark,
                testTag = "settings_watermark_switch",
                onCheckedChange = onSetWatermark,
            )
            val watermarkPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                uri?.let(onPickWatermarkImage)
            }
            OutlinedButton(
                onClick = { watermarkPicker.launch("image/*") },
                modifier = Modifier.fillMaxWidth().testTag("watermark_upload_image"),
            ) {
                Text("Upload image as watermark", color = LumaGoldBright)
            }
            if (uiState.addWatermark) {
                WatermarkOptions(uiState.watermark, onChangeWatermark)
            }
            // Only offered when this phone can encode HEIC
            if (HeifEncoder.isSupported) {
                SettingsSwitchTile(
                    title = "HEIC Photos",
                    subtitle = "Usually smaller files than JPEG; some apps cannot open them",
                    checked = uiState.saveHeic,
                    testTag = "settings_heic_switch",
                    onCheckedChange = onSetHeic,
                )
            }
            SettingsSwitchTile(
                title = "Haptic Feedback",
                subtitle = "Vibrates on the shutter, buttons and Pro dial",
                checked = uiState.enableShutterHaptics,
                testTag = "settings_haptics_switch",
                onCheckedChange = onSetHaptics,
            )

            SettingsSwitchTile(
                title = "Economy Mode",
                subtitle = "For slower phones: lighter 60 Hz viewfinder, faster zoom shots with slightly less detail",
                checked = uiState.economyMode,
                testTag = "settings_economy_switch",
                onCheckedChange = onSetEconomy,
            )
            SettingsSwitchTile(
                title = "Burst Detail (2×)",
                subtitle = "Merges several frames for finer detail. Slower; hold still while shooting",
                checked = uiState.burstDetail,
                testTag = "settings_burst_switch",
                onCheckedChange = onSetBurstDetail,
            )
            SettingsSwitchTile(
                title = "App Sounds",
                subtitle = "Shutter, button, dial and saved sounds",
                checked = uiState.soundsEnabled,
                testTag = "settings_sounds_switch",
                onCheckedChange = onSetSounds,
            )
            SettingsSwitchTile(
                title = "Volume Button Shutter",
                subtitle = "Either volume button takes a photo",
                checked = uiState.volumeShutter,
                testTag = "settings_volume_shutter_switch",
                onCheckedChange = onSetVolumeShutter,
            )

            Text(
                text = "APP UPDATE · VERSION ${com.example.BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = LumaGoldBright,
            )
            if (uiState.update.message.isNotEmpty()) {
                Text(uiState.update.message, style = MaterialTheme.typography.bodySmall, color = SilverText)
            }
            if (uiState.update.action != com.example.model.UpdateAction.CHECK) {
                uiState.updateNotes.forEach {
                    Text("•  $it", style = MaterialTheme.typography.bodySmall, color = SilverText)
                }
            }
            OutlinedButton(
                onClick = onUpdate,
                enabled = !uiState.update.busy,
                modifier = Modifier.fillMaxWidth().testTag("check_for_updates"),
            ) {
                Text(uiState.update.action.label, color = LumaGoldBright)
            }

            // Real Hardware Optics Diagnostics
            Text(
                text = "DETECTED HARDWARE OPTICS",
                style = MaterialTheme.typography.labelSmall,
                color = LumaGoldBright,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .border(0.8.dp, GlassBorderSubtle, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (uiState.captureMegapixels > 0f) {
                    Text(
                        text = "Current lens sends this app ${String.format(Locale.US, "%.1f", uiState.captureMegapixels)}MP photos",
                        style = MaterialTheme.typography.bodySmall,
                        color = LumaGoldBright,
                    )
                }
                val allLenses = uiState.rearLenses + uiState.frontLenses
                if (allLenses.isEmpty()) {
                    Text(
                        text = "Inspecting Camera2 hardware...",
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverText,
                    )
                } else {
                    allLenses.forEach { lens ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${if (lens.isFrontFacing) "Front" else "Rear"} ${lens.displayLabel} · ${lens.equiv35mm}mm",
                                style = MaterialTheme.typography.bodySmall,
                                color = IvoryWhite,
                            )
                            val badge = if (lens.supportsHighRes50Mp) {
                                "${lens.sensorMegapixels.toInt()}MP sensor"
                            } else {
                                "${String.format(Locale.US, "%.0f", lens.sensorMegapixels)}MP f/${String.format(Locale.US, "%.1f", lens.apertureFStop)}"
                            }
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (lens.supportsHighRes50Mp) StatusEmerald else LumaGoldBright,
                            )
                        }
                    }
                }
                val context = LocalContext.current
                val clipboard = LocalClipboardManager.current
                var copied by remember { mutableStateOf(false) }
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(CameraReport.build(context)))
                        copied = true
                    },
                    modifier = Modifier.fillMaxWidth().testTag("settings_camera_report"),
                ) {
                    Text(if (copied) "Camera report copied" else "Copy camera report (for a missing lens)", color = IvoryWhite)
                }
            }
            Text(
                text = "Professional grading made easy by Sayon",
                style = MaterialTheme.typography.labelMedium,
                color = LumaGoldSoft,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp).testTag("settings_signature"),
            )
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
private fun SettingsSwitchTile(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .border(0.8.dp, GlassBorderSubtle, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, color = IvoryWhite)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = SilverText)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBlack,
                checkedTrackColor = LumaGoldBright,
                uncheckedThumbColor = SilverText,
                uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
            ),
        )
    }
}
