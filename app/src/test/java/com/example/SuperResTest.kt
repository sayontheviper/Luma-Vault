package com.example

import com.example.camera.ImageEnhance
import com.example.camera.SuperRes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** Shoots a synthetic scene with a shaking "camera" and checks the merge recovers more of it. */
class SuperResTest {

    private val dstW = 544
    private val dstH = 408
    private val srcW = 384
    private val srcH = 288
    private val scale = dstW.toDouble() / srcW
    private val random = Random(5)

    private val noise = Array(dstH + 64) { DoubleArray(dstW + 64) { random.nextGaussian() } }

    /** Fine stripes, rings and speckle, as a continuous function of position in output pixels. */
    private fun scene(x: Double, y: Double): Double = when {
        y < dstH / 3 -> 128 + 80 * sin(x * 2 * PI / (3.3 + x / 130))
        y < 2 * dstH / 3 -> 128 + 80 * sin(hypot(x - 270, y - 204).let { it * it } * PI / 1400)
        else -> {
            val gx = (x + 32) / 2
            val gy = (y + 32) / 2
            val x0 = floor(gx).toInt().coerceIn(0, dstW / 2)
            val y0 = floor(gy).toInt().coerceIn(0, dstH / 2)
            val fx = gx - floor(gx)
            val fy = gy - floor(gy)
            val a = noise[y0][x0] * (1 - fx) + noise[y0][x0 + 1] * fx
            val b = noise[y0 + 1][x0] * (1 - fx) + noise[y0 + 1][x0 + 1] * fx
            128 + 55 * (a * (1 - fy) + b * fy)
        }
    }

    private fun grey(v: Double): Int {
        val g = (v + 0.5).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (g shl 16) or (g shl 8) or g
    }

    private class Pixels(override val width: Int, override val height: Int, val data: IntArray) : SuperRes.Frame {
        override fun read(dst: IntArray, top: Int, rows: Int) {
            data.copyInto(dst, 0, top * width, (top + rows) * width)
        }
    }

    /** One exposure of the scene, moved by (dx, dy) sensor pixels. */
    private fun shoot(dx: Double, dy: Double) = Pixels(srcW, srcH, IntArray(srcW * srcH) { i ->
        var sum = 0.0
        for (v in 0..3) for (u in 0..3) {
            val x = (i % srcW + (u + 0.5) / 4 - dx) * scale
            val y = (i / srcW + (v + 0.5) / 4 - dy) * scale
            sum += scene(x, y)
        }
        grey(sum / 16 + random.nextGaussian() * 1.5)
    })

    private val truth = IntArray(dstW * dstH) { grey(scene(it % dstW + 0.5, it / dstW + 0.5)) }

    private fun psnr(image: IntArray): Double {
        var sum = 0.0
        var count = 0
        for (y in 24 until dstH - 24) for (x in 24 until dstW - 24) {
            val d = (image[y * dstW + x] and 255) - (truth[y * dstW + x] and 255)
            sum += d.toDouble() * d
            count++
        }
        return 10 * log10(255.0 * 255 / (sum / count))
    }

    private fun merge(frames: List<SuperRes.Frame>): IntArray {
        val out = IntArray(dstW * dstH)
        SuperRes.merge(frames, dstW, dstH) { pixels, top, rows ->
            pixels.copyInto(out, top * dstW, 0, rows * dstW)
        }
        return out
    }

    private fun enlarge(frame: Pixels): IntArray {
        val out = IntArray(dstW * dstH)
        ImageEnhance.resizeRows(frame.data, srcW, srcH, 0, out, dstW, dstH, 0, dstH)
        return out
    }

    @Test
    fun alignmentFindsLargeAndSubPixelShifts() {
        val motion = SuperRes.align(shoot(0.0, 0.0), shoot(21.4, -13.7))
        val errors = ArrayList<Double>()
        for (y in 1 until motion.rows - 1) for (x in 1 until motion.cols - 1) {
            val i = y * motion.cols + x
            errors.add(hypot(motion.dx[i] - 21.4, motion.dy[i] + 13.7))
        }
        errors.sort()
        println("median alignment error ${errors[errors.size / 2]} px")
        assertTrue(errors[errors.size / 2] < 0.35)
    }

