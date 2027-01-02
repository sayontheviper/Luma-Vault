package com.example.camera

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Blends a normally exposed frame with darker and brighter ones of the same scene: shadows are
 * taken partly from the brighter frame and highlights partly from the darker one. Which to use is
 * decided from an edge-preserving map of the light, so there are no halos, and a frame is left out
 * where something moved.
 */
object HdrMerge {

    private const val SMALL_SIDE = 640
    private const val STRIP = 64
    private const val SHADOW_SHARE = 0.65f
    private const val HIGHLIGHT_SHARE = 0.6f
    /** Frames whose average is closer to the reference than this add nothing. */
    private const val SAME = 8f
    /** How far a pixel may be from what was expected before it counts as not matching. */
    private const val APART = 48
    /** A frame that fails to match in this share of the lit picture is left out altogether. */
    private const val MAX_APART = 0.2f

    private class Other(
        val frame: SuperRes.Frame,
        /** Levels of this frame as the reference exposure would have recorded them. */
        val toReference: IntArray,
        val brighter: Boolean,
        val motion: SuperRes.Motion,
        /** The most rows this frame is displaced by. */
        val reach: Int,
    )

    /** [frame] seen at the reference's brightness, so that the two can be lined up. */
    private class Matched(val frame: SuperRes.Frame, val levels: IntArray) : SuperRes.Frame {
        override val width get() = frame.width
        override val height get() = frame.height
        override fun read(dst: IntArray, top: Int, rows: Int) {
            frame.read(dst, top, rows)
            for (i in 0 until width * rows) {
                val c = dst[i]
                dst[i] = (0xFF shl 24) or (levels[(c shr 16) and 255] shl 16) or
                    (levels[(c shr 8) and 255] shl 8) or levels[c and 255]
            }
        }
    }

    private fun histogram(frame: SuperRes.Frame): IntArray {
        val counts = IntArray(256)
        val row = IntArray(frame.width)
        for (y in 0 until frame.height step max(1, frame.height / 256)) {
            frame.read(row, y, 1)
            for (c in row) counts[ImageEnhance.luma(c)]++
        }
        return counts
    }

    private fun average(counts: IntArray): Float {
        var sum = 0L
        var total = 0L
        for (level in counts.indices) {
            sum += level.toLong() * counts[level]
            total += counts[level]
        }
        return sum.toFloat() / total
    }

    /** For each level of [from], the level of [to] that the same share of pixels lie below. */
    private fun match(from: IntArray, to: IntArray): IntArray {
        val levels = IntArray(256)
        var below = 0L
        var level = 0
        var reached = to[0].toLong()
        for (v in 0..255) {
            val middle = below + from[v] / 2
            while (reached <= middle && level < 255) reached += to[++level]
            levels[v] = level
            below += from[v]
        }
        return levels
    }

