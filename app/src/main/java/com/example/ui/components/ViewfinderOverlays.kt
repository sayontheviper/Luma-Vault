package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.example.model.AspectRatioOption
import com.example.model.BokehStyle
import com.example.model.CameraMode
import com.example.model.GridOverlayStyle
import com.example.model.PortraitConfig
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.StatusEmerald
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Computes the centered crop rectangle inside a container of [width] x [height] for the active ratio.
 */
fun computeRatioFrame(width: Float, height: Float, option: AspectRatioOption): Rect {
    if (option == AspectRatioOption.FULL || width <= 1f || height <= 1f) {
        return Rect(0f, 0f, width, height)
    }
    val isPortrait = height >= width
    val targetRatio = if (isPortrait) {
        option.ratioWidth / option.ratioHeight
    } else {
        option.ratioHeight / option.ratioWidth
    }

    val currentRatio = width / height
    return if (currentRatio > targetRatio) {
        val frameW = height * targetRatio
        val left = (width - frameW) / 2f
        Rect(left, 0f, left + frameW, height)
    } else {
        val frameH = width / targetRatio
        val top = (height - frameH) / 2f
        Rect(0f, top, width, top + frameH)
    }
}

/**
 * Draws aspect ratio letterbox mask, subtle framing ticks, full composition guides
 * (3×3 Thirds, 4×4 Grid, Golden Ratio Phi Grid, Fibonacci Golden Spiral, Golden Triangle, Crosshair),
 * electronic horizon level, live Portrait bokeh depth-zone preview, and tap-to-focus optical reticle.
 */
