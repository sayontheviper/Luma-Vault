package com.example.camera

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Pure pixel algorithms: auto tone, noise-aware sharpening and bicubic resampling. */
object ImageEnhance {

    internal class ResizePlan(
        internal val srcW: Int,
        internal val dstW: Int,
        internal val xIndex: IntArray,
        internal val xWeight: IntArray,
    )

    internal class ResizeWorkspace(dstW: Int) {
        internal val cache = Array(4) { IntArray(dstW * 3) }
        internal val cached = intArrayOf(-1, -1, -1, -1)
    }

    fun luma(c: Int): Int = (54 * ((c shr 16) and 255) + 183 * ((c shr 8) and 255) + 19 * (c and 255)) shr 8

    /**
     * Gentle tone curve from the frame's own histogram: restores black and white points and
     * lifts underexposed frames. The same curve is used on R, G and B, with no auto white balance.
     */
    fun toneCurve(sample: IntArray): IntArray {
        val hist = IntArray(256)
        for (c in sample) hist[luma(c)]++
        fun percentile(p: Float): Int {
            var seen = 0
            val target = (sample.size * p).toInt()
            for (i in 0..255) {
                seen += hist[i]
                if (seen > target) return i
            }
            return 255
        }
        val black = percentile(0.005f).coerceAtMost(18)
        val white = percentile(0.995f).coerceAtLeast(232)
        val median = ((percentile(0.5f) - black).toFloat() / (white - black)).coerceIn(0.02f, 1f)
        // A night picture is meant to be dark; brightening it only makes it flat
        val gamma = if (percentile(0.5f) >= SceneRules.DARK && median < 0.36f) sqrt(median / 0.36f).coerceAtLeast(0.85f) else 1f
        return IntArray(256) {
            val v = ((it - black).toFloat() / (white - black)).coerceIn(0f, 1f)
            (v.pow(gamma) * 255f + 0.5f).toInt()
        }
    }

    /** Luma of the dst.size pixels starting at [offset]. */
    fun lumaRow(src: IntArray, offset: Int, dst: IntArray) {
        for (x in dst.indices) dst[x] = luma(src[offset + x])
    }

    /**
     * Sharpens one row from the luma of itself and its neighbours. Tiny differences are left as
     * shot so fine texture survives, real edges are boosted, and the boost is limited to avoid halos.
     */
    fun sharpenRow(
        prev: IntArray, cur: IntArray, next: IntArray,
        src: IntArray, srcOffset: Int, out: IntArray, outOffset: Int, amount: Float,
    ) {
        val w = cur.size
        for (x in 0 until w) {
            val l = if (x > 0) x - 1 else 0
            val r = if (x < w - 1) x + 1 else x
            val blur = (prev[l] + 2 * prev[x] + prev[r] +
                2 * cur[l] + 4 * cur[x] + 2 * cur[r] +
                next[l] + 2 * next[x] + next[r]) / 16f
            val detail = cur[x] - blur
            val delta = if (abs(detail) < 3f) 0f else (amount * detail).coerceIn(-22f, 22f)
            val d = delta.toInt()
            val c = src[srcOffset + x]
            out[outOffset + x] = (0xFF shl 24) or
                ((((c shr 16) and 255) + d).coerceIn(0, 255) shl 16) or
                ((((c shr 8) and 255) + d).coerceIn(0, 255) shl 8) or
                ((c and 255) + d).coerceIn(0, 255)
        }
    }

    /** Output size with the same aspect ratio and at least [pixels] pixels. */
    fun sizeFor(width: Int, height: Int, pixels: Long): Pair<Int, Int> {
        val scale = sqrt(pixels.toDouble() / (width.toLong() * height))
        var w = ceil(width * scale - 1e-6).toInt()
        val h = ceil(height * scale - 1e-6).toInt()
        while (w.toLong() * h < pixels) w++
        return w to h
    }

    /** Catmull-Rom weights for the four samples around fraction [t]. */
    fun cubicWeights(t: Float, out: FloatArray, at: Int) {
        val t2 = t * t
        val t3 = t2 * t
        out[at] = -0.5f * t3 + t2 - 0.5f * t
        out[at + 1] = 1.5f * t3 - 2.5f * t2 + 1f
        out[at + 2] = -1.5f * t3 + 2f * t2 + 0.5f * t
        out[at + 3] = 0.5f * t3 - 0.5f * t2
    }

