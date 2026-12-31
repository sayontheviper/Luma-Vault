package com.example.camera

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** The editor's sliders. All run from -100 to 100, except sharpening and grain, 0 to 100. */
data class EditValues(
    val exposure: Int = 0,
    val contrast: Int = 0,
    val highlights: Int = 0,
    val shadows: Int = 0,
    val whites: Int = 0,
    val blacks: Int = 0,
    val temperature: Int = 0,
    val tint: Int = 0,
    val vibrance: Int = 0,
    val saturation: Int = 0,
    val texture: Int = 0,
    val clarity: Int = 0,
    val dehaze: Int = 0,
    val sharpening: Int = 0,
    val grain: Int = 0,
    /** One entry for each [MixColor]. */
    val mixer: List<Shift> = NEUTRAL_MIX,
    val grading: Grading = Grading(),
) {
    // A wheel turned but left unsaturated changes nothing, so it doesn't count
    val isNeutral get() = copy(grading = if (grading.isIdle) Grading() else grading) == EditValues()
}

/**
 * Applies [EditValues] to a picture, strip by strip. Texture, clarity and dehaze look at a
 * neighbourhood, measured on a small copy [small] of the whole picture, so that the preview and
 * the saved photo come out alike.
 */
class PhotoEdit(
    private val values: EditValues,
    small: IntArray,
    private val smallWidth: Int,
    private val smallHeight: Int,
    private val width: Int,
    private val height: Int,
) {
    private val long = max(smallWidth, smallHeight)
    private val luma = IntArray(smallWidth * smallHeight) { ImageEnhance.luma(small[it]) }
    private val fine = if (values.texture != 0) blur(luma, max(1, long / 360)) else null
    private val broad = if (values.clarity != 0) blur(blur(luma, max(2, long / 40)), max(2, long / 40)) else null

    /** Haze lifts even the darkest channel, so that channel shows where it lies. */
    private val haze = if (values.dehaze != 0) {
        val darkest = IntArray(small.size) {
            val c = small[it]
            min((c shr 16) and 255, min((c shr 8) and 255, c and 255))
        }
        blur(darkest, max(2, long / 30))
    } else {
        null
    }

    // Grain keeps its size relative to the picture, so the preview looks like the saved photo
    private val grainCell = max(width, height) / GRAINS_ACROSS

    /** A fixed random value from -1 to 1 for each grid point. */
    private fun speck(x: Int, y: Int): Float {
        var h = x * 374761393 + y * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 32767.5f - 1f
    }

    /** Smoothly varying noise, so the grain is soft clumps rather than hard pixels. */
    private fun grainAt(x: Int, y: Int): Float {
        val gx = x / grainCell
        val gy = y / grainCell
        val x0 = gx.toInt()
        val y0 = gy.toInt()
        val fx = gx - x0
        val fy = gy - y0
        val top = speck(x0, y0) + (speck(x0 + 1, y0) - speck(x0, y0)) * fx
        val bottom = speck(x0, y0 + 1) + (speck(x0 + 1, y0 + 1) - speck(x0, y0 + 1)) * fx
        return top + (bottom - top) * fy
    }

    private val mixer = if (values.mixer != NEUTRAL_MIX) ColorMixer(values.mixer) else null
    private val grade = if (!values.grading.isIdle) ColorGrade(values.grading) else null

    private val curve = FloatArray(256) { tone(it / 255f) * 255f }

    private fun tone(x: Float): Float {
        var v = x * 2f.pow(values.exposure / 100f * 1.5f)
        val low = -values.blacks / 100f * 0.12f
        val high = 1f - values.whites / 100f * 0.15f
        v = ((v - low) / (high - low)).coerceIn(0f, 1f)
        val k = values.contrast / 100f
        v += if (k >= 0f) k * (v * v * (3f - 2f * v) - v) else k * (v - 0.5f) * 0.5f
        // Shadows act mostly on the dark end, highlights on the bright end
        v += values.shadows / 100f * 0.35f * (1f - v) * (1f - v) + values.highlights / 100f * 0.35f * v * v
        return v.coerceIn(0f, 1f)
    }

    private fun blur(source: IntArray, radius: Int): IntArray {
        fun pass(from: IntArray, lines: Int, length: Int, step: Int, lineStep: Int): IntArray {
            val out = IntArray(from.size)
            val count = radius * 2 + 1
            for (line in 0 until lines) {
                val start = line * lineStep
                fun at(i: Int) = from[start + i.coerceIn(0, length - 1) * step]
                var sum = 0
                for (i in -radius..radius) sum += at(i)
                for (i in 0 until length) {
                    out[start + i * step] = (sum + count / 2) / count
                    sum += at(i + radius + 1) - at(i - radius)
                }
            }
            return out
        }
        val across = pass(source, smallHeight, smallWidth, 1, smallWidth)
        return pass(across, smallWidth, smallHeight, smallWidth, 1)
    }

    private fun sample(plane: IntArray, x: Int, y: Int): Float {
        val fx = ((x + 0.5f) * smallWidth / width - 0.5f).coerceIn(0f, smallWidth - 1f)
        val fy = ((y + 0.5f) * smallHeight / height - 0.5f).coerceIn(0f, smallHeight - 1f)
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, smallWidth - 1)
        val y1 = min(y0 + 1, smallHeight - 1)
        val top = plane[y0 * smallWidth + x0] + (plane[y0 * smallWidth + x1] - plane[y0 * smallWidth + x0]) * (fx - x0)
        val bottom = plane[y1 * smallWidth + x0] + (plane[y1 * smallWidth + x1] - plane[y1 * smallWidth + x0]) * (fx - x0)
        return top + (bottom - top) * (fy - y0)
    }

    /**
     * Edits rows [top, top + rows). [src] holds them with the row above and the row below,
     * [width] pixels each; [out] receives just the edited rows.
     */
    fun apply(src: IntArray, out: IntArray, top: Int, rows: Int) {
        if (values.isNeutral) {
            src.copyInto(out, 0, width, width * (rows + 1))
            return
        }
        val sharpen = values.sharpening / 100f * 1.5f
        val texture = values.texture / 100f * 0.8f
        val clarity = values.clarity / 100f * 0.7f
        val dehaze = values.dehaze / 100f
        val warm = values.temperature / 100f
        val magenta = values.tint / 100f
        val redGain = 1f + 0.18f * warm + 0.06f * magenta
        val greenGain = 1f - 0.12f * magenta
        val blueGain = 1f - 0.18f * warm + 0.06f * magenta

        // Reused for every pixel of this strip; strips run on different threads
        val rgb = FloatArray(3)

        for (row in 0 until rows) {
            val line = (row + 1) * width
            for (x in 0 until width) {
                val at = line + x
                val c = src[at]
                var r = ((c shr 16) and 255).toFloat()
                var g = ((c shr 8) and 255).toFloat()
                var b = (c and 255).toFloat()

                // Detail: added to all three channels alike, so colour doesn't shift
                var detail = 0f
                if (sharpen > 0f || fine != null || broad != null) {
                    val light = ImageEnhance.luma(c)
                    if (sharpen > 0f) {
                        val l = if (x > 0) -1 else 0
                        val right = if (x < width - 1) 1 else 0
                        val around = (ImageEnhance.luma(src[at + l]) + ImageEnhance.luma(src[at + right]) +
                            ImageEnhance.luma(src[at - width]) + ImageEnhance.luma(src[at + width])) / 4f
                        detail += sharpen * (light - around).coerceIn(-24f, 24f)
                    }
                    fine?.let { detail += texture * (light - sample(it, x, top + row)).coerceIn(-40f, 40f) }
                    broad?.let {
                        // Mostly the middle tones, so blacks and whites are not crushed
                        val middle = 1f - abs(light - 128) / 160f
                        detail += clarity * middle * (light - sample(it, x, top + row)).coerceIn(-60f, 60f)
                    }
                    r += detail
                    g += detail
                    b += detail
                }

                haze?.let {
                    val veil = sample(it, x, top + row) / 255f
                    if (dehaze > 0f) {
                        val clear = (1f - 0.75f * dehaze * veil).coerceAtLeast(0.25f)
                        r = (r - HAZE) / clear + HAZE
                        g = (g - HAZE) / clear + HAZE
                        b = (b - HAZE) / clear + HAZE
                    } else {
                        val mist = -dehaze * 0.5f * (0.4f + 0.6f * veil)
                        r += (HAZE - r) * mist
                        g += (HAZE - g) * mist
                        b += (HAZE - b) * mist
                    }
                }

                r = curve[(r * redGain + 0.5f).toInt().coerceIn(0, 255)]
                g = curve[(g * greenGain + 0.5f).toInt().coerceIn(0, 255)]
                b = curve[(b * blueGain + 0.5f).toInt().coerceIn(0, 255)]

                mixer?.let {
                    rgb[0] = r
                    rgb[1] = g
                    rgb[2] = b
                    it.apply(rgb)
                    r = rgb[0]
                    g = rgb[1]
                    b = rgb[2]
                }

                if (values.saturation != 0 || values.vibrance != 0) {
                    val grey = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    // Vibrance favours the colours that are still dull
                    val dull = 1f - (maxOf(r, g, b) - minOf(r, g, b)) / 255f
                    val s = (1f + values.saturation / 100f) * (1f + values.vibrance / 100f * dull)
                    r = grey + (r - grey) * s
                    g = grey + (g - grey) * s
                    b = grey + (b - grey) * s
                }

                grade?.let {
                    val level = (0.2126f * r + 0.7152f * g + 0.0722f * b).toInt().coerceIn(0, 255)
                    r += it.red[level]
                    g += it.green[level]
                    b += it.blue[level]
                }

                if (values.grain > 0) {
                    // Strongest in the middle tones, as on film
                    val light = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    val weight = 1f - 0.6f * (abs(light - 128f) / 128f).coerceAtMost(1f)
                    val noise = grainAt(x, top + row) * values.grain / 100f * GRAIN_DEPTH * weight
                    r += noise
                    g += noise
                    b += noise
                }

                out[row * width + x] = (c and (0xFF shl 24)) or
                    ((r + 0.5f).toInt().coerceIn(0, 255) shl 16) or
                    ((g + 0.5f).toInt().coerceIn(0, 255) shl 8) or
                    (b + 0.5f).toInt().coerceIn(0, 255)
            }
        }
    }

    private companion object {
        const val HAZE = 245f
        const val GRAINS_ACROSS = 1400f
        const val GRAIN_DEPTH = 48f
    }
}

