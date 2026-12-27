package com.example.camera

/** Pure pixel math for subject-aware portrait blur (no Android dependencies). */
object PortraitMath {

    /** Mean over a (2r+1)² window, clamped at the borders. O(n) sliding sums. */
    fun boxMean(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        val div = (2 * r + 1).toFloat()
        for (y in 0 until h) {
            val row = y * w
            var sum = 0f
            for (i in -r..r) sum += src[row + i.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[row + x] = sum / div
                sum += src[row + minOf(x + r + 1, w - 1)] - src[row + maxOf(x - r, 0)]
            }
        }
        for (x in 0 until w) {
            var sum = 0f
            for (i in -r..r) sum += tmp[i.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = sum / div
                sum += tmp[minOf(y + r + 1, h - 1) * w + x] - tmp[maxOf(y - r, 0) * w + x]
            }
        }
        return out
    }

    fun luminance(c: Int): Float =
        (0.299f * ((c shr 16) and 255) + 0.587f * ((c shr 8) and 255) + 0.114f * (c and 255)) / 255f

    /**
     * Guided-filter coefficients: refined mask = a * luminance + b. Applying them to the
     * full-size photo's own luminance puts the edge on real hair and shoulder pixels.
     */
    fun edgeCoefficients(
        pixels: IntArray, mask: FloatArray, w: Int, h: Int, r: Int, eps: Float,
    ): Pair<FloatArray, FloatArray> {
        val n = w * h
        val lum = FloatArray(n) { luminance(pixels[it]) }
        val mI = boxMean(lum, w, h, r)
        val mP = boxMean(mask, w, h, r)
        val mIP = boxMean(FloatArray(n) { lum[it] * mask[it] }, w, h, r)
        val mII = boxMean(FloatArray(n) { lum[it] * lum[it] }, w, h, r)
        val a = FloatArray(n) { (mIP[it] - mI[it] * mP[it]) / (mII[it] - mI[it] * mI[it] + eps) }
        val b = FloatArray(n) { mP[it] - a[it] * mI[it] }
        return boxMean(a, w, h, r) to boxMean(b, w, h, r)
    }

    fun resample(src: FloatArray, w: Int, h: Int, outW: Int, outH: Int): FloatArray {
        val out = FloatArray(outW * outH)
        for (y in 0 until outH) {
            val fy = ((y + 0.5f) * h / outH - 0.5f).coerceIn(0f, h - 1f)
            val y0 = fy.toInt()
            val y1 = minOf(y0 + 1, h - 1)
            for (x in 0 until outW) {
                val fx = ((x + 0.5f) * w / outW - 0.5f).coerceIn(0f, w - 1f)
                val x0 = fx.toInt()
                val x1 = minOf(x0 + 1, w - 1)
                out[y * outW + x] = lerp(
                    lerp(src[y0 * w + x0], src[y0 * w + x1], fx - x0),
                    lerp(src[y1 * w + x0], src[y1 * w + x1], fx - x0),
                    fy - y0,
                )
            }
        }
        return out
    }

    /** Turns confidence into alpha; larger [feather] gives a softer subject edge. */
    fun shape(value: Float, feather: Float): Float {
        val half = 0.05f + 0.25f * feather.coerceIn(0f, 1f)
        val t = ((value - (0.5f - half)) / (2f * half)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * Blurs only the background: subject pixels get almost no weight, so their colour
     * does not bleed into a halo around the person.
     */
    fun blurBackground(pixels: IntArray, alpha: FloatArray, w: Int, h: Int, radius: Int, passes: Int = 3): IntArray {
        val n = w * h
        var weight = FloatArray(n) { val k = 1f - alpha[it]; k * k + 0.001f }
        val channels = Array(3) { c ->
            val shift = 16 - 8 * c
            FloatArray(n) { ((pixels[it] shr shift) and 255) * weight[it] }
        }
        repeat(passes) {
            weight = boxMean(weight, w, h, radius)
            for (c in 0 until 3) channels[c] = boxMean(channels[c], w, h, radius)
        }
        return IntArray(n) { i ->
            var out = 0xFF shl 24
            for (c in 0 until 3) {
                out = out or ((channels[c][i] / weight[i] + 0.5f).toInt().coerceIn(0, 255) shl (16 - 8 * c))
            }
            out
        }
    }

    /**
     * Blends rows [top, top+rows) of the sharp photo over the blurred background. The edge is
     * worked out per full-size pixel from the guided-filter coefficients.
     */
    fun composite(
        strip: IntArray, width: Int, height: Int, top: Int, rows: Int,
        bg: IntArray, bw: Int, bh: Int,
        coefA: FloatArray, coefB: FloatArray, sw: Int, sh: Int, feather: Float,
    ) {
        var i = 0
        for (y in top until top + rows) {
            val fy = ((y + 0.5f) * sh / height - 0.5f).coerceIn(0f, sh - 1f)
            val y0 = fy.toInt()
            val y1 = minOf(y0 + 1, sh - 1)
            val ty = fy - y0
            val gy = ((y + 0.5f) * bh / height - 0.5f).coerceIn(0f, bh - 1f)
            val v0 = gy.toInt()
            val v1 = minOf(v0 + 1, bh - 1)
            val tv = gy - v0
            for (x in 0 until width) {
                val fx = ((x + 0.5f) * sw / width - 0.5f).coerceIn(0f, sw - 1f)
                val x0 = fx.toInt()
                val x1 = minOf(x0 + 1, sw - 1)
                val tx = fx - x0
                val src = strip[i]
                val ca = lerp(
                    lerp(coefA[y0 * sw + x0], coefA[y0 * sw + x1], tx),
                    lerp(coefA[y1 * sw + x0], coefA[y1 * sw + x1], tx), ty,
                )
                val cb = lerp(
                    lerp(coefB[y0 * sw + x0], coefB[y0 * sw + x1], tx),
                    lerp(coefB[y1 * sw + x0], coefB[y1 * sw + x1], tx), ty,
                )
                val a = shape(ca * luminance(src) + cb, feather)
                if (a < 0.999f) {
                    val gx = ((x + 0.5f) * bw / width - 0.5f).coerceIn(0f, bw - 1f)
                    val u0 = gx.toInt()
                    val u1 = minOf(u0 + 1, bw - 1)
                    val tu = gx - u0
                    var out = 0xFF shl 24
                    for (shift in 16 downTo 0 step 8) {
                        val b = lerp(
                            lerp(ch(bg[v0 * bw + u0], shift), ch(bg[v0 * bw + u1], shift), tu),
                            lerp(ch(bg[v1 * bw + u0], shift), ch(bg[v1 * bw + u1], shift), tu),
                            tv,
                        )
                        out = out or ((lerp(b, ch(src, shift), a) + 0.5f).toInt() shl shift)
                    }
                    strip[i] = out
                }
                i++
            }
        }
    }

    private fun ch(c: Int, shift: Int) = ((c shr shift) and 255).toFloat()
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}
