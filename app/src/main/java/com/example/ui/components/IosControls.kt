package com.example.ui.components

import androidx.compose.ui.draw.alpha
import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.SilverText
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Clear glass: a faint white body with light catching the top left and bottom right edges. */
fun Modifier.iosGlass(shape: Shape = RoundedCornerShape(22.dp), strength: Float = 1f): Modifier = this
    .clip(shape)
    .background(
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.15f * strength), Color.White.copy(alpha = 0.07f * strength)),
        ),
    )
    .border(
        width = 0.8.dp,
        brush = Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.50f),
                Color.White.copy(alpha = 0.06f),
                Color.White.copy(alpha = 0.04f),
                Color.White.copy(alpha = 0.26f),
            ),
        ),
        shape = shape,
    )

/** A tap that answers with a springy squeeze instead of a ripple. */
fun Modifier.bouncyClick(
    enabled: Boolean = true,
    role: Role = Role.Button,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.92f else 1f,
        spring(dampingRatio = 0.5f, stiffness = 500f),
        label = "press",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.clickable(source, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/**
 * An iOS slider: a slim track and a white capsule that swells into clear glass while held.
 * The fill grows from [origin], so a value centred on zero fills to either side of the middle.
 */
@Composable
fun IosSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    origin: Float = valueRange.start,
    enabled: Boolean = true,
) {
    val span = valueRange.endInclusive - valueRange.start
    var width by remember { mutableFloatStateOf(1f) }
    var held by remember { mutableStateOf(false) }
    var raw by remember { mutableFloatStateOf(value) }
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValueChange)
    val thumb = with(LocalDensity.current) { 36.dp.toPx() }

    val dragging = rememberDraggableState { delta ->
        val travel = (width - thumb).coerceAtLeast(1f)
        raw = (raw + delta / travel * span).coerceIn(valueRange.start, valueRange.endInclusive)
        change(raw)
    }
    // Glides to a value that is set, and sticks to the finger while dragged
    val glided by animateFloatAsState(value, spring(stiffness = 500f), label = "slider")
    val swell by animateFloatAsState(
        if (held) 1f else 0f,
        spring(dampingRatio = 0.55f, stiffness = 450f),
        label = "swell",
    )
    val accent = LumaGoldBright

    Canvas(
        modifier
            .fillMaxWidth()
            .height(38.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .onSizeChanged { width = it.width.toFloat() }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange)
                setProgress { change(it.coerceIn(valueRange.start, valueRange.endInclusive)); true }
            }
            .draggable(
                state = dragging,
                enabled = enabled,
                orientation = Orientation.Horizontal,
                onDragStarted = {
                    raw = current
                    held = true
                },
                onDragStopped = { held = false },
            ),
    ) {
        val half = thumb / 2f
        val travel = (size.width - thumb).coerceAtLeast(1f)
        fun at(v: Float) = half + ((v - valueRange.start) / span).coerceIn(0f, 1f) * travel
        val middle = size.height / 2f
        val track = 6.dp.toPx()
        val round = CornerRadius(track / 2f)
        drawRoundRect(Color.White.copy(alpha = 0.18f), Offset(0f, middle - track / 2f), Size(size.width, track), round)
        val from = if (origin <= valueRange.start) 0f else at(origin)
        // Read while drawing, so a drag moves the knob at once
        val x = at(if (held) raw else glided)
        drawRoundRect(accent, Offset(min(from, x), middle - track / 2f), Size(abs(x - from), track), round)
        if (origin > valueRange.start) {
            drawCircle(Color.White.copy(alpha = 0.55f), 2.dp.toPx(), Offset(at(origin), middle - 9.dp.toPx()))
        }

        val knob = Size(thumb * (1f + 0.22f * swell), 24.dp.toPx() * (1f + 0.30f * swell))
        val corner = CornerRadius(knob.height / 2f)
        val topLeft = Offset(x - knob.width / 2f, middle - knob.height / 2f)
        drawRoundRect(Color.Black.copy(alpha = 0.22f), topLeft.copy(y = topLeft.y + 2.dp.toPx()), knob, corner)
        drawRoundRect(Color.White.copy(alpha = (1f - 0.82f * swell).coerceIn(0f, 1f)), topLeft, knob, corner)
        drawRoundRect(
            Color.White.copy(alpha = swell.coerceIn(0f, 1f) * 0.85f),
            topLeft,
            knob,
            corner,
            style = androidx.compose.ui.graphics.drawscope.Stroke(1.4.dp.toPx()),
        )
    }
}

