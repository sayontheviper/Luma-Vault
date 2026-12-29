package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.camera.ProcessingQueue
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGoldBright
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The Luma Vault mark in motion: a six-blade iris that turns and breathes inside a sweeping ring. */
@Composable
fun LumaMark(size: Dp, modifier: Modifier = Modifier) {
    val motion = rememberInfiniteTransition(label = "mark")
    val turn by motion.animateFloat(
        0f, 360f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "turn",
    )
    val sweep by motion.animateFloat(
        0f, 360f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "sweep",
    )
    // How far the iris is open
    val open by motion.animateFloat(
        0.28f, 0.55f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "open",
    )
    val gold = LumaGoldBright
    Canvas(modifier = modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        val line = radius * 0.08f
        val ring = radius - line
        rotate(sweep) {
            drawArc(
                color = gold,
                startAngle = 0f,
                sweepAngle = 100f,
                useCenter = false,
                topLeft = center - Offset(ring, ring),
                size = Size(ring * 2, ring * 2),
                style = Stroke(line, cap = StrokeCap.Round),
            )
        }
        val outer = radius * 0.72f
        val inner = outer * open
        fun at(distance: Float, degrees: Float): Offset {
            val a = degrees * PI.toFloat() / 180f
            return center + Offset(cos(a) * distance, sin(a) * distance)
        }
        rotate(turn) {
            drawCircle(gold.copy(alpha = 0.45f), outer, style = Stroke(line * 0.6f))
            for (i in 0 until 6) {
                // Each blade runs from the rim to the next corner of the opening
                drawLine(gold, at(outer, i * 60f), at(inner, i * 60f + 75f), line, StrokeCap.Round)
            }
        }
    }
}

/**
 * A photo still being processed: its blurred first look with the mark over it, and the name
 * underneath where there is room. [whole] shows all of the picture rather than filling the box.
 */
@Composable
fun ProcessingPreview(
    job: ProcessingQueue.Job,
    mark: Dp,
    modifier: Modifier = Modifier,
    label: Boolean = false,
    whole: Boolean = false,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        job.preview?.let { preview ->
            val image = remember(preview) { preview.asImageBitmap() }
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = if (whole) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(mark / 4),
        ) {
            LumaMark(mark)
            if (label) {
                Text(
                    text = "Luma Vault processing",
                    style = MaterialTheme.typography.labelMedium,
                    color = IvoryWhite,
                )
            }
        }
    }
}