/** Washes a picture out like an aged print: blacks lift, whites soften and colour thins. */
class Fade(amount: Int) {
    private val strength = amount.coerceIn(0, 100) / 100f
    private val colour = 1f - 0.35f * strength
    private val levels = IntArray(256) { (62f * strength + it * (1f - 76f * strength / 255f) + 0.5f).toInt().coerceIn(0, 255) }

    /** The same wash as a 4x5 colour matrix, for drawing over the live viewfinder. */
    fun matrix(): FloatArray {
        val gain = 1f - 76f * strength / 255f
        val lift = 62f * strength
        val grey = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
        val out = FloatArray(20)
        for (row in 0 until 3) {
            for (column in 0 until 3) {
                out[row * 5 + column] = gain * ((1f - colour) * grey[column] + if (row == column) colour else 0f)
            }
            out[row * 5 + 4] = lift
        }
        out[18] = 1f
        return out
    }

    /** Fades the first [count] of [pixels] where they lie. */
    fun apply(pixels: IntArray, count: Int) {
        if (strength == 0f) return
        for (i in 0 until count) pixels[i] = applyPixel(pixels[i])
    }

    internal fun applyPixel(c: Int): Int {
        if (strength == 0f) return c
        val r = (c shr 16) and 255
        val g = (c shr 8) and 255
        val b = c and 255
        val grey = 0.2126f * r + 0.7152f * g + 0.0722f * b
        fun faded(v: Int) = levels[(grey + (v - grey) * colour + 0.5f).toInt().coerceIn(0, 255)]
        return (c and (0xFF shl 24)) or (faded(r) shl 16) or (faded(g) shl 8) or faded(b)
    }
}
