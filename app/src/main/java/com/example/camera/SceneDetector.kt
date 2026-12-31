package com.example.camera

import android.graphics.Bitmap
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import java.util.concurrent.TimeUnit

/** Names the scene in a small viewfinder sample, on the phone itself. */
class SceneDetector : AutoCloseable {

    private val labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)

    /** Call off the main thread. [rotation] turns [sample] upright: 0, 90, 180 or 270. */
    fun detect(sample: Bitmap, rotation: Int): Scene? {
        val pixels = IntArray(sample.width * sample.height)
        sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
        var total = 0L
        for (pixel in pixels) total += ImageEnhance.luma(pixel)
        val seen = try {
            Tasks.await(labeler.process(InputImage.fromBitmap(sample, rotation)), 3, TimeUnit.SECONDS)
                .map { it.text to it.confidence }
        } catch (e: Exception) {
            Log.w("SceneDetector", "Labelling unavailable", e)
            emptyList()
        }
        return SceneRules.classify(seen, total.toFloat() / pixels.size)
    }

    override fun close() = labeler.close()
}
