package com.example.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class PixelTransformsTest {

    @Test
    fun fusedMatrixLutAndFadeMatchSeparatePasses() {
        val source = intArrayOf(
            0xFF000000.toInt(), 0xFF123456.toInt(), 0xFFABCDEF.toInt(), 0xFF804020.toInt(),
            0xFFEFCDAB.toInt(), 0xFF010203.toInt(), 0xFF778899.toInt(), 0xFFFEA050.toInt(),
        )
        val matrix = floatArrayOf(
            1.07f, 0.02f, 0.01f, 0f, 3f,
            0.01f, 0.96f, 0.03f, 0f, 2f,
            0f, 0.04f, 1.02f, 0f, 1f,
            0f, 0f, 0f, 1f, 0f,
        )
        val lut = ByteArray(LutEngine.SIZE * LutEngine.SIZE * LutEngine.SIZE * 3) {
            ((it * 37 + it / 7) and 255).toByte()
        }
        val fade = Fade(63)
        val width = 4
        val top = 1
        val rows = 2

        val expected = source.copyOf()
        for (i in expected.indices) expected[i] = referenceMatrix(expected[i], matrix)
        LutEngine(lut, width, 3, 0.72f, 0.18f, 0.4f, 0.25f, 0.4f, 0.3f)
            .apply(expected, top, rows)
        referenceFade(expected, expected.size, 63)

        val actual = source.copyOf()
        LutEngine(lut, width, 3, 0.72f, 0.18f, 0.4f, 0.25f, 0.4f, 0.3f)
            .apply(actual, top, rows, matrix, fade)

        assertArrayEquals(expected, actual)
    }

    @Test
    fun fusedMatrixAndFadeMatchSeparatePassesWithoutLut() {
        val source = intArrayOf(0xFF123456.toInt(), 0xFFABCDEF.toInt(), 0xFF804020.toInt())
        val matrix = floatArrayOf(
            0.94f, 0.03f, 0.01f, 0f, 4f,
            0f, 1.02f, 0.02f, 0f, 1f,
            0.02f, 0f, 0.98f, 0f, 2f,
            0f, 0f, 0f, 1f, 0f,
        )
        val fade = Fade(41)
        val expected = source.copyOf()
        for (i in expected.indices) expected[i] = referenceMatrix(expected[i], matrix)
        referenceFade(expected, expected.size, 41)

        val actual = source.copyOf()
        PixelTransforms.applyMatrixAndFade(actual, actual.size, matrix, fade)

        assertArrayEquals(expected, actual)
    }

    private fun referenceMatrix(c: Int, m: FloatArray): Int {
        val r = ((c shr 16) and 255).toFloat()
        val g = ((c shr 8) and 255).toFloat()
        val b = (c and 255).toFloat()
        return (c and (0xFF shl 24)) or
            ((m[0] * r + m[1] * g + m[2] * b + m[4] + 0.5f).toInt().coerceIn(0, 255) shl 16) or
            ((m[5] * r + m[6] * g + m[7] * b + m[9] + 0.5f).toInt().coerceIn(0, 255) shl 8) or
            (m[10] * r + m[11] * g + m[12] * b + m[14] + 0.5f).toInt().coerceIn(0, 255)
    }

    private fun referenceFade(pixels: IntArray, count: Int, amount: Int) {
        val strength = amount.coerceIn(0, 100) / 100f
        val colour = 1f - 0.35f * strength
        val levels = IntArray(256) {
            (62f * strength + it * (1f - 76f * strength / 255f) + 0.5f).toInt().coerceIn(0, 255)
        }
        for (i in 0 until count) {
            val c = pixels[i]
            val r = (c shr 16) and 255
            val g = (c shr 8) and 255
            val b = c and 255
            val grey = 0.2126f * r + 0.7152f * g + 0.0722f * b
            fun faded(v: Int) = levels[(grey + (v - grey) * colour + 0.5f).toInt().coerceIn(0, 255)]
            pixels[i] = (c and (0xFF shl 24)) or (faded(r) shl 16) or (faded(g) shl 8) or faded(b)
        }
    }
}
