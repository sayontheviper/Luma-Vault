package com.example.camera

import kotlin.math.pow

/**
 * White balance by colour temperature: the red, green and blue gains that make light of a given
 * temperature come out neutral, worked out from the sensor's own colour calibration.
 */
object Kelvin {

    /** One calibration of a sensor: its matrix from CIE XYZ to sensor colour, row by row. */
    class Calibration(val temperature: Int, val xyzToSensor: DoubleArray)

    /** The colour of a heated black body at [kelvin], as CIE XYZ with Y = 1. */
    fun white(kelvin: Int): DoubleArray {
        val t = kelvin.coerceIn(1667, 25000).toDouble()
        val x = if (t <= 4000) {
            -0.2661239e9 / (t * t * t) - 0.2343589e6 / (t * t) + 0.8776956e3 / t + 0.179910
        } else {
            -3.0258469e9 / (t * t * t) + 2.1070379e6 / (t * t) + 0.2226347e3 / t + 0.240390
        }
        val y = when {
            t <= 2222 -> -1.1063814 * x * x * x - 1.34811020 * x * x + 2.18555832 * x - 0.20219683
            t <= 4000 -> -0.9549476 * x * x * x - 1.37418593 * x * x + 2.09137015 * x - 0.16748867
            else -> 3.0817580 * x * x * x - 5.87338670 * x * x + 3.75112997 * x - 0.37001483
        }
        return doubleArrayOf(x / y, 1.0, (1 - x - y) / y)
    }

    /** The calibration matrix for [kelvin], blended between the two the sensor was measured at. */
    private fun matrix(kelvin: Int, first: Calibration, second: Calibration?): DoubleArray {
        if (second == null || second.temperature == first.temperature) return first.xyzToSensor
        val share = ((1.0 / kelvin - 1.0 / first.temperature) /
            (1.0 / second.temperature - 1.0 / first.temperature)).coerceIn(0.0, 1.0)
        return DoubleArray(9) { first.xyzToSensor[it] * (1 - share) + second.xyzToSensor[it] * share }
    }

    /** Gains for red, green and blue, none below 1. Without a calibration, a typical sensor's. */
    fun gains(kelvin: Int, first: Calibration?, second: Calibration?): FloatArray {
        val sensor = first?.let {
            val m = matrix(kelvin, it, second)
            val xyz = white(kelvin)
            DoubleArray(3) { row -> m[row * 3] * xyz[0] + m[row * 3 + 1] * xyz[1] + m[row * 3 + 2] * xyz[2] }
        }
        val raw = if (sensor != null && sensor.all { it > 1e-4 }) {
            doubleArrayOf(sensor[1] / sensor[0], 1.0, sensor[1] / sensor[2])
        } else {
            fun balance(t: Int): Pair<Double, Double> {
                val (x, y, z) = white(t)
                val r = 3.2406 * x - 1.5372 * y - 0.4986 * z
                val g = -0.9689 * x + 1.8758 * y + 0.0415 * z
                val b = (0.0557 * x - 0.2040 * y + 1.0570 * z).coerceAtLeast(0.02)
                return g / r to g / b
            }
            val here = balance(kelvin)
            val noon = balance(5500)
            // A sensor's blue filter overlaps its green one, so it needs less change than sRGB does.
            doubleArrayOf(2.0 * here.first / noon.first, 1.0, 1.7 * (here.second / noon.second).pow(0.6))
        }
        val least = raw.min()
        return FloatArray(3) { (raw[it] / least).toFloat() }
    }
}
