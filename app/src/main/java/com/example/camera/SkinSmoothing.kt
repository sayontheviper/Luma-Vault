package com.example.camera

import kotlin.math.abs

/**
 * The pixel side of skin smoothing: an edge-preserving (guided) filter on brightness, worked out
 * on a small copy, and a test for how close a pixel is to the face's own skin colour.
 */
object SkinSmoothing {

    /** The filtered brightness of a pixel of brightness L is a * L + b. */
    class Plane(val a: FloatArray, val b: FloatArray)

    /** Differences much smaller than [soft] levels are evened out; much larger ones are kept. */
    fun plane(luma: FloatArray, width: Int, height: Int, radius: Int, soft: Float): Plane {
        val mean = box(luma, width, height, radius)
        val squares = box(FloatArray(luma.size) { luma[it] * luma[it] }, width, height, radius)
        val a = FloatArray(luma.size)
        val b = FloatArray(luma.size)
        for (i in luma.indices) {
            val variance = (squares[i] - mean[i] * mean[i]).coerceAtLeast(0f)
            a[i] = variance / (variance + soft * soft)
            b[i] = mean[i] * (1f - a[i])
        }
        return Plane(box(a, width, height, radius), box(b, width, height, radius))
    }

    private fun box(source: FloatArray, width: Int, height: Int, radius: Int): FloatArray {
        fun pass(from: FloatArray, lines: Int, length: Int, step: Int, lineStep: Int): FloatArray {
            val out = FloatArray(from.size)
            val count = radius * 2 + 1
            for (line in 0 until lines) {
                val start = line * lineStep
                fun at(i: Int) = from[start + i.coerceIn(0, length - 1) * step]
                var sum = 0f
                for (i in -radius..radius) sum += at(i)
                for (i in 0 until length) {
                    out[start + i * step] = sum / count
                    sum += at(i + radius + 1) - at(i - radius)
                }
            }
            return out
        }
        val across = pass(source, height, width, 1, width)
        return pass(across, width, height, width, 1)
    }

    fun blueness(c: Int): Float =
        -0.169f * ((c shr 16) and 255) - 0.331f * ((c shr 8) and 255) + 0.5f * (c and 255)

    fun redness(c: Int): Float =
        0.5f * ((c shr 16) and 255) - 0.419f * ((c shr 8) and 255) - 0.081f * (c and 255)

    /**
     * 1 for the face's own skin colour ([cb], [cr]), falling to 0 for hair, clothes and background.
     * Measured from the face itself, so it holds for every skin tone and light.
     */
    fun skinWeight(c: Int, cb: Float, cr: Float): Float {
        val distance = abs(blueness(c) - cb) + abs(redness(c) - cr)
        return (1f - (distance - 14f) / 20f).coerceIn(0f, 1f)
    }

    /** [c] moved by [change] levels of brightness, its colour kept. */
    fun shift(c: Int, change: Float): Int {
        fun moved(channel: Int) = (channel + change + 0.5f).toInt().coerceIn(0, 255)
        return (c and (0xFF shl 24)) or (moved((c shr 16) and 255) shl 16) or
            (moved((c shr 8) and 255) shl 8) or moved(c and 255)
    }
}