    @Test
    fun burstBeatsEnlargingOneFrame() {
        val frames = listOf(shoot(0.0, 0.0), shoot(3.4, -1.6), shoot(-2.3, 2.7), shoot(1.6, 4.45))
        val single = psnr(enlarge(frames[0]))
        val merged = psnr(merge(frames))
        println("single $single dB, merged $merged dB")
        assertTrue("merged $merged, single $single", merged > single + 2.0)
    }

    @Test
    fun aFrameOfSomethingElseIsIgnored() {
        val reference = shoot(0.0, 0.0)
        val wrong = Pixels(srcW, srcH, IntArray(srcW * srcH) { grey(sqrt((it % srcW).toDouble()) * 12) })
        val single = psnr(enlarge(reference))
        val merged = psnr(merge(listOf(reference, wrong)))
        println("single $single dB, with a wrong frame $merged dB")
        assertTrue("merged $merged, single $single", merged > single - 0.5)
    }

    @Test
    fun aLargeShakeLeavesNoBlocks() {
        // The matching rows of the other frame lie well outside each strip. Working in strips
        // must still give the same picture as working on everything at once.
        val reference = shoot(0.0, 0.0)
        for ((dx, dy) in listOf(2.4 to 37.3, -3.6 to -41.7)) {
            val frames = listOf(reference, shoot(dx, dy))
            val whole = IntArray(dstW * dstH)
            SuperRes.merge(frames, dstW, dstH, dstH) { pixels, top, rows ->
                pixels.copyInto(whole, top * dstW, 0, rows * dstW)
            }
            val strips = merge(frames)
            val worst = whole.indices.maxOf { kotlin.math.abs((whole[it] and 255) - (strips[it] and 255)) }
            println("shaken by $dy rows: strips differ from one pass by at most $worst levels")
            assertTrue("strips differ by $worst levels", worst <= 2)
        }
    }

    @Test
    fun everyRowIsWritten() {
        val out = merge(listOf(shoot(0.0, 0.0), shoot(0.5, 0.5)))
        assertEquals(0, out.count { it == 0 })
    }

    @Test
    fun plannedResizeMatchesSinglePassAcrossStrips() {
        val srcW = 13
        val srcH = 11
        val dstW = 21
        val dstH = 18
        val source = IntArray(srcW * srcH) { i ->
            val v = (i * 37) and 255
            (0xFF shl 24) or (v shl 16) or ((255 - v) shl 8) or (v / 2)
        }
        val expected = IntArray(dstW * dstH)
        ImageEnhance.resizeRows(source, srcW, srcH, 0, expected, dstW, dstH, 0, dstH)

        val actual = IntArray(dstW * dstH)
        val plan = ImageEnhance.resizePlan(srcW, dstW)
        val workspace = ImageEnhance.resizeWorkspace(plan)
        for (top in 0 until dstH step 5) {
            val rows = minOf(5, dstH - top)
            val from = ((top + 0.5f) * srcH / dstH - 0.5f).toInt().minus(2).coerceIn(0, srcH - 1)
            val to = ((top + rows - 0.5f) * srcH / dstH - 0.5f).toInt().plus(3).coerceIn(0, srcH - 1)
            val sourceStrip = IntArray(srcW * (to - from + 1))
            for (y in from..to) {
                source.copyInto(sourceStrip, (y - from) * srcW, y * srcW, (y + 1) * srcW)
            }
            val destinationStrip = IntArray(dstW * rows)
            ImageEnhance.resizeRows(
                sourceStrip, srcW, srcH, from, destinationStrip, dstW, dstH, top, rows, plan, workspace,
            )
            destinationStrip.copyInto(actual, top * dstW)
        }

        assertArrayEquals(expected, actual)
    }
}
