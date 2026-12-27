package com.example.camera

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.max

object SkinMath {

    /** Soft chroma gate in YCbCr, so it follows hue rather than how light the skin is. */
    fun skinLikelihood(c: Int): Float {
        val r = (c shr 16) and 255
        val g = (c shr 8) and 255
        val b = c and 255
        val cb = 128f - 0.169f * r - 0.331f * g + 0.5f * b
        val cr = 128f + 0.5f * r - 0.419f * g - 0.081f * b
        fun band(v: Float, lo: Float, hi: Float) = (minOf(v - lo, hi - v) / 8f + 0.5f).coerceIn(0f, 1f)
        return band(cb, 77f, 133f) * band(cr, 130f, 180f)
    }

    fun retouch(bitmap: Bitmap, roi: Rect, small: IntArray, skin: FloatArray, sw: Int, sh: Int, strength: Float) {
        val n = sw * sh
        val radius = max(2, sw / 40)
        val soft = PortraitMath.boxMean(skin, sw, sh, radius)

        // Edge-preserving smooth minus the original, per channel.
        val delta = Array(3) { channel ->
            val shift = 16 - 8 * channel
            val v = FloatArray(n) { ((small[it] shr shift) and 255) / 255f }
            val mean = PortraitMath.boxMean(v, sw, sh, radius * 2)
            val square = PortraitMath.boxMean(FloatArray(n) { v[it] * v[it] }, sw, sh, radius * 2)
            val a = FloatArray(n) {
                val variance = (square[it] - mean[it] * mean[it]).coerceAtLeast(0f)
                variance / (variance + 0.004f)
            }
            val offset = FloatArray(n) { mean[it] * (1f - a[it]) }
            val ma = PortraitMath.boxMean(a, sw, sh, radius * 2)
            val mb = PortraitMath.boxMean(offset, sw, sh, radius * 2)
            FloatArray(n) { (ma[it] * v[it] + mb[it] - v[it]) * 255f }
        }

        var lumaSum = 0f
        var weight = 0f
        for (i in 0 until n) {
            lumaSum += ImageEnhance.luma(small[i]) * soft[i]
            weight += soft[i]
        }
        if (weight < 1f) return
        val lift = ((110f - lumaSum / weight) * 0.25f).coerceIn(0f, 14f)

        val width = roi.width()
        val row = IntArray(width)
        for (y in 0 until roi.height()) {
            bitmap.getPixels(row, 0, width, roi.left, roi.top + y, width, 1)
            val fy = (y.toFloat() * sh / roi.height()).coerceAtMost(sh - 1f)
            val y0 = fy.toInt()
            val y1 = minOf(y0 + 1, sh - 1)
            for (x in 0 until width) {
                val fx = (x.toFloat() * sw / width).coerceAtMost(sw - 1f)
                val x0 = fx.toInt()
                val x1 = minOf(x0 + 1, sw - 1)
                fun sample(m: FloatArray): Float {
                    val top = m[y0 * sw + x0] + (m[y0 * sw + x1] - m[y0 * sw + x0]) * (fx - x0)
                    val bottom = m[y1 * sw + x0] + (m[y1 * sw + x1] - m[y1 * sw + x0]) * (fx - x0)
                    return top + (bottom - top) * (fy - y0)
                }
                val amount = sample(soft)
                if (amount <= 0.001f) continue
                val coverage = minOf(sample(skin), amount)
                val c = row[x]
                var out = 0xFF shl 24
                for (channel in 0..2) {
                    val shift = 16 - 8 * channel
                    val v = ((c shr shift) and 255) + coverage * strength * sample(delta[channel]) + amount * lift
                    out = out or ((v + 0.5f).toInt().coerceIn(0, 255) shl shift)
                }
                row[x] = out
            }
            bitmap.setPixels(row, 0, width, roi.left, roi.top + y, width, 1)
        }
    }
}
