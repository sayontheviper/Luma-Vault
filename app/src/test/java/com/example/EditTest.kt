package com.example

import com.example.camera.HdrMerge
import com.example.camera.SuperRes
import com.example.camera.SkinSmoothing
import com.example.camera.Scene
import com.example.camera.SceneRules
import com.example.camera.MixColor
import com.example.camera.Shift
import com.example.camera.NEUTRAL_MIX
import com.example.camera.Grading
import com.example.camera.Tones
import com.example.camera.Wheel
import org.junit.Assert.assertFalse
import com.example.camera.Fade
import com.example.camera.EditValues
import com.example.camera.PhotoEdit
import com.example.model.CropBox
import com.example.model.FilterUsage
import com.example.model.Geometry
import com.example.model.LightLeak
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

    @Test
    fun turningAndFlippingUndoThemselves() {
        val start = Geometry(crop = CropBox(0.1f, 0.2f, 0.6f, 0.9f))
        fun same(a: Geometry, b: Geometry) {
            assertEquals(a.turns, b.turns)
            assertEquals(a.mirrored, b.mirrored)
            assertEquals(a.crop.left, b.crop.left, 1e-5f)
            assertEquals(a.crop.top, b.crop.top, 1e-5f)
            assertEquals(a.crop.right, b.crop.right, 1e-5f)
            assertEquals(a.crop.bottom, b.crop.bottom, 1e-5f)
        }
        same(start, start.rotated().rotated().rotated().rotated())
        same(start, start.flippedAcross().flippedAcross())
        same(start, start.rotated().flippedUpDown().flippedUpDown().rotated().rotated().rotated())
    }

    @Test
    fun cropBoxStaysInsideAndKeepsItsShape() {
        val moved = CropBox(0.2f, 0.2f, 0.8f, 0.8f).moved(5f, -5f)
        assertEquals(1f, moved.right, 1e-5f)
        assertEquals(0f, moved.top, 1e-5f)
        for ((dx, dy) in listOf(2f to 0f, -2f to -2f, 0.1f to 0.4f)) {
            val box = CropBox.centred(0.5f).dragged(leftSide = false, topSide = false, dx = dx, dy = dy, ratio = 0.5f)
            assertEquals(0.5f, box.width / box.height, 1e-4f)
            assertTrue("$box", box.left >= -1e-5f && box.top >= -1e-5f && box.right <= 1.00001f && box.bottom <= 1.00001f)
        }
    }

    @Test
    fun leaksLightTheirCornerAndLeaveTheFarOne() {
        val hot = LightLeak(true, 0.9f, 0.1f, 0.3f, 0.3f, 0f, 0.8f, 0.4f, 0.8f, 0f, 1f, 0.7f, 0f, 0.6f)
        assertTrue(hot.weight(90f, 10f, 100, 100) > 0.9f)
        assertEquals(0f, hot.weight(10f, 90f, 100, 100), 0f)
        val pixel = floatArrayOf(20f, 20f, 20f)
        hot.light(pixel, 1f)
        assertTrue(pixel[0] > 100f && pixel[0] > pixel[2])
    }

    @Test
    fun `fade lifts blacks, softens whites and leaves alpha`() {
        val pixels = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0x80FF0000.toInt())
        Fade(0).apply(pixels, 3)
        assertEquals(0xFF000000.toInt(), pixels[0])
        Fade(100).apply(pixels, 3)
        assertEquals(0xFF3E3E3E.toInt(), pixels[0])
        assertEquals(0xFFF1F1F1.toInt(), pixels[1])
        assertEquals(0x80, pixels[2] ushr 24)
        assertTrue(pixels[2] and 255 > 62)
    }

    @Test
    fun `the viewfinder matrix fades like the saved photo`() {
        val m = Fade(60).matrix()
        val pixels = intArrayOf(0xFFC86428.toInt())
        Fade(60).apply(pixels, 1)
        for (row in 0 until 3) {
            val drawn = m[row * 5] * 200 + m[row * 5 + 1] * 100 + m[row * 5 + 2] * 40 + m[row * 5 + 4]
            assertEquals(drawn, ((pixels[0] shr (16 - 8 * row)) and 255).toFloat(), 1.5f)
        }
    }

    @Test
    fun `film grain varies a flat grey without shifting its colour or brightness`() {
        val width = 64
        val height = 64
        val grey = 0xFF808080.toInt()
        val src = IntArray(width * (height + 2)) { grey }
        val out = IntArray(width * height)
        PhotoEdit(EditValues(grain = 100), intArrayOf(grey), 1, 1, width, height).apply(src, out, 0, height)
        assertTrue(out.distinct().size > 8)
        assertTrue(out.all { ((it shr 16) and 255) == (it and 255) && ((it shr 8) and 255) == (it and 255) })
        assertEquals(128.0, out.map { it and 255 }.average(), 3.0)
        assertFalse(EditValues(grain = 1).isNeutral)
    }

    private fun graded(values: EditValues, colour: Int): Int {
        val out = IntArray(1)
        PhotoEdit(values, intArrayOf(colour), 1, 1, 1, 1).apply(IntArray(3) { colour }, out, 0, 1)
        return out[0]
    }

    private fun mix(colour: MixColor, shift: Shift) =
        EditValues(mixer = NEUTRAL_MIX.toMutableList().also { it[colour.ordinal] = shift })

    @Test
    fun `the colour mixer moves only the chosen colour`() {
        val red = 0xFFC82828.toInt()
        val blue = 0xFF2828C8.toInt()
        val grey = 0xFF808080.toInt()
        val drained = mix(MixColor.RED, Shift(saturation = -100))
        val out = graded(drained, red)
        assertEquals((out shr 16) and 255, out and 255)
        assertEquals(blue, graded(drained, blue))
        assertEquals(grey, graded(mix(MixColor.RED, Shift(luminance = 100)), grey))
        // Red turned upwards heads for orange
        val turned = graded(mix(MixColor.RED, Shift(hue = 100)), red)
        assertTrue(((turned shr 8) and 255) > ((turned and 255) + 40))
        assertTrue((graded(mix(MixColor.BLUE, Shift(luminance = 100)), blue) and 255) > 200)
    }

    @Test
    fun `grading tints the tones its wheel covers`() {
        val bluer = EditValues(grading = Grading().with(Tones.SHADOWS, Wheel(hue = 240, saturation = 100)))
        val dark = graded(bluer, 0xFF303030.toInt())
        assertTrue((dark and 255) > ((dark shr 16) and 255) + 20)
        assertEquals(0xFFFFFFFF.toInt(), graded(bluer, 0xFFFFFFFF.toInt()))
        val unused = EditValues(grading = Grading().with(Tones.GLOBAL, Wheel(hue = 90)))
        assertTrue(unused.isNeutral)
        assertFalse(bluer.isNeutral)
    }

    @Test
    fun `scenes are told apart by labels and darkness`() {
        assertEquals(Scene.NIGHT, SceneRules.classify(listOf("Food" to 0.9f), 20f))
        assertEquals(Scene.PORTRAIT, SceneRules.classify(listOf("Sky" to 0.95f, "Smile" to 0.7f), 120f))
        assertEquals(Scene.FOOD, SceneRules.classify(listOf("Pizza" to 0.8f), 120f))
        assertEquals(Scene.LANDSCAPE, SceneRules.classify(listOf("Mountain" to 0.8f), 120f))
        assertEquals(null, SceneRules.classify(listOf("Pizza" to 0.3f, "Toy" to 0.9f), 120f))
    }

    @Test
    fun `skin smoothing evens blemishes but keeps edges and other colours`() {
        val size = 40
        // Left half mid grey with fine speckle, right half much brighter
        val luma = FloatArray(size * size) {
            val x = it % size
            if (x < 20) 100f + (if ((x + it / size) % 2 == 0) 4f else -4f) else 200f
        }
        val plane = SkinSmoothing.plane(luma, size, size, 3, 14f)
        fun even(x: Int, y: Int) = (y * size + x).let { plane.a[it] * luma[it] + plane.b[it] }
        assertEquals(100f, even(8, 20), 1.5f)
        assertTrue(even(19, 20) < 120f)
        assertTrue(even(20, 20) > 180f)
        val skin = 0xFFC08870.toInt()
        val cb = SkinSmoothing.blueness(skin)
        val cr = SkinSmoothing.redness(skin)
        assertEquals(1f, SkinSmoothing.skinWeight(skin, cb, cr), 0.001f)
        assertEquals(0f, SkinSmoothing.skinWeight(0xFF2060C0.toInt(), cb, cr), 0.001f)
        assertEquals(skin, SkinSmoothing.shift(skin, 0f))
    }

    private class Halves(val dark: Int, val light: Int) : SuperRes.Frame {
        override val width = 256
        override val height = 256
        override fun read(dst: IntArray, top: Int, rows: Int) {
            for (i in 0 until width * rows) {
                val v = if (i % width < width / 2) dark else light
                dst[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
    }

    @Test
    fun `hdr never paints a frame that does not match over a black sky`() {
        // One half black, one half lit; the brighter frame has its lit things where the black is
        val reference = Halves(3, 150)
        val wrong = object : SuperRes.Frame {
            override val width = 256
            override val height = 256
            override fun read(dst: IntArray, top: Int, rows: Int) {
                Halves(220, 60).read(dst, top, rows)
            }
        }
        val out = IntArray(256 * 256)
        reference.read(out, 0, 256)
        val before = out.copyOf()
        HdrMerge.merge(reference, listOf(wrong)) { pixels, top, rows ->
            pixels.copyInto(out, top * 256, 0, rows * 256)
        }
        assertTrue(before.contentEquals(out))
    }

    @Test
    fun `hdr lifts shadows and recovers highlights`() {
        val out = IntArray(256 * 256)
        val merged = HdrMerge.merge(Halves(30, 255), listOf(Halves(8, 190), Halves(90, 255))) { pixels, top, rows ->
            pixels.copyInto(out, top * 256, 0, rows * 256)
        }
        assertTrue(merged)
        assertTrue((out[128 * 256 + 40] and 255) in 55..90)
        assertTrue((out[128 * 256 + 215] and 255) in 205..235)
        assertFalse(HdrMerge.merge(Halves(30, 255), listOf(Halves(30, 255))) { _, _, _ -> })
    }
}
