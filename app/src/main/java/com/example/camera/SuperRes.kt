package com.example.camera

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Multi-frame super resolution. Hand shake moves each frame of a burst by a fraction of a pixel,
 * so together the frames sample more of the scene than any one of them. The frames are aligned
 * to the first, then the enlarged image is corrected until, shrunk back down, it matches each of
 * them. Where something moved, that frame is ignored.
 */
object SuperRes {

    /** Rows of one frame, so that full frames need not be copied into arrays. */
    interface Frame {
        val width: Int
        val height: Int
        fun read(dst: IntArray, top: Int, rows: Int)
    }

    private const val CELL = 8          // shrink factor of the coarse search
    private const val GRID = 64         // spacing of motion measurements, in frame pixels
    private const val WINDOW = 40       // size of each measured patch
    private const val MARGIN = 8        // extra output rows around a strip
    private const val ITERATIONS = 1
    private const val GAIN = 1.6f

    /** How far each part of the first frame moved in another one. */
    class Motion(val cols: Int, val rows: Int, val dx: FloatArray, val dy: FloatArray, val offset: Float) {
        private fun at(field: FloatArray, x: Float, y: Float): Float {
            val gx = ((x - GRID / 2f) / GRID).coerceIn(0f, cols - 1f)
            val gy = ((y - GRID / 2f) / GRID).coerceIn(0f, rows - 1f)
            val x0 = gx.toInt()
            val y0 = gy.toInt()
            val x1 = minOf(x0 + 1, cols - 1)
            val y1 = minOf(y0 + 1, rows - 1)
            val fx = gx - x0
            val fy = gy - y0
            val top = field[y0 * cols + x0] * (1 - fx) + field[y0 * cols + x1] * fx
            val bottom = field[y1 * cols + x0] * (1 - fx) + field[y1 * cols + x1] * fx
            return top * (1 - fy) + bottom * fy
        }

        fun x(px: Float, py: Float) = at(dx, px, py)
        fun y(px: Float, py: Float) = at(dy, px, py)

        /** The whole row [py] at once, sampled at [xs]; far cheaper than pixel by pixel. */
        fun row(xs: FloatArray, py: Float, outX: FloatArray, outY: FloatArray, offset: Int) {
            val gy = ((py - GRID / 2f) / GRID).coerceIn(0f, rows - 1f)
            val y0 = gy.toInt()
            val y1 = minOf(y0 + 1, rows - 1)
            val fy = gy - y0
            val lineX = FloatArray(cols + 1) { c ->
                val i = minOf(c, cols - 1)
                dx[y0 * cols + i] * (1 - fy) + dx[y1 * cols + i] * fy
            }
            val lineY = FloatArray(cols + 1) { c ->
                val i = minOf(c, cols - 1)
                dy[y0 * cols + i] * (1 - fy) + dy[y1 * cols + i] * fy
            }
            for (n in xs.indices) {
                val gx = ((xs[n] - GRID / 2f) / GRID).coerceIn(0f, cols - 1f)
                val x0 = gx.toInt()
                val fx = gx - x0
                outX[offset + n] = lineX[x0] + (lineX[x0 + 1] - lineX[x0]) * fx
                outY[offset + n] = lineY[x0] + (lineY[x0 + 1] - lineY[x0]) * fx
            }
        }
    }

    private class Plane(val width: Int, val height: Int, val data: FloatArray) {
        fun sample(x: Float, y: Float): Float {
            val cx = x.coerceIn(0f, width - 1f)
            val cy = y.coerceIn(0f, height - 1f)
            val x0 = cx.toInt()
            val y0 = cy.toInt()
            val right = if (x0 < width - 1) 1 else 0
            val down = if (y0 < height - 1) width else 0
            val fx = cx - x0
            val fy = cy - y0
            val i = y0 * width + x0
            val a = data[i] + (data[i + right] - data[i]) * fx
            val b = data[i + down] + (data[i + down + right] - data[i + down]) * fx
            return a + (b - a) * fy
        }
    }

