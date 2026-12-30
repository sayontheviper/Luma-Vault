package com.example.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.ui.graphics.StrokeCap
import com.example.ui.components.GlassLabel
import com.example.ui.components.GlassPill
import com.example.ui.components.GlassStrip
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.CropBox
import com.example.model.Geometry
import com.example.ui.theme.SilverText
import kotlin.math.abs
import kotlin.math.min

/** Crop shapes; a null ratio is free, 0 the photo's own. Ratios are width over height. */
internal val CROP_SHAPES: List<Pair<String, Float?>> = listOf(
    "Free" to null, "Original" to 0f, "1:1" to 1f, "4:5" to 0.8f, "3:4" to 0.75f,
    "4:3" to 4f / 3f, "9:16" to 9f / 16f, "16:9" to 16f / 9f,
)

/** The shape in fractions of a [width] by [height] picture, which is what [CropBox] works in. */
internal fun cropRatio(shape: Float?, width: Int, height: Int): Float? = when {
    shape == null -> null
    shape == 0f -> 1f
    else -> shape * height / width
}

/** Rotate, flip and the crop shapes. */
@Composable
internal fun CropControls(
    geometry: Geometry,
    shape: Float?,
    onGeometry: (Geometry) -> Unit,
    onShape: (Float?) -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassPill(
            "Rotate",
            { onShape(null); onGeometry(geometry.rotated()) },
            Modifier.testTag("edit_rotate"),
            icon = Icons.Rounded.Rotate90DegreesCw,
        )
        GlassPill("Flip ↔", { onGeometry(geometry.flippedAcross()) }, icon = Icons.Rounded.Flip)
        GlassPill("Flip ↕", { onGeometry(geometry.flippedUpDown()) })
    }
    GlassStrip(
        items = CROP_SHAPES,
        selected = CROP_SHAPES.firstOrNull { it.second == shape },
        onSelect = { onShape(it.second) },
    ) { (label, _), chosen -> GlassLabel(label, chosen) }
    Text("Drag a corner to size the box, or drag inside it to move it.", color = SilverText)
}

/**
 * The crop box over a [pictureWidth] by [pictureHeight] picture that is fitted into the middle
 * of this space.
 */
@Composable
internal fun CropOverlay(
    box: CropBox,
    ratio: Float?,
    pictureWidth: Int,
    pictureHeight: Int,
    onChange: (CropBox) -> Unit,
) {
    val current by rememberUpdatedState(box)
    val change by rememberUpdatedState(onChange)
    val kept by rememberUpdatedState(ratio)
    var corner by remember { mutableStateOf<Pair<Boolean, Boolean>?>(null) }

    Canvas(
        Modifier
            .fillMaxSize()
            .testTag("crop_overlay")
            .pointerInput(pictureWidth, pictureHeight) {
                val fit = min(size.width / pictureWidth.toFloat(), size.height / pictureHeight.toFloat())
                val shownWidth = pictureWidth * fit
                val shownHeight = pictureHeight * fit
                val left = (size.width - shownWidth) / 2f
                val top = (size.height - shownHeight) / 2f
                val near = 36.dp.toPx()
                detectDragGestures(
                    onDragStart = { at ->
                        val x = (at.x - left) / shownWidth
                        val y = (at.y - top) / shownHeight
                        val onLeft = abs(x - current.left) * shownWidth < near
                        val onRight = abs(x - current.right) * shownWidth < near
                        val onTop = abs(y - current.top) * shownHeight < near
                        val onBottom = abs(y - current.bottom) * shownHeight < near
                        corner = if ((onLeft || onRight) && (onTop || onBottom)) onLeft to onTop else null
                    },
                ) { event, amount ->
                    event.consume()
                    val dx = amount.x / shownWidth
                    val dy = amount.y / shownHeight
                    val held = corner
                    change(
                        if (held == null) current.moved(dx, dy)
                        else current.dragged(held.first, held.second, dx, dy, kept)
                    )
                }
            },
    ) {
        val fit = min(size.width / pictureWidth, size.height / pictureHeight)
        val shown = Size(pictureWidth * fit, pictureHeight * fit)
        val origin = Offset((size.width - shown.width) / 2f, (size.height - shown.height) / 2f)
        val from = Offset(origin.x + box.left * shown.width, origin.y + box.top * shown.height)
        val to = Offset(origin.x + box.right * shown.width, origin.y + box.bottom * shown.height)
        val shade = Color.Black.copy(alpha = 0.6f)
        drawRect(shade, origin, Size(shown.width, from.y - origin.y))
        drawRect(shade, Offset(origin.x, to.y), Size(shown.width, origin.y + shown.height - to.y))
        drawRect(shade, Offset(origin.x, from.y), Size(from.x - origin.x, to.y - from.y))
        drawRect(shade, Offset(to.x, from.y), Size(origin.x + shown.width - to.x, to.y - from.y))
        drawRect(Color.White, from, Size(to.x - from.x, to.y - from.y), style = Stroke(1.5.dp.toPx()))
        for (i in 1..2) {
            val x = from.x + (to.x - from.x) * i / 3f
            val y = from.y + (to.y - from.y) * i / 3f
            drawLine(Color.White.copy(alpha = 0.4f), Offset(x, from.y), Offset(x, to.y), 1.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.4f), Offset(from.x, y), Offset(to.x, y), 1.dp.toPx())
        }
        // Heavy white brackets at the corners, as on iOS
        val arm = min(22.dp.toPx(), min(to.x - from.x, to.y - from.y) / 2f)
        val thick = 3.5.dp.toPx()
        for ((x, inX) in listOf(from.x to 1f, to.x to -1f)) {
            for ((y, inY) in listOf(from.y to 1f, to.y to -1f)) {
                drawLine(Color.White, Offset(x, y), Offset(x + inX * arm, y), thick, StrokeCap.Round)
                drawLine(Color.White, Offset(x, y), Offset(x, y + inY * arm), thick, StrokeCap.Round)
            }
        }
    }
}
