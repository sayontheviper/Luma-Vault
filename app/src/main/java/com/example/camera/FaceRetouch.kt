package com.example.camera

import android.graphics.Bitmap
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Face detection for the lighting modes. */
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
}