    private fun luma(c: Int): Float =
        (54 * ((c shr 16) and 255) + 183 * ((c shr 8) and 255) + 19 * (c and 255)) / 256f

    /** Frame shrunk by [CELL] in both directions. */
    private fun shrink(frame: Frame): Plane {
        val w = frame.width / CELL
        val h = frame.height / CELL
        val out = FloatArray(w * h)
        Parallel.strips(h, 16) {
            val line = IntArray(frame.width * CELL)
            val process = { top: Int, rows: Int ->
                for (y in top until top + rows) {
                    frame.read(line, y * CELL, CELL)
                    for (x in 0 until w) {
                        var sum = 0f
                        for (j in 0 until CELL) for (i in 0 until CELL) sum += luma(line[j * frame.width + x * CELL + i])
                        out[y * w + x] = sum / (CELL * CELL)
                    }
                }
            }
            process
        }
        return Plane(w, h, out)
    }

    /** Best whole-cell shift of the area around (cx, cy), searching [range] cells around the guess. */
    private fun search(
        a: Plane, b: Plane, cx: Int, cy: Int, half: Int, guessX: Int, guessY: Int, range: Int, step: Int, needed: Int = 8,
    ): FloatArray {
        val size = 2 * range + 1
        val cost = FloatArray(size * size) { Float.MAX_VALUE }
        var best = range * size + range
        for (sy in 0 until size) for (sx in 0 until size) {
            val ox = guessX + sx - range
            val oy = guessY + sy - range
            var sum = 0f
            var count = 0
            var y = maxOf(cy - half, 0, -oy)
            while (y < minOf(cy + half, a.height, b.height - oy)) {
                var x = maxOf(cx - half, 0, -ox)
                while (x < minOf(cx + half, a.width, b.width - ox)) {
                    sum += abs(a.data[y * a.width + x] - b.data[(y + oy) * b.width + x + ox])
                    count++
                    x += step
                }
                y += step
            }
            if (count >= needed) cost[sy * size + sx] = sum / count
            if (cost[sy * size + sx] < cost[best]) best = sy * size + sx
        }
        val bx = best % size
        val by = best / size
        // A parabola through the neighbours places the minimum between cells
        fun fraction(before: Float, mid: Float, after: Float): Float {
            if (before == Float.MAX_VALUE || after == Float.MAX_VALUE) return 0f
            val curve = before - 2 * mid + after
            return if (curve <= 0f) 0f else (0.5f * (before - after) / curve).coerceIn(-0.5f, 0.5f)
        }
        val fx = if (bx in 1 until size - 1) fraction(cost[best - 1], cost[best], cost[best + 1]) else 0f
        val fy = if (by in 1 until size - 1) fraction(cost[best - size], cost[best], cost[best + size]) else 0f
        return floatArrayOf(guessX + bx - range + fx, guessY + by - range + fy)
    }

    /** Motion of [other] against [reference], coarse to fine. */
    fun align(reference: Frame, other: Frame): Motion =
        align(reference, other, shrink(reference), shrink(other))

