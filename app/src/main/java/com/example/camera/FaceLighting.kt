package com.example.camera

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import com.example.model.LightingMode
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Natural, studio and contour light. Each face gets a small light map (lighter and darker
 * areas placed on the face's own geometry) which is applied to the full-size pixels, so no
 * skin texture is smoothed away.
 */
object FaceLighting {

    private const val MAP_SIDE = 360

    /** [scale] converts detection coordinates to [bitmap] coordinates. */
    fun apply(bitmap: Bitmap, faces: List<Face>, scale: Float, mode: LightingMode, strength: Float = 1f) {
        if (mode == LightingMode.OFF || strength <= 0f) return
        if (faces.isEmpty()) {
            // Natural light still makes sense without a face: a gentle fill of the shadows
            if (mode == LightingMode.NATURAL) fill(bitmap, strength)
            return
        }
        faces.forEach { light(bitmap, it, scale, mode, strength) }
    }

    private fun fill(bitmap: Bitmap, strength: Float) {
        val width = bitmap.width
        Parallel.strips(bitmap.height, 64) {
            val pixels = IntArray(width * 64)
            val process = { top: Int, rows: Int ->
                synchronized(bitmap) { bitmap.getPixels(pixels, 0, width, 0, top, width, rows) }
                for (i in 0 until width * rows) pixels[i] = relight(pixels[i], 0f, 0.10f * strength, 0f)
                synchronized(bitmap) { bitmap.setPixels(pixels, 0, width, 0, top, width, rows) }
            }
            process
        }
    }

    private fun light(bitmap: Bitmap, face: Face, scale: Float, mode: LightingMode, strength: Float) {
        val box = face.boundingBox
        val cx = box.exactCenterX() * scale
        val cy = box.exactCenterY() * scale
        val w = box.width() * scale
        val h = box.height() * scale
        val roi = Rect(
            (cx - w * 0.8f).toInt().coerceIn(0, bitmap.width),
            (cy - h * 0.8f).toInt().coerceIn(0, bitmap.height),
            (cx + w * 0.8f).toInt().coerceIn(0, bitmap.width),
            (cy + h * 0.8f).toInt().coerceIn(0, bitmap.height),
        )
        if (roi.width() < 48 || roi.height() < 48) return
        val shrink = min(1f, MAP_SIDE.toFloat() / max(roi.width(), roi.height()))
        val mw = (roi.width() * shrink).roundToInt().coerceAtLeast(2)
        val mh = (roi.height() * shrink).roundToInt().coerceAtLeast(2)

        // Face size and position in map coordinates
        val fx = (cx - roi.left) * shrink
        val fy = (cy - roi.top) * shrink
        val fw = w * shrink
        val fh = h * shrink

        val oval = Path()
        val points: List<PointF> = face.getContour(FaceContour.FACE)?.points.orEmpty()
        if (points.size > 2) {
            points.forEachIndexed { i, p ->
                val x = (p.x * scale - roi.left) * shrink
                val y = (p.y * scale - roi.top) * shrink
                if (i == 0) oval.moveTo(x, y) else oval.lineTo(x, y)
            }
            oval.close()
        } else {
            oval.addOval(RectF(fx - fw * 0.45f, fy - fh * 0.52f, fx + fw * 0.45f, fy + fh * 0.52f), Path.Direction.CW)
            oval.transform(Matrix().apply { setRotate(-face.headEulerAngleZ, fx, fy) })
        }

        // Red channel: brighten (gain). Green: lift shadows. Blue: darken.
        val map = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        map.eraseColor(Color.BLACK)
        val canvas = Canvas(map)

        /** A soft spot at (dx, dy) face widths and heights from the centre, tilted with the head. */
        fun spot(channel: Int, amount: Float, dx: Float, dy: Float, rx: Float, ry: Float) {
            val level = (amount * 255f).roundToInt().coerceIn(0, 255)
            val colour = Color.rgb(
                if (channel == 0) level else 0, if (channel == 1) level else 0, if (channel == 2) level else 0,
            )
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
                shader = RadialGradient(
                    0f, 0f, 1f, intArrayOf(colour, colour, Color.BLACK), floatArrayOf(0f, 0.25f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.save()
            canvas.rotate(-face.headEulerAngleZ, fx, fy)
            canvas.translate(fx + dx * fw, fy + dy * fh)
            canvas.scale(rx * fw, ry * fh)
            canvas.drawCircle(0f, 0f, 1f, paint)
            canvas.restore()
        }

        when (mode) {
            LightingMode.NATURAL -> {
                spot(1, 0.30f, 0f, 0f, 0.75f, 0.75f)
                spot(0, 0.10f, 0f, -0.05f, 0.65f, 0.65f)
            }
            LightingMode.STUDIO -> {
                spot(0, 0.34f, 0f, -0.04f, 0.72f, 0.72f)
                spot(1, 0.34f, -0.18f, 0.02f, 0.26f, 0.20f) // under the eyes
                spot(1, 0.34f, 0.18f, 0.02f, 0.26f, 0.20f)
                spot(0, 0.14f, 0f, -0.28f, 0.34f, 0.18f)
            }
            LightingMode.CONTOUR -> {
                spot(0, 0.30f, 0f, -0.30f, 0.26f, 0.18f) // forehead
                spot(0, 0.28f, 0f, -0.02f, 0.07f, 0.24f) // nose bridge
                spot(0, 0.24f, -0.22f, 0.04f, 0.18f, 0.11f) // cheekbones
                spot(0, 0.24f, 0.22f, 0.04f, 0.18f, 0.11f)
                spot(0, 0.20f, 0f, 0.40f, 0.14f, 0.09f) // chin
                spot(2, 0.34f, -0.36f, 0.19f, 0.22f, 0.17f) // cheek hollows
                spot(2, 0.34f, 0.36f, 0.19f, 0.22f, 0.17f)
                spot(2, 0.26f, -0.46f, -0.12f, 0.17f, 0.34f) // temples
                spot(2, 0.26f, 0.46f, -0.12f, 0.17f, 0.34f)
                spot(2, 0.16f, -0.10f, 0.07f, 0.06f, 0.18f) // sides of the nose
                spot(2, 0.16f, 0.10f, 0.07f, 0.06f, 0.18f)
                spot(2, 0.26f, 0f, 0.52f, 0.46f, 0.12f) // under the jaw
            }
            LightingMode.OFF -> Unit
        }

        // Keep the light on the face, fading out softly at its edge
        val inside = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        Canvas(inside).drawPath(
            oval,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                maskFilter = BlurMaskFilter(max(1f, fw * 0.08f), BlurMaskFilter.Blur.NORMAL)
            },
        )
        val values = IntArray(mw * mh)
        map.getPixels(values, 0, mw, 0, 0, mw, mh)
        map.recycle()
        val mask = IntArray(mw * mh)
        inside.getPixels(mask, 0, mw, 0, 0, mw, mh)
        inside.recycle()
        val gain = FloatArray(mw * mh)
        val lift = FloatArray(mw * mh)
        val shade = FloatArray(mw * mh)
        for (i in values.indices) {
            val a = (mask[i] ushr 24) / 255f / 255f * strength
            gain[i] = ((values[i] shr 16) and 255) * a
            lift[i] = ((values[i] shr 8) and 255) * a
            shade[i] = (values[i] and 255) * a
        }

        Parallel.strips(roi.height(), 32) {
            val row = IntArray(roi.width())
            val process = { top: Int, rows: Int ->
                for (y in top until top + rows) {
                    val my = (y * shrink).coerceIn(0f, mh - 1f)
                    val y0 = my.toInt()
                    val y1 = min(y0 + 1, mh - 1)
                    val ty = my - y0
                    synchronized(bitmap) {
                        bitmap.getPixels(row, 0, roi.width(), roi.left, roi.top + y, roi.width(), 1)
                    }
                    for (x in row.indices) {
                        val mx = (x * shrink).coerceIn(0f, mw - 1f)
                        val x0 = mx.toInt()
                        val x1 = min(x0 + 1, mw - 1)
                        val tx = mx - x0
                        fun sample(a: FloatArray): Float {
                            val upper = a[y0 * mw + x0] + (a[y0 * mw + x1] - a[y0 * mw + x0]) * tx
                            val lower = a[y1 * mw + x0] + (a[y1 * mw + x1] - a[y1 * mw + x0]) * tx
                            return upper + (lower - upper) * ty
                        }
                        row[x] = relight(row[x], sample(gain), sample(lift), sample(shade))
                    }
                    synchronized(bitmap) {
                        bitmap.setPixels(row, 0, roi.width(), roi.left, roi.top + y, roi.width(), 1)
                    }
                }
            }
            process
        }
    }

    /** Brightens midtones without clipping, lifts shadows, or deepens. */
    private fun relight(c: Int, gain: Float, lift: Float, shade: Float): Int {
        var out = c and (0xFF shl 24)
        for (shift in 16 downTo 0 step 8) {
            var v = ((c shr shift) and 255) / 255f
            v += gain * v * (1f - v) * 1.6f
            v += lift * (1f - v) * (1f - v) * v * 2f
            v *= 1f - shade * 0.8f
            out = out or ((v * 255f + 0.5f).toInt().coerceIn(0, 255) shl shift)
        }
        return out
    }
}
