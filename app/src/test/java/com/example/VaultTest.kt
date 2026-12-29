package com.example

import com.example.camera.Kelvin
import com.example.model.VaultFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultTest {

    @Test
    fun warmerSettingsGiveMoreRedAndLessBlue() {
        var previous = Float.MAX_VALUE
        var redOverBlue = 0f
        for (k in 2500..8000 step 100) {
            val g = Kelvin.gains(k, null, null)
            assertTrue(g.all { it >= 1f && it < 8f })
            assertTrue(g[0] / g[2] > redOverBlue)
            assertTrue(g[2] < previous * 1.001f)
            redOverBlue = g[0] / g[2]
            previous = g[2]
        }
    }

    @Test
    fun daylightWhiteIsNearD65() {
        val (x, y, z) = Kelvin.white(6500)
        assertEquals(0.3135, x / (x + y + z), 0.002)
        assertEquals(0.3237, y / (x + y + z), 0.002)
    }

    @Test
    fun filterNeedsDateAndLensToMatch() {
        val filter = VaultFilter(from = 100, until = 200, focal = 28)
        assertTrue(filter.accepts(150, 28))
        assertFalse(filter.accepts(200, 28))
        assertFalse(filter.accepts(150, 35))
        assertFalse(filter.accepts(150, null))
        assertTrue(VaultFilter().accepts(5, null))
    }
}
