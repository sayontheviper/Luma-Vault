package com.example.model

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One mask of a light leak preset: coloured light over part of the picture. Positions are
 * fractions of the picture's width and height.
 *
 * A radial leak has its centre at ([x], [y]) and radii [p] and [q], turned by [angle] degrees.
 * A linear one grows from nothing at ([x], [y]) to full at ([p], [q]).
 */
data class LightLeak(
    val radial: Boolean,
    val x: Float,
    val y: Float,
    val p: Float,
    val q: Float,
    val angle: Float,
    val feather: Float,
    val exposure: Float,
    val temperature: Float,
    val tint: Float,
    val red: Float,
    val green: Float,
    val blue: Float,
    val saturation: Float,
) {
    private val turnCos = cos(Math.toRadians(angle.toDouble())).toFloat()
    private val turnSin = sin(Math.toRadians(angle.toDouble())).toFloat()

    // What the mask at full strength multiplies each channel by
    private val redGain = (1f + exposure * 0.45f) * (1f + temperature * 0.18f + tint * 0.06f)
    private val greenGain = (1f + exposure * 0.45f) * (1f - tint * 0.10f)
    private val blueGain = (1f + exposure * 0.45f) * (1f - temperature * 0.20f + tint * 0.06f)

    /** How strongly the mask acts at a pixel, 0 to 1. */
    fun weight(px: Float, py: Float, width: Int, height: Int): Float {
        if (radial) {
            val dx = px - x * width
            val dy = py - y * height
            val across = (dx * turnCos + dy * turnSin) / (p * width)
            val down = (dy * turnCos - dx * turnSin) / (q * height)
            val distance = sqrt(across * across + down * down)
            val solid = 1f - feather.coerceIn(0.01f, 1f)
            return 1f - smooth((distance - solid) / (1f - solid))
        }
        val alongX = (p - x) * width
        val alongY = (q - y) * height
        val length = alongX * alongX + alongY * alongY
        if (length <= 0f) return 0f
        return smooth(((px - x * width) * alongX + (py - y * height) * alongY) / length)
    }

    private fun smooth(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /** Lights [rgb] (0..255) by the mask's [weight]: brighter, warmer or cooler, then the glow. */
    fun light(rgb: FloatArray, weight: Float) {
        if (weight <= 0f) return
        rgb[0] = lit(rgb[0], redGain, red, weight)
        rgb[1] = lit(rgb[1], greenGain, green, weight)
        rgb[2] = lit(rgb[2], blueGain, blue, weight)
    }

    private fun lit(value: Float, gain: Float, colour: Float, weight: Float): Float {
        var out = (value * gain).coerceIn(0f, 255f)
        // Screened on, so that it glows even over a dark night scene
        out += (255f - out) * colour * saturation * 0.6f
        return value + (out - value) * weight
    }
}
