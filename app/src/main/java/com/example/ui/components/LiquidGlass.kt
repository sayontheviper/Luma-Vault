package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.GlassBorderSubtle
import com.example.ui.theme.GlassHighlightMid
import com.example.ui.theme.GlassHighlightTop
import com.example.ui.theme.GlassRimActive
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianGlass
import com.example.ui.theme.ObsidianGlassDense
import kotlin.math.cos
import kotlin.math.sin

/**
 * Clean translucent liquid glass surface with vertical frosted sheen and specular top-edge border.
 */
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(24.dp),
    dense: Boolean = false,
    active: Boolean = false,
    tintColor: Color? = null,
): Modifier {
    val fillTop = tintColor?.copy(alpha = if (dense) 0.72f else 0.42f)
        ?: if (dense) Color(0xD417171F) else Color(0x8E191922)
    val fillBottom = tintColor?.copy(alpha = if (dense) 0.85f else 0.56f)
        ?: if (dense) Color(0xE00E0E13) else Color(0xA60E0E13)

    val borderBrush = if (active) {
        Brush.verticalGradient(
            listOf(LumaGoldBright, GlassRimActive, LumaGold.copy(alpha = 0.45f))
        )
    } else {
        Brush.verticalGradient(
            listOf(GlassHighlightTop, GlassHighlightMid, GlassBorderSubtle)
        )
    }

    return this
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(listOf(fillTop, fillBottom)),
            shape = shape,
        )
        .drawBehind { glassSheen(0.08f) }
        .border(
            width = if (active) 1.2.dp else 0.85.dp,
            brush = borderBrush,
            shape = shape,
        )
}

/**
 * Subtle corner sheen card background for sheets and hardware diagnostic panels.
 */
fun Modifier.liquidGlassSheet(
    cornerRadius: Dp = 28.dp,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .background(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xD81B1B24),
                    ObsidianGlassDense,
                    Color(0xE80C0C10),
                ),
            ),
            shape = shape,
        )
        .drawBehind { glassSheen(0.05f) }
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(
                    GlassHighlightTop.copy(alpha = 0.45f),
                    GlassHighlightMid,
                    Color(0x14FFFFFF),
                )
            ),
            shape = shape,
        )
}

/**
 * Signature Luma Vault Iris Shutter Button directly echoing the attached 8-blade aperture logo.
 */
@Composable
fun LumaIrisShutterButton(
    isCapturing: Boolean,
    isLightingActive: Boolean,
    is25MpActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed || isCapturing) 0.91f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 450f),
        label = "shutter_scale",
    )
    val irisRotation by animateFloatAsState(
        targetValue = if (isCapturing) 45f else 0f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 260f),
        label = "iris_rot",
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(84.dp)
            .scale(scale)
            .testTag("shutter_button")
            .semantics { contentDescription = "Capture Photo" }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = LumaGoldBright),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Canvas(modifier = Modifier.size(84.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerR = size.minDimension / 2f - 2.dp.toPx()

            // Translucent glass halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x45121218), ObsidianGlass),
                    center = center,
                    radius = outerR,
                ),
                radius = outerR,
                center = center,
            )

            // Outer precision dial ticks (inspired by LumaVault emblem)
            val tickCount = 36
            for (i in 0 until tickCount) {
                val angleRad = Math.toRadians(i * (360.0 / tickCount))
                val isMajor = i % 9 == 0
                val innerTick = outerR - if (isMajor) 5.5.dp.toPx() else 3.2.dp.toPx()
                val start = Offset(
                    center.x + (cos(angleRad) * innerTick).toFloat(),
                    center.y + (sin(angleRad) * innerTick).toFloat(),
                )
                val end = Offset(
                    center.x + (cos(angleRad) * (outerR - 0.8.dp.toPx())).toFloat(),
                    center.y + (sin(angleRad) * (outerR - 0.8.dp.toPx())).toFloat(),
                )
                drawLine(
                    color = if (i == 27) LumaGold else Color.White.copy(alpha = if (isMajor) 0.72f else 0.28f),
                    start = start,
                    end = end,
                    strokeWidth = if (isMajor) 1.6.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // Gold or Ivory bezel ring
            val ringColor = when {
                isLightingActive -> LumaGoldBright
                is25MpActive -> LumaGold
                else -> IvoryWhite
            }
            drawCircle(
                color = ringColor,
                radius = outerR - 6.5.dp.toPx(),
                center = center,
                style = Stroke(width = 2.6.dp.toPx()),
            )

            // Crisp shutter disc core
            val coreR = outerR - 11.dp.toPx()
            drawCircle(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFAFAFC), Color(0xFFE3E3EA)),
                    startY = center.y - coreR,
                    endY = center.y + coreR,
                ),
                radius = coreR,
                center = center,
            )

            // Subtle engraved 8-blade iris mark inside shutter center
            rotate(degrees = irisRotation, pivot = center) {
                val irisOuter = coreR * 0.52f
                val irisInner = coreR * 0.24f
                for (b in 0 until 8) {
                    val a1 = Math.toRadians(b * 45.0)
                    val a2 = Math.toRadians(b * 45.0 + 36.0)
                    val p = Path().apply {
                        moveTo(
                            center.x + (cos(a1) * irisInner).toFloat(),
                            center.y + (sin(a1) * irisInner).toFloat(),
                        )
                        lineTo(
                            center.x + (cos(a1 + 0.35) * irisOuter).toFloat(),
                            center.y + (sin(a1 + 0.35) * irisOuter).toFloat(),
                        )
                        lineTo(
                            center.x + (cos(a2) * irisOuter * 0.85f).toFloat(),
                            center.y + (sin(a2) * irisOuter * 0.85f).toFloat(),
                        )
                        close()
                    }
                    drawPath(p, color = ObsidianBlack.copy(alpha = 0.14f))
                }
                drawCircle(
                    color = if (isLightingActive || is25MpActive) LumaGold.copy(alpha = 0.65f) else ObsidianBlack.copy(alpha = 0.22f),
                    radius = irisInner * 0.88f,
                    center = center,
                    style = Stroke(width = 1.4.dp.toPx()),
                )
            }
        }
    }
}

/**
 * Small crisp hairline divider inside glass sheets.
 */
fun Modifier.glassDivider(color: Color = GlassBorderSubtle): Modifier = drawBehind {
    drawRoundRect(
        color = color,
        topLeft = Offset(0f, size.height - 1.dp.toPx()),
        size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()),
        cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
    )
}
