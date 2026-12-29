package com.example.ui.components

import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import android.hardware.camera2.CameraMetadata
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.example.model.CameraUiState
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.LumaGoldSoft
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SilverText
import com.example.viewmodel.CameraViewModel
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class ProControl(val title: String) {
    ISO("ISO"), SHUTTER("SHUTTER"), EV("EV"), FOCUS("FOCUS"), WB("WB")
}

/** One manual control as a list of positions on the dial. */
private class DialModel(val labels: List<String>, val selected: Int, val select: (Int) -> Unit)

private val ISO_STOPS = listOf(
    50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600,
    2000, 2500, 3200, 4000, 5000, 6400, 8000, 10000, 12800, 16000, 20000, 25600,
)

private val SHUTTER_STOPS = listOf(
    8000, 4000, 2000, 1000, 500, 250, 125, 60, 30, 15, 8, 4, 2,
).map { 1_000_000_000L / it } + listOf(1L, 2L, 4L, 8L, 15L, 30L).map { it * 1_000_000_000L }

/** The Pro screen: the viewfinder shows through, with a half-circle dial for manual control. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProScreen(uiState: CameraUiState, viewModel: CameraViewModel, modifier: Modifier = Modifier) {
    val caps = uiState.proCapabilities
    val settings = uiState.pro
    val available = buildList {
        if (caps.manualExposure) { add(ProControl.ISO); add(ProControl.SHUTTER) }
        if (uiState.exposureRangeMax > uiState.exposureRangeMin) add(ProControl.EV)
        if (caps.minFocusDiopters > 0f) add(ProControl.FOCUS)
        if (caps.whiteBalanceModes.size > 1) add(ProControl.WB)
    }
    var chosen by remember { mutableStateOf(ProControl.ISO) }
    val control = if (chosen in available) chosen else available.firstOrNull()

    fun dial(c: ProControl): DialModel = when (c) {
        ProControl.ISO -> {
            val range = caps.iso!!
            val stops = (ISO_STOPS.filter { it in range } + range.first + range.last).distinct().sorted()
            DialModel(
                listOf("AUTO") + stops.map { "$it" },
                settings.iso?.let { v -> 1 + stops.indices.minBy { abs(stops[it] - v) } } ?: 0,
            ) { i -> viewModel.setProSettings(settings.copy(iso = if (i == 0) null else stops[i - 1])) }
        }
        ProControl.SHUTTER -> {
            val range = caps.shutterNanos!!
            val stops = SHUTTER_STOPS.filter { it in range }.ifEmpty { listOf(range.first, range.last) }
            DialModel(
                listOf("AUTO") + stops.map(::shutterText),
                settings.shutterNanos?.let { v ->
                    1 + stops.indices.minBy { abs(ln(stops[it].toDouble() / v)) }
                } ?: 0,
            ) { i -> viewModel.setProSettings(settings.copy(shutterNanos = if (i == 0) null else stops[i - 1])) }
        }
        ProControl.EV -> {
            val min = uiState.exposureRangeMin
            DialModel(
                (min..uiState.exposureRangeMax).map { if (it > 0) "+$it" else "$it" },
                uiState.exposureCompensationIndex - min,
            ) { i -> viewModel.setExposureCompensation(min + i) }
        }
        ProControl.FOCUS -> {
            val steps = 40
            val stops = (0..steps).map { caps.minFocusDiopters * it / steps }
            DialModel(
                listOf("AUTO") + stops.map(::focusText),
                settings.focusDiopters?.let { v -> 1 + stops.indices.minBy { abs(stops[it] - v) } } ?: 0,
            ) { i -> viewModel.setProSettings(settings.copy(focusDiopters = if (i == 0) null else stops[i - 1])) }
        }
        ProControl.WB -> {
            val modes = caps.whiteBalanceModes.filter { it != CameraMetadata.CONTROL_AWB_MODE_AUTO }
            DialModel(
                listOf("AUTO") + modes.map(::whiteBalanceName),
                settings.whiteBalanceMode?.let { modes.indexOf(it) + 1 } ?: 0,
            ) { i -> viewModel.setProSettings(settings.copy(whiteBalanceMode = if (i == 0) null else modes[i - 1])) }
        }
    }

    Column(
        modifier = modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().background(ObsidianBlack.copy(alpha = 0.55f)).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Action("✕  CLOSE", "pro_close", viewModel::exitProMode)
            Text(
                "PRO",
                style = MaterialTheme.typography.titleMedium,
                color = LumaGoldBright,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            Action("ALL AUTO", "pro_reset") {
                viewModel.setProSettings(com.example.model.ProSettings())
                viewModel.setExposureCompensation(0)
                viewModel.dialTick()
            }
        }

        val notice = uiState.exposingSeconds?.let {
            "Hold still · ${String.format(Locale.US, "%.1f", it)} s exposure"
        } ?: uiState.statusMessage ?: if (!caps.manualExposure) {
            "This lens doesn't let apps set ISO or shutter speed"
        } else null
        if (notice != null) {
            Text(
                notice,
                style = MaterialTheme.typography.labelMedium,
                color = LumaGoldBright,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .turnsWithRoom()
                    .background(ObsidianBlack.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }

        Spacer(Modifier.weight(1f))

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            uiState.activeLensesForFacing.forEach { lens ->
                val chosenLens = uiState.activeLens?.displayLabel == lens.displayLabel
                Pill(if (chosenLens) "${uiState.focalEquivalent}mm" else lens.displayLabel, chosenLens) {
                    viewModel.selectLens(lens)
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().background(ObsidianBlack.copy(alpha = 0.72f)).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Tap a control, or slide across them to move to the next
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .swipeToStep(repeat = true) { step ->
                        available.getOrNull(available.indexOf(control) + step)?.let {
                            chosen = it
                            viewModel.dialTick()
                        }
                    }
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                available.forEach { c ->
                    // Compensation has no effect once ISO or shutter is set by hand
                    val off = c == ProControl.EV && settings.manualExposure
                    val value = if (off) "—" else dial(c).let { it.labels.getOrElse(it.selected) { "" } }
                    Pill("${c.title}  $value", c == control) {
                        chosen = c
                        viewModel.dialTick()
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                val height = maxWidth / 2 + 8.dp
                if (control != null && !(control == ProControl.EV && settings.manualExposure)) {
                    ArcDial(dial(control), viewModel::dialTick, Modifier.fillMaxWidth().height(height))
                } else {
                    Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
                        if (control == ProControl.EV) {
                            Text("Set ISO and shutter to AUTO to use EV", color = SilverText)
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .size(72.dp)
                        .border(3.dp, IvoryWhite, CircleShape)
                        .padding(7.dp)
                        .clip(CircleShape)
                        .background(if (uiState.isCapturing) LumaGoldBright else IvoryWhite)
                        .clickable(enabled = !uiState.isCapturing, onClick = viewModel::capturePhoto)
                        .testTag("pro_shutter"),
                )
            }
        }
    }
}

/** Half-circle dial: drag sideways to turn it, or tap either side to step once. */
@Composable
private fun ArcDial(model: DialModel, onTick: () -> Unit, modifier: Modifier) {
    val current by rememberUpdatedState(model)
    val tick by rememberUpdatedState(onTick)
    val measurer = rememberTextMeasurer()
    val turn = LocalPhoneTurn.current
    val labelStyle = MaterialTheme.typography.labelSmall
    val valueStyle = MaterialTheme.typography.titleLarge
    // The dial glides between stops instead of jumping
    val position by animateFloatAsState(
        model.selected.toFloat(), spring(stiffness = Spring.StiffnessMediumLow), label = "dial",
    )

    fun move(to: Int) {
        val index = to.coerceIn(0, current.labels.lastIndex)
        if (index != current.selected) {
            current.select(index)
            tick()
        }
    }

    Canvas(
        modifier = modifier
            .testTag("pro_dial")
            .pointerInput(Unit) {
                var start = 0
                var travelled = 0f
                detectDragGestures(
                    onDragStart = { start = current.selected; travelled = 0f },
                ) { change, amount ->
                    change.consume()
                    travelled += amount.x
                    move(start - (travelled / 22.dp.toPx()).roundToInt())
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { move(current.selected + if (it.x > size.width / 2) 1 else -1) }
            },
    ) {
        val radius = size.width / 2f - 18.dp.toPx()
        val center = Offset(size.width / 2f, size.height - 4.dp.toPx())
        drawArc(
            color = Color.White.copy(alpha = 0.25f),
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2, radius * 2),
            style = Stroke(1.5.dp.toPx()),
        )

        fun point(degrees: Float, r: Float): Offset {
            val a = Math.toRadians(degrees.toDouble())
            return Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat())
        }

        val spacing = 9f
        // Name about every third stop so that neighbouring words don't collide
        model.labels.forEachIndexed { i, label ->
            val offset = i - model.selected
            val degrees = -90f + (i - position) * spacing
            if (degrees < -180f || degrees > 0f) return@forEachIndexed
            val on = offset == 0
            drawLine(
                color = if (on) LumaGoldBright else IvoryWhite.copy(alpha = 0.7f),
                start = point(degrees, radius - if (on) 16.dp.toPx() else 8.dp.toPx()),
                end = point(degrees, radius),
                strokeWidth = if (on) 3.dp.toPx() else 1.dp.toPx(),
            )
            if (!on && offset % 3 == 0) {
                val text = measurer.measure(label, labelStyle.copy(color = SilverText))
                val at = point(degrees, radius - 24.dp.toPx())
                rotate(turn.value, at) {
                    drawText(text, topLeft = Offset(at.x - text.size.width / 2f, at.y - text.size.height / 2f))
                }
            }
        }

        val value = measurer.measure(
            model.labels.getOrElse(model.selected) { "" },
            valueStyle.copy(color = LumaGoldBright),
        )
        val middle = Offset(center.x, center.y - radius * 0.62f + value.size.height / 2f)
        rotate(turn.value, middle) {
            drawText(value, topLeft = Offset(middle.x - value.size.width / 2f, middle.y - value.size.height / 2f))
        }
    }
}

