package com.example.camera

import android.graphics.Bitmap
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.util.concurrent.TimeUnit

/** On-device subject segmentation via ML Kit. Call off the main thread. */
object SubjectSeparator {

    /** Best available mask. [basic] is true when the large model could not run. */
    data class Result(val mask: FloatArray, val basic: Boolean)

    fun segment(context: android.content.Context, bitmap: Bitmap): Result {
        try {
            IsnetModel.mask(context, bitmap)?.let { return Result(it, basic = false) }
        } catch (e: Exception) {
            Log.w("SubjectSeparator", "ISNet unavailable", e)
        } catch (e: OutOfMemoryError) {
            Log.w("SubjectSeparator", "ISNet ran out of memory", e)
        }
        return Result(foregroundMask(bitmap), basic = true)
    }

    /** People, pets and objects. Falls back to the bundled person model when unavailable. */
    fun foregroundMask(bitmap: Bitmap): FloatArray = try {
        subjectMask(bitmap)
    } catch (e: Exception) {
        Log.w("SubjectSeparator", "Subject model unavailable, using person model", e)
        val person = personSegmenter(stream = false)
        try {
            personMask(person, bitmap)
        } finally {
            person.close()
        }
    }

    fun personSegmenter(stream: Boolean): Segmenter = Segmentation.getClient(
        SelfieSegmenterOptions.Builder()
            .setDetectorMode(
                if (stream) SelfieSegmenterOptions.STREAM_MODE else SelfieSegmenterOptions.SINGLE_IMAGE_MODE
            )
            .build()
    )

    /** One confidence per pixel of [bitmap] (the mask is scaled to the input size by ML Kit). */
    fun personMask(segmenter: Segmenter, bitmap: Bitmap): FloatArray {
        val result = Tasks.await(segmenter.process(InputImage.fromBitmap(bitmap, 0)), 5, TimeUnit.SECONDS)
        check(result.width == bitmap.width && result.height == bitmap.height) { "Unexpected mask size" }
        val buffer = result.buffer
        buffer.rewind()
        return FloatArray(bitmap.width * bitmap.height) { buffer.float }
    }

    private fun subjectMask(bitmap: Bitmap): FloatArray {
        val segmenter = SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build()
        )
        try {
            val result = Tasks.await(
                segmenter.process(InputImage.fromBitmap(bitmap, 0)), 30, TimeUnit.SECONDS,
            )
            val buffer = result.foregroundConfidenceMask ?: error("No mask returned")
            buffer.rewind()
            return FloatArray(bitmap.width * bitmap.height) { buffer.get() }
        } finally {
            segmenter.close()
        }
    }
}
