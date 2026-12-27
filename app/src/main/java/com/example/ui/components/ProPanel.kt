package com.example.ui.components

import android.hardware.camera2.CameraMetadata
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.ProCapabilities
import com.example.model.ProSettings
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.SilverText
import java.util.Locale
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Manual controls; only those the current lens supports are shown. */
@Composable
fun ProPanel(
    settings: ProSettings,
    capabilities: ProCapabilities,
    exposureIndex: Int,
    exposureRange: IntRange,
    onChange: (ProSettings) -> Unit,
    onExposureIndex: (Int) -> Unit,
    onClose: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassSheet(cornerRadius = 26.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("PRO", style = MaterialTheme.typography.labelLarge, color = LumaGoldBright, modifier = Modifier.weight(1f))
            Action("ALL AUTO") { onChange(ProSettings()) }
            Action("PRO OFF", onExit)
            Action("HIDE", onClose)
        }

        Column(modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
            val iso = capabilities.iso
            val shutter = capabilities.shutterNanos
            if (iso != null && shutter != null) {
                LogControl(
                    title = "ISO",
                    value = settings.iso?.toDouble(),
                    min = iso.first.toDouble(),
                    max = iso.last.toDouble(),
                    text = { "${it.roundToInt()}" },
                    onValue = { onChange(settings.copy(iso = it?.roundToInt())) },
                )
                LogControl(
                    title = "Shutter",
                    value = settings.shutterNanos?.toDouble(),
                    min = shutter.first.toDouble(),
                    max = shutter.last.toDouble(),
                    text = ::shutterText,
                    onValue = { onChange(settings.copy(shutterNanos = it?.roundToLong())) },
                )
            } else {
                Note("This lens doesn't let apps set ISO or shutter speed.")
            }

            if (!settings.manualExposure && exposureRange.last > exposureRange.first) {
                Label("Exposure compensation", if (exposureIndex > 0) "+$exposureIndex" else "$exposureIndex")
                Slider(
                    value = exposureIndex.toFloat(),
                    onValueChange = { onExposureIndex(it.roundToInt()) },
                    valueRange = exposureRange.first.toFloat()..exposureRange.last.toFloat(),
                    colors = sliderColors(),
                    modifier = Modifier.testTag("pro_ev"),
                )
            }

            if (capabilities.minFocusDiopters > 0f) {
                val focus = settings.focusDiopters
                Label(
                    "Focus",
                    when {
                        focus == null -> "Auto"
                        focus < 0.05f -> "Infinity"
                        focus >= 1f -> "${(100f / focus).roundToInt()} cm"
                        else -> String.format(Locale.US, "%.1f m", 1f / focus)
                    },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Chip("AUTO", focus == null) { onChange(settings.copy(focusDiopters = null)) }
                    Slider(
                        value = focus ?: 0f,
                        onValueChange = { onChange(settings.copy(focusDiopters = it)) },
                        valueRange = 0f..capabilities.minFocusDiopters,
                        colors = sliderColors(),
                        modifier = Modifier.weight(1f).padding(start = 8.dp).testTag("pro_focus"),
                    )
                }
            } else {
                Note("This lens has fixed focus.")
            }

            if (capabilities.whiteBalanceModes.size > 1) {
                Label("White balance", whiteBalanceName(settings.whiteBalanceMode ?: CameraMetadata.CONTROL_AWB_MODE_AUTO))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    capabilities.whiteBalanceModes.forEach { mode ->
                        val auto = mode == CameraMetadata.CONTROL_AWB_MODE_AUTO
                        Chip(
                            whiteBalanceName(mode),
                            if (auto) settings.whiteBalanceMode == null else settings.whiteBalanceMode == mode,
                        ) { onChange(settings.copy(whiteBalanceMode = if (auto) null else mode)) }
                    }
                }
            }
        }
    }
}

/** A slider on a logarithmic scale with its own AUTO chip. */
@Composable
private fun LogControl(
    title: String,
    value: Double?,
    min: Double,
    max: Double,
    text: (Double) -> String,
    onValue: (Double?) -> Unit,
) {
    if (min <= 0.0 || max <= min) return
    Label(title, value?.let { text(it.coerceIn(min, max)) } ?: "Auto")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Chip("AUTO", value == null) { onValue(null) }
        val position = value?.let { (ln(it.coerceIn(min, max) / min) / ln(max / min)).toFloat() } ?: 0.5f
        Slider(
            value = position,
            onValueChange = { onValue(min * exp(ln(max / min) * it)) },
            colors = sliderColors(),
            modifier = Modifier.weight(1f).padding(start = 8.dp).testTag("pro_${title.lowercase()}"),
        )
    }
}

@Composable
private fun sliderColors() = SliderDefaults.colors(thumbColor = LumaGoldBright, activeTrackColor = LumaGold)

@Composable
private fun Label(title: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = SilverText, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.labelMedium, color = LumaGoldBright)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = SilverText, modifier = Modifier.padding(vertical = 6.dp))
}

@Composable
private fun Action(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = IvoryWhite,
        modifier = Modifier.clickable(onClick = onClick).padding(10.dp),
    )
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, color = if (selected) LumaGoldBright else IvoryWhite) },
    )
}

private fun shutterText(nanos: Double): String {
    val seconds = nanos / 1e9
    return if (seconds >= 0.3) {
        String.format(Locale.US, "%.1f s", seconds)
    } else {
        "1/${(1.0 / seconds).roundToInt()}"
    }
}

private fun whiteBalanceName(mode: Int) = when (mode) {
    CameraMetadata.CONTROL_AWB_MODE_AUTO -> "Auto"
    CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT -> "Incandescent"
    CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT -> "Fluorescent"
    CameraMetadata.CONTROL_AWB_MODE_WARM_FLUORESCENT -> "Warm fluorescent"
    CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT -> "Daylight"
    CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT -> "Cloudy"
    CameraMetadata.CONTROL_AWB_MODE_TWILIGHT -> "Twilight"
    CameraMetadata.CONTROL_AWB_MODE_SHADE -> "Shade"
    else -> "Mode $mode"
}
