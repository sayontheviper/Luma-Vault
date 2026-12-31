package com.example.camera

import kotlin.math.abs
import kotlin.math.pow

/** The eight families of colour the mixer can move, each centred on [hue] degrees. */
enum class MixColor(val label: String, val hue: Int) {
    RED("Red", 0),
    ORANGE("Orange", 30),
    YELLOW("Yellow", 60),
    GREEN("Green", 120),
    AQUA("Aqua", 180),
    BLUE("Blue", 240),
    PURPLE("Purple", 280),
    MAGENTA("Magenta", 320),
}

/** One colour family's sliders, each -100 to 100. */
data class Shift(val hue: Int = 0, val saturation: Int = 0, val luminance: Int = 0)

/** One grading wheel: [hue] 0 to 360, [saturation] 0 to 100, [luminance] -100 to 100. */
data class Wheel(val hue: Int = 0, val saturation: Int = 0, val luminance: Int = 0) {
    val isIdle get() = saturation == 0 && luminance == 0
}

enum class Tones(val label: String) { SHADOWS("Shadows"), MIDTONES("Midtones"), HIGHLIGHTS("Highlights"), GLOBAL("Global") }

/** Colour grading: a wheel per tonal range, how far the ranges overlap and which end they favour. */
data class Grading(
    val wheels: List<Wheel> = List(Tones.entries.size) { Wheel() },
    val blending: Int = 50,
    val balance: Int = 0,
) {
    val isIdle get() = wheels.all { it.isIdle }
    operator fun get(tones: Tones) = wheels[tones.ordinal]
    fun with(tones: Tones, wheel: Wheel) = copy(wheels = wheels.toMutableList().also { it[tones.ordinal] = wheel })
}

val NEUTRAL_MIX: List<Shift> = List(MixColor.entries.size) { Shift() }

/** The pure colour of [hue] degrees, as red, green and blue from 0 to 1. */
fun hueColor(hue: Float): FloatArray {
    val h = ((hue % 360f) + 360f) % 360f / 60f
    fun channel(n: Float): Float {
        val k = (n + h) % 6f
        return 1f - minOf(k, 4f - k, 1f).coerceAtLeast(0f)
    }
    return floatArrayOf(channel(5f), channel(3f), channel(1f))
}

/**
 * The colour mixer. Each hue is shared between the two families either side of it, so
 * neighbouring colours blend without edges. [rgb] is changed in place, 0 to 255.
 */
class ColorMixer(shifts: List<Shift>) {
    private val turn = FloatArray(361)
    private val strength = FloatArray(361)
    private val light = FloatArray(361)

    init {
        val families = MixColor.entries
        for (degree in 0..360) {
            val at = degree % 360
            val low = families.indexOfLast { it.hue <= at }
            val high = (low + 1) % families.size
            val end = if (high == 0) 360 else families[high].hue
            val part = (at - families[low].hue).toFloat() / (end - families[low].hue)
            fun mixed(of: (Shift) -> Int) = (of(shifts[low]) * (1f - part) + of(shifts[high]) * part) / 100f
            turn[degree] = mixed { it.hue } * HUE_REACH
            strength[degree] = 1f + mixed { it.saturation }
            light[degree] = mixed { it.luminance } * LIGHT_REACH
        }
    }

    fun apply(rgb: FloatArray) {
        val r = rgb[0].coerceIn(0f, 255f)
        val g = rgb[1].coerceIn(0f, 255f)
        val b = rgb[2].coerceIn(0f, 255f)
        val top = maxOf(r, g, b)
        val bottom = minOf(r, g, b)
        val chroma = top - bottom
        // A grey has no hue, so nothing here applies to it
        if (chroma < 1f) return
        var hue = 60f * when (top) {
            r -> (g - b) / chroma
            g -> (b - r) / chroma + 2f
            else -> (r - g) / chroma + 4f
        }
        if (hue < 0f) hue += 360f
        val at = (hue + 0.5f).toInt().coerceIn(0, 360)

        // Turned around the wheel, keeping the brightest and darkest channels
        var h = (hue + turn[at]) / 60f
        if (h < 0f) h += 6f
        if (h >= 6f) h -= 6f
        val rising = chroma * (1f - abs(h % 2f - 1f))
        var nr = bottom
        var ng = bottom
        var nb = bottom
        when (h.toInt()) {
            0 -> { nr += chroma; ng += rising }
            1 -> { nr += rising; ng += chroma }
            2 -> { ng += chroma; nb += rising }
            3 -> { ng += rising; nb += chroma }
            4 -> { nr += rising; nb += chroma }
            else -> { nr += chroma; nb += rising }
        }

        val grey = 0.2126f * nr + 0.7152f * ng + 0.0722f * nb
        val s = strength[at]
        // Faint colours are lightened less, so noise in near greys isn't picked out
        val lift = light[at] * (chroma / 96f).coerceAtMost(1f)
        rgb[0] = grey + (nr - grey) * s + lift
        rgb[1] = grey + (ng - grey) * s + lift
        rgb[2] = grey + (nb - grey) * s + lift
    }

    private companion object {
        const val HUE_REACH = 30f
        const val LIGHT_REACH = 70f
    }
}

/** What [Grading] adds to each channel, worked out once for every brightness. */
class ColorGrade(grading: Grading) {
    val red = FloatArray(256)
    val green = FloatArray(256)
    val blue = FloatArray(256)

    init {
        // A higher blending lets each wheel reach further into the other tones
        val narrow = 4f - 2.8f * grading.blending / 100f
        val favour = 2f.pow(-grading.balance / 100f)
        val tints = grading.wheels.map { wheel ->
            val colour = hueColor(wheel.hue.toFloat())
            val grey = 0.2126f * colour[0] + 0.7152f * colour[1] + 0.0722f * colour[2]
            val amount = wheel.saturation / 100f * TINT_REACH
            // Taking the grey out leaves the brightness to the luminance slider
            FloatArray(3) { (colour[it] - grey) * amount + wheel.luminance / 100f * LIGHT_REACH }
        }
        for (level in 0..255) {
            val l = (level / 255f).pow(favour)
            val weights = floatArrayOf((1f - l).pow(narrow), 4f * l * (1f - l), l.pow(narrow), 1f)
            for (i in weights.indices) {
                red[level] += tints[i][0] * weights[i]
                green[level] += tints[i][1] * weights[i]
                blue[level] += tints[i][2] * weights[i]
            }
        }
    }

    private companion object {
        const val TINT_REACH = 90f
        const val LIGHT_REACH = 50f
    }
}
