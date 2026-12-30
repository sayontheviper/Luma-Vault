package com.example

import com.example.camera.EditValues
import com.example.camera.PhotoEdit
import com.example.model.FilterUsage
import com.example.model.SpiralGuide
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditTest {
    private val w = 64
    private val h = 48

    /** A colourful picture with soft gradients and a hard edge. */
    private val picture = IntArray(w * h) {
        val x = it % w
        val y = it / w
        val r = 40 + x * 2 + if (x > w / 2) 40 else 0
        val g = 60 + y * 3
        (0xFF shl 24) or (r shl 16) or (g shl 8) or 90
    }

    private fun edited(values: EditValues, rowsAtOnce: Int = h): IntArray {
        val edit = PhotoEdit(values, picture, w, h, w, h)
        val result = IntArray(w * h)
        for (top in 0 until h step rowsAtOnce) {
            val rows = minOf(rowsAtOnce, h - top)
            val src = IntArray(w * (rows + 2))
            for (row in -1..rows) {
                val from = (top + row).coerceIn(0, h - 1) * w
                picture.copyInto(src, (row + 1) * w, from, from + w)
            }
            val out = IntArray(w * rows)
            edit.apply(src, out, top, rows)
            out.copyInto(result, top * w)
        }
        return result
    }

    private fun light(pixels: IntArray) = pixels.sumOf {
        ((it shr 16) and 255) + ((it shr 8) and 255) + (it and 255)
    }

    @Test
    fun untouchedSlidersLeaveThePictureAlone() {
        assertArrayEquals(picture, edited(EditValues()))
    }

    @Test
    fun strengthZeroOfEverythingElseIsNearlyUnchanged() {
        // Goes through the whole pipeline with a change too small to show
        val out = edited(EditValues(saturation = 1))
        for (i in picture.indices) assertTrue(kotlin.math.abs(((out[i] shr 8) and 255) - ((picture[i] shr 8) and 255)) <= 2)
    }

    @Test
    fun lightSlidersGoTheRightWay() {
        val plain = light(picture)
        for (values in listOf(
            EditValues(exposure = 50), EditValues(shadows = 60), EditValues(highlights = 60),
            EditValues(whites = 60), EditValues(blacks = 60), EditValues(dehaze = -60),
        )) assertTrue("$values", light(edited(values)) > plain)
        assertTrue(light(edited(EditValues(dehaze = 60))) < plain)
    }

    @Test
    fun noSaturationIsGrey() {
        for (c in edited(EditValues(saturation = -100))) {
            assertEquals((c shr 16) and 255, (c shr 8) and 255)
            assertEquals((c shr 8) and 255, c and 255)
        }
    }

    @Test
    fun stripsMatchOnePass() {
        val all = EditValues(
            exposure = 20, contrast = 30, texture = 60, clarity = 60, dehaze = 40, sharpening = 80, vibrance = 30,
        )
        assertArrayEquals(edited(all), edited(all, rowsAtOnce = 7))
    }

    @Test
    fun usualFiltersComeFirstAndCountsSurviveSaving() {
        var usage = emptyMap<String, Int>()
        usage = FilterUsage.used(FilterUsage.used(FilterUsage.used(usage, "c"), "c"), "b")
        assertEquals(listOf("c", "b", "a", "d"), FilterUsage.sorted(listOf("a", "b", "c", "d"), usage) { it })
        assertEquals(usage, FilterUsage.decode(FilterUsage.encode(usage)))
        assertEquals(emptyMap<String, Int>(), FilterUsage.decode(""))
    }

    @Test
    fun spiralSettingsCycleAndSurviveSaving() {
        var spiral = SpiralGuide()
        repeat(4) { spiral = spiral.turned() }
        assertEquals(SpiralGuide(), spiral)
        val other = SpiralGuide().turned().otherWay()
        assertEquals(other, SpiralGuide.decode(other.encode()))
        assertEquals(SpiralGuide(), SpiralGuide.decode(null) ?: SpiralGuide.fromOldOrientation(0))
    }
}