    private fun align(reference: Frame, other: Frame, a: Plane, b: Plane): Motion {
        val w = reference.width
        val h = reference.height
        val cols = maxOf(1, w / GRID)
        val rows = maxOf(1, h / GRID)
        val dx = FloatArray(cols * rows)
        val dy = FloatArray(cols * rows)

        // Whole-frame shift first: hands can drift a long way between frames
        // Only shifts that leave most of the frame overlapping are believable
        val short = minOf(a.width, a.height)
        val step = maxOf(1, short / 90)
        val global = search(
            a, b, a.width / 2, a.height / 2, maxOf(a.width, a.height), 0, 0,
            minOf(24, short / 4), step, (a.width / step) * (a.height / step) / 3,
        )
        val gx = global[0].roundToInt()
        val gy = global[1].roundToInt()

        var meanA = 0.0
        var meanB = 0.0
        for (v in a.data) meanA += v
        for (v in b.data) meanB += v
        val offset = (meanB / b.data.size - meanA / a.data.size).toFloat()

        Parallel.strips(rows, 1) {
            val process = { row: Int, _: Int ->
                val top = (row * GRID + GRID / 2 - WINDOW / 2).coerceIn(0, maxOf(0, h - WINDOW))
                val bandRows = minOf(WINDOW + 2, h - top)
                val refLine = IntArray(w * bandRows)
                reference.read(refLine, top, bandRows)
                val refBand = Plane(w, bandRows, FloatArray(refLine.size) { luma(refLine[it]) })

                val coarse = Array(cols) { col ->
                    search(
                        a, b, (col * GRID + GRID / 2) / CELL, (row * GRID + GRID / 2) / CELL,
                        6, gx, gy, 3, 1,
                    )
                }
                val reach = coarse.maxOf { abs(it[1] * CELL - gy * CELL) }.toInt() + 6
                val otherTop = (top + gy * CELL - reach).coerceIn(0, h - 1)
                val otherRows = (bandRows + 2 * reach).coerceAtMost(h - otherTop).coerceAtLeast(1)
                val otherLine = IntArray(w * otherRows)
                other.read(otherLine, otherTop, otherRows)
                val otherBand = Plane(w, otherRows, FloatArray(otherLine.size) { luma(otherLine[it]) - offset })

                for (col in 0 until cols) {
                    val left = (col * GRID + GRID / 2 - WINDOW / 2).coerceIn(1, maxOf(1, w - WINDOW - 1))

                    // Lucas-Kanade: refine a shift to a fraction of a pixel, and say how well it fits
                    fun refine(startU: Float, startV: Float): FloatArray {
                        var u = startU
                        var v = startV
                        var fit = Float.MAX_VALUE
                        for (iteration in 0 until 8) {
                            var xx = 0f
                            var xy = 0f
                            var yy = 0f
                            var xe = 0f
                            var ye = 0f
                            var total = 0f
                            var count = 0
                            for (y in 1 until bandRows - 1) {
                                val oy = y + top + v - otherTop
                                if (oy < 0f || oy > otherRows - 1f) continue
                                for (x in left until minOf(left + WINDOW, w - 1)) {
                                    if (x + u < 0f || x + u > w - 1f) continue
                                    val i = y * w + x
                                    val ix = (refBand.data[i + 1] - refBand.data[i - 1]) / 2f
                                    val iy = (refBand.data[i + w] - refBand.data[i - w]) / 2f
                                    val error = otherBand.sample(x + u, oy) - refBand.data[i]
                                    xx += ix * ix
                                    xy += ix * iy
                                    yy += iy * iy
                                    xe += ix * error
                                    ye += iy * error
                                    total += abs(error)
                                    count++
                                }
                            }
                            if (count < WINDOW * WINDOW / 4) return floatArrayOf(startU, startV, Float.MAX_VALUE)
                            fit = total / count
                            val det = xx * yy - xy * xy
                            // Flat areas say nothing about motion: keep the starting answer
                            if (det < 1e5f) break
                            val stepU = ((yy * xe - xy * ye) / det).coerceIn(-2f, 2f)
                            val stepV = ((xx * ye - xy * xe) / det).coerceIn(-2f, 2f)
                            u -= stepU
                            v -= stepV
                            if (abs(stepU) + abs(stepV) < 0.02f) break
                        }
                        if (abs(u - startU) > 6f || abs(v - startV) > 6f) return floatArrayOf(startU, startV, fit)
                        return floatArrayOf(u, v, fit)
                    }

                    // Repeating patterns can fool the local search, so also try the whole-frame shift
                    val local = refine(coarse[col][0] * CELL, coarse[col][1] * CELL)
                    val whole = refine(global[0] * CELL, global[1] * CELL)
                    val best = if (local[2] < whole[2] * 0.9f) local else whole
                    val u = best[0]
                    val v = best[1]
                    dx[row * cols + col] = u
                    dy[row * cols + col] = v
                }
            }
            process
        }
        smooth(dx, cols, rows)
        smooth(dy, cols, rows)
        return Motion(cols, rows, dx, dy, offset)
    }

