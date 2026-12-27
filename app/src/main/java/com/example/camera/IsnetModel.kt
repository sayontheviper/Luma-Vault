package com.example.camera

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** ISNet salient-object model at 1024x1024, run on the phone. The session is freed after each photo. */
object IsnetModel {

    private const val SIDE = 1024
    private const val ASSET = "models/isnet.onnx"

    /** Foreground confidence per pixel of [bitmap], or null when the model finds nothing. */
    fun mask(context: Context, bitmap: Bitmap): FloatArray? {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        check(memory.availMem > 1_200_000_000L) { "Not enough free memory for the portrait model" }

        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setCPUArenaAllocator(false)
            setMemoryPatternOptimization(false)
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
        }
        val raw = options.use {
            env.createSession(modelFile(context).absolutePath, options).use { session ->
                OnnxTensor.createTensor(env, input(bitmap), longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong())).use { tensor ->
                    session.run(mapOf(session.inputNames.first() to tensor)).use { result ->
                        val buffer = (result.get(0) as OnnxTensor).floatBuffer
                        FloatArray(SIDE * SIDE) { buffer.get(it) }
                    }
                }
            }
        }
        var low = 1f
        var high = 0f
        for (v in raw) {
            if (v < low) low = v
            if (v > high) high = v
        }
        if (high < 0.3f) return null // stretching a flat result would only amplify noise
        val range = (high - low).coerceAtLeast(1e-6f)
        for (i in raw.indices) raw[i] = (raw[i] - low) / range
        return PortraitMath.resample(raw, SIDE, SIDE, bitmap.width, bitmap.height)
    }

    private fun input(bitmap: Bitmap): java.nio.FloatBuffer {
        val scaled = Bitmap.createScaledBitmap(bitmap, SIDE, SIDE, true)
        val pixels = IntArray(SIDE * SIDE)
        scaled.getPixels(pixels, 0, SIDE, 0, 0, SIDE, SIDE)
        if (scaled !== bitmap) scaled.recycle()
        var peak = 1
        for (c in pixels) peak = maxOf(peak, (c shr 16) and 255, maxOf((c shr 8) and 255, c and 255))
        val buffer = ByteBuffer.allocateDirect(3 * SIDE * SIDE * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (shift in intArrayOf(16, 8, 0)) {
            for (c in pixels) buffer.put(((c shr shift) and 255) / peak.toFloat() - 0.5f)
        }
        buffer.rewind()
        return buffer
    }

    /** ONNX Runtime loads from a path, so the model is unpacked once. */
    private fun modelFile(context: Context): File {
        val length = context.assets.openFd(ASSET).use { it.length }
        val target = File(context.filesDir, "isnet.onnx")
        if (target.length() != length) {
            val partial = File(context.filesDir, "isnet.onnx.part")
            context.assets.open(ASSET).use { source -> partial.outputStream().use { source.copyTo(it) } }
            check(partial.renameTo(target)) { "Could not unpack the portrait model" }
        }
        return target
    }
}