    private fun ramp(from: Float, to: Float, x: Float): Float {
        val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Whether [frame], moved by [motion], shows the same things as [reference] where either is lit. */
    private fun linedUp(
        reference: SuperRes.Frame,
        frame: SuperRes.Frame,
        levels: IntArray,
        motion: SuperRes.Motion,
    ): Boolean {
        val width = reference.width
        val height = reference.height
        val own = IntArray(width)
        val other = IntArray(width)
        var lit = 0
        var apart = 0
        for (y in 0 until height step max(1, height / 96)) {
            reference.read(own, y, 1)
            for (x in 0 until width step max(1, width / 96)) {
                val ox = (x + motion.x(x.toFloat(), y.toFloat()) + 0.5f).toInt()
                val oy = (y + motion.y(x.toFloat(), y.toFloat()) + 0.5f).toInt()
                if (ox !in 0 until width || oy !in 0 until height) continue
                frame.read(other, oy, 1)
                val luma = ImageEnhance.luma(own[x])
                val expected = levels[ImageEnhance.luma(other[ox])]
                if (max(luma, expected) < 24) continue
                lit++
                if (abs(expected - luma) > APART) apart++
            }
        }
        return apart <= lit * MAX_APART
    }

    /**
     * Blends [others] into [reference] and hands the result to [write] a strip at a time; [write]
     * may overwrite the reference, as each strip is read before it is written. False, with nothing
     * written, if no frame differs enough in exposure to help.
     */
    fun merge(
        reference: SuperRes.Frame,
        others: List<SuperRes.Frame>,
        write: (pixels: IntArray, top: Int, rows: Int) -> Unit,
    ): Boolean {
        val width = reference.width
        val height = reference.height
        val base = histogram(reference)
        val used = others.filter { it.width == width && it.height == height }.mapNotNull { frame ->
            val counts = histogram(frame)
            val difference = average(counts) - average(base)
            if (abs(difference) < SAME) return@mapNotNull null
            val levels = match(counts, base)
            val motion = SuperRes.align(reference, Matched(frame, levels))
            // A night sky gives nothing to line up on, and a badly placed frame must not be used
            if (!linedUp(reference, frame, levels, motion)) return@mapNotNull null
            val reach = motion.dy.maxOf { abs(it) }.toInt() + 2
            Other(frame, levels, difference > 0, motion, reach)
        }
        if (used.isEmpty()) return false

        // The light map, from a small copy of the reference
        val step = max(1, max(width, height) / SMALL_SIDE)
        val sw = width / step
        val sh = height / step
        val small = FloatArray(sw * sh)
        val block = IntArray(width * step)
        for (sy in 0 until sh) {
            reference.read(block, sy * step, step)
            for (sx in 0 until sw) {
                var sum = 0
                for (y in 0 until step) for (x in 0 until step) sum += ImageEnhance.luma(block[y * width + sx * step + x])
                small[sy * sw + sx] = sum.toFloat() / (step * step)
            }
        }
        val plane = SkinSmoothing.plane(small, sw, sh, max(2, max(sw, sh) / 40), 30f)

        // Each strip reads only its own rows of the reference, so writing them back is safe even
        // when the result goes straight over it
        val xs = FloatArray(width) { it.toFloat() }
        Parallel.strips(height, STRIP) {
            val own = IntArray(width * STRIP)
            val rowsOf = used.map { IntArray(width * min(height, STRIP + 2 * it.reach)) }
            val tops = IntArray(used.size)
            val counts = IntArray(used.size)
            val moveX = Array(used.size) { FloatArray(width) }
            val moveY = Array(used.size) { FloatArray(width) }
            val sample = FloatArray(3)
            val process = { top: Int, rows: Int ->
                reference.read(own, top, rows)
                used.forEachIndexed { n, other ->
                    tops[n] = (top - other.reach).coerceIn(0, height - 1)
                    counts[n] = (top + rows + other.reach).coerceAtMost(height) - tops[n]
                    other.frame.read(rowsOf[n], tops[n], counts[n])
                }
                for (row in 0 until rows) {
                    val y = top + row
                    val my = ((y + 0.5f) / step - 0.5f).coerceIn(0f, sh - 1f)
                    val y0 = my.toInt()
                    val y1 = min(y0 + 1, sh - 1)
                    val ty = my - y0
                    used.forEachIndexed { n, other -> other.motion.row(xs, y.toFloat(), moveX[n], moveY[n], 0) }
                    for (x in 0 until width) {
                        val at = row * width + x
                        val c = own[at]
                        val mx = ((x + 0.5f) / step - 0.5f).coerceIn(0f, sw - 1f)
                        val x0 = mx.toInt()
                        val x1 = min(x0 + 1, sw - 1)
                        val tx = mx - x0
                        fun smooth(values: FloatArray): Float {
                            val upper = values[y0 * sw + x0] + (values[y0 * sw + x1] - values[y0 * sw + x0]) * tx
                            val lower = values[y1 * sw + x0] + (values[y1 * sw + x1] - values[y1 * sw + x0]) * tx
                            return upper + (lower - upper) * ty
                        }
                        val luma = ImageEnhance.luma(c).toFloat()
                        val light = smooth(plane.a) * luma + smooth(plane.b)
                        // Lifting true black only turns a night sky grey
                        val shadow = ramp(6f, 32f, light) * (1f - ramp(40f, 110f, light)) * SHADOW_SHARE
                        val bright = ramp(150f, 225f, light) * HIGHLIGHT_SHARE
                        if (shadow <= 0f && bright <= 0f) continue

                        var r = ((c shr 16) and 255).toFloat()
                        var g = ((c shr 8) and 255).toFloat()
                        var b = (c and 255).toFloat()
                        val ownR = r
                        val ownG = g
                        val ownB = b
                        for (n in used.indices) {
                            val other = used[n]
                            var weight = if (other.brighter) shadow else bright
                            if (weight <= 0f) continue
                            val fromX = x + moveX[n][x]
                            val fromY = y + moveY[n][x]
                            // Beyond its edge a frame has nothing: repeating the edge draws streaks
                            if (fromX < 0f || fromX > width - 1f || fromY < 0f || fromY > height - 1f) continue
                            read(rowsOf[n], width, counts[n], fromX, fromY - tops[n], sample)
                            // Black and clipped places are checked too, or something bright that
                            // moved would be painted over a dark sky
                            val expected = other.toReference[
                                (0.21f * sample[0] + 0.72f * sample[1] + 0.07f * sample[2]).toInt().coerceIn(0, 255),
                            ]
                            weight *= (1f - (abs(expected - luma) - 24f) / 32f).coerceIn(0f, 1f)
                            r += (sample[0] - ownR) * weight
                            g += (sample[1] - ownG) * weight
                            b += (sample[2] - ownB) * weight
                        }
                        own[at] = (c and (0xFF shl 24)) or ((r + 0.5f).toInt().coerceIn(0, 255) shl 16) or
                            ((g + 0.5f).toInt().coerceIn(0, 255) shl 8) or (b + 0.5f).toInt().coerceIn(0, 255)
                    }
                }
                write(own, top, rows)
            }
            process
        }
        return true
    }

    /** The colour at a point between pixels of [pixels], [rows] rows of [width]. */
    private fun read(pixels: IntArray, width: Int, rows: Int, x: Float, y: Float, out: FloatArray) {
        val cx = x.coerceIn(0f, width - 1f)
        val cy = y.coerceIn(0f, rows - 1f)
        val x0 = cx.toInt()
        val y0 = cy.toInt()
        val x1 = min(x0 + 1, width - 1)
        val y1 = min(y0 + 1, rows - 1)
        val fx = cx - x0
        val fy = cy - y0
        val a = pixels[y0 * width + x0]
        val b = pixels[y0 * width + x1]
        val c = pixels[y1 * width + x0]
        val d = pixels[y1 * width + x1]
        for (i in 0..2) {
            val shift = 16 - 8 * i
            val upper = ((a shr shift) and 255) + (((b shr shift) and 255) - ((a shr shift) and 255)) * fx
            val lower = ((c shr shift) and 255) + (((d shr shift) and 255) - ((c shr shift) and 255)) * fx
            out[i] = upper + (lower - upper) * fy
        }
    }
}