@Composable
fun ViewfinderOverlays(
    aspectRatio: AspectRatioOption,
    gridStyle: GridOverlayStyle,
    guideOrientation: Int,
    showHorizonLevel: Boolean,
    rollAngleDegrees: Float,
    mode: CameraMode,
    portraitConfig: PortraitConfig,
    focusX: Float,
    focusY: Float,
    showFocusReticle: Boolean,
    shutterPulseAlpha: Float,
    modifier: Modifier = Modifier,
) {
    val reticleScale by animateFloatAsState(
        targetValue = if (showFocusReticle) 1f else 1.32f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 360f),
        label = "focus_scale",
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val frame = computeRatioFrame(size.width, size.height, aspectRatio)

        // 1. Dark letterbox mask outside active aspect ratio
        if (aspectRatio != AspectRatioOption.FULL) {
            val outer = Path().apply { addRect(Rect(0f, 0f, size.width, size.height)) }
            val inner = Path().apply { addRect(frame) }
            val mask = Path().apply { op(outer, inner, PathOperation.Difference) }
            drawPath(mask, color = ObsidianBlack.copy(alpha = 0.88f))

            // Hairline corner ticks framing the active ratio
            val tick = 15.dp.toPx()
            val stroke = 1.5.dp.toPx()
            val tickColor = Color.White.copy(alpha = 0.68f)
            // Top-left
            drawLine(tickColor, Offset(frame.left, frame.top), Offset(frame.left + tick, frame.top), stroke)
            drawLine(tickColor, Offset(frame.left, frame.top), Offset(frame.left, frame.top + tick), stroke)
            // Top-right
            drawLine(tickColor, Offset(frame.right - tick, frame.top), Offset(frame.right, frame.top), stroke)
            drawLine(tickColor, Offset(frame.right, frame.top), Offset(frame.right, frame.top + tick), stroke)
            // Bottom-left
            drawLine(tickColor, Offset(frame.left, frame.bottom), Offset(frame.left + tick, frame.bottom), stroke)
            drawLine(tickColor, Offset(frame.left, frame.bottom - tick), Offset(frame.left, frame.bottom), stroke)
            // Bottom-right
            drawLine(tickColor, Offset(frame.right - tick, frame.bottom), Offset(frame.right, frame.bottom), stroke)
            drawLine(tickColor, Offset(frame.right, frame.bottom - tick), Offset(frame.right, frame.bottom), stroke)
        }

        // 2. Composition Guides
        drawCompositionGuide(
            frame = frame,
            style = gridStyle,
            orientation = guideOrientation,
            lineColor = Color.White.copy(alpha = 0.30f),
            accentColor = LumaGoldBright.copy(alpha = 0.68f),
            strokePx = 0.9.dp.toPx(),
            accentStrokePx = 1.4.dp.toPx(),
            dotRadius = 2.6.dp.toPx(),
        )

        // 3. Electronic Horizon Leveler
        if (showHorizonLevel) {
            val isLevel = abs(rollAngleDegrees) < 1.2f
            val levelColor = if (isLevel) StatusEmerald else LumaGold.copy(alpha = 0.65f)
            val cx = frame.center.x
            val cy = frame.center.y
            val refHalf = 48.dp.toPx()
            val gap = 16.dp.toPx()

            drawLine(Color.White.copy(alpha = 0.38f), Offset(cx - refHalf, cy), Offset(cx - gap - 8.dp.toPx(), cy), 1.2.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White.copy(alpha = 0.38f), Offset(cx + gap + 8.dp.toPx(), cy), Offset(cx + refHalf, cy), 1.2.dp.toPx(), StrokeCap.Round)

            rotate(degrees = -rollAngleDegrees.coerceIn(-45f, 45f), pivot = Offset(cx, cy)) {
                drawLine(
                    color = levelColor,
                    start = Offset(cx - gap - 18.dp.toPx(), cy),
                    end = Offset(cx + gap + 18.dp.toPx(), cy),
                    strokeWidth = if (isLevel) 2.dp.toPx() else 1.3.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }

        // 4. Live Portrait Bokeh Depth-Zone Preview Ring
        if (mode == CameraMode.PORTRAIT) {
            val fx = size.width * focusX
            val fy = size.height * focusY
            val baseDim = min(frame.width, frame.height)
            val sharpR = baseDim * portraitConfig.focusZoneRadius * 0.85f

            val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
            drawCircle(
                color = LumaGoldBright.copy(alpha = 0.42f),
                radius = sharpR,
                center = Offset(fx, fy),
                style = Stroke(width = 1.2.dp.toPx(), pathEffect = dash),
            )

            val markerColor = LumaGoldBright.copy(alpha = 0.25f * portraitConfig.highlightBoost + 0.12f)
            for (i in 0 until 4) {
                val angle = Math.toRadians(45.0 + i * 90.0)
                val mx = fx + (cos(angle) * (sharpR + 18.dp.toPx())).toFloat()
                val my = fy + (sin(angle) * (sharpR + 18.dp.toPx())).toFloat()
                when (portraitConfig.bokehStyle) {
                    BokehStyle.ANAMORPHIC -> drawOval(
                        color = markerColor,
                        topLeft = Offset(mx - 7.dp.toPx(), my - 3.dp.toPx()),
                        size = Size(14.dp.toPx(), 6.dp.toPx()),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                    BokehStyle.HEXAGON -> {
                        val hex = Path()
                        for (s in 0..5) {
                            val a = Math.toRadians(s * 60.0)
                            val px = mx + (cos(a) * 5.dp.toPx()).toFloat()
                            val py = my + (sin(a) * 5.dp.toPx()).toFloat()
                            if (s == 0) hex.moveTo(px, py) else hex.lineTo(px, py)
                        }
                        hex.close()
                        drawPath(hex, color = markerColor, style = Stroke(width = 1.dp.toPx()))
                    }
                    else -> drawCircle(
                        color = markerColor,
                        radius = 4.5.dp.toPx(),
                        center = Offset(mx, my),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
            }
        }

        // 5. Tap-to-Focus Optical Reticle
        if (showFocusReticle) {
            val fx = size.width * focusX
            val fy = size.height * focusY
            val r = 28.dp.toPx() * reticleScale
            drawCircle(
                color = LumaGoldBright,
                radius = r,
                center = Offset(fx, fy),
                style = Stroke(width = 1.6.dp.toPx()),
            )
            val t = 6.dp.toPx()
            drawLine(LumaGoldBright, Offset(fx - r, fy), Offset(fx - r + t, fy), 1.6.dp.toPx())
            drawLine(LumaGoldBright, Offset(fx + r - t, fy), Offset(fx + r, fy), 1.6.dp.toPx())
            drawLine(LumaGoldBright, Offset(fx, fy - r), Offset(fx, fy - r + t), 1.6.dp.toPx())
            drawLine(LumaGoldBright, Offset(fx, fy + r - t), Offset(fx, fy + r), 1.6.dp.toPx())
            drawCircle(color = LumaGoldBright, radius = 2.5.dp.toPx(), center = Offset(fx, fy))
        }

        // 6. Subtle Shutter Capture Blink Feedback
        if (shutterPulseAlpha > 0.01f) {
            drawRect(color = ObsidianBlack.copy(alpha = shutterPulseAlpha * 0.78f))
        }
    }
}

/**
 * Shared vector renderer used both on the live camera viewfinder and inside mini preview cards
 * in the Framing & Composition Guide panel.
 */
fun DrawScope.drawCompositionGuide(
    frame: Rect,
    style: GridOverlayStyle,
    orientation: Int,
    lineColor: Color,
    accentColor: Color,
    strokePx: Float,
    accentStrokePx: Float,
    dotRadius: Float,
) {
    when (style) {
        GridOverlayStyle.OFF -> Unit

        GridOverlayStyle.THIRDS -> {
            for (i in 1..2) {
                val vx = frame.left + frame.width * i / 3f
                val hy = frame.top + frame.height * i / 3f
                drawLine(lineColor, Offset(vx, frame.top), Offset(vx, frame.bottom), strokePx)
                drawLine(lineColor, Offset(frame.left, hy), Offset(frame.right, hy), strokePx)
            }
            if (dotRadius > 0f) {
                for (ix in 1..2) {
                    for (iy in 1..2) {
                        drawCircle(
                            color = accentColor,
                            radius = dotRadius,
                            center = Offset(
                                frame.left + frame.width * ix / 3f,
                                frame.top + frame.height * iy / 3f,
                            ),
                        )
                    }
                }
            }
        }

        GridOverlayStyle.FOUR_BY_FOUR -> {
            for (i in 1..3) {
                val vx = frame.left + frame.width * i / 4f
                val hy = frame.top + frame.height * i / 4f
                val isCenter = i == 2
                drawLine(
                    color = if (isCenter) lineColor.copy(alpha = lineColor.alpha * 1.3f) else lineColor,
                    start = Offset(vx, frame.top),
                    end = Offset(vx, frame.bottom),
                    strokeWidth = strokePx,
                )
                drawLine(
                    color = if (isCenter) lineColor.copy(alpha = lineColor.alpha * 1.3f) else lineColor,
                    start = Offset(frame.left, hy),
                    end = Offset(frame.right, hy),
                    strokeWidth = strokePx,
                )
            }
        }

        GridOverlayStyle.GOLDEN -> {
            val phi1 = 0.382f
            val phi2 = 0.618f
            val xs = listOf(frame.left + frame.width * phi1, frame.left + frame.width * phi2)
            val ys = listOf(frame.top + frame.height * phi1, frame.top + frame.height * phi2)
            xs.forEach { x ->
                drawLine(accentColor.copy(alpha = 0.50f), Offset(x, frame.top), Offset(x, frame.bottom), strokePx)
            }
            ys.forEach { y ->
                drawLine(accentColor.copy(alpha = 0.50f), Offset(frame.left, y), Offset(frame.right, y), strokePx)
            }
            if (dotRadius > 0f) {
                xs.forEach { x ->
                    ys.forEach { y ->
                        drawCircle(accentColor, radius = dotRadius * 1.1f, center = Offset(x, y))
                    }
                }
            }
        }

        GridOverlayStyle.SPIRAL -> {
            val flipX = orientation == 2 || orientation == 3
            val flipY = orientation == 1 || orientation == 2
            withTransform({
                scale(
                    scaleX = if (flipX) -1f else 1f,
                    scaleY = if (flipY) -1f else 1f,
                    pivot = frame.center,
                )
            }) {
                drawGoldenSpiral(
                    frame = frame,
                    subdivisionColor = lineColor.copy(alpha = lineColor.alpha * 0.72f),
                    spiralColor = accentColor,
                    subStroke = strokePx * 0.85f,
                    spiralStroke = accentStrokePx,
                )
            }
        }

        GridOverlayStyle.TRIANGLE -> {
            val mirror = orientation % 2 == 1
            withTransform({
                if (mirror) {
                    scale(scaleX = -1f, scaleY = 1f, pivot = frame.center)
                }
            }) {
                val p1 = Offset(frame.left, frame.bottom)
                val p2 = Offset(frame.right, frame.top)
                drawLine(accentColor.copy(alpha = 0.7f), p1, p2, accentStrokePx)

                // Perpendicular drop lines from top-left and bottom-right onto diagonal
                val dx = p2.x - p1.x
                val dy = p2.y - p1.y
                val lenSq = dx * dx + dy * dy
                if (lenSq > 1f) {
                    listOf(Offset(frame.left, frame.top), Offset(frame.right, frame.bottom)).forEach { corner ->
                        val t = ((corner.x - p1.x) * dx + (corner.y - p1.y) * dy) / lenSq
                        val foot = Offset(p1.x + t * dx, p1.y + t * dy)
                        drawLine(lineColor.copy(alpha = 0.85f), corner, foot, strokePx)
                        if (dotRadius > 0f) {
                            drawCircle(accentColor, radius = dotRadius * 1.15f, center = foot)
                        }
                    }
                }
            }
        }

        GridOverlayStyle.CROSSHAIR -> {
            val cx = frame.center.x
            val cy = frame.center.y
            val arm = min(frame.width, frame.height) * 0.14f
            drawLine(accentColor.copy(alpha = 0.75f), Offset(cx - arm, cy), Offset(cx + arm, cy), accentStrokePx)
            drawLine(accentColor.copy(alpha = 0.75f), Offset(cx, cy - arm), Offset(cx, cy + arm), accentStrokePx)
            drawCircle(
                color = lineColor.copy(alpha = 0.7f),
                radius = arm * 0.35f,
                center = Offset(cx, cy),
                style = Stroke(width = strokePx),
            )
            // Subtle midpoint ticks along frame edges
            val tick = min(frame.width, frame.height) * 0.035f
            drawLine(lineColor, Offset(cx, frame.top), Offset(cx, frame.top + tick), strokePx)
            drawLine(lineColor, Offset(cx, frame.bottom - tick), Offset(cx, frame.bottom), strokePx)
            drawLine(lineColor, Offset(frame.left, cy), Offset(frame.left + tick, cy), strokePx)
            drawLine(lineColor, Offset(frame.right - tick, cy), Offset(frame.right, cy), strokePx)
        }
    }
}

/**
 * Draws a mathematically continuous Fibonacci/Golden Ratio spiral with nested phi subdivisions
 * where every quarter-arc meets seamlessly end-to-end around the focal eye.
 */
private fun DrawScope.drawGoldenSpiral(
    frame: Rect,
    subdivisionColor: Color,
    spiralColor: Color,
    subStroke: Float,
    spiralStroke: Float,
) {
    val invPhi = 0.6180339887f
    var left = frame.left
    var top = frame.top
    var right = frame.right
    var bottom = frame.bottom
    var dir = 0

    for (i in 0 until 7) {
        val w = right - left
        val h = bottom - top
        if (w < 2f || h < 2f) break

        when (dir % 4) {
            0 -> {
                // Carve left section -> arc from (left, bottom) to (left + dw, top)
                val dw = w * invPhi
                val splitX = left + dw
                drawLine(subdivisionColor, Offset(splitX, top), Offset(splitX, bottom), subStroke)
                drawArc(
                    color = spiralColor,
                    startAngle = 180f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(left, top),
                    size = Size(dw * 2f, h * 2f),
                    style = Stroke(width = spiralStroke, cap = StrokeCap.Round),
                )
                left = splitX
            }
            1 -> {
                // Carve top section -> arc from (left, top) to (right, top + dh)
                val dh = h * invPhi
                val splitY = top + dh
                drawLine(subdivisionColor, Offset(left, splitY), Offset(right, splitY), subStroke)
                drawArc(
                    color = spiralColor,
                    startAngle = 270f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(left - w, top),
                    size = Size(w * 2f, dh * 2f),
                    style = Stroke(width = spiralStroke, cap = StrokeCap.Round),
                )
                top = splitY
            }
            2 -> {
                // Carve right section -> arc from (right, top) to (right - dw, bottom)
                val dw = w * invPhi
                val splitX = right - dw
                drawLine(subdivisionColor, Offset(splitX, top), Offset(splitX, bottom), subStroke)
                drawArc(
                    color = spiralColor,
                    startAngle = 0f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(right - dw * 2f, top - h),
                    size = Size(dw * 2f, h * 2f),
                    style = Stroke(width = spiralStroke, cap = StrokeCap.Round),
                )
                right = splitX
            }
            3 -> {
                // Carve bottom section -> arc from (right, bottom) to (left, bottom - dh)
                val dh = h * invPhi
                val splitY = bottom - dh
                drawLine(subdivisionColor, Offset(left, splitY), Offset(right, splitY), subStroke)
                drawArc(
                    color = spiralColor,
                    startAngle = 90f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(left, bottom - dh * 2f),
                    size = Size(w * 2f, dh * 2f),
                    style = Stroke(width = spiralStroke, cap = StrokeCap.Round),
                )
                bottom = splitY
            }
        }
        dir++
    }
}