    /**
     * Camera shake moves the frame smoothly (shift, turn, zoom), so a plane is fitted to the
     * measurements and those far from it are replaced. Something really moving then fails the
     * brightness check during the merge.
     */
    private fun smooth(field: FloatArray, cols: Int, rows: Int) {
        val middle = field.sortedArray()[field.size / 2]
        var a = middle.toDouble()
        var b = 0.0
        var c = 0.0
        val x = DoubleArray(field.size) { it % cols - (cols - 1) / 2.0 }
        val y = DoubleArray(field.size) { it / cols - (rows - 1) / 2.0 }
        repeat(8) {
            // Weighted least squares; distant points count for little
            val m = Array(3) { DoubleArray(4) }
            for (i in field.indices) {
                val r = field[i] - (a + b * x[i] + c * y[i])
                val weight = 1.0 / (1.0 + (r / 0.4) * (r / 0.4))
                val row = doubleArrayOf(1.0, x[i], y[i])
                for (j in 0..2) {
                    for (k in 0..2) m[j][k] += weight * row[j] * row[k]
                    m[j][3] += weight * row[j] * field[i]
                }
            }
            for (j in 0..2) m[j][j] += 1e-3
            for (j in 0..2) for (k in 0..2) if (k != j) {
                val f = m[k][j] / m[j][j]
                for (n in 0..3) m[k][n] -= f * m[j][n]
            }
            a = m[0][3] / m[0][0]
            b = m[1][3] / m[1][1]
            c = m[2][3] / m[2][2]
        }
        for (i in field.indices) {
            val plane = (a + b * x[i] + c * y[i]).toFloat()
            if (abs(field[i] - plane) > 0.6f) field[i] = plane
        }
    }

    /**
     * Merges [frames] (the first is the reference) into an image of [dstW] x [dstH].
     * [write] receives finished rows and may be called from several threads.
     */
    fun merge(
        frames: List<Frame>,
        dstW: Int,
        dstH: Int,
        write: (pixels: IntArray, top: Int, rows: Int) -> Unit,
    ) = merge(frames, dstW, dstH, 64, write)

