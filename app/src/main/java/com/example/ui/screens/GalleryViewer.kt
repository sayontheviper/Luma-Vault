package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.model.CapturedPhoto
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.launch

private const val MAX_ZOOM = 6f
private const val TAP_ZOOM = 2.8f

/**
 * One photo that can be pinched and double-tapped to zoom, and dragged around while zoomed.
 * At its normal size sideways drags are left alone, so that they turn the page.
 */
@Composable
internal fun ZoomablePhoto(
    photo: CapturedPhoto,
    active: Boolean,
    onZoomed: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zoom = remember { Animatable(1f) }
    val shift = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var box by remember { mutableStateOf(Size.Zero) }
    var picture by remember { mutableStateOf(Size.Zero) }
    val scope = rememberCoroutineScope()
    val zoomed = zoom.value > 1.01f

    /** Keeps the picture from being dragged off the screen. */
    fun held(offset: Offset, scale: Float): Offset {
        if (picture.width <= 0f || picture.height <= 0f) return Offset.Zero
        val fit = min(box.width / picture.width, box.height / picture.height)
        val x = ((picture.width * fit * scale - box.width) / 2f).coerceAtLeast(0f)
        val y = ((picture.height * fit * scale - box.height) / 2f).coerceAtLeast(0f)
        return Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y))
    }

    LaunchedEffect(active, zoomed) { if (active) onZoomed(zoomed) }
    // A photo swiped away is back at its normal size when it returns
    LaunchedEffect(active) {
        if (!active) {
            zoom.snapTo(1f)
            shift.snapTo(Offset.Zero)
        }
    }

    Box(
        modifier = modifier
            .onSizeChanged { box = it.toSize() }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { at ->
                        val into = zoom.value <= 1.01f
                        val scale = if (into) TAP_ZOOM else 1f
                        // Zoom in towards the spot that was tapped
                        val target = if (into) {
                            held((Offset(box.width / 2f, box.height / 2f) - at) * (scale - 1f), scale)
                        } else {
                            Offset.Zero
                        }
                        scope.launch { zoom.animateTo(scale, spring(stiffness = 380f)) }
                        scope.launch { shift.animateTo(target, spring(stiffness = 380f)) }
                    },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var scale = zoom.value
                    var offset = shift.value
                    var moved = Offset.Zero
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        val pan = event.calculatePan()
                        moved += pan
                        // A still finger is left for the double tap
                        val dragging = scale > 1.01f && moved.getDistance() > viewConfiguration.touchSlop
                        if (fingers > 1 || dragging) {
                            val next = (scale * event.calculateZoom()).coerceIn(1f, MAX_ZOOM)
                            // The point between the fingers stays put while the picture grows
                            val middle = event.changes.filter { it.pressed }
                                .fold(Offset.Zero) { sum, c -> sum + c.position } / fingers.coerceAtLeast(1).toFloat()
                            val fromCentre = middle - Offset(box.width / 2f, box.height / 2f)
                            offset = held(fromCentre - (fromCentre - offset) * (next / scale) + pan, next)
                            scale = next
                            scope.launch {
                                zoom.snapTo(scale)
                                shift.snapTo(offset)
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        val look = Modifier.fillMaxSize().graphicsLayer {
            scaleX = zoom.value
            scaleY = zoom.value
            translationX = shift.value.x
            translationY = shift.value.y
        }
        AsyncImage(
            model = photo.uri,
            contentDescription = photo.displayName,
            contentScale = ContentScale.Fit,
            onSuccess = {
                picture = Size(
                    it.result.drawable.intrinsicWidth.toFloat(),
                    it.result.drawable.intrinsicHeight.toFloat(),
                )
            },
            modifier = look,
        )
        // Zoomed in, a sharper copy loads over the screen-sized one. Capped, as very large
        // pictures cannot be drawn.
        if (zoomed) {
            val context = LocalContext.current
            val detailed = remember(photo.uri) {
                ImageRequest.Builder(context).data(photo.uri).size(4096, 4096).build()
            }
            AsyncImage(model = detailed, contentDescription = null, contentScale = ContentScale.Fit, modifier = look)
        }
    }
}

/**
 * The row of small thumbnails under an open photo. Sliding it runs through the photos, the one
 * in the middle being shown; tapping one goes to it.
 */
@Composable
internal fun Filmstrip(photos: List<CapturedPhoto>, pager: PagerState, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val slot = 36.dp
        val strip = rememberLazyListState(initialFirstVisibleItemIndex = pager.currentPage)
        var scrubbing by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()

        LaunchedEffect(strip) {
            strip.interactionSource.interactions.collect { if (it is DragInteraction.Start) scrubbing = true }
        }
        LaunchedEffect(strip) {
            snapshotFlow { strip.isScrollInProgress }.collect { if (!it) scrubbing = false }
        }
        // While the strip is being slid it leads and the photo follows; otherwise the reverse
        LaunchedEffect(strip, pager) {
            snapshotFlow {
                if (!scrubbing) return@snapshotFlow -1
                val info = strip.layoutInfo
                val centre = (info.viewportStartOffset + info.viewportEndOffset) / 2
                info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - centre) }?.index ?: -1
            }.collect { if (it >= 0 && it != pager.currentPage) pager.scrollToPage(it) }
        }
        LaunchedEffect(strip, pager) {
            snapshotFlow { pager.currentPage }.collect { if (!scrubbing) strip.animateScrollToItem(it) }
        }

        LazyRow(
            state = strip,
            flingBehavior = rememberSnapFlingBehavior(strip),
            // Room on both sides so that the first and last can sit in the middle
            contentPadding = PaddingValues(horizontal = ((maxWidth - slot) / 2).coerceAtLeast(0.dp)),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(64.dp),
        ) {
            itemsIndexed(photos, key = { _, photo -> photo.uri.toString() }) { index, photo ->
                val chosen = index == pager.currentPage
                val grow by animateFloatAsState(if (chosen) 1.22f else 1f, spring(stiffness = 500f), label = "thumb")
                AsyncImage(
                    model = photo.uri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(slot)
                        .height(48.dp)
                        .graphicsLayer {
                            scaleX = grow
                            scaleY = grow
                            alpha = if (chosen) 1f else 0.65f
                        }
                        .size(slot - 6.dp, 48.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .clickable(role = Role.Button) { scope.launch { pager.animateScrollToPage(index) } },
                )
            }
        }
    }
}
