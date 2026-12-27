package com.example.model

/** User colour adjustment. Every value is exact, from -100 to +100. */
data class ColorPalette(
    val temperature: Int = 0,
    val tint: Int = 0,
    val saturation: Int = 0,
    val contrast: Int = 0,
) {
    val isNeutral get() = temperature == 0 && tint == 0 && saturation == 0 && contrast == 0

    /** 4x5 colour matrix shared by the live preview, the swatches and the saved photo. */
    fun matrix(): FloatArray {
        val t = temperature / 100f
        val m = tint / 100f // positive = magenta, negative = green
        val gain = floatArrayOf(1f + 0.15f * t + 0.05f * m, 1f - 0.10f * m, 1f - 0.15f * t + 0.05f * m)
        val s = 1f + saturation / 100f * (if (saturation < 0) 1f else 0.6f)
        val k = 1f + contrast / 100f * 0.3f
        val luma = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
        val out = FloatArray(20)
        for (row in 0..2) {
            for (col in 0..2) {
                out[row * 5 + col] = k * ((1 - s) * luma[col] + if (row == col) s else 0f) * gain[col]
            }
            out[row * 5 + 4] = (1 - k) * 128f
        }
        out[18] = 1f
        return out
    }

    /** Where an opaque 0xAARRGGBB colour lands after this palette. */
    fun map(color: Int): Int {
        val m = matrix()
        val r = (color shr 16) and 255
        val g = (color shr 8) and 255
        val b = color and 255
        var result = 0xFF shl 24
        for (row in 0..2) {
            val v = m[row * 5] * r + m[row * 5 + 1] * g + m[row * 5 + 2] * b + m[row * 5 + 4]
            result = result or ((v + 0.5f).toInt().coerceIn(0, 255) shl (16 - 8 * row))
        }
        return result
    }
}
