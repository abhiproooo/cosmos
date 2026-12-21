package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ColorHsvTest {

    private fun assertColorNear(expected: Int, actual: Int, tolerance: Int = 1) {
        for (shift in intArrayOf(16, 8, 0)) {
            val e = (expected shr shift) and 0xFF
            val a = (actual shr shift) and 0xFF
            assertTrue(abs(e - a) <= tolerance, "channel $shift: $e vs $a")
        }
    }

    @Test
    fun `primaries have the expected hue`() {
        assertEquals(0f, argbToHsv(0xFFFF0000.toInt())[0], 0.01f)
        assertEquals(120f, argbToHsv(0xFF00FF00.toInt())[0], 0.01f)
        assertEquals(240f, argbToHsv(0xFF0000FF.toInt())[0], 0.01f)
    }

    @Test
    fun `grey has no saturation`() {
        val hsv = argbToHsv(0xFF808080.toInt())
        assertEquals(0f, hsv[1], 0.001f)
        assertEquals(128f / 255f, hsv[2], 0.001f)
    }

    @Test
    fun `hsv round trips colours`() {
        val colors = intArrayOf(
            0xFF141414.toInt(),
            0xFFFFFFFF.toInt(),
            0xFFE0702A.toInt(),
            0xFF2C5FBF.toInt(),
            0xFFC24B93.toInt(),
            0xFF4E9A45.toInt(),
        )
        for (c in colors) {
            val hsv = argbToHsv(c)
            assertColorNear(c, hsvToArgb(hsv[0], hsv[1], hsv[2]))
        }
    }

    @Test
    fun `alpha is preserved and hue wraps`() {
        val c = hsvToArgb(370f, 1f, 1f, alpha = 0x80)
        assertEquals(0x80, (c ushr 24) and 0xFF)
        assertEquals(hsvToArgb(10f, 1f, 1f, alpha = 0x80), c)
    }
}