/** The iOS switch: a sliding white knob on a capsule that fills with the accent. */
@Composable
fun IosSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val knob: Dp by animateDpAsState(
        if (checked) 22.dp else 2.dp,
        spring(dampingRatio = 0.65f, stiffness = 420f),
        label = "knob",
    )
    val fill by animateColorAsState(
        if (checked) LumaGoldBright else Color.White.copy(alpha = 0.18f),
        label = "switch_fill",
    )
    Box(
        Modifier
            .size(width = 51.dp, height = 31.dp)
            .clip(CircleShape)
            .background(fill)
            .toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
    ) {
        Box(
            Modifier
                .offset(x = knob, y = 2.dp)
                .size(27.dp)
                .shadow(3.dp, CircleShape)
                .background(Color.White, CircleShape),
        )
    }
}

/** A single line of text typed into a glass capsule. */
@Composable
fun IosTextField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = IvoryWhite),
        cursorBrush = SolidColor(LumaGoldBright),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { field ->
            Box(
                Modifier
                    .iosGlass(RoundedCornerShape(16.dp))
                    .height(46.dp)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = SilverText)
                field()
            }
        },
    )
}

/** The iOS spinner of fading spokes. */
@Composable
fun IosSpinner(modifier: Modifier = Modifier) {
    val turn by rememberInfiniteTransition(label = "spinner").animateFloat(
        initialValue = 0f,
        targetValue = 8f,
        animationSpec = infiniteRepeatable(tween(800, easing = LinearEasing)),
        label = "spoke",
    )
    Canvas(modifier.size(34.dp)) {
        val radius = size.minDimension / 2f
        for (i in 0 until 8) {
            val angle = i * Math.PI.toFloat() / 4f
            val age = ((turn.toInt() - i + 8) % 8) / 8f
            val way = Offset(cos(angle), sin(angle))
            drawLine(
                Color.White.copy(alpha = 1f - 0.85f * age),
                center + way * (radius * 0.45f),
                center + way * (radius * 0.92f),
                strokeWidth = radius * 0.17f,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** A tiny, softly blurred copy of [picture]; stretched over the screen it tints the glass above it. */
fun frostedBackdrop(picture: ImageBitmap): ImageBitmap {
    val source = picture.asAndroidBitmap()
    val scale = 64f / maxOf(source.width, source.height)
    val width = (source.width * scale).roundToInt().coerceAtLeast(1)
    val height = (source.height * scale).roundToInt().coerceAtLeast(1)
    val small = Bitmap.createScaledBitmap(source, width, height, true)
    var pixels = IntArray(width * height).also { small.getPixels(it, 0, width, 0, 0, width, height) }
    // Three passes of a box blur, across and then down
    repeat(3) {
        for (across in listOf(true, false)) {
            val from = pixels
            pixels = IntArray(width * height) { index ->
                val x = index % width
                val y = index / width
                var r = 0
                var g = 0
                var b = 0
                for (step in -4..4) {
                    val sx = if (across) (x + step).coerceIn(0, width - 1) else x
                    val sy = if (across) y else (y + step).coerceIn(0, height - 1)
                    val p = from[sy * width + sx]
                    r += p shr 16 and 255
                    g += p shr 8 and 255
                    b += p and 255
                }
                (255 shl 24) or (r / 9 shl 16) or (g / 9 shl 8) or (b / 9)
            }
        }
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}
