package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import android.view.TextureView
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.example.camera.PortraitMath
import com.example.camera.SubjectSeparator
import com.example.model.BokehStyle
import com.example.model.PortraitConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Live portrait blur. Reads the frame on screen, and draws a blurred background over it with a
 * transparent hole where the person is, so the person stays at full preview sharpness.
 * Uses no extra camera stream, so capture resolution is unaffected.
 */
@Composable
fun PortraitLivePreview(previewView: PreviewView, config: PortraitConfig, modifier: Modifier = Modifier) {
    var overlay by remember { mutableStateOf<Bitmap?>(null) }
    val latest by rememberUpdatedState(config)

    LaunchedEffect(previewView) {
        val segmenter = SubjectSeparator.personSegmenter(stream = true)
        var previous: FloatArray? = null
        val reader = PreviewReader(previewView)
        try {
            while (true) {
                // Wait for the next display frame instead of sleeping a fixed time.
                withFrameNanos { }
                val small = reader.read()
                if (small == null) {
                    overlay = null
                    delay(100)
                    continue
                }
                overlay = withContext(Dispatchers.Default) {
                    try {
                        val w = small.width
                        val h = small.height
                        val pixels = IntArray(w * h)
                        small.getPixels(pixels, 0, w, 0, 0, w, h)
                        val mask = SubjectSeparator.personMask(segmenter, small)
                        PortraitMath.stabilize(mask, previous)
                        previous = mask

                        if (mask.count { it > 0.5f } < mask.size / 100) {
                            null
                        } else {
                            val c = latest
                            val aperture = ((16f - c.apertureFStop) / 15f).coerceIn(0.08f, 1f)
                            val creamy = if (c.bokehStyle == BokehStyle.CREAMY) 1.3f else 1f
                            val radius = (LONG_SIDE * 0.018f * aperture * creamy).roundToInt()
                            val result = PortraitMath.previewOverlay(pixels, mask, w, h, c.edgeFeather, radius)
                            Bitmap.createBitmap(result, w, h, Bitmap.Config.ARGB_8888)
                        }
                    } catch (e: Exception) {
                        Log.w("PortraitLivePreview", "Frame skipped", e)
                        null
                    }
                }
            }
        } finally {
            segmenter.close()
        }
    }

    overlay?.let {
        Image(
            bitmap = it.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = modifier,
        )
    }
}

private const val LONG_SIDE = 256

/**
 * Copies the on-screen preview straight into a small reused bitmap. PreviewView.bitmap would
 * allocate a full-screen copy for every frame on the main thread.
 */
private class PreviewReader(private val previewView: PreviewView) {
    private var raw: Bitmap? = null
    private var output: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun read(): Bitmap? {
        if (previewView.previewStreamState.value != PreviewView.StreamState.STREAMING) return null
        val texture = previewView.getChildAt(0) as? TextureView ?: return null
        val longSide = max(previewView.width, previewView.height)
        if (longSide == 0 || texture.width == 0 || texture.height == 0) return null
        val scale = LONG_SIDE.toFloat() / longSide

        val source = reuse(raw, texture.width * scale, texture.height * scale).also { raw = it }
        texture.getBitmap(source)
        val result = reuse(output, previewView.width * scale, previewView.height * scale).also { output = it }

        // Repeat PreviewView's own placement (crop, rotation, front mirroring) at the small size.
        val canvas = Canvas(result)
        canvas.scale(scale, scale)
        canvas.translate(texture.left.toFloat(), texture.top.toFloat())
        canvas.concat(texture.matrix)
        canvas.drawBitmap(source, null, RectF(0f, 0f, texture.width.toFloat(), texture.height.toFloat()), paint)
        return result
    }

    private fun reuse(old: Bitmap?, width: Float, height: Float): Bitmap {
        val w = width.roundToInt().coerceAtLeast(2)
        val h = height.roundToInt().coerceAtLeast(2)
        return old?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    }
}
