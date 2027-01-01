package com.example.camera

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Smooths skin on each face, leaving eyes, brows, lips, hair and the background as shot. */
object FaceBeauty {

    private const val SMALL_SIDE = 480

    /** [scale] converts detection coordinates to [bitmap] coordinates; [amount] is 0 to 1. */
    fun apply(bitmap: Bitmap, faces: List<Face>, scale: Float, amount: Float) {
        if (amount <= 0f) return
        faces.forEach { smooth(bitmap, it, scale, amount.coerceAtMost(1f)) }
    }

    private fun smooth(bitmap: Bitmap, face: Face, scale: Float, amount: Float) {
        val box = face.boundingBox
        val cx = box.exactCenterX() * scale
        val cy = box.exactCenterY() * scale
        val w = box.width() * scale
        val h = box.height() * scale
        val roi = Rect(
            (cx - w * 0.65f).toInt().coerceIn(0, bitmap.width),
            (cy - h * 0.7f).toInt().coerceIn(0, bitmap.height),
            (cx + w * 0.65f).toInt().coerceIn(0, bitmap.width),
            (cy + h * 0.7f).toInt().coerceIn(0, bitmap.height),
        )
        if (roi.width() < 48 || roi.height() < 48) return
        val step = max(1, max(roi.width(), roi.height()) / SMALL_SIDE)
        val sw = roi.width() / step
        val sh = roi.height() / step

        // The small copy: each pixel the average of a step by step block
        val small = IntArray(sw * sh)
        val block = IntArray(roi.width() * step)
        for (sy in 0 until sh) {
            bitmap.getPixels(block, 0, roi.width(), roi.left, roi.top + sy * step, roi.width(), step)
            for (sx in 0 until sw) {
                var r = 0
                var g = 0
                var b = 0
                for (y in 0 until step) for (x in 0 until step) {
                    val c = block[y * roi.width() + sx * step + x]
                    r += (c shr 16) and 255
                    g += (c shr 8) and 255
                    b += c and 255
                }
                val n = step * step
                small[sy * sw + sx] = Color.rgb(r / n, g / n, b / n)
            }
        }

        val mask = mask(face, scale, roi, step, sw, sh)

        // The skin colour, from the middle of this face
        var cb = 0f
        var cr = 0f
        var count = 0
        val midX = (cx - roi.left) / step
        val midY = (cy - roi.top) / step
        for (sy in 0 until sh) for (sx in 0 until sw) {
            val near = kotlin.math.abs(sx - midX) < w / step * 0.3f && kotlin.math.abs(sy - midY) < h / step * 0.3f
            if (near && mask[sy * sw + sx] > 0.9f) {
                cb += SkinSmoothing.blueness(small[sy * sw + sx])
                cr += SkinSmoothing.redness(small[sy * sw + sx])
                count++
            }
        }
        if (count == 0) return
        cb /= count
        cr /= count

        val luma = FloatArray(sw * sh) { ImageEnhance.luma(small[it]).toFloat() }
        val plane = SkinSmoothing.plane(luma, sw, sh, max(2, (w / step / 40f).roundToInt()), 14f)

        Parallel.strips(roi.height(), 32) {
            val row = IntArray(roi.width())
            val process = { top: Int, rows: Int ->
                for (y in top until top + rows) {
                    val my = ((y + 0.5f) / step - 0.5f).coerceIn(0f, sh - 1f)
                    val y0 = my.toInt()
                    val y1 = min(y0 + 1, sh - 1)
                    val ty = my - y0
                    synchronized(bitmap) {
                        bitmap.getPixels(row, 0, roi.width(), roi.left, roi.top + y, roi.width(), 1)
                    }
                    for (x in row.indices) {
                        val mx = ((x + 0.5f) / step - 0.5f).coerceIn(0f, sw - 1f)
                        val x0 = mx.toInt()
                        val x1 = min(x0 + 1, sw - 1)
                        val tx = mx - x0
                        fun sample(values: FloatArray): Float {
                            val upper = values[y0 * sw + x0] + (values[y0 * sw + x1] - values[y0 * sw + x0]) * tx
                            val lower = values[y1 * sw + x0] + (values[y1 * sw + x1] - values[y1 * sw + x0]) * tx
                            return upper + (lower - upper) * ty
                        }
                        val inside = sample(mask)
                        if (inside <= 0.01f) continue
                        val c = row[x]
                        val here = ImageEnhance.luma(c).toFloat()
                        val even = sample(plane.a) * here + sample(plane.b)
                        val weight = inside * SkinSmoothing.skinWeight(c, cb, cr) * amount
                        row[x] = SkinSmoothing.shift(c, (even - here) * weight)
                    }
                    synchronized(bitmap) {
                        bitmap.setPixels(row, 0, roi.width(), roi.left, roi.top + y, roi.width(), 1)
                    }
                }
            }
            process
        }
    }

    /** 1 over the skin of the face, 0 outside it and over eyes, brows and lips. */
    private fun mask(face: Face, scale: Float, roi: Rect, step: Int, sw: Int, sh: Int): FloatArray {
        fun place(p: PointF) = PointF((p.x * scale - roi.left) / step, (p.y * scale - roi.top) / step)
        fun points(type: Int) = face.getContour(type)?.points.orEmpty().map(::place)
        fun path(points: List<PointF>) = Path().apply {
            points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
            close()
        }

        val faceWidth = face.boundingBox.width() * scale / step
        val bitmap = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLACK)
        val canvas = Canvas(bitmap)
        val soft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            maskFilter = BlurMaskFilter(max(1f, faceWidth * 0.05f), BlurMaskFilter.Blur.NORMAL)
        }
        val outline = points(FaceContour.FACE)
        if (outline.size > 2) {
            canvas.drawPath(path(outline), soft)
        } else {
            val box = face.boundingBox
            val at = place(PointF(box.exactCenterX(), box.exactCenterY()))
            val tall = box.height() * scale / step
            canvas.drawOval(
                RectF(at.x - faceWidth * 0.42f, at.y - tall * 0.48f, at.x + faceWidth * 0.42f, at.y + tall * 0.48f),
                soft,
            )
        }
        // The features to leave sharp, with a little room around them
        val keep = Paint(soft).apply {
            color = Color.BLACK
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = faceWidth * 0.04f
        }
        listOf(
            points(FaceContour.LEFT_EYE),
            points(FaceContour.RIGHT_EYE),
            points(FaceContour.LEFT_EYEBROW_TOP) + points(FaceContour.LEFT_EYEBROW_BOTTOM).reversed(),
            points(FaceContour.RIGHT_EYEBROW_TOP) + points(FaceContour.RIGHT_EYEBROW_BOTTOM).reversed(),
            points(FaceContour.UPPER_LIP_TOP) + points(FaceContour.LOWER_LIP_BOTTOM).reversed(),
        ).filter { it.size > 2 }.forEach { canvas.drawPath(path(it), keep) }

        val pixels = IntArray(sw * sh)
        bitmap.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        bitmap.recycle()
        return FloatArray(sw * sh) { (pixels[it] and 255) / 255f }
    }
}
