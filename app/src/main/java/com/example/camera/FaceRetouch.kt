package com.example.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Face detection, texture-preserving skin smoothing and low-light face lift. */
object FaceRetouch {

    /** Faces in [bitmap] coordinates. Empty when none are found or detection fails. */
    fun detect(bitmap: Bitmap): List<Face> {
        val scale = min(1f, 1280f / max(bitmap.width, bitmap.height))
        val small = Bitmap.createScaledBitmap(
            bitmap, (bitmap.width * scale).roundToInt(), (bitmap.height * scale).roundToInt(), true,
        )
        val detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
                .build()
        )
        return try {
            Tasks.await(detector.process(InputImage.fromBitmap(small, 0)), 10, TimeUnit.SECONDS)
        } catch (e: Exception) {
            Log.w("FaceRetouch", "Face detection unavailable", e)
            emptyList()
        } finally {
            detector.close()
            if (small !== bitmap) small.recycle()
        }
    }

    /** White face area on a [width]x[height] map of an image [scale] times larger than detected. */
    private fun drawFace(canvas: Canvas, face: Face, scale: Float, offsetX: Float, offsetY: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        fun path(points: List<PointF>) = Path().apply {
            points.forEachIndexed { i, p ->
                val x = p.x * scale - offsetX
                val y = p.y * scale - offsetY
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        fun contour(vararg types: Int) = types.flatMap { face.getContour(it)?.points.orEmpty() }

        val oval = contour(FaceContour.FACE)
        if (oval.isNotEmpty()) {
            canvas.drawPath(path(oval), paint)
        } else {
            val b = face.boundingBox
            canvas.drawOval(
                b.left * scale - offsetX, b.top * scale - offsetY,
                b.right * scale - offsetX, b.bottom * scale - offsetY, paint,
            )
        }
        // Eyes, brows and lips stay untouched.
        paint.color = Color.BLACK
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = face.boundingBox.width() * scale * 0.03f
        val features = listOf(
            contour(FaceContour.LEFT_EYE),
            contour(FaceContour.RIGHT_EYE),
            contour(FaceContour.LEFT_EYEBROW_TOP) + contour(FaceContour.LEFT_EYEBROW_BOTTOM).reversed(),
            contour(FaceContour.RIGHT_EYEBROW_TOP) + contour(FaceContour.RIGHT_EYEBROW_BOTTOM).reversed(),
            contour(FaceContour.UPPER_LIP_TOP) + contour(FaceContour.LOWER_LIP_BOTTOM),
        )
        features.filter { it.size > 2 }.forEach { canvas.drawPath(path(it), paint) }
    }

    /** Makes sure the portrait blur never touches a detected face. */
    fun protectFaces(mask: FloatArray, width: Int, height: Int, faces: List<Face>, scale: Float) {
        if (faces.isEmpty()) return
        val map = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(map)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        faces.forEach { f ->
            val b = f.boundingBox
            val insetX = b.width() * 0.08f
            canvas.drawOval(
                (b.left + insetX) * scale, b.top * scale, (b.right - insetX) * scale, b.bottom * scale, paint,
            )
        }
        val pixels = IntArray(width * height)
        map.getPixels(pixels, 0, width, 0, 0, width, height)
        map.recycle()
        for (i in mask.indices) mask[i] = max(mask[i], (pixels[i] and 255) / 255f)
    }

    /**
     * Evens skin in place. The correction is computed on a small copy and added to the full
     * resolution pixels, so pores and hair-fine texture remain.
     * [scale] converts detection coordinates to [bitmap] coordinates.
     */
    fun apply(bitmap: Bitmap, faces: List<Face>, scale: Float, strength: Float) {
        for (face in faces) {
            val b = face.boundingBox
            val roi = Rect(
                (b.left * scale).toInt().coerceIn(0, bitmap.width),
                (b.top * scale).toInt().coerceIn(0, bitmap.height),
                (b.right * scale).toInt().coerceIn(0, bitmap.width),
                (b.bottom * scale).toInt().coerceIn(0, bitmap.height),
            )
            if (roi.width() < 48 || roi.height() < 48) continue
            val shrink = min(1f, 384f / max(roi.width(), roi.height()))
            val sw = (roi.width() * shrink).roundToInt()
            val sh = (roi.height() * shrink).roundToInt()

            val crop = Bitmap.createBitmap(bitmap, roi.left, roi.top, roi.width(), roi.height())
            val small = Bitmap.createScaledBitmap(crop, sw, sh, true)
            val pixels = IntArray(sw * sh)
            small.getPixels(pixels, 0, sw, 0, 0, sw, sh)
            if (small !== crop) small.recycle()
            if (crop !== bitmap) crop.recycle()

            val map = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
            drawFace(Canvas(map), face, scale * shrink, roi.left * shrink, roi.top * shrink)
            val drawn = IntArray(sw * sh)
            map.getPixels(drawn, 0, sw, 0, 0, sw, sh)
            map.recycle()
            val skin = FloatArray(sw * sh) {
                (drawn[it] and 255) / 255f * SkinMath.skinLikelihood(pixels[it])
            }
            SkinMath.retouch(bitmap, roi, pixels, skin, sw, sh, strength)
        }
    }
}
