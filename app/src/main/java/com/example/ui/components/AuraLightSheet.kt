package com.example.ui.components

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Flare
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AuraLightState
import com.example.ui.theme.AuraCoolIce
import com.example.ui.theme.AuraDaylightWhite
import com.example.ui.theme.AuraWarmAmber
import com.example.ui.theme.GlassBorderSubtle
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.LumaGoldSoft
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SilverText
import com.example.ui.theme.StatusEmerald
import kotlin.math.roundToInt

/**
 * Aura Light control panel displaying genuine Vivo/iQOO Aura Light hardware detection status,
 * Hardware Torch vs Screen Fill Ring selector, Always-On toggle, Brightness, and Kelvin temperature.
 */
@Composable
fun AuraLightSheet(
    auraState: AuraLightState,
    isFrontCamera: Boolean,
    onSetEnabled: (Boolean) -> Unit,
    onSetAlwaysOn: (Boolean) -> Unit,
    onSetBrightness: (Float) -> Unit,
    onSetKelvin: (Int) -> Unit,
    onSetUseScreenRing: (Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hw = auraState.hardwareInfo
    val activeColor = kelvinToAuraColor(auraState.kelvinTemperature)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassSheet(cornerRadius = 26.dp)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Flare,
                contentDescription = null,
                tint = if (auraState.isEnabled) activeColor else LumaGoldBright,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "AURA LIGHT",
                    style = MaterialTheme.typography.labelLarge,
                    color = LumaGoldBright,
                )
                Text(
                    text = hw.deviceSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hw.hasHardwareAuraLight) StatusEmerald else SilverText,
                )
            }
            Switch(
                checked = auraState.isEnabled,
                onCheckedChange = onSetEnabled,
                modifier = Modifier.testTag("aura_enable_switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = ObsidianBlack,
                    checkedTrackColor = LumaGoldBright,
                    uncheckedThumbColor = SilverText,
                    uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
                ),
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .testTag("close_aura_button")
                    .semantics { contentDescription = "Close Aura Light" },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    tint = SilverText,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // Hardware Detection Status Card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .border(0.8.dp, GlassBorderSubtle, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Memory,
                contentDescription = null,
                tint = if (hw.hasHardwareAuraLight || hw.hasVariableTorchStrength) StatusEmerald else MutedSteel,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (hw.isVivoOrIqooDevice) "Vivo/iQOO Hardware Probe" else "Hardware Fill Probe",
                    style = MaterialTheme.typography.titleSmall,
                    color = IvoryWhite,
                )
                val detailText = when {
                    hw.detectedVendorKeys.isNotEmpty() ->
                        "Detected keys: ${hw.detectedVendorKeys.joinToString(", ")}"
                    hw.hasVariableTorchStrength ->
                        "Torch strength levels: 1–${hw.maxTorchStrengthLevel}"
                    hw.hasHardwareAuraLight ->
                        "Aura Light model profile matched"
                    else ->
                        "No Vivo Aura LED found — using luminous Screen Ring"
                }
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverText,
                )
            }
        }

        // Source Toggle: Hardware LED vs Screen Fill Ring
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val hwEnabled = !isFrontCamera
            SourcePill(
                label = if (hw.hasHardwareAuraLight) "Vivo Aura LED" else "Rear Torch",
                selected = !auraState.useScreenFillRing && hwEnabled,
                enabled = hwEnabled,
                modifier = Modifier.weight(1f),
                testTag = "aura_source_hardware",
                onClick = { onSetUseScreenRing(false) },
            )
            SourcePill(
                label = "Screen Fill Ring",
                selected = auraState.useScreenFillRing || isFrontCamera,
                enabled = true,
                modifier = Modifier.weight(1f),
                testTag = "aura_source_screen",
                onClick = { onSetUseScreenRing(true) },
            )
        }

        // Brightness Slider
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = "INTENSITY", style = MaterialTheme.typography.labelSmall, color = SilverText)
                Text(
                    text = "${(auraState.brightness * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = LumaGoldBright,
                )
            }
            Slider(
                value = auraState.brightness,
                onValueChange = onSetBrightness,
                valueRange = 0.15f..1f,
                modifier = Modifier.testTag("aura_brightness_slider"),
                colors = SliderDefaults.colors(
                    thumbColor = activeColor,
                    activeTrackColor = activeColor,
                    inactiveTrackColor = Color.White.copy(alpha = 0.16f),
                ),
            )
        }

        // Kelvin Color Temperature Bar
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = "COLOR TEMP", style = MaterialTheme.typography.labelSmall, color = SilverText)
                Text(
                    text = "${auraState.kelvinTemperature}K",
                    style = MaterialTheme.typography.labelMedium,
                    color = activeColor,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(AuraWarmAmber, AuraDaylightWhite, AuraCoolIce)
                        )
                    )
            )
            Slider(
                value = auraState.kelvinTemperature.toFloat(),
                onValueChange = { onSetKelvin(it.roundToInt()) },
                valueRange = 2700f..7000f,
                modifier = Modifier.testTag("aura_kelvin_slider"),
                colors = SliderDefaults.colors(
                    thumbColor = activeColor,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent,
                ),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("2700K Warm", style = MaterialTheme.typography.bodySmall, color = AuraWarmAmber)
                Text("5000K Neutral", style = MaterialTheme.typography.bodySmall, color = SilverText)
                Text("7000K Cool", style = MaterialTheme.typography.bodySmall, color = AuraCoolIce)
            }
        }

        // Always-On Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.04f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Always On While Framing", style = MaterialTheme.typography.titleSmall, color = IvoryWhite)
                Text("Keep Aura Light illuminated continuously", style = MaterialTheme.typography.bodySmall, color = SilverText)
            }
            Switch(
                checked = auraState.alwaysOn,
                onCheckedChange = onSetAlwaysOn,
                modifier = Modifier.testTag("aura_always_on_switch"),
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
private fun SourcePill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) LumaGoldSoft else Color.White.copy(alpha = 0.04f))
            .border(
                width = if (selected) 1.2.dp else 0.8.dp,
                color = if (selected) LumaGold else GlassBorderSubtle,
                shape = RoundedCornerShape(16.dp),
            )
            .clickable(
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
                indication = ripple(color = LumaGoldBright),
                interactionSource = null,
            )
            .padding(vertical = 12.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = when {
                !enabled -> MutedSteel
                selected -> LumaGoldBright
                else -> IvoryWhite
            },
        )
    }
}