    /** As above, working [stripRows] output rows at a time; the result must not depend on it. */
    fun merge(
        frames: List<Frame>,
        dstW: Int,
        dstH: Int,
        stripRows: Int,
        write: (pixels: IntArray, top: Int, rows: Int) -> Unit,
    ) {
        val reference = frames[0]
        val srcW = reference.width
        val srcH = reference.height
        val small = shrink(reference)
        val motions = frames.drop(1).map { align(reference, it, small, shrink(it)) }
        val scaleX = dstW.toFloat() / srcW
        val scaleY = dstH.toFloat() / srcH

        // Each thread holds tens of megabytes of working rows
        val threads = (Runtime.getRuntime().maxMemory() / 2 / (48L shl 20)).toInt()
        Parallel.strips(dstH, stripRows, threads) {
            val process = { top: Int, rows: Int ->
                val from = maxOf(0, top - MARGIN)
                val to = minOf(dstH, top + rows + MARGIN)
                val height = to - from

                // Rows of the reference frame under this strip
                val refTop = maxOf(0, floor((from + 0.5f) / scaleY - 3f).toInt())
                val refEnd = minOf(srcH, ceil((to + 0.5f) / scaleY + 3f).toInt())
                val refPixels = IntArray(srcW * (refEnd - refTop))
                reference.read(refPixels, refTop, refEnd - refTop)
                val refLuma = Plane(srcW, refEnd - refTop, FloatArray(refPixels.size) { luma(refPixels[it]) })

                // Start from the bicubic enlargement of the reference
                val colour = IntArray(dstW * height)
                ImageEnhance.resizeRows(refPixels, srcW, srcH, refTop, colour, dstW, dstH, from, height)
                val start = FloatArray(colour.size) { luma(colour[it]) }
                val estimate = Plane(dstW, height, start.copyOf())

                // For each other frame: its pixels near this strip, and how far to trust each one
                class View(val motion: Motion, val top: Int, val pixels: Plane, val trust: Plane)
                val views = frames.drop(1).mapIndexed { index, frame ->
                    val motion = motions[index]
                    var low = Float.MAX_VALUE
                    var high = -Float.MAX_VALUE
                    var x = 0
                    while (x < srcW + GRID) {
                        for (y in intArrayOf(refTop, (refTop + refEnd) / 2, refEnd)) {
                            val d = motion.y(x.toFloat(), y.toFloat())
                            low = minOf(low, d)
                            high = maxOf(high, d)
                        }
                        x += GRID / 2
                    }
                    val viewTop = floor(refTop + low - 4f).toInt().coerceIn(0, srcH - 1)
                    val viewEnd = ceil(refEnd + high + 4f).toInt().coerceIn(viewTop + 1, srcH)
                    val line = IntArray(srcW * (viewEnd - viewTop))
                    frame.read(line, viewTop, viewEnd - viewTop)
                    val pixels = Plane(srcW, viewEnd - viewTop, FloatArray(line.size) { luma(line[it]) - motion.offset })

                    // Trust map over the reference rows: low where local brightness disagrees
                    val h = refEnd - refTop
                    val difference = FloatArray(srcW * h)
                    for (y in 0 until h) for (i in 0 until srcW) {
                        val px = i.toFloat()
                        val py = (y + refTop).toFloat()
                        val qx = px + motion.x(px, py)
                        val qy = py + motion.y(px, py)
                        difference[y * srcW + i] = if (qx < 0f || qy < 0f || qx > srcW - 1f || qy > srcH - 1f) {
                            255f
                        } else {
                            pixels.sample(qx, qy - viewTop) - refLuma.data[y * srcW + i]
                        }
                    }
                    val trust = FloatArray(srcW * h)
                    val ref = refLuma.data
                    for (y in 0 until h) for (i in 0 until srcW) {
                        var signed = 0f
                        var unsigned = 0f
                        var detail = 0f
                        for (j in -1..1) for (k in -1..1) {
                            val at = (y + j).coerceIn(0, h - 1) * srcW + (i + k).coerceIn(0, srcW - 1)
                            signed += difference[at]
                            unsigned += abs(difference[at])
                            if (at % srcW < srcW - 1) detail += abs(ref[at + 1] - ref[at])
                            if (at + srcW < ref.size) detail += abs(ref[at + srcW] - ref[at])
                        }
                        // Busy areas may differ a little more; a shift of brightness may not
                        val brightness = (16f - abs(signed) / 9f) / 8f
                        val texture = (8f + 0.3f * detail / 9f - unsigned / 9f) / 6f
                        trust[y * srcW + i] = minOf(brightness, texture).coerceIn(0f, 1f)
                    }
                    View(motion, viewTop, pixels, Plane(srcW, h, trust))
                }

                // Where each pixel falls never changes between passes, so work it out once.
                // Back: frame pixel to estimate. Onto: estimate pixel to the frame's error rows.
                // A moved frame shows this strip on other rows than the reference does, so its
                // errors are kept for its own rows [errorTop, errorTop + errorRows).
                val highSize = dstW * height
                class Map(
                    val view: View?, val errorTop: Int, val errorRows: Int,
                    val backX: FloatArray, val backY: FloatArray,
                    val ontoX: FloatArray, val ontoY: FloatArray, val trust: FloatArray,
                )
                // Positions of output pixels in reference coordinates
                val px = FloatArray(dstW) { (it + 0.5f) / scaleX - 0.5f }
                val lowXs = FloatArray(srcW) { it.toFloat() }
                val maps = (listOf<View?>(null) + views).map { view ->
                    val errorTop = view?.top ?: refTop
                    val errorRows = view?.pixels?.height ?: (refEnd - refTop)
                    val lowSize = srcW * errorRows
                    val backX = FloatArray(lowSize)
                    val backY = FloatArray(lowSize)
                    if (view != null) {
                        for (row in 0 until errorRows) {
                            // Motion is measured at reference positions, so step back to there first
                            val y = (row + errorTop).toFloat()
                            val there = y - view.motion.y(srcW / 2f, y)
                            view.motion.row(lowXs, there, backX, backY, row * srcW)
                        }
                    }
                    for (i in 0 until lowSize) {
                        val ux = (i % srcW) - backX[i]
                        val uy = (i / srcW + errorTop) - backY[i]
                        backX[i] = (ux + 0.5f) * scaleX - 0.5f
                        backY[i] = (uy + 0.5f) * scaleY - 0.5f - from
                    }
                    val ontoX = FloatArray(highSize)
                    val ontoY = FloatArray(highSize)
                    val trust = FloatArray(highSize)
                    for (row in 0 until height) {
                        val y = (from + row + 0.5f) / scaleY - 0.5f
                        val start = row * dstW
                        if (view != null) view.motion.row(px, y, ontoX, ontoY, start)
                        for (x in 0 until dstW) {
                            val i = start + x
                            ontoX[i] += px[x]
                            ontoY[i] += y - errorTop
                            trust[i] = view?.trust?.sample(px[x], y - refTop) ?: 1f
                        }
                    }
                    Map(view, errorTop, errorRows, backX, backY, ontoX, ontoY, trust)
                }

                val correction = FloatArray(highSize)
                val weight = FloatArray(highSize)
                val residual = FloatArray(srcW * maps.maxOf { it.errorRows })
                // Half a frame pixel, in estimate pixels
                val stepX = scaleX / 4f
                val stepY = scaleY / 4f

                repeat(ITERATIONS) {
                    correction.fill(0f)
                    weight.fill(0f)
                    for (map in maps) {
                        val view = map.view
                        // What this frame would look like if the estimate were right, against what it saw
                        for (i in 0 until srcW * map.errorRows) {
                            val x = map.backX[i]
                            val y = map.backY[i]
                            val sim = estimate.sample(x - stepX, y - stepY) + estimate.sample(x + stepX, y - stepY) +
                                estimate.sample(x - stepX, y + stepY) + estimate.sample(x + stepX, y + stepY)
                            val seen = if (view == null) refLuma.data[i]
                            else view.pixels.data[i]
                            residual[i] = seen - sim / 4f
                        }
                        val error = Plane(srcW, map.errorRows, residual)
                        for (i in 0 until highSize) {
                            val trust = map.trust[i]
                            if (trust <= 0f) continue
                            correction[i] += trust * error.sample(map.ontoX[i], map.ontoY[i])
                            weight[i] += trust
                        }
                    }
                    for (i in correction.indices) {
                        estimate.data[i] = (estimate.data[i] + GAIN * correction[i] / weight[i]).coerceIn(0f, 255f)
                    }
                }

                // Add the recovered detail to all three channels, keeping the colour
                val out = IntArray(dstW * rows)
                val skip = (top - from) * dstW
                for (i in out.indices) {
                    val c = colour[i + skip]
                    val d = (estimate.data[i + skip] - start[i + skip]).roundToInt()
                    out[i] = (0xFF shl 24) or
                        ((((c shr 16) and 255) + d).coerceIn(0, 255) shl 16) or
                        ((((c shr 8) and 255) + d).coerceIn(0, 255) shl 8) or
                        ((c and 255) + d).coerceIn(0, 255)
                }
                write(out, top, rows)
            }
            process
        }
    }
}
