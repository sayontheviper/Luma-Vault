package com.example.camera

import com.example.model.LightLeak
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Applies a preset's 17x17x17 RGB lookup table, vignette and grain to ARGB pixels.
 * Table layout: red changes fastest, then green, then blue; 3 bytes (R, G, B) per entry.
 */
class LutEngine(
    private val lut: ByteArray,
    private val width: Int,
    private val height: Int,
    intensity: Float,
    grainAmount: Float,
    grainSize: Float,
    vignetteAmount: Float,
    vignetteMidpoint: Float,
    vignetteFeather: Float,
    private val leaks: List<LightLeak> = emptyList(),
) {
    init {
        require(lut.size == SIZE * SIZE * SIZE * 3) { "Unexpected LUT size ${lut.size}" }
    }

    // Looked up once per channel value instead of recomputed for every pixel
    private val cell = IntArray(256) { minOf((it * STEP).toInt(), SIZE - 2) }
    private val fraction = FloatArray(256) { it * STEP - cell[it] }
    private val table = FloatArray(lut.size) { (lut[it].toInt() and 0xFF).toFloat() }

    private val mix = intensity.coerceIn(0f, 1f)
    private val grain = grainAmount * mix * 36f
    private val grainCell = (maxOf(width, height) / 2400f * (1f + grainSize * 2f)).coerceAtLeast(1f)
    private val vignette = vignetteAmount * mix * 0.8f
    private val vigStart = (vignetteMidpoint * 1.1f - vignetteFeather * 0.35f).coerceIn(0f, 0.95f)

    /** Processes rows [top, top + rows) held in [pixels] (row-major, [width] per row). */
    fun apply(
        pixels: IntArray,
        top: Int,
        rows: Int,
        matrix: FloatArray? = null,
        fade: Fade? = null,
    ) {
        val halfW = width / 2f
        val halfH = height / 2f
        var i = 0
        val lit = FloatArray(3)
        for (y in top until top + rows) {
            val dy = (y - halfH) / halfH
            for (x in 0 until width) {
                val original = pixels[i]
                val c = if (matrix != null) PixelTransforms.applyMatrix(original, matrix) else original
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF

                val tr = fraction[r]
                val tg = fraction[g]
                val tb = fraction[b]
                val base = ((cell[b] * SIZE + cell[g]) * SIZE + cell[r]) * 3

                var outR = r + (sample(base, tr, tg, tb) - r) * mix
                var outG = g + (sample(base + 1, tr, tg, tb) - g) * mix
                var outB = b + (sample(base + 2, tr, tg, tb) - b) * mix

                if (leaks.isNotEmpty()) {
                    lit[0] = outR
                    lit[1] = outG
                    lit[2] = outB
                    for (leak in leaks) leak.light(lit, leak.weight(x + 0.5f, y + 0.5f, width, height) * mix)
                    outR = lit[0]
                    outG = lit[1]
                    outB = lit[2]
                }

                if (vignette != 0f) {
                    val dx = (x - halfW) / halfW
                    val dist = sqrt((dx * dx + dy * dy) / 2f)
                    if (dist > vigStart) {
                        val t = ((dist - vigStart) / (1f - vigStart)).coerceIn(0f, 1f)
                        val gain = 1f + vignette * t * t * (3f - 2f * t)
                        outR *= gain
                        outG *= gain
                        outB *= gain
                    }
                }

                if (grain > 0f) {
                    val noise = valueNoise(x / grainCell, y / grainCell)
                    val luma = (0.2126f * outR + 0.7152f * outG + 0.0722f * outB) / 255f
                    val n = noise * grain * (0.35f + 2.6f * (luma * (1f - luma)).coerceAtLeast(0f))
                    outR += n
                    outG += n
                    outB += n
                }

                val filtered = (c and ALPHA) or
                    ((outR + 0.5f).toInt().coerceIn(0, 255) shl 16) or
                    ((outG + 0.5f).toInt().coerceIn(0, 255) shl 8) or
                    (outB + 0.5f).toInt().coerceIn(0, 255)
                pixels[i] = if (fade != null) fade.applyPixel(filtered) else filtered
                i++
            }
        }
    }

    private fun at(index: Int): Float = table[index]

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun sample(o: Int, tr: Float, tg: Float, tb: Float): Float {
        val dr = 3
        val dg = SIZE * 3
        val db = SIZE * SIZE * 3
        val low = lerp(lerp(at(o), at(o + dr), tr), lerp(at(o + dg), at(o + dg + dr), tr), tg)
        val high = lerp(
            lerp(at(o + db), at(o + db + dr), tr),
            lerp(at(o + db + dg), at(o + db + dg + dr), tr),
            tg,
        )
        return lerp(low, high, tb)
    }

    private fun hash(x: Int, y: Int): Float {
        var h = x * 374761393 + y * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 32767.5f - 1f
    }

    private fun valueNoise(x: Float, y: Float): Float {
        val xi = floor(x).toInt()
        val yi = floor(y).toInt()
        val tx = x - xi
        val ty = y - yi
        return lerp(
            lerp(hash(xi, yi), hash(xi + 1, yi), tx),
            lerp(hash(xi, yi + 1), hash(xi + 1, yi + 1), tx),
            ty,
        )
    }

    companion object {
        const val SIZE = 17
        private const val STEP = (SIZE - 1) / 255f
        private const val ALPHA = 0xFF000000.toInt()
    }
}

internal object PixelTransforms {
    fun applyMatrix(c: Int, m: FloatArray): Int {
        val r = ((c shr 16) and 255).toFloat()
        val g = ((c shr 8) and 255).toFloat()
        val b = (c and 255).toFloat()
        return (c and (0xFF shl 24)) or
            ((m[0] * r + m[1] * g + m[2] * b + m[4] + 0.5f).toInt().coerceIn(0, 255) shl 16) or
            ((m[5] * r + m[6] * g + m[7] * b + m[9] + 0.5f).toInt().coerceIn(0, 255) shl 8) or
            (m[10] * r + m[11] * g + m[12] * b + m[14] + 0.5f).toInt().coerceIn(0, 255)
    }

    fun applyMatrixAndFade(pixels: IntArray, count: Int, matrix: FloatArray?, fade: Fade?) {
        for (i in 0 until count) {
            var c = pixels[i]
            if (matrix != null) c = applyMatrix(c, matrix)
            if (fade != null) c = fade.applyPixel(c)
            pixels[i] = c
        }
    }
}
