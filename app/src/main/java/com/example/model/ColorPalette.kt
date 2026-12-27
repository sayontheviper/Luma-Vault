package com.example.model

import kotlin.math.roundToInt

/** User colour tuning layered over any filter. All values run -1..1 and 0 leaves the image alone. */
data class ColorPalette(
    val warmth: Float = 0f,
    val color: Float = 0f,
    val tone: Float = 0f,
) {
    val isNeutral: Boolean get() = warmth == 0f && color == 0f && tone == 0f

    /**
     * Blends a lookup table (see LutEngine for the layout) toward the original by [intensity],
     * then applies this palette, so preview and saved photo share one table.
     */
    fun bake(table: ByteArray?, intensity: Float, size: Int): ByteArray {
        val out = ByteArray(size * size * size * 3)
        val mix = intensity.coerceIn(0f, 1f)
        var i = 0
        for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) {
            val base = floatArrayOf(r / (size - 1f), g / (size - 1f), b / (size - 1f))
            if (table != null) {
                for (ch in 0..2) base[ch] += ((table[i + ch].toInt() and 0xFF) / 255f - base[ch]) * mix
            }
            val luma = 0.2126f * base[0] + 0.7152f * base[1] + 0.0722f * base[2]
            // Tone: positive adds contrast, negative softens it
            val toned = luma + tone * 0.7f * (luma - 0.5f) * luma * (1f - luma) * 4f
            for (ch in 0..2) {
                var v = toned + (base[ch] - luma) * (1f + color * 0.6f)
                if (ch == 0) v *= 1f + warmth * 0.12f
                if (ch == 2) v *= 1f - warmth * 0.12f
                out[i + ch] = (v.coerceIn(0f, 1f) * 255f).roundToInt().toByte()
            }
            i += 3
        }
        return out
    }
}
