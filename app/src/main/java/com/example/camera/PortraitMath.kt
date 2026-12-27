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

    /** Guided filter: snaps the soft ML mask onto real luminance edges (hair, shoulders). */
    fun refineMask(pixels: IntArray, mask: FloatArray, w: Int, h: Int, r: Int = 8, eps: Float = 0.001f): FloatArray {
        val n = w * h
        val lum = FloatArray(n) {
            val c = pixels[it]
            (0.299f * ((c shr 16) and 255) + 0.587f * ((c shr 8) and 255) + 0.114f * (c and 255)) / 255f
        }
        val mI = boxMean(lum, w, h, r)
        val mP = boxMean(mask, w, h, r)
        val mIP = boxMean(FloatArray(n) { lum[it] * mask[it] }, w, h, r)
        val mII = boxMean(FloatArray(n) { lum[it] * lum[it] }, w, h, r)
        val a = FloatArray(n) { (mIP[it] - mI[it] * mP[it]) / (mII[it] - mI[it] * mI[it] + eps) }
        val b = FloatArray(n) { mP[it] - a[it] * mI[it] }
        val mA = boxMean(a, w, h, r)
        val mB = boxMean(b, w, h, r)
        return FloatArray(n) { (mA[it] * lum[it] + mB[it]).coerceIn(0f, 1f) }
    }

    /** Turns confidence into alpha; larger [feather] gives a softer subject edge. */
    fun shapeAlpha(mask: FloatArray, feather: Float): FloatArray {
        val half = 0.08f + 0.3f * feather.coerceIn(0f, 1f)
        return FloatArray(mask.size) {
            val t = ((mask[it] - (0.5f - half)) / (2f * half)).coerceIn(0f, 1f)
            t * t * (3f - 2f * t)
        }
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

    /** Follows movement at once and only averages out small flicker, so edges do not trail. */
    fun stabilize(mask: FloatArray, previous: FloatArray?) {
        if (previous == null || previous.size != mask.size) return
        for (i in mask.indices) {
            if (kotlin.math.abs(mask[i] - previous[i]) < 0.2f) mask[i] = (mask[i] + previous[i]) * 0.5f
        }
    }

    /**
     * Preview overlay: blurred background with a clear hole over the subject. The colour is
     * blurred at half size (it is soft anyway) while the edge stays at full mask resolution.
     */
    fun previewOverlay(pixels: IntArray, mask: FloatArray, w: Int, h: Int, feather: Float, radius: Int): IntArray {
        val alpha = shapeAlpha(mask, feather)
        val hw = w / 2
        val hh = h / 2
        val halfPixels = IntArray(hw * hh) { pixels[(it / hw) * 2 * w + (it % hw) * 2] }
        val halfAlpha = FloatArray(hw * hh) { alpha[(it / hw) * 2 * w + (it % hw) * 2] }
        val blurred = blurBackground(halfPixels, halfAlpha, hw, hh, maxOf(1, radius / 2), passes = 2)
        return IntArray(w * h) {
            val a = ((1f - alpha[it]) * 255f).toInt()
            val color = blurred[minOf(it / w / 2, hh - 1) * hw + minOf(it % w / 2, hw - 1)]
            (color and 0x00FFFFFF) or (a shl 24)
        }
    }

    /** Blends rows [top, top+rows) of the sharp photo over the low-res blurred background. */
    fun composite(
        strip: IntArray, width: Int, height: Int, top: Int, rows: Int,
        bg: IntArray, alpha: FloatArray, sw: Int, sh: Int,
    ) {
        var i = 0
        for (y in top until top + rows) {
            val fy = ((y + 0.5f) * sh / height - 0.5f).coerceIn(0f, sh - 1f)
            val y0 = fy.toInt()
            val y1 = minOf(y0 + 1, sh - 1)
            val ty = fy - y0
            for (x in 0 until width) {
                val fx = ((x + 0.5f) * sw / width - 0.5f).coerceIn(0f, sw - 1f)
                val x0 = fx.toInt()
                val x1 = minOf(x0 + 1, sw - 1)
                val tx = fx - x0
                val a = lerp(
                    lerp(alpha[y0 * sw + x0], alpha[y0 * sw + x1], tx),
                    lerp(alpha[y1 * sw + x0], alpha[y1 * sw + x1], tx),
                    ty,
                )
                if (a < 0.999f) {
                    val src = strip[i]
                    var out = 0xFF shl 24
                    for (shift in intArrayOf(16, 8, 0)) {
                        val b = lerp(
                            lerp(ch(bg[y0 * sw + x0], shift), ch(bg[y0 * sw + x1], shift), tx),
                            lerp(ch(bg[y1 * sw + x0], shift), ch(bg[y1 * sw + x1], shift), tx),
                            ty,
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