    internal fun resizePlan(srcW: Int, dstW: Int): ResizePlan {
        val xIndex = IntArray(dstW * 4)
        val xWeight = IntArray(dstW * 4)
        val weights = FloatArray(4)
        for (x in 0 until dstW) {
            val f = ((x + 0.5f) * srcW / dstW - 0.5f).coerceIn(0f, srcW - 1f)
            val x0 = f.toInt()
            cubicWeights(f - x0, weights, 0)
            for (k in 0..3) {
                xIndex[x * 4 + k] = (x0 + k - 1).coerceIn(0, srcW - 1)
                xWeight[x * 4 + k] = (weights[k] * 256f).roundToInt()
            }
        }
        return ResizePlan(srcW, dstW, xIndex, xWeight)
    }

    internal fun resizeWorkspace(plan: ResizePlan) = ResizeWorkspace(plan.dstW)

    /**
     * Bicubic resample of destination rows [top, top+rows). [src] holds source rows starting
     * at [srcTop] and must cover every row these destination rows sample.
     */
    fun resizeRows(
        src: IntArray, srcW: Int, srcH: Int, srcTop: Int,
        dst: IntArray, dstW: Int, dstH: Int, top: Int, rows: Int,
    ) {
        val plan = resizePlan(srcW, dstW)
        resizeRows(src, srcW, srcH, srcTop, dst, dstW, dstH, top, rows, plan, resizeWorkspace(plan))
    }

    internal fun resizeRows(
        src: IntArray, srcW: Int, srcH: Int, srcTop: Int,
        dst: IntArray, dstW: Int, dstH: Int, top: Int, rows: Int,
        plan: ResizePlan, workspace: ResizeWorkspace,
    ) {
        require(plan.srcW == srcW && plan.dstW == dstW) { "Resize plan dimensions do not match" }
        val xIndex = plan.xIndex
        val xWeight = plan.xWeight
        val weights = FloatArray(4)
        // Across first, then down: each source row is widened once and reused by the rows
        // that need it. Fixed point (8 bits per pass) keeps it quick.
        val cache = workspace.cache
        val cached = workspace.cached
        fun widened(sy: Int): IntArray {
            val slot = sy and 3
            val out = cache[slot]
            if (cached[slot] == sy) return out
            cached[slot] = sy
            val line = (sy - srcTop) * srcW
            for (x in 0 until dstW) {
                var r = 0
                var g = 0
                var b = 0
                for (i in x * 4 until x * 4 + 4) {
                    val c = src[line + xIndex[i]]
                    val w = xWeight[i]
                    r += w * ((c shr 16) and 255)
                    g += w * ((c shr 8) and 255)
                    b += w * (c and 255)
                }
                out[x * 3] = r
                out[x * 3 + 1] = g
                out[x * 3 + 2] = b
            }
            return out
        }
        for (row in 0 until rows) {
            val f = ((top + row + 0.5f) * srcH / dstH - 0.5f).coerceIn(0f, srcH - 1f)
            val y0 = f.toInt()
            cubicWeights(f - y0, weights, 0)
            val w0 = (weights[0] * 256f).roundToInt()
            val w1 = (weights[1] * 256f).roundToInt()
            val w2 = (weights[2] * 256f).roundToInt()
            val w3 = (weights[3] * 256f).roundToInt()
            val a = widened((y0 - 1).coerceIn(0, srcH - 1))
            val b = widened(y0)
            val c = widened((y0 + 1).coerceIn(0, srcH - 1))
            val d = widened((y0 + 2).coerceIn(0, srcH - 1))
            val start = row * dstW
            for (x in 0 until dstW) {
                val i = x * 3
                val red = (w0 * a[i] + w1 * b[i] + w2 * c[i] + w3 * d[i] + 32768) shr 16
                val green = (w0 * a[i + 1] + w1 * b[i + 1] + w2 * c[i + 1] + w3 * d[i + 1] + 32768) shr 16
                val blue = (w0 * a[i + 2] + w1 * b[i + 2] + w2 * c[i + 2] + w3 * d[i + 2] + 32768) shr 16
                dst[start + x] = (0xFF shl 24) or (red.coerceIn(0, 255) shl 16) or
                    (green.coerceIn(0, 255) shl 8) or blue.coerceIn(0, 255)
            }
        }
    }
}