@Composable
private fun Pill(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) LumaGoldBright else IvoryWhite,
        maxLines = 1,
        modifier = Modifier
            .turnsWithRoom()
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) LumaGoldSoft else ObsidianBlack.copy(alpha = 0.55f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

@Composable
private fun Action(label: String, tag: String, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = IvoryWhite,
        modifier = Modifier.turnsWithRoom().clickable(onClick = onClick).padding(12.dp).testTag(tag),
    )
}

private fun shutterText(nanos: Long): String {
    val seconds = nanos / 1e9
    return if (seconds >= 1.0) "${seconds.roundToInt()} s" else "1/${(1.0 / seconds).roundToInt()}"
}

private fun focusText(diopters: Float) = when {
    diopters < 0.05f -> "∞"
    diopters >= 1f -> "${(100f / diopters).roundToInt()} cm"
    else -> String.format(Locale.US, "%.1f m", 1f / diopters)
}

private fun whiteBalanceName(mode: Int) = when (mode) {
    CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT -> "Tungsten"
    CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT -> "Fluoro"
    CameraMetadata.CONTROL_AWB_MODE_WARM_FLUORESCENT -> "Warm fluoro"
    CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT -> "Daylight"
    CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT -> "Cloudy"
    CameraMetadata.CONTROL_AWB_MODE_TWILIGHT -> "Twilight"
    CameraMetadata.CONTROL_AWB_MODE_SHADE -> "Shade"
    else -> "Mode $mode"
}
